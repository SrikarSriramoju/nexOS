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

type terminalReadResult struct {
	typ     byte
	payload []byte
	err     error
}

type terminalEventKind byte

const (
	terminalEventFrame terminalEventKind = iota + 1
	terminalEventProcessExit
	terminalEventOutputDone
	terminalEventIdle
)

type terminalEvent struct {
	kind      terminalEventKind
	frame     terminalReadResult
	code      int
	outputErr error
}

// Keep process exit independent from client reads. A shell can exit while the
// browser sends no more input; the old loop waited inside readTerminalFrame
// until the 15-minute idle deadline and left the stream apparently wedged.
func nextTerminalEvent(
	frames <-chan terminalReadResult,
	processDone <-chan int,
	outputDone <-chan error,
	idle <-chan time.Time,
) terminalEvent {
	select {
	case code := <-processDone:
		return terminalEvent{kind: terminalEventProcessExit, code: code}
	default:
	}

	select {
	case code := <-processDone:
		return terminalEvent{kind: terminalEventProcessExit, code: code}
	case frame := <-frames:
		return terminalEvent{kind: terminalEventFrame, frame: frame}
	case err := <-outputDone:
		return terminalEvent{kind: terminalEventOutputDone, outputErr: err}
	case <-idle:
		return terminalEvent{kind: terminalEventIdle}
	}
}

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

func recordTerminalCompletionAudit(audit *AuditLogger, event AuditEvent) {
	if err := audit.Record(event); err != nil {
		log.Printf("terminal completion audit unavailable request=%s action=%s target=%s: %v", event.RequestID, event.Action, event.Target, err)
	}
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
	var releaseOnce sync.Once
	releaseSession := true
	doRelease := func() {
		releaseOnce.Do(func() {
			manager.release(req.UserID, id)
		})
	}
	defer func() {
		if releaseSession {
			doRelease()
		}
	}()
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
		recordTerminalCompletionAudit(audit, AuditEvent{RequestID: req.RequestID, Action: req.Action, UserID: req.UserID, Role: req.Role, PeerPID: peer.PID, PeerUID: peer.UID, PeerGID: peer.GID, Phase: "after", Outcome: "failed", ErrorCode: errOperationFailed, Target: id})
		return
	}
	defer pt.Close()
	waitDone := make(chan int, 1)

	go func() {
		_ = cmd.Wait()
		waitDone <- cmd.ProcessState.ExitCode()
	}()

	waitForProcess := func() (int, bool) {
		code, ok := waitForProcessExit(waitDone, readTimeout)
		if !ok {
			log.Printf("terminal process cleanup unconfirmed request=%s", req.RequestID)
		}
		return code, ok
	}

	holdReservationUntilReaped := func() {
		releaseSession = false
		retainReservationUntilReaped(waitDone, doRelease)
	}

	terminate := func() {
		if err := syscall.Kill(-cmd.Process.Pid, syscall.SIGKILL); err != nil {
			if killErr := cmd.Process.Kill(); killErr != nil {
				log.Printf(
					"terminal process termination failed request=%s group_error=%v process_error=%v",
					req.RequestID, err, killErr,
				)
			}
		}
		_ = pt.Close()
	}

	if err := writeTerminalResponse(conn, req.RequestID, "", true, id); err != nil {
		handleTermination(
			terminate,
			waitForProcess,
			func(code int, out string) {
				recordTerminalCompletionAudit(audit, AuditEvent{
					RequestID: req.RequestID,
					Action:    req.Action,
					UserID:    req.UserID,
					Role:      req.Role,
					PeerPID:   peer.PID,
					PeerUID:   peer.UID,
					PeerGID:   peer.GID,
					Phase:     "after",
					Outcome:   "failed",
					ErrorCode: errOperationFailed,
					Target:    id,
				})
			},
			func(out string, errCode string) {
				recordTerminalCompletionAudit(audit, AuditEvent{
					RequestID: req.RequestID,
					Action:    req.Action,
					UserID:    req.UserID,
					Role:      req.Role,
					PeerPID:   peer.PID,
					PeerUID:   peer.UID,
					PeerGID:   peer.GID,
					Phase:     "after",
					Outcome:   out,
					ErrorCode: errCode,
					Target:    id,
				})
			},
			holdReservationUntilReaped,
			"failed",
		)
		return
	}
	_ = conn.SetReadDeadline(time.Time{})

	var writeMu sync.Mutex
	writeFrame := func(typ byte, payload []byte) error {
		writeMu.Lock()
		defer writeMu.Unlock()
		_ = conn.SetWriteDeadline(time.Now().Add(readTimeout))
		err := writeTerminalFrame(conn, typ, payload)
		_ = conn.SetWriteDeadline(time.Time{})
		return err
	}

	frames := make(chan terminalReadResult, 1)
	streamDone := make(chan struct{})
	defer close(streamDone)
	go func() {
		for {
			typ, payload, readErr := readTerminalFrame(conn)
			select {
			case frames <- terminalReadResult{typ: typ, payload: payload, err: readErr}:
				if readErr != nil {
					return
				}
			case <-streamDone:
				return
			}
		}
	}()
	outputDone := make(chan error, 1)
	go func() {
		buf := make([]byte, terminalMaxFrame)
		for {
			n, readErr := pt.Read(buf)
			if n > 0 {
				if writeErr := writeFrame(1, buf[:n]); writeErr != nil {
					outputDone <- writeErr
					return
				}
			}
			if readErr != nil {
				outputDone <- nil
				return
			}
		}
	}()
	idleTimer := time.NewTimer(terminalIdle)
	defer idleTimer.Stop()
	finish := func(code int, sendExit bool, outcome string) {
		if sendExit {
			exitPayload, _ := json.Marshal(map[string]int{"code": code})
			_ = writeFrame(4, exitPayload)
		}
		recordTerminalCompletionAudit(audit, AuditEvent{
			RequestID: req.RequestID,
			Action:    req.Action,
			UserID:    req.UserID,
			Role:      req.Role,
			PeerPID:   peer.PID,
			PeerUID:   peer.UID,
			PeerGID:   peer.GID,
			Phase:     "after",
			Outcome:   outcome,
			Target:    id,
		})
	}

	terminateAndFinish := func(sendExit bool, outcome string) {
		handleTermination(
			terminate,
			waitForProcess,
			func(code int, out string) {
				finish(code, sendExit, out)
			},
			func(out string, errCode string) {
				recordTerminalCompletionAudit(audit, AuditEvent{
					RequestID: req.RequestID,
					Action:    req.Action,
					UserID:    req.UserID,
					Role:      req.Role,
					PeerPID:   peer.PID,
					PeerUID:   peer.UID,
					PeerGID:   peer.GID,
					Phase:     "after",
					Outcome:   out,
					ErrorCode: errCode,
					Target:    id,
				})
			},
			holdReservationUntilReaped,
			outcome,
		)
	}

	drainOutput := func() {
		if outputDone == nil {
			return
		}
		select {
		case <-outputDone:
		case <-time.After(readTimeout):
			log.Printf("terminal output drain timed out request=%s", req.RequestID)
		}
	}
	for {
		event := nextTerminalEvent(frames, waitDone, outputDone, idleTimer.C)
		switch event.kind {
		case terminalEventProcessExit:
			drainOutput()
			finish(event.code, true, "success")
			return
		case terminalEventOutputDone:
			if event.outputErr != nil {
				log.Printf("terminal output stream ended request=%s: %v", req.RequestID, event.outputErr)
				terminateAndFinish(false, "failed")
				return
			}
			outputDone = nil
			continue
		case terminalEventIdle:
			terminateAndFinish(true, "interrupted")
			return
		case terminalEventFrame:
			if event.frame.err != nil {
				handleClientDisconnect(
					waitDone,
					func(code int) {
						drainOutput()
						finish(code, true, "success")
					},
					func() {
						log.Printf("terminal stream ended request=%s: %v", req.RequestID, event.frame.err)
						terminateAndFinish(false, "interrupted")
					},
				)
				return
			}
			if !idleTimer.Stop() {
				select {
				case <-idleTimer.C:
				default:
				}
			}
			idleTimer.Reset(terminalIdle)
			typ, p := event.frame.typ, event.frame.payload
			switch typ {
			case 1:
				if _, writeErr := pt.Write(p); writeErr != nil {
					log.Printf("terminal PTY input failed request=%s: %v", req.RequestID, writeErr)
				}
			case 2:
				s, err := validateTerminalResizePayload(p)
				if err != nil {
					terminateAndFinish(true, "failed")
					return
				}
				_ = pty.Setsize(pt, &pty.Winsize{Cols: s.Cols, Rows: s.Rows})
			case 3:
				terminateAndFinish(true, "interrupted")
				return
			default:
				terminateAndFinish(true, "failed")
				return
			}
		}
	}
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

func waitForProcessExit(waitDone <-chan int, timeout time.Duration) (int, bool) {
	timer := time.NewTimer(timeout)
	defer timer.Stop()

	select {
	case code := <-waitDone:
		return code, true
	case <-timer.C:
		return 0, false
	}
}

func retainReservationUntilReaped(waitDone <-chan int, release func()) {
	go func() {
		<-waitDone
		release()
	}()
}

func handleClientDisconnect(
	waitDone <-chan int,
	onNormalExit func(code int),
	onInterrupted func(),
) {
	select {
	case code := <-waitDone:
		onNormalExit(code)
	default:
		onInterrupted()
	}
}

func terminalAuditOutcome(reasonOutcome string, cleanupConfirmed bool) string {
	if !cleanupConfirmed {
		return "failed"
	}
	return reasonOutcome
}

func handleTermination(
	terminate func(),
	waitForProcess func() (int, bool),
	onSuccess func(code int, outcome string),
	onFailure func(outcome string, errCode string),
	holdReservation func(),
	requestedOutcome string,
) {
	terminate()

	if code, ok := waitForProcess(); ok {
		onSuccess(code, terminalAuditOutcome(requestedOutcome, true))
		return
	}

	onFailure(terminalAuditOutcome(requestedOutcome, false), errOperationFailed)
	holdReservation()
}

func validateTerminalResizePayload(p []byte) (terminalPayload, error) {
	var s terminalPayload
	decoder := json.NewDecoder(bytes.NewReader(p))
	decoder.DisallowUnknownFields()
	var extra any
	if err := decoder.Decode(&s); err != nil {
		return terminalPayload{}, err
	}
	if err := decoder.Decode(&extra); err != io.EOF {
		return terminalPayload{}, fmt.Errorf("extra data after resize payload")
	}
	if s.Cols < 1 || s.Cols > 200 || s.Rows < 1 || s.Rows > 100 {
		return terminalPayload{}, fmt.Errorf("dimensions out of bounds: cols=%d rows=%d", s.Cols, s.Rows)
	}
	return s, nil
}

type terminalLifecycleDecision struct {
	ShouldTerminate bool
	ReasonOutcome   string
	SendExit        bool
}

func classifyTerminalLifecycleEvent(event terminalEvent) (terminalLifecycleDecision, bool) {
	switch event.kind {
	case terminalEventProcessExit:
		return terminalLifecycleDecision{ShouldTerminate: false, ReasonOutcome: "success", SendExit: true}, true
	case terminalEventIdle:
		return terminalLifecycleDecision{ShouldTerminate: true, ReasonOutcome: "interrupted", SendExit: true}, true
	case terminalEventOutputDone:
		if event.outputErr != nil {
			return terminalLifecycleDecision{ShouldTerminate: true, ReasonOutcome: "failed", SendExit: false}, true
		}
		return terminalLifecycleDecision{}, false
	case terminalEventFrame:
		if event.frame.err != nil {
			return terminalLifecycleDecision{ShouldTerminate: true, ReasonOutcome: "interrupted", SendExit: false}, true
		}
		switch event.frame.typ {
		case 1:
			return terminalLifecycleDecision{}, false
		case 2:
			return terminalLifecycleDecision{}, false
		case 3:
			return terminalLifecycleDecision{ShouldTerminate: true, ReasonOutcome: "interrupted", SendExit: true}, true
		default:
			return terminalLifecycleDecision{ShouldTerminate: true, ReasonOutcome: "failed", SendExit: true}, true
		}
	}
	return terminalLifecycleDecision{}, false
}
