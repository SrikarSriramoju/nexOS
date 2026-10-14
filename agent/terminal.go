package main

import (
	"bytes"
	"encoding/binary"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net"
	"os/exec"
	"os/user"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"

	"github.com/creack/pty"
)

const (
	terminalSocketPath = "/run/nexos-terminal.sock"
	terminalShell      = "nexos-shell"
	terminalMaxFrame   = 64 * 1024
	terminalIdle       = 15 * time.Minute
)

type terminalOpen struct {
	Version   string          `json:"version"`
	RequestID string          `json:"requestId"`
	UserID    string          `json:"userId"`
	Role      string          `json:"role"`
	Action    string          `json:"action"`
	Payload   terminalPayload `json:"payload"`
}
type terminalPayload struct {
	Cols      uint16 `json:"cols"`
	Rows      uint16 `json:"rows"`
	SessionID string `json:"sessionId,omitempty"`
}
type terminalResponse struct {
	Version   string            `json:"version"`
	RequestID string            `json:"requestId"`
	OK        bool              `json:"ok"`
	Data      map[string]string `json:"data,omitempty"`
	Error     *ErrorResponse    `json:"error,omitempty"`
}
type terminalManager struct {
	mu           sync.Mutex
	byUser       map[string]int
	sessions     map[string]struct{}
	sessionUsers map[string]string
	connections  map[string]net.Conn
	shell        string
}

func newTerminalManager(shell string) *terminalManager {
	return &terminalManager{byUser: map[string]int{}, sessions: map[string]struct{}{}, sessionUsers: map[string]string{}, connections: map[string]net.Conn{}, shell: shell}
}

const terminalGlobalLimit = 32

func (m *terminalManager) acquire(user string) bool {
	m.mu.Lock()
	defer m.mu.Unlock()
	if m.byUser[user] >= 4 {
		return false
	}
	m.byUser[user]++
	return true
}

// reserve checks the session identity and quota in one critical section.  A
// failed duplicate must not consume (or release) somebody else's reservation.
func (m *terminalManager) reserve(user, id string) bool {
	m.mu.Lock()
	defer m.mu.Unlock()
	if _, exists := m.sessions[id]; exists || m.byUser[user] >= 4 || len(m.sessions) >= terminalGlobalLimit {
		return false
	}
	m.sessions[id] = struct{}{}
	m.sessionUsers[id] = user
	m.byUser[user]++
	return true
}
func (m *terminalManager) release(user, id string) {
	m.mu.Lock()
	defer m.mu.Unlock()
	if owner, exists := m.sessionUsers[id]; exists {
		user = owner
		delete(m.sessionUsers, id)
		if m.byUser[user] > 0 {
			m.byUser[user]--
		}
	} else if m.byUser[user] > 0 {
		// Compatibility for acquire/release callers which do not register an id.
		m.byUser[user]--
	}
	delete(m.sessions, id)
	delete(m.connections, id)
}

func (m *terminalManager) registerConnection(id string, conn net.Conn) {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.connections[id] = conn
}

func (m *terminalManager) closeAll() {
	m.mu.Lock()
	connections := make([]net.Conn, 0, len(m.connections))
	for _, conn := range m.connections {
		connections = append(connections, conn)
	}
	m.mu.Unlock()
	for _, conn := range connections {
		_ = conn.Close()
	}
}

func validateTerminalOpen(r terminalOpen) error {
	if r.Version != protocolVersion || r.RequestID == "" || r.UserID == "" || r.Action != "terminal.open" {
		return fmt.Errorf("invalid terminal request")
	}
	if r.Role != string(RoleAdmin) {
		return fmt.Errorf("terminal role is not permitted")
	}
	if len(r.RequestID) > 128 || len(r.UserID) > 128 || len(r.Role) > 64 {
		return fmt.Errorf("terminal identity is too long")
	}
	if r.Payload.Cols < 1 || r.Payload.Cols > 200 || r.Payload.Rows < 1 || r.Payload.Rows > 100 {
		return fmt.Errorf("invalid terminal dimensions")
	}
	if r.Payload.SessionID != "" && len(r.Payload.SessionID) > 128 {
		return fmt.Errorf("invalid session id")
	}
	return nil
}

func writeTerminalFrame(w io.Writer, typ byte, b []byte) error {
	if len(b) > terminalMaxFrame {
		return fmt.Errorf("frame too large")
	}
	var h [5]byte
	h[0] = typ
	binary.BigEndian.PutUint32(h[1:], uint32(len(b)))
	if err := writeTerminalAll(w, h[:]); err != nil {
		return err
	}
	return writeTerminalAll(w, b)
}

func writeTerminalAll(w io.Writer, data []byte) error {
	for len(data) > 0 {
		n, err := w.Write(data)
		if err != nil {
			return err
		}
		if n == 0 {
			return io.ErrShortWrite
		}
		data = data[n:]
	}
	return nil
}
func readTerminalFrame(r io.Reader) (byte, []byte, error) {
	var h [5]byte
	if _, e := io.ReadFull(r, h[:]); e != nil {
		return 0, nil, e
	}
	n := binary.BigEndian.Uint32(h[1:])
	if n > terminalMaxFrame {
		return 0, nil, fmt.Errorf("frame too large")
	}
	b := make([]byte, n)
	_, e := io.ReadFull(r, b)
	return h[0], b, e
}

func readTerminalOpen(r io.Reader) (terminalOpen, error) {
	var header [4]byte
	if _, err := io.ReadFull(r, header[:]); err != nil {
		return terminalOpen{}, err
	}
	size := binary.BigEndian.Uint32(header[:])
	if size == 0 || size > terminalMaxFrame {
		return terminalOpen{}, fmt.Errorf("terminal open request is too large")
	}
	payload := make([]byte, size)
	if _, err := io.ReadFull(r, payload); err != nil {
		return terminalOpen{}, err
	}
	decoder := json.NewDecoder(strings.NewReader(string(payload)))
	decoder.DisallowUnknownFields()
	var request terminalOpen
	if err := decoder.Decode(&request); err != nil {
		return terminalOpen{}, err
	}
	var extra any
	if err := decoder.Decode(&extra); err != io.EOF {
		return terminalOpen{}, fmt.Errorf("terminal open request must contain one JSON object")
	}
	return request, nil
}

func handleTerminalConnection(conn net.Conn, manager *terminalManager, audit *AuditLogger, allowedUID uint32) {
	defer conn.Close()
	_ = conn.SetReadDeadline(time.Now().Add(readTimeout))
	u, ok := conn.(*net.UnixConn)
	if !ok {
		return
	}
	peer, err := getPeerCredentials(u)
	if err != nil || peer.UID != allowedUID {
		log.Printf("terminal peer rejected uid=%d allowed=%d err=%v", peer.UID, allowedUID, err)
		return
	}
	req, err := readTerminalOpen(conn)
	if err != nil {
		log.Printf("terminal open framing rejected: %v", err)
		return
	}
	if validationErr := validateTerminalOpen(req); validationErr != nil {
		log.Printf("terminal open validation rejected: %v", validationErr)
		return
	}
	id := req.Payload.SessionID
	if id == "" {
		id = req.RequestID
	}
	if !manager.reserve(req.UserID, id) {
		_ = writeTerminalResponse(conn, req.RequestID, "session limit", false)
		return
	}
	manager.registerConnection(id, conn)
	defer manager.release(req.UserID, id)
	if err := audit.Record(AuditEvent{RequestID: req.RequestID, Action: req.Action, UserID: req.UserID, Role: req.Role, PeerPID: peer.PID, PeerUID: peer.UID, PeerGID: peer.GID, Phase: "before", Outcome: "accepted", Target: id}); err != nil {
		return
	}
	uid, err := user.Lookup(manager.shell)
	if err != nil {
		_ = writeTerminalResponse(conn, req.RequestID, "terminal shell unavailable", false)
		return
	}
	nuid, _ := strconv.ParseUint(uid.Uid, 10, 32)
	if nuid == 0 {
		_ = writeTerminalResponse(conn, req.RequestID, "root terminal forbidden", false)
		return
	}
	ngid, err := strconv.ParseUint(uid.Gid, 10, 32)
	if err != nil {
		_ = writeTerminalResponse(conn, req.RequestID, "terminal shell unavailable", false)
		return
	}
	cmd := exec.Command("/bin/bash", "--noprofile", "--norc", "-i")
	cmd.Dir = uid.HomeDir
	cmd.Env = []string{
		"HOME=" + uid.HomeDir,
		"PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
		"SHELL=/bin/bash",
		"TERM=xterm-256color",
		"LANG=C.UTF-8",
	}
	// pty.StartWithSize establishes the child session/process group. Adding
	// Setpgid here conflicts with the systemd RestrictSUIDSGID boundary and
	// causes fork/exec to fail with EPERM in the hardened service.
	cmd.SysProcAttr = &syscall.SysProcAttr{Credential: &syscall.Credential{Uid: uint32(nuid), Gid: uint32(ngid)}}
	pt, err := pty.StartWithSize(cmd, &pty.Winsize{Cols: req.Payload.Cols, Rows: req.Payload.Rows})
	if err != nil {
		log.Printf("terminal PTY start failed request=%s: %v", req.RequestID, err)
		_ = writeTerminalResponse(conn, req.RequestID, "terminal start failed", false)
		_ = audit.Record(AuditEvent{RequestID: req.RequestID, Action: req.Action, UserID: req.UserID, Role: req.Role, PeerPID: peer.PID, PeerUID: peer.UID, PeerGID: peer.GID, Phase: "after", Outcome: "failed", ErrorCode: errOperationFailed, Target: id})
		return
	}
	defer pt.Close()
	if err := writeTerminalResponse(conn, req.RequestID, "", true, id); err != nil {
		_ = syscall.Kill(-cmd.Process.Pid, syscall.SIGKILL)
		_ = cmd.Process.Kill()
		return
	}
	_ = conn.SetReadDeadline(time.Time{})
	terminate := func() {
		if err := syscall.Kill(-cmd.Process.Pid, syscall.SIGKILL); err != nil {
			_ = cmd.Process.Kill()
			log.Printf("terminal process termination failed request=%s: %v", req.RequestID, err)
		}
		_ = pt.Close()
	}
	lastInput := time.Now()
	var writeMu sync.Mutex
	writeFrame := func(typ byte, payload []byte) error {
		writeMu.Lock()
		defer writeMu.Unlock()
		_ = conn.SetWriteDeadline(time.Now().Add(readTimeout))
		err := writeTerminalFrame(conn, typ, payload)
		_ = conn.SetWriteDeadline(time.Time{})
		return err
	}
	waitDone := make(chan int, 1)
	go func() { _ = cmd.Wait(); waitDone <- cmd.ProcessState.ExitCode() }()
	done := make(chan struct{})
	go func() {
		buf := make([]byte, terminalMaxFrame)
		for {
			n, e := pt.Read(buf)
			if n > 0 {
				_ = writeFrame(1, buf[:n])
			}
			if e != nil {
				close(done)
				return
			}
		}
	}()
	for {
		_ = conn.SetReadDeadline(time.Now().Add(terminalIdle))
		typ, p, e := readTerminalFrame(conn)
		if e != nil {
			if netErr, ok := e.(net.Error); ok && netErr.Timeout() {
				select {
				case code := <-waitDone:
					exitPayload, _ := json.Marshal(map[string]int{"code": code})
					_ = writeFrame(4, exitPayload)
					_ = audit.Record(AuditEvent{RequestID: req.RequestID, Action: req.Action, UserID: req.UserID, Role: req.Role, PeerPID: peer.PID, PeerUID: peer.UID, PeerGID: peer.GID, Phase: "after", Outcome: "success", Target: id})
					return
				default:
					if time.Since(lastInput) < terminalIdle {
						continue
					}
				}
			}
			log.Printf("terminal stream ended request=%s: %v", req.RequestID, e)
			terminate()
			break
		}
		lastInput = time.Now()
		switch typ {
		case 1:
			if _, writeErr := pt.Write(p); writeErr != nil {
				log.Printf("terminal PTY input failed request=%s: %v", req.RequestID, writeErr)
			}
		case 2:
			var s terminalPayload
			decoder := json.NewDecoder(bytes.NewReader(p))
			decoder.DisallowUnknownFields()
			var extra any
			if decoder.Decode(&s) != nil || decoder.Decode(&extra) != io.EOF || s.Cols < 1 || s.Cols > 200 || s.Rows < 1 || s.Rows > 100 {
				terminate()
				typ = 3
				break
			}
			_ = pty.Setsize(pt, &pty.Winsize{Cols: s.Cols, Rows: s.Rows})
		case 3:
			terminate()
		default:
			terminate()
			typ = 3
		}
		if typ == 3 {
			break
		}
	}
	code := <-waitDone
	exitPayload, _ := json.Marshal(map[string]int{"code": code})
	_ = writeFrame(4, exitPayload)
	_ = audit.Record(AuditEvent{RequestID: req.RequestID, Action: req.Action, UserID: req.UserID, Role: req.Role, PeerPID: peer.PID, PeerUID: peer.UID, PeerGID: peer.GID, Phase: "after", Outcome: "success", Target: id})
}
func writeTerminalResponse(w io.Writer, requestID, msg string, ok bool, sessionIDs ...string) error {
	r := terminalResponse{Version: protocolVersion, RequestID: requestID, OK: ok}
	if !ok {
		r.Error = &ErrorResponse{Code: errForbidden, Message: msg}
	} else {
		id := requestID
		if len(sessionIDs) > 0 && sessionIDs[0] != "" {
			id = sessionIDs[0]
		}
		r.Data = map[string]string{"sessionId": id}
	}
	b, _ := json.Marshal(r)
	var h [4]byte
	binary.BigEndian.PutUint32(h[:], uint32(len(b)))
	if err := writeTerminalAll(w, h[:]); err != nil {
		return err
	}
	return writeTerminalAll(w, b)
}
