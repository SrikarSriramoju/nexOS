package main

import (
	"encoding/json"
	"fmt"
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
	SourceIP  string `json:"sourceIp,omitempty"`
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

	file, err := os.OpenFile(a.path, os.O_WRONLY|os.O_CREATE|os.O_APPEND, 0600)
	if err != nil {
		return fmt.Errorf("open audit log: %w", err)
	}
	defer file.Close()

	if err := file.Chmod(0600); err != nil {
		return fmt.Errorf("set audit log permissions: %w", err)
	}

	encoded, err := json.Marshal(event)
	if err != nil {
		return fmt.Errorf("encode audit event: %w", err)
	}
	encoded = append(encoded, '\n')
	if _, err := file.Write(encoded); err != nil {
		return fmt.Errorf("write audit event: %w", err)
	}
	return nil
}
