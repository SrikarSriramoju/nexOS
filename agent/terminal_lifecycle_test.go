package main

import (
	"bufio"
	"encoding/json"
	"net"
	"os"
	"path/filepath"
	"testing"
	"time"
)

func terminalTestOpenRequest(requestID, sourceIP string) terminalOpenRequest {
	return terminalOpenRequest{
		Version:   terminalProtocolVersion,
		RequestID: requestID,
		UserID:    "admin",
		Role:      string(RoleAdmin),
		SourceIP:  sourceIP,
		Type:      terminalOpenMessage,
		Cols:      80,
		Rows:      24,
	}
}

func readTerminalAuditEvents(t *testing.T, path string) []AuditEvent {
	t.Helper()
	file, err := os.Open(path)
	if err != nil {
		t.Fatal(err)
	}
	defer file.Close()

	var events []AuditEvent
	scanner := bufio.NewScanner(file)
	for scanner.Scan() {
		var event AuditEvent
		if err := json.Unmarshal(scanner.Bytes(), &event); err != nil {
			t.Fatalf("invalid audit JSON: %v", err)
		}
		events = append(events, event)
	}
	if err := scanner.Err(); err != nil {
		t.Fatal(err)
	}
	return events
}

func countTerminalCloseEvents(events []AuditEvent, sessionID string) int {
	count := 0
	for _, event := range events {
		if event.Action == "terminal.close" && event.Target == sessionID {
			count++
		}
	}
	return count
}

func TestRecordTerminalCloseAuditsExactlyOnce(t *testing.T) {
	manager := newTerminalSessionManager()
	if err := manager.reserve("admin", "session-close-once"); err != nil {
		t.Fatal(err)
	}
	request := terminalTestOpenRequest("open-1", "192.0.2.10")
	peer := PeerCredentials{PID: 11, UID: 22, GID: 33}
	if err := manager.setAuditContext("session-close-once", request, peer); err != nil {
		t.Fatal(err)
	}

	path := filepath.Join(t.TempDir(), "audit.jsonl")
	audit := NewAuditLogger(path)
	recordTerminalClose(manager, audit, "session-close-once")
	recordTerminalClose(manager, audit, "session-close-once")

	events := readTerminalAuditEvents(t, path)
	if got := countTerminalCloseEvents(events, "session-close-once"); got != 1 {
		t.Fatalf("terminal.close events = %d, want 1", got)
	}
	if events[0].RequestID != request.RequestID || events[0].SourceIP != request.SourceIP {
		t.Fatalf("close audit context = requestId %q sourceIp %q, want %q %q", events[0].RequestID, events[0].SourceIP, request.RequestID, request.SourceIP)
	}
	if events[0].PeerPID != peer.PID || events[0].PeerUID != peer.UID || events[0].PeerGID != peer.GID {
		t.Fatalf("close peer = %#v, want %#v", events[0], peer)
	}
	if _, ok := manager.terminalSession("session-close-once"); ok {
		t.Fatal("closed session remains registered")
	}
}

func TestTerminalReconnectRefreshesCloseAuditContext(t *testing.T) {
	manager := newTerminalSessionManager()
	if err := manager.reserve("admin", "session-reconnect-audit"); err != nil {
		t.Fatal(err)
	}
	initial := terminalTestOpenRequest("open-initial", "192.0.2.20")
	if err := manager.setAuditContext("session-reconnect-audit", initial, PeerCredentials{PID: 20, UID: 30, GID: 40}); err != nil {
		t.Fatal(err)
	}

	left, right := net.Pipe()
	defer left.Close()
	defer right.Close()
	if err := manager.bindConnection("session-reconnect-audit", "admin", left); err != nil {
		t.Fatal(err)
	}
	if err := manager.detach("session-reconnect-audit"); err != nil {
		t.Fatal(err)
	}

	reconnected := terminalTestOpenRequest("open-reconnect", "192.0.2.21")
	reconnectPeer := PeerCredentials{PID: 21, UID: 31, GID: 41}
	if err := manager.bindConnection("session-reconnect-audit", "admin", right); err != nil {
		t.Fatal(err)
	}
	if err := manager.setAuditContext("session-reconnect-audit", reconnected, reconnectPeer); err != nil {
		t.Fatal(err)
	}

	path := filepath.Join(t.TempDir(), "audit.jsonl")
	audit := NewAuditLogger(path)
	recordTerminalClose(manager, audit, "session-reconnect-audit")
	events := readTerminalAuditEvents(t, path)
	if len(events) != 1 {
		t.Fatalf("audit events = %d, want 1", len(events))
	}
	if events[0].RequestID != reconnected.RequestID || events[0].SourceIP != reconnected.SourceIP {
		t.Fatalf("reconnect close audit context = %q/%q, want %q/%q", events[0].RequestID, events[0].SourceIP, reconnected.RequestID, reconnected.SourceIP)
	}
	if events[0].PeerPID != reconnectPeer.PID || events[0].PeerUID != reconnectPeer.UID || events[0].PeerGID != reconnectPeer.GID {
		t.Fatalf("reconnect close peer = %#v, want %#v", events[0], reconnectPeer)
	}
}

func TestReapedDetachedTerminalCloseIsAuditedExactlyOnce(t *testing.T) {
	manager := newTerminalSessionManager()
	now := time.Now()
	manager.now = func() time.Time { return now }
	if err := manager.reserve("admin", "session-reap"); err != nil {
		t.Fatal(err)
	}
	if err := manager.setAuditContext("session-reap", terminalTestOpenRequest("open-reap", "192.0.2.30"), PeerCredentials{PID: 30, UID: 40, GID: 50}); err != nil {
		t.Fatal(err)
	}

	left, right := net.Pipe()
	defer left.Close()
	defer right.Close()
	if err := manager.bindConnection("session-reap", "admin", left); err != nil {
		t.Fatal(err)
	}
	if err := manager.detach("session-reap"); err != nil {
		t.Fatal(err)
	}

	now = now.Add(terminalReconnectGrace + time.Second)
	detached := manager.reapDetached()
	if len(detached) != 1 || detached[0] != "session-reap" {
		t.Fatalf("detached reap result = %#v", detached)
	}

	path := filepath.Join(t.TempDir(), "audit.jsonl")
	audit := NewAuditLogger(path)
	recordTerminalClose(manager, audit, detached[0])
	recordTerminalClose(manager, audit, detached[0])

	events := readTerminalAuditEvents(t, path)
	if got := countTerminalCloseEvents(events, "session-reap"); got != 1 {
		t.Fatalf("terminal.close events = %d, want 1", got)
	}
}

func TestIdleTerminalCloseIsAuditedExactlyOnce(t *testing.T) {
	manager := newTerminalSessionManager()
	now := time.Now()
	manager.now = func() time.Time { return now }
	if err := manager.reserve("admin", "session-idle"); err != nil {
		t.Fatal(err)
	}
	if err := manager.setAuditContext("session-idle", terminalTestOpenRequest("open-idle", "192.0.2.31"), PeerCredentials{PID: 31, UID: 41, GID: 51}); err != nil {
		t.Fatal(err)
	}

	now = now.Add(terminalIdleTimeout + time.Second)
	idle := manager.reapIdle()
	if len(idle) != 1 || idle[0] != "session-idle" {
		t.Fatalf("idle reap result = %#v", idle)
	}

	path := filepath.Join(t.TempDir(), "audit.jsonl")
	audit := NewAuditLogger(path)
	recordTerminalClose(manager, audit, idle[0])
	recordTerminalClose(manager, audit, idle[0])

	events := readTerminalAuditEvents(t, path)
	if got := countTerminalCloseEvents(events, "session-idle"); got != 1 {
		t.Fatalf("terminal.close events = %d, want 1", got)
	}
}
