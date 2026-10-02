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
