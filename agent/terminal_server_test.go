package main

import (
	"context"
	"net"
	"testing"
	"time"
)

func TestNewTerminalSessionIDIsRandomAndBounded(t *testing.T) {
	first, err := newTerminalSessionID()
	if err != nil {
		t.Fatal(err)
	}
	second, err := newTerminalSessionID()
	if err != nil {
		t.Fatal(err)
	}
	if first == second {
		t.Fatal("terminal session IDs must not repeat")
	}
	if len(first) != 32 || len(second) != 32 {
		t.Fatalf("session ID lengths = %d and %d, want 32", len(first), len(second))
	}
}

func TestTerminalSessionManagerBindsOnlyMatchingUser(t *testing.T) {
	manager := newTerminalSessionManager()
	if err := manager.reserve("admin", "session-1"); err != nil {
		t.Fatal(err)
	}
	left, right := net.Pipe()
	defer left.Close()
	defer right.Close()

	if err := manager.bindConnection("session-1", "other", left); err == nil {
		t.Fatal("expected user mismatch")
	}
	if err := manager.bindConnection("session-1", "admin", left); err != nil {
		t.Fatal(err)
	}
	if !manager.isAttached("session-1") {
		t.Fatal("session should be attached")
	}
}

func TestTerminalSessionManagerRejectsExpiredReconnect(t *testing.T) {
	manager := newTerminalSessionManager()
	now := time.Now()
	manager.now = func() time.Time { return now }
	if err := manager.reserve("admin", "session-1"); err != nil {
		t.Fatal(err)
	}
	left, right := net.Pipe()
	defer left.Close()
	defer right.Close()
	if err := manager.bindConnection("session-1", "admin", left); err != nil {
		t.Fatal(err)
	}
	if err := manager.detach("session-1"); err != nil {
		t.Fatal(err)
	}

	now = now.Add(terminalReconnectGrace + time.Second)
	left2, right2 := net.Pipe()
	defer left2.Close()
	defer right2.Close()
	if err := manager.bindConnection("session-1", "admin", left2); err == nil {
		t.Fatal("expected reconnect grace expiry")
	}
}

func TestServeAttachedTerminalReleasesOnCloseFrame(t *testing.T) {
	manager := newTerminalSessionManager()
	if err := manager.reserve("admin", "session-1"); err != nil {
		t.Fatal(err)
	}
	left, right := net.Pipe()
	defer left.Close()
	defer right.Close()
	if err := manager.bindConnection("session-1", "admin", left); err != nil {
		t.Fatal(err)
	}

	audit := NewAuditLogger(t.TempDir() + "/audit.jsonl")
	request := terminalOpenRequest{
		Version:   terminalProtocolVersion,
		RequestID: "request-1",
		UserID:    "admin",
		Role:      string(RoleAdmin),
		SourceIP:  "127.0.0.1",
		Type:      terminalOpenMessage,
		Cols:      80,
		Rows:      24,
	}

	done := make(chan struct{})
	go func() {
		serveAttachedTerminal(context.Background(), manager, audit, "session-1", request, PeerCredentials{}, nil)
		close(done)
	}()

	payload := mustEncodeTerminalFrame(terminalFrame{Version: terminalProtocolVersion, Type: terminalCloseMessage, SessionID: "session-1"})
	if err := writeTerminalFrame(right, terminalFrameClose, payload); err != nil {
		t.Fatal(err)
	}

	select {
	case <-done:
	case <-time.After(2 * time.Second):
		t.Fatal("terminal close was not processed")
	}
	if _, ok := manager.terminalSession("session-1"); ok {
		t.Fatal("closed terminal session should be released")
	}
}
