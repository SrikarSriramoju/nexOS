package main

import (
	"encoding/json"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"sync"
	"time"
)

const defaultAuditPath = "/var/lib/nexos-agent/audit.jsonl"

type AuditEvent struct {
	Timestamp string `json:"timestamp"`
	RequestID string `json:"requestId"`
	Action    string `json:"action"`
	Target    string `json:"target,omitempty"`
	UserID    string `json:"userId,omitempty"`
	Role      string `json:"role,omitempty"`
	PeerPID   uint32 `json:"peerPid,omitempty"`
	PeerUID   uint32 `json:"peerUid,omitempty"`
	PeerGID   uint32 `json:"peerGid,omitempty"`
	Phase     string `json:"phase"`
	Outcome   string `json:"outcome"`
	ErrorCode string `json:"errorCode,omitempty"`
}

type AuditLogger struct {
	path string
	mu   sync.Mutex
}

type auditFile interface {
	Chmod(os.FileMode) error
	Write([]byte) (int, error)
	Sync() error
	Close() error
}

var openAuditFile = func(path string, flag int, perm os.FileMode) (auditFile, error) {
	return os.OpenFile(path, flag, perm)
}

func NewAuditLogger(path string) *AuditLogger {
	return &AuditLogger{path: path}
}

func configuredAuditPath() string {
	if path := os.Getenv("NEXOS_AGENT_AUDIT_PATH"); path != "" {
		return filepath.Clean(path)
	}
	return defaultAuditPath
}

func (a *AuditLogger) Record(event AuditEvent) error {
	a.mu.Lock()
	defer a.mu.Unlock()

	if event.Timestamp == "" {
		event.Timestamp = time.Now().UTC().Format(time.RFC3339Nano)
	}
	if event.Phase == "" {
		return fmt.Errorf("audit phase is required")
	}
	if event.Outcome == "" {
		return fmt.Errorf("audit outcome is required")
	}

	if err := os.MkdirAll(filepath.Dir(a.path), 0750); err != nil {
		return fmt.Errorf("create audit directory: %w", err)
	}

	file, err := openAuditFile(a.path, os.O_WRONLY|os.O_CREATE|os.O_APPEND, 0600)
	if err != nil {
		return fmt.Errorf("open audit log: %w", err)
	}

	if err := file.Chmod(0600); err != nil {
		_ = file.Close()
		return fmt.Errorf("set audit log permissions: %w", err)
	}

	encoded, err := json.Marshal(event)
	if err != nil {
		return fmt.Errorf("encode audit event: %w", err)
	}
	encoded = append(encoded, '\n')
	written, err := file.Write(encoded)
	if err != nil {
		_ = file.Close()
		return fmt.Errorf("write audit event: %w", err)
	}
	if written != len(encoded) {
		_ = file.Close()
		return fmt.Errorf("write audit event: %w", io.ErrShortWrite)
	}
	if err := file.Sync(); err != nil {
		_ = file.Close()
		return fmt.Errorf("sync audit log: %w", err)
	}
	if err := file.Close(); err != nil {
		return fmt.Errorf("close audit log: %w", err)
	}
	return nil
}
