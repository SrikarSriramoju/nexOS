package main

import (
	"strings"
	"testing"
)

func TestValidateRequest(t *testing.T) {
	tests := []struct {
		name    string
		request Request
		wantErr bool
	}{
		{
			name: "valid",
			request: Request{
				Version:   protocolVersion,
				RequestID: "req-1",
				UserID:    "admin",
				Action:    "ping",
				Payload:   []byte(`{}`),
			},
		},
		{
			name: "wrong version",
			request: Request{Version: "v2", RequestID: "req-1", Action: "ping"},
			wantErr: true,
		},
		{
			name: "missing request id",
			request: Request{Version: protocolVersion, Action: "ping"},
			wantErr: true,
		},
		{
			name: "missing action",
			request: Request{Version: protocolVersion, RequestID: "req-1"},
			wantErr: true,
		},
		{
			name: "oversized user id",
			request: Request{
				Version: protocolVersion,
				RequestID: "req-1",
				UserID: strings.Repeat("u", 129),
				Action: "ping",
			},
			wantErr: true,
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			err := validateRequest(tt.request)
			if (err != nil) != tt.wantErr {
				t.Fatalf("validateRequest() error = %v, wantErr %v", err, tt.wantErr)
			}
		})
	}
}

func TestValidateSocketPath(t *testing.T) {
	if err := validateSocketPath("/run/nexos-agent.sock"); err != nil {
		t.Fatalf("expected valid Unix socket path: %v", err)
	}

	invalid := []string{
		"",
		"run/nexos-agent.sock",
		"tcp://127.0.0.1:9000",
	}
	for _, path := range invalid {
		if err := validateSocketPath(path); err == nil {
			t.Fatalf("expected socket path %q to be rejected", path)
		}
	}
}
