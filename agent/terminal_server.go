package main

import (
	"bufio"
	"bytes"
	"context"
	"crypto/rand"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"log"
	"net"
	"os"
	"time"
)

const terminalOpenReadTimeout = 5 * time.Second

func newTerminalSessionID() (string, error) {
	var raw [16]byte
	if _, err := rand.Read(raw[:]); err != nil {
		return "", fmt.Errorf("generate terminal session id: %w", err)
	}
	return hex.EncodeToString(raw[:]), nil
}

func startTerminalListener(groupID int) (net.Listener, error) {
	if err := os.Remove(terminalSocketPath); err != nil && !os.IsNotExist(err) {
		return nil, fmt.Errorf("remove stale terminal socket: %w", err)
	}
	listener, err := net.Listen("unix", terminalSocketPath)
	if err != nil {
		return nil, fmt.Errorf("listen on terminal socket: %w", err)
	}
	if err := os.Chmod(terminalSocketPath, 0660); err != nil {
		_ = listener.Close()
		return nil, fmt.Errorf("set terminal socket permissions: %w", err)
	}
	if err := os.Chown(terminalSocketPath, 0, groupID); err != nil {
		_ = listener.Close()
		return nil, fmt.Errorf("set terminal socket ownership: %w", err)
	}
	return listener, nil
}

func serveTerminalConnections(ctx context.Context, listener net.Listener, sessions *terminalSessionManager, audit *AuditLogger, allowedPeerUID uint32) {
	go func() {
		<-ctx.Done()
		_ = listener.Close()
	}()
	for {
		conn, err := listener.Accept()
		if err != nil {
			if ctx.Err() != nil {
				return
			}
			log.Printf("terminal accept error: %v", err)
			continue
		}
		go handleTerminalConnection(ctx, conn, sessions, audit, allowedPeerUID)
	}
}

func handleTerminalConnection(ctx context.Context, conn net.Conn, sessions *terminalSessionManager, audit *AuditLogger, allowedPeerUID uint32) {
	defer conn.Close()
	_ = conn.SetReadDeadline(time.Now().Add(terminalOpenReadTimeout))
	peer, err := getPeerCredentials(conn)
	if err != nil || peer.UID != allowedPeerUID {
		writeTerminalError(conn, "FORBIDDEN", "trusted operating-system caller is required")
		return
	}
	reader := bufio.NewReaderSize(conn, maxRequestSize)
	openBytes, err := reader.ReadBytes('\n')
	if err != nil || len(openBytes) > maxRequestSize {
		writeTerminalError(conn, "INVALID_PAYLOAD", "terminal open frame must be one newline-delimited JSON object")
		return
	}
	request, err := decodeTerminalOpenRequest(bytes.TrimSuffix(openBytes, []byte{'\n'}))
	if err != nil {
		writeTerminalError(conn, "INVALID_PAYLOAD", err.Error())
		return
	}
	if request.SessionID != "" {
		resumeTerminalSession(ctx, conn, sessions, audit, request, peer, reader)
		return
	}
	openTerminalSession(ctx, conn, sessions, audit, request, peer, reader)
}

func terminalAuditEvent(request terminalOpenRequest, peer PeerCredentials, action, target, phase, outcome, errorCode string) AuditEvent {
	return AuditEvent{RequestID: request.RequestID, Action: action, Target: target, UserID: request.UserID, Role: request.Role, SourceIP: request.SourceIP, PeerPID: peer.PID, PeerUID: peer.UID, PeerGID: peer.GID, Phase: phase, Outcome: outcome, ErrorCode: errorCode}
}

func recordTerminalClose(sessions *terminalSessionManager, audit *AuditLogger, sessionID string) {
	request, peer, ok := sessions.releaseWithAuditContext(sessionID)
	if !ok {
		return
	}
	_ = audit.Record(terminalAuditEvent(request, peer, "terminal.close", sessionID, "after", "success", ""))
}

func openTerminalSession(ctx context.Context, conn net.Conn, sessions *terminalSessionManager, audit *AuditLogger, request terminalOpenRequest, peer PeerCredentials, buffered io.Reader) {
	sessionID, err := newTerminalSessionID()
	if err != nil {
		writeTerminalError(conn, "INTERNAL_ERROR", "unable to allocate terminal session")
		return
	}
	if err := sessions.reserve(request.UserID, sessionID); err != nil {
		writeTerminalError(conn, "SESSION_LIMIT", err.Error())
		return
	}
	if err := sessions.setAuditContext(sessionID, request, peer); err != nil {
		sessions.release(sessionID)
		writeTerminalError(conn, "INTERNAL_ERROR", "unable to initialize terminal session")
		return
	}
	if err := audit.Record(terminalAuditEvent(request, peer, "terminal.open", sessionID, "before", "accepted", "")); err != nil {
		sessions.release(sessionID)
		writeTerminalError(conn, "INTERNAL_ERROR", "terminal audit is unavailable")
		return
	}

	cmd, ptyFile, err := startTerminalPTY(ctx, request.Cols, request.Rows)
	if err != nil {
		sessions.release(sessionID)
		_ = audit.Record(terminalAuditEvent(request, peer, "terminal.open", sessionID, "after", "failed", "OPERATION_FAILED"))
		writeTerminalError(conn, "OPERATION_FAILED", "unable to start terminal")
		return
	}
	if err := sessions.attach(sessionID, ptyFile, cmd, request.Cols, request.Rows); err != nil {
		_ = ptyFile.Close()
		if cmd.Process != nil {
			_ = cmd.Process.Kill()
		}
		sessions.release(sessionID)
		writeTerminalError(conn, "OPERATION_FAILED", "unable to attach terminal session")
		return
	}
	if err := sessions.bindConnection(sessionID, request.UserID, conn); err != nil {
		sessions.release(sessionID)
		writeTerminalError(conn, "OPERATION_FAILED", "unable to bind terminal connection")
		return
	}
	if err := audit.Record(terminalAuditEvent(request, peer, "terminal.open", sessionID, "after", "success", "")); err != nil {
		sessions.release(sessionID)
		writeTerminalError(conn, "INTERNAL_ERROR", "terminal audit is unavailable")
		return
	}
	_ = conn.SetReadDeadline(time.Time{})
	if err := writeTerminalFrame(conn, terminalFrameOpen, mustEncodeTerminalFrame(terminalFrame{Version: terminalProtocolVersion, Type: terminalOpenMessage, SessionID: sessionID, Cols: request.Cols, Rows: request.Rows})); err != nil {
		sessions.detach(sessionID)
		return
	}
	go terminalOutputPump(ctx, sessions, audit, sessionID, request, peer)
	serveAttachedTerminal(ctx, sessions, audit, sessionID, request, peer, buffered)
}

func resumeTerminalSession(ctx context.Context, conn net.Conn, sessions *terminalSessionManager, audit *AuditLogger, request terminalOpenRequest, peer PeerCredentials, buffered io.Reader) {
	userID, ok := sessions.sessionUser(request.SessionID)
	if !ok || userID != request.UserID {
		writeTerminalError(conn, "UNAUTHORIZED", "terminal session is not available")
		return
	}
	if sessions.isAttached(request.SessionID) {
		writeTerminalError(conn, "SESSION_BUSY", "terminal session is already attached")
		return
	}
	session, ok := sessions.terminalSession(request.SessionID)
	if !ok || session.pty == nil || session.cmd == nil {
		writeTerminalError(conn, "UNAUTHORIZED", "terminal session is not available")
		return
	}
	if err := audit.Record(terminalAuditEvent(request, peer, "terminal.open", request.SessionID, "before", "accepted", "")); err != nil {
		writeTerminalError(conn, "INTERNAL_ERROR", "terminal audit is unavailable")
		return
	}
	if err := sessions.bindConnection(request.SessionID, request.UserID, conn); err != nil {
		writeTerminalError(conn, "UNAUTHORIZED", "terminal session is not available")
		return
	}
	if err := sessions.setAuditContext(request.SessionID, request, peer); err != nil {
		sessions.detach(request.SessionID)
		_ = audit.Record(terminalAuditEvent(request, peer, "terminal.open", request.SessionID, "after", "failed", "OPERATION_FAILED"))
		writeTerminalError(conn, "OPERATION_FAILED", "unable to refresh terminal audit context")
		return
	}
	if err := resizeTerminalSession(sessions, request.SessionID, request.Cols, request.Rows); err != nil {
		sessions.detach(request.SessionID)
		_ = audit.Record(terminalAuditEvent(request, peer, "terminal.open", request.SessionID, "after", "failed", "INVALID_PAYLOAD"))
		writeTerminalError(conn, "INVALID_PAYLOAD", err.Error())
		return
	}
	_ = conn.SetReadDeadline(time.Time{})
	if err := writeTerminalFrame(conn, terminalFrameOpen, mustEncodeTerminalFrame(terminalFrame{Version: terminalProtocolVersion, Type: terminalOpenMessage, SessionID: request.SessionID, Cols: request.Cols, Rows: request.Rows})); err != nil {
		sessions.detach(request.SessionID)
		_ = audit.Record(terminalAuditEvent(request, peer, "terminal.open", request.SessionID, "after", "failed", "OPERATION_FAILED"))
		return
	}
	if err := audit.Record(terminalAuditEvent(request, peer, "terminal.open", request.SessionID, "after", "success", "")); err != nil {
		sessions.detach(request.SessionID)
		writeTerminalError(conn, "INTERNAL_ERROR", "terminal audit is unavailable")
		return
	}
	serveAttachedTerminal(ctx, sessions, audit, request.SessionID, request, peer, buffered)
}

func serveAttachedTerminal(ctx context.Context, sessions *terminalSessionManager, audit *AuditLogger, sessionID string, request terminalOpenRequest, peer PeerCredentials, buffered io.Reader) {
	reader := buffered
	if reader == nil {
		reader = terminalConnReader(sessions, sessionID)
	}
	for {
		kind, payload, err := readTerminalFrame(reader)
		if err != nil {
			_ = sessions.detach(sessionID)
			return
		}
		switch kind {
		case terminalFrameInput:
			if err := sessions.writeInput(sessionID, payload); err != nil {
				_ = sessions.detach(sessionID)
				return
			}
		case terminalFrameResize:
			frame, err := decodeTerminalFrame(payload)
			if err != nil || frame.Type != terminalResizeMessage {
				_ = sessions.writeFrame(sessionID, terminalFrameError, mustEncodeTerminalFrame(terminalFrame{Version: terminalProtocolVersion, Type: terminalErrorMessage, Error: "invalid resize frame"}))
				continue
			}
			if err := resizeTerminalSession(sessions, sessionID, frame.Cols, frame.Rows); err != nil {
				_ = sessions.writeFrame(sessionID, terminalFrameError, mustEncodeTerminalFrame(terminalFrame{Version: terminalProtocolVersion, Type: terminalErrorMessage, Error: err.Error()}))
			}
		case terminalFrameClose:
			frame, err := decodeTerminalFrame(payload)
			if err != nil || frame.Type != terminalCloseMessage {
				continue
			}
			recordTerminalClose(sessions, audit, sessionID)
			return
		default:
			_ = sessions.writeFrame(sessionID, terminalFrameError, mustEncodeTerminalFrame(terminalFrame{Version: terminalProtocolVersion, Type: terminalErrorMessage, Error: "unsupported terminal frame"}))
		}
		_ = sessions.touch(sessionID)
		select {
		case <-ctx.Done():
			recordTerminalClose(sessions, audit, sessionID)
			return
		default:
		}
	}
}

func terminalConnReader(sessions *terminalSessionManager, sessionID string) io.Reader {
	conn, ok := sessions.currentConnection(sessionID)
	if !ok {
		return errorReader{err: errors.New("terminal connection is unavailable")}
	}
	return conn
}

type errorReader struct{ err error }

func (r errorReader) Read([]byte) (int, error) { return 0, r.err }

func terminalOutputPump(ctx context.Context, sessions *terminalSessionManager, audit *AuditLogger, sessionID string, request terminalOpenRequest, peer PeerCredentials) {
	session, ok := sessions.terminalSession(sessionID)
	if !ok || session.pty == nil {
		return
	}
	buffer := make([]byte, 32*1024)
	for {
		n, err := session.pty.Read(buffer)
		if n > 0 && sessions.isAttached(sessionID) {
			if writeErr := sessions.writeFrame(sessionID, terminalFrameOutput, append([]byte(nil), buffer[:n]...)); writeErr != nil {
				_ = sessions.detach(sessionID)
			}
		}
		if err != nil {
			recordTerminalClose(sessions, audit, sessionID)
			return
		}
		select {
		case <-ctx.Done():
			recordTerminalClose(sessions, audit, sessionID)
			return
		default:
		}
	}
}

func resizeTerminalSession(sessions *terminalSessionManager, sessionID string, cols, rows int) error {
	if err := validateTerminalSize(cols, rows); err != nil {
		return err
	}
	session, ok := sessions.terminalSession(sessionID)
	if !ok || session.pty == nil {
		return fmt.Errorf("terminal session not found")
	}
	if err := resizeTerminalPTY(session.pty, cols, rows); err != nil {
		return err
	}
	return sessions.updateSize(sessionID, cols, rows)
}
