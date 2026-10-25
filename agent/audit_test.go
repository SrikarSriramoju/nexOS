package main

import (
	"bufio"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

type fakeAuditFile struct {
	syncErr  error
	closeErr error
	writes   int
	closed   bool
}

func (f *fakeAuditFile) Chmod(os.FileMode) error { return nil }
func (f *fakeAuditFile) Write(data []byte) (int, error) {
	f.writes++
	return len(data), nil
}
func (f *fakeAuditFile) Sync() error  { return f.syncErr }
func (f *fakeAuditFile) Close() error { f.closed = true; return f.closeErr }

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

func TestAuditLoggerSyncsAndClosesBeforeReturningSuccess(t *testing.T) {
	oldOpen := openAuditFile
	defer func() { openAuditFile = oldOpen }()
	file := &fakeAuditFile{}
	openAuditFile = func(string, int, os.FileMode) (auditFile, error) { return file, nil }

	if err := NewAuditLogger("/unused").Record(AuditEvent{Phase: "before", Outcome: "accepted"}); err != nil {
		t.Fatalf("Record() error = %v", err)
	}
	if file.writes != 1 || !file.closed {
		t.Fatalf("writes=%d closed=%v, want one write and close", file.writes, file.closed)
	}
}

func TestAuditLoggerPropagatesSyncAndCloseFailures(t *testing.T) {
	tests := []struct {
		name string
		file *fakeAuditFile
		want error
	}{
		{name: "sync", file: &fakeAuditFile{syncErr: errors.New("sync failed")}, want: errors.New("sync audit log")},
		{name: "close", file: &fakeAuditFile{closeErr: errors.New("close failed")}, want: errors.New("close audit log")},
	}
	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			oldOpen := openAuditFile
			defer func() { openAuditFile = oldOpen }()
			openAuditFile = func(string, int, os.FileMode) (auditFile, error) { return tt.file, nil }
			err := NewAuditLogger("/unused").Record(AuditEvent{Phase: "after", Outcome: "success"})
			if err == nil || !strings.Contains(err.Error(), tt.want.Error()) {
				t.Fatalf("error=%v, want %q", err, tt.want.Error())
			}
			if !tt.file.closed {
				t.Fatal("expected audit file to be closed after failure")
			}
		})
	}
}
