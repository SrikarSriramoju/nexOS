//go:build linux

package main

import (
	"crypto/rand"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"net"
	"os"
	"path/filepath"
	"sync"
	"time"
)

const (
	terminalMaxFrameSize = 64 * 1024
	terminalInputFrame   = byte(1)
	terminalOutputFrame  = byte(2)
	terminalResizeFrame  = byte(3)
	terminalCloseFrame   = byte(4)
	terminalErrorFrame   = byte(5)
)

type terminalServer struct {
	path         string
	groupID      int
	allowedPeer  uint32
	manager      *terminalSessionManager
	audit        *AuditLogger
	listener     net.Listener
	stopOnce     sync.Once
}

func newTerminalServer(path string, groupID int, allowedPeer uint32, audit *AuditLogger) *terminalServer {
	return &terminalServer{
		path:        path,
		groupID:     groupID,
		allowedPeer: allowedPeer,
		manager:     newTerminalSessionManager(),
		audit:       audit,
	}
}

func (s *terminalServer) listen() error {
	if err := validateSocketPath(s.path); err != nil {
		return err
	}
	if err := os.Remove(s.path); err != nil && !os.IsNotExist(err) {
		return fmt.Errorf("remove stale terminal socket: %w", err)
	}
	if err := os.MkdirAll(filepath.Dir(s.path), 0755); err != nil {
		return fmt.Errorf("create terminal socket directory: %w", err)
	}
	listener, err := net.Listen("unix", s.path)
	if err != nil {
		return fmt.Errorf("listen on terminal socket: %w", err)
	}
	if err := os.Chmod(s.path, 0660); err != nil {
		_ = listener.Close()
		return fmt.Errorf("set terminal socket permissions: %w", err)
	}
	if err := os.Chown(s.path, 0, s.groupID); err != nil {
		_ = listener.Close()
		return fmt.Errorf("set terminal socket ownership: %w", err)
	}
	s.listener = listener
	return nil
}

func (s *terminalServer) serve(shutdown <-chan struct{}) {
	if s.listener == nil {
		return
	}
	go func() {
		<-shutdown
		s.stopOnce.Do(func() { _ = s.listener.Close() })
	}()

	for {
		conn, err := s.listener.Accept()
		if err != nil {
			select {
			case <-shutdown:
				_ = os.Remove(s.path)
				return
			default:
				log.Printf("terminal accept error: %v", err)
				continue
			}
		}
		go s.handle(conn)
	}
}

func (s *terminalServer) handle(conn net.Conn) {
	defer conn.Close()

	peer, err := getPeerCredentials(conn)
	if err != nil || peer.UID != s.allowedPeer {
		_ = writeTerminalJSON(conn, terminalFrame{Version: terminalProtocolVersion, Type: terminalErrorMessage, Error: "terminal caller is not authorized"})
		return
	}

	_ = conn.SetReadDeadline(time.Now().Add(5 * time.Second))
	openData, err := readTerminalJSON(conn, 16*1024)
	if err != nil {
		return
	}
	request, err := decodeTerminalOpenRequest(openData)
	if err != nil {
		_ = writeTerminalJSON(conn, terminalFrame{Version: terminalProtocolVersion, Type: terminalErrorMessage, Error: "invalid terminal open request"})
		return
	}

	sessionID, err := newTerminalSessionID()
	if err != nil {
		_ = writeTerminalJSON(conn, terminalFrame{Version: terminalProtocolVersion, Type: terminalErrorMessage, Error: "unable to allocate terminal session"})
		return
	}
	if err := s.manager.reserve(request.UserID, sessionID); err != nil {
		_ = writeTerminalJSON(conn, terminalFrame{Version: terminalProtocolVersion, Type: terminalErrorMessage, Error: "terminal session limit reached"})
		return
	}

	ctx, cancel := contextForTerminalSession()
	cmd, err := terminalShellCommand(ctx, terminalShellUser)
	if err != nil {
		cancel()
		s.manager.release(sessionID)
		_ = writeTerminalJSON(conn, terminalFrame{Version: terminalProtocolVersion, Type: terminalErrorMessage, Error: "terminal shell is unavailable"})
		return
	}
	ptyFile, err := startTerminalPTY(ctx, request.Cols, request.Rows)
	if err != nil {
		cancel()
		s.manager.release(sessionID)
		_ = writeTerminalJSON(conn, terminalFrame{Version: terminalProtocolVersion, Type: terminalErrorMessage, Error: "unable to start terminal"})
		return
	}
	// startTerminalPTY creates its own command, so discard the command built only
	// for validation above and obtain the actual process from the manager helper.
	_ = cmd

	if err := s.manager.attach(sessionID, ptyFile, nil, request.Cols, request.Rows); err != nil {
		_ = ptyFile.Close()
		cancel()
		s.manager.release(sessionID)
		return
	}

	_ = conn.SetReadDeadline(time.Time{})
	if err := writeTerminalJSON(conn, terminalFrame{Version: terminalProtocolVersion, Type: terminalOpenMessage, SessionID: sessionID, Cols: request.Cols, Rows: request.Rows}); err != nil {
		cancel()
		s.manager.release(sessionID)
		return
	}

	if s.audit != nil {
		if err := s.audit.Record(AuditEvent{RequestID: request.RequestID, Action: "terminal.open", Target: sessionID, UserID: request.UserID, Role: request.Role, PeerPID: peer.PID, PeerUID: peer.UID, PeerGID: peer.GID, Phase: "before", Outcome: "accepted"}); err != nil {
			log.Printf("terminal audit write failed session=%s: %v", sessionID, err)
		}
	}

	var wg sync.WaitGroup
	closed := make(chan struct{})
	var closeOnce sync.Once
	closeSession := func() {
		closeOnce.Do(func() {
			close(closed)
			cancel()
			s.manager.release(sessionID)
		})
	}

	wg.Add(1)
	go func() {
		defer wg.Done()
		buffer := make([]byte, 32*1024)
		for {
			n, readErr := ptyFile.Read(buffer)
			if n > 0 {
				if err := writeTerminalFrame(conn, terminalOutputFrame, buffer[:n]); err != nil {
					closeSession()
					return
				}
				_ = s.manager.touch(sessionID)
			}
			if readErr != nil {
				closeSession()
				return
			}
		}
	}()

	for {
		frameType, payload, err := readTerminalFrame(conn)
		if err != nil {
			closeSession()
			break
		}
		switch frameType {
		case terminalInputFrame:
			if len(payload) == 0 {
				continue
			}
			if _, err := ptyFile.Write(payload); err != nil {
				closeSession()
				break
			}
			_ = s.manager.touch(sessionID)
		case terminalResizeFrame:
			var size struct {
				Cols int `json:"cols"`
				Rows int `json:"rows"`
			}
			if err := decodeTerminalControl(payload, &size); err != nil || validateTerminalSize(size.Cols, size.Rows) != nil {
				_ = writeTerminalFrame(conn, terminalErrorFrame, []byte("invalid terminal resize"))
				continue
			}
			if err := resizeTerminalPTY(ptyFile, size.Cols, size.Rows); err != nil {
				_ = writeTerminalFrame(conn, terminalErrorFrame, []byte("unable to resize terminal"))
				continue
			}
			_ = s.manager.updateSize(sessionID, size.Cols, size.Rows)
		case terminalCloseFrame:
			closeSession()
			break
		default:
			_ = writeTerminalFrame(conn, terminalErrorFrame, []byte("unsupported terminal frame"))
		}
		select {
		case <-closed:
			break
		default:
			continue
		}
		break
	}

	wg.Wait()
	if s.audit != nil {
		if err := s.audit.Record(AuditEvent{RequestID: request.RequestID, Action: "terminal.close", Target: sessionID, UserID: request.UserID, Role: request.Role, PeerPID: peer.PID, PeerUID: peer.UID, PeerGID: peer.GID, Phase: "after", Outcome: "success"}); err != nil {
			log.Printf("terminal audit write failed session=%s: %v", sessionID, err)
		}
	}
}

func contextForTerminalSession() (context.Context, context.CancelFunc) {
	return context.WithCancel(context.Background())
}

func newTerminalSessionID() (string, error) {
	var data [16]byte
	if _, err := rand.Read(data[:]); err != nil {
		return "", err
	}
	return fmt.Sprintf("term-%x", data[:]), nil
}

func readTerminalJSON(conn net.Conn, max int) ([]byte, error) {
	data, err := io.ReadAll(io.LimitReader(conn, int64(max)))
	if err != nil {
		return nil, err
	}
	if len(data) == 0 || len(data) >= max {
		return nil, errors.New("terminal JSON frame too large or empty")
	}
	return data, nil
}

func writeTerminalJSON(conn net.Conn, frame terminalFrame) error {
	data, err := json.Marshal(frame)
	if err != nil {
		return err
	}
	return writeTerminalFrame(conn, terminalOutputFrame, data)
}

func readTerminalFrame(conn net.Conn) (byte, []byte, error) {
	var header [5]byte
	if _, err := io.ReadFull(conn, header[:]); err != nil {
		return 0, nil, err
	}
	length := binary.BigEndian.Uint32(header[1:])
	if length > terminalMaxFrameSize {
		return 0, nil, fmt.Errorf("terminal frame exceeds limit")
	}
	payload := make([]byte, length)
	if _, err := io.ReadFull(conn, payload); err != nil {
		return 0, nil, err
	}
	return header[0], payload, nil
}

func writeTerminalFrame(conn net.Conn, frameType byte, payload []byte) error {
	if len(payload) > terminalMaxFrameSize {
		return fmt.Errorf("terminal frame exceeds limit")
	}
	var header [5]byte
	header[0] = frameType
	binary.BigEndian.PutUint32(header[1:], uint32(len(payload)))
	if _, err := conn.Write(header[:]); err != nil {
		return err
	}
	_, err := conn.Write(payload)
	return err
}

func decodeTerminalControl(payload []byte, target any) error {
	decoder := json.NewDecoder(bytes.NewReader(payload))
	decoder.DisallowUnknownFields()
	if err := decoder.Decode(target); err != nil {
		return err
	}
	var extra any
	if err := decoder.Decode(&extra); err != io.EOF {
		return fmt.Errorf("terminal control must contain exactly one object")
	}
	return nil
}
