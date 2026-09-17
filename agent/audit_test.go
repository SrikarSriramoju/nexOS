package main

import (
	"bufio"
	"encoding/json"
	"os"
	"path/filepath"
	"testing"
)

func TestAuditLoggerWritesJSONLWithoutPayload(t *testing.T) {
	path := filepath.Join(t.TempDir(), "audit.jsonl")
	logger := NewAuditLogger(path)
	event := AuditEvent{
		RequestID: "req-1",
		Action:    actionServiceRestart,
		UserID:    "admin",
		Role:      string(RoleAdmin),
		PeerPID:   42,
		PeerUID:   1000,
		PeerGID:   1001,
		Phase:     "before",
		Outcome:   "accepted",
	}

	if err := logger.Record(event); err != nil {
		t.Fatalf("Record() error = %v", err)
	}
	if err := logger.Record(AuditEvent{RequestID: "req-1", Action: actionServiceRestart, Phase: "after", Outcome: "success"}); err != nil {
		t.Fatalf("second Record() error = %v", err)
	}

	info, err := os.Stat(path)
	if err != nil {
		t.Fatalf("Stat() error = %v", err)
	}
	if info.Mode().Perm() != 0600 {
		t.Fatalf("audit permissions = %o, want 600", info.Mode().Perm())
	}

	file, err := os.Open(path)
	if err != nil {
		t.Fatalf("Open() error = %v", err)
	}
	defer file.Close()

	scanner := bufio.NewScanner(file)
	var events []AuditEvent
	for scanner.Scan() {
		var decoded AuditEvent
		if err := json.Unmarshal(scanner.Bytes(), &decoded); err != nil {
			t.Fatalf("invalid JSONL event: %v", err)
		}
		events = append(events, decoded)
	}
	if err := scanner.Err(); err != nil {
		t.Fatalf("Scan() error = %v", err)
	}
	if len(events) != 2 {
		t.Fatalf("events = %d, want 2", len(events))
	}
	if events[0].Phase != "before" || events[1].Phase != "after" {
		t.Fatalf("audit phases = %q, %q", events[0].Phase, events[1].Phase)
	}
}

func TestAuditLoggerRequiresPhaseAndOutcome(t *testing.T) {
	logger := NewAuditLogger(filepath.Join(t.TempDir(), "audit.jsonl"))
	if err := logger.Record(AuditEvent{Outcome: "success"}); err == nil {
		t.Fatal("expected missing phase to fail")
	}
	if err := logger.Record(AuditEvent{Phase: "before"}); err == nil {
		t.Fatal("expected missing outcome to fail")
	}
}
