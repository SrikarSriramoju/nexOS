package main

import (
	"context"
	"fmt"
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
	id           string
	userID       string
	cmd          *exec.Cmd
	pty          *os.File
	created      time.Time
	lastUsed     time.Time
	detachedAt   time.Time
	attached     bool
	cols         int
	rows         int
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
		id: sessionID,
		userID: userID,
		created: now,
		lastUsed: now,
		attached: false,
	}
	return nil
}

func (m *terminalSessionManager) attach(sessionID string, pty *os.File, cmd *exec.Cmd, cols, rows int) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	session, ok := m.sessions[sessionID]
	if !ok {
		return fmt.Errorf("terminal session not found")
	}
	session.pty = pty
	session.cmd = cmd
	session.cols = cols
	session.rows = rows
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
	session.attached = false
	session.detachedAt = m.now()
	session.lastUsed = m.now()
	return nil
}

func (m *terminalSessionManager) isAttached(sessionID string) bool {
	m.mu.Lock()
	defer m.mu.Unlock()
	session, ok := m.sessions[sessionID]
	return ok && session.attached
}

func (m *terminalSessionManager) release(sessionID string) {
	m.mu.Lock()
	session, ok := m.sessions[sessionID]
	if !ok {
		m.mu.Unlock()
		return
	}
	delete(m.sessions, sessionID)
	if m.byUser[session.userID] > 0 {
		m.byUser[session.userID]--
	}
	m.mu.Unlock()

	if session.pty != nil {
		_ = session.pty.Close()
	}
	if session.cmd != nil && session.cmd.Process != nil {
		_ = session.cmd.Process.Kill()
	}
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
	if _, err := user.Lookup(userName); err != nil {
		return nil, fmt.Errorf("terminal shell user is unavailable")
	}
	cmd := exec.CommandContext(ctx, terminalShellPath, "--login")
	cmd.Env = []string{
		"PATH=/usr/local/bin:/usr/bin:/bin",
		"TERM=xterm-256color",
		"HOME=/home/" + userName,
		"USER=" + userName,
		"LOGNAME=" + userName,
	}
	return cmd, nil
}
