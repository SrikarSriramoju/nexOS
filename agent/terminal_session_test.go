package main

import (
	"context"
	"testing"
	"time"
)

func TestTerminalSessionManagerEnforcesPerUserLimit(t *testing.T) {
	manager := newTerminalSessionManager()
	for i := 0; i < terminalMaxSessionsPerUser; i++ {
		if err := manager.reserve("admin", "session-"+string(rune('1'+i))); err != nil {
			t.Fatalf("reserve %d: %v", i, err)
		}
	}
	if err := manager.reserve("admin", "session-5"); err == nil {
		t.Fatal("expected per-user session limit")
	}
	if err := manager.reserve("other", "session-other"); err != nil {
		t.Fatalf("different user should have independent limit: %v", err)
	}
}

func TestTerminalSessionManagerReleaseAllowsNewSession(t *testing.T) {
	manager := newTerminalSessionManager()
	for i := 0; i < terminalMaxSessionsPerUser; i++ {
		if err := manager.reserve("admin", "session-"+string(rune('1'+i))); err != nil {
			t.Fatal(err)
		}
	}
	manager.release("session-1")
	if err := manager.reserve("admin", "session-5"); err != nil {
		t.Fatalf("released session should free capacity: %v", err)
	}
}

func TestTerminalSessionManagerReapsIdleSessions(t *testing.T) {
	manager := newTerminalSessionManager()
	now := time.Date(2026, 10, 2, 10, 0, 0, 0, time.UTC)
	manager.now = func() time.Time { return now }
	if err := manager.reserve("admin", "session-1"); err != nil {
		t.Fatal(err)
	}
	now = now.Add(terminalIdleTimeout + time.Second)
	expired := manager.reapIdle()
	if len(expired) != 1 || expired[0] != "session-1" {
		t.Fatalf("expired sessions = %#v", expired)
	}
	manager.release(expired[0])
	if len(manager.sessions) != 0 {
		t.Fatalf("sessions remain after release: %#v", manager.sessions)
	}
}

func TestTerminalSessionManagerTouchRefreshesIdleDeadline(t *testing.T) {
	manager := newTerminalSessionManager()
	now := time.Date(2026, 10, 2, 10, 0, 0, 0, time.UTC)
	manager.now = func() time.Time { return now }
	if err := manager.reserve("admin", "session-1"); err != nil {
		t.Fatal(err)
	}
	now = now.Add(terminalIdleTimeout - time.Second)
	if err := manager.touch("session-1"); err != nil {
		t.Fatal(err)
	}
	now = now.Add(2 * time.Second)
	if expired := manager.reapIdle(); len(expired) != 0 {
		t.Fatalf("session should remain active after touch: %#v", expired)
	}
}

func TestTerminalSessionManagerDetachPreservesSessionForReconnect(t *testing.T) {
	manager := newTerminalSessionManager()
	now := time.Date(2026, 10, 2, 10, 0, 0, 0, time.UTC)
	manager.now = func() time.Time { return now }
	if err := manager.reserve("admin", "session-1"); err != nil {
		t.Fatal(err)
	}
	if err := manager.detach("session-1"); err != nil {
		t.Fatal(err)
	}
	session, ok := manager.terminalSession("session-1")
	if !ok || session.attached || session.detachedAt.IsZero() {
		t.Fatalf("session state = %#v, ok=%v", session, ok)
	}
	if expired := manager.reapDetached(); len(expired) != 0 {
		t.Fatalf("session should remain during reconnect grace: %#v", expired)
	}
	now = now.Add(terminalReconnectGrace + time.Second)
	expired := manager.reapDetached()
	if len(expired) != 1 || expired[0] != "session-1" {
		t.Fatalf("expired detached sessions = %#v", expired)
	}
}

func TestTerminalSessionManagerAttachClearsReconnectDeadline(t *testing.T) {
	manager := newTerminalSessionManager()
	now := time.Date(2026, 10, 2, 10, 0, 0, 0, time.UTC)
	manager.now = func() time.Time { return now }
	if err := manager.reserve("admin", "session-1"); err != nil {
		t.Fatal(err)
	}
	if err := manager.detach("session-1"); err != nil {
		t.Fatal(err)
	}
	if err := manager.attach("session-1", nil, nil, 80, 24); err != nil {
		t.Fatal(err)
	}
	session, ok := manager.terminalSession("session-1")
	if !ok || !session.attached || !session.detachedAt.IsZero() {
		t.Fatalf("reattached session state = %#v, ok=%v", session, ok)
	}
	now = now.Add(terminalReconnectGrace + time.Second)
	if expired := manager.reapDetached(); len(expired) != 0 {
		t.Fatalf("reattached session should not be reaped as detached: %#v", expired)
	}
}

func TestTerminalSessionManagerReleaseAllowsDetachedCleanup(t *testing.T) {
	manager := newTerminalSessionManager()
	if err := manager.reserve("admin", "session-1"); err != nil {
		t.Fatal(err)
	}
	if err := manager.detach("session-1"); err != nil {
		t.Fatal(err)
	}
	manager.release("session-1")
	if _, ok := manager.terminalSession("session-1"); ok {
		t.Fatal("detached session should be removed by release")
	}
	if manager.byUser["admin"] != 0 {
		t.Fatalf("user session count = %d, want 0", manager.byUser["admin"])
	}
}

func TestTerminalShellCommandRequiresDedicatedUser(t *testing.T) {
	if _, err := terminalShellCommand(context.Background(), "root"); err == nil {
		t.Fatal("expected root shell identity rejection")
	}
}

func TestTerminalShellCommandUsesFixedShell(t *testing.T) {
	if _, err := terminalShellCommand(context.Background(), terminalShellUser); err != nil {
		t.Skipf("dedicated terminal user is not present in this test environment: %v", err)
	}
	cmd, err := terminalShellCommand(context.Background(), terminalShellUser)
	if err != nil {
		t.Fatal(err)
	}
	if cmd.Path != terminalShellPath {
		t.Fatalf("shell path = %q, want %q", cmd.Path, terminalShellPath)
	}
	if len(cmd.Args) != 2 || cmd.Args[1] != "--login" {
		t.Fatalf("shell args = %#v", cmd.Args)
	}
}
