package main

import (
	"context"
	"fmt"
	"net"
	"os"
	"os/exec"
	"os/user"
	"sync"
	"time"
)

const (
	terminalMaxSessionsPerUser = 4
	terminalIdleTimeout        = 15 * time.Minute
	terminalReconnectGrace     = 30 * time.Second
	terminalShellPath          = "/bin/bash"
	terminalShellUser          = "nexos-shell"
)

type terminalSession struct {
	id         string
	userID     string
	cmd        *exec.Cmd
	pty        *os.File
	conn       net.Conn
	created    time.Time
	lastUsed   time.Time
	detachedAt time.Time
	attached   bool
	cols       int
	rows       int
	writeMu    *sync.Mutex
	auditReq   terminalOpenRequest
	auditPeer  PeerCredentials
}

type terminalSessionManager struct {
	mu       sync.Mutex
	sessions map[string]*terminalSession
	byUser   map[string]int
	now      func() time.Time
}

func newTerminalSessionManager() *terminalSessionManager {
	return &terminalSessionManager{
		sessions: make(map[string]*terminalSession),
		byUser:   make(map[string]int),
		now:      time.Now,
	}
}

func (m *terminalSessionManager) reserve(userID, sessionID string) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	if m.byUser[userID] >= terminalMaxSessionsPerUser {
		return fmt.Errorf("maximum terminal sessions reached")
	}
	if _, exists := m.sessions[sessionID]; exists {
		return fmt.Errorf("terminal session already exists")
	}
	now := m.now()
	m.byUser[userID]++
	m.sessions[sessionID] = &terminalSession{
		id:       sessionID,
		userID:   userID,
		created:  now,
		lastUsed: now,
		writeMu:  &sync.Mutex{},
	}
	return nil
}

func (m *terminalSessionManager) setAuditContext(sessionID string, request terminalOpenRequest, peer PeerCredentials) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	session, ok := m.sessions[sessionID]
	if !ok {
		return fmt.Errorf("terminal session not found")
	}
	session.auditReq = request
	session.auditPeer = peer
	return nil
}

func (m *terminalSessionManager) attach(sessionID string, pty *os.File, cmd *exec.Cmd, cols, rows int) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	session, ok := m.sessions[sessionID]
	if !ok {
		return fmt.Errorf("terminal session not found")
	}
	if session.pty != nil && pty != nil && session.pty != pty {
		return fmt.Errorf("terminal session already owns a pty")
	}
	if session.pty == nil {
		session.pty = pty
		session.cmd = cmd
	}
	session.cols = cols
	session.rows = rows
	session.lastUsed = m.now()
	return nil
}

func (m *terminalSessionManager) bindConnection(sessionID, userID string, conn net.Conn) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	session, ok := m.sessions[sessionID]
	if !ok {
		return fmt.Errorf("terminal session not found")
	}
	if session.userID != userID {
		return fmt.Errorf("terminal session user mismatch")
	}
	if session.attached {
		return fmt.Errorf("terminal session is already attached")
	}
	if !session.detachedAt.IsZero() && m.now().Sub(session.detachedAt) > terminalReconnectGrace {
		return fmt.Errorf("terminal reconnect grace period has expired")
	}
	session.conn = conn
	session.lastUsed = m.now()
	session.detachedAt = time.Time{}
	session.attached = true
	return nil
}

func (m *terminalSessionManager) detach(sessionID string) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	session, ok := m.sessions[sessionID]
	if !ok {
		return fmt.Errorf("terminal session not found")
	}
	session.conn = nil
	session.attached = false
	session.detachedAt = m.now()
	session.lastUsed = m.now()
	return nil
}

func (m *terminalSessionManager) sessionUser(sessionID string) (string, bool) {
	m.mu.Lock()
	defer m.mu.Unlock()
	session, ok := m.sessions[sessionID]
	if !ok {
		return "", false
	}
	return session.userID, true
}

func (m *terminalSessionManager) isAttached(sessionID string) bool {
	m.mu.Lock()
	defer m.mu.Unlock()
	session, ok := m.sessions[sessionID]
	return ok && session.attached
}

func (m *terminalSessionManager) currentConnection(sessionID string) (net.Conn, bool) {
	m.mu.Lock()
	defer m.mu.Unlock()
	session, ok := m.sessions[sessionID]
	if !ok || !session.attached || session.conn == nil {
		return nil, false
	}
	return session.conn, true
}

func (m *terminalSessionManager) writeInput(sessionID string, input []byte) error {
	m.mu.Lock()
	session, ok := m.sessions[sessionID]
	m.mu.Unlock()
	if !ok || session.pty == nil {
		return fmt.Errorf("terminal session not found")
	}
	if len(input) == 0 {
		return nil
	}
	if _, err := session.pty.Write(input); err != nil {
		return fmt.Errorf("write terminal input: %w", err)
	}
	return m.touch(sessionID)
}

func (m *terminalSessionManager) writeFrame(sessionID string, kind byte, payload []byte) error {
	m.mu.Lock()
	session, ok := m.sessions[sessionID]
	m.mu.Unlock()
	if !ok || session.conn == nil || session.writeMu == nil {
		return fmt.Errorf("terminal session is not attached")
	}
	session.writeMu.Lock()
	defer session.writeMu.Unlock()
	if err := writeTerminalFrame(session.conn, kind, payload); err != nil {
		return err
	}
	return m.touch(sessionID)
}

func (m *terminalSessionManager) release(sessionID string) bool {
	m.mu.Lock()
	session, ok := m.sessions[sessionID]
	if !ok {
		m.mu.Unlock()
		return false
	}
	delete(m.sessions, sessionID)
	if m.byUser[session.userID] > 0 {
		m.byUser[session.userID]--
	}
	conn := session.conn
	session.conn = nil
	m.mu.Unlock()

	if conn != nil {
		_ = conn.Close()
	}
	if session.pty != nil {
		_ = session.pty.Close()
	}
	if session.cmd != nil && session.cmd.Process != nil {
		_ = session.cmd.Process.Kill()
	}
	return true
}

func (m *terminalSessionManager) touch(sessionID string) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	session, ok := m.sessions[sessionID]
	if !ok {
		return fmt.Errorf("terminal session not found")
	}
	session.lastUsed = m.now()
	return nil
}

func (m *terminalSessionManager) updateSize(sessionID string, cols, rows int) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	session, ok := m.sessions[sessionID]
	if !ok {
		return fmt.Errorf("terminal session not found")
	}
	session.cols = cols
	session.rows = rows
	session.lastUsed = m.now()
	return nil
}

func (m *terminalSessionManager) reapIdle() []string {
	m.mu.Lock()
	defer m.mu.Unlock()
	cutoff := m.now().Add(-terminalIdleTimeout)
	var expired []string
	for id, session := range m.sessions {
		if session.lastUsed.Before(cutoff) {
			expired = append(expired, id)
		}
	}
	return expired
}

func (m *terminalSessionManager) reapDetached() []string {
	m.mu.Lock()
	defer m.mu.Unlock()
	cutoff := m.now().Add(-terminalReconnectGrace)
	var expired []string
	for id, session := range m.sessions {
		if !session.attached && !session.detachedAt.IsZero() && session.detachedAt.Before(cutoff) {
			expired = append(expired, id)
		}
	}
	return expired
}

func (m *terminalSessionManager) sessionAuditContext(sessionID string) (terminalOpenRequest, PeerCredentials, bool) {
	m.mu.Lock()
	defer m.mu.Unlock()
	session, ok := m.sessions[sessionID]
	if !ok {
		return terminalOpenRequest{}, PeerCredentials{}, false
	}
	return session.auditReq, session.auditPeer, true
}

func (m *terminalSessionManager) sessionIDs() []string {
	m.mu.Lock()
	defer m.mu.Unlock()	
	ids := make([]string, 0, len(m.sessions))
	for id := range m.sessions {
		ids = append(ids, id)
	}
	return ids
}

func (m *terminalSessionManager) terminalSession(sessionID string) (*terminalSession, bool) {
	m.mu.Lock()
	defer m.mu.Unlock()
	session, ok := m.sessions[sessionID]
	if !ok {
		return nil, false
	}
	copy := *session
	return &copy, true
}

func terminalShellCommand(ctx context.Context, userName string) (*exec.Cmd, error) {
	if userName != terminalShellUser {
		return nil, fmt.Errorf("terminal shell identity is not allowed")
	}
	shellUser, err := user.Lookup(userName)
	if err != nil {
		return nil, fmt.Errorf("terminal shell user is unavailable")
	}
	if shellUser.HomeDir == "" || shellUser.HomeDir == "/" {
		return nil, fmt.Errorf("terminal shell home is unavailable")
	}
	cmd := exec.CommandContext(ctx, terminalShellPath, "--login")
	cmd.Env = []string{
		"PATH=/usr/local/bin:/usr/bin:/bin",
		"TERM=xterm-256color",
		"HOME=" + shellUser.HomeDir,
		"USER=" + userName,
		"LOGNAME=" + userName,
	}
	return cmd, nil
}
