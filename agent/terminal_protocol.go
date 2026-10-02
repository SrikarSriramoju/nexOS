package main

import (
	"encoding/json"
	"fmt"
	"io"
	"net"
	"strings"
)

const (
	terminalSocketPath      = "/run/nexos-terminal.sock"
	terminalProtocolVersion = "v1"
	terminalOpenMessage     = "open"
	terminalInputMessage    = "input"
	terminalResizeMessage   = "resize"
	terminalCloseMessage    = "close"
	terminalOutputMessage   = "output"
	terminalErrorMessage    = "error"
	terminalDefaultCols     = 80
	terminalDefaultRows     = 24
	terminalMinCols         = 1
	terminalMaxCols         = 200
	terminalMinRows         = 1
	terminalMaxRows         = 100
	terminalMaxUserIDLength = 128
	terminalMaxSessionIDLen = 128
	terminalMaxRequestIDLen = 128
	terminalMaxSourceIPLen  = 64
)

type terminalOpenRequest struct {
	Version   string `json:"version"`
	RequestID string `json:"requestId"`
	UserID    string `json:"userId"`
	Role      string `json:"role"`
	SourceIP  string `json:"sourceIp"`
	Type      string `json:"type"`
	SessionID string `json:"sessionId,omitempty"`
	Cols      int    `json:"cols"`
	Rows      int    `json:"rows"`
}

type terminalFrame struct {
	Version   string `json:"version"`
	Type      string `json:"type"`
	SessionID string `json:"sessionId,omitempty"`
	Cols      int    `json:"cols,omitempty"`
	Rows      int    `json:"rows,omitempty"`
	Error     string `json:"error,omitempty"`
}

func validateTerminalOpenRequest(request terminalOpenRequest) error {
	if request.Version != terminalProtocolVersion {
		return fmt.Errorf("unsupported terminal protocol version")
	}
	if request.RequestID == "" || len(request.RequestID) > terminalMaxRequestIDLen {
		return fmt.Errorf("requestId is required and must be at most 128 characters")
	}
	if request.UserID == "" || len(request.UserID) > terminalMaxUserIDLength {
		return fmt.Errorf("userId is required and must be at most 128 characters")
	}
	if strings.TrimSpace(request.Role) != string(RoleAdmin) {
		return fmt.Errorf("terminal access requires Admin role")
	}
	if len(request.SourceIP) == 0 || len(request.SourceIP) > terminalMaxSourceIPLen || net.ParseIP(request.SourceIP) == nil {
		return fmt.Errorf("sourceIp must be a valid IP address")
	}
	if request.Type != terminalOpenMessage {
		return fmt.Errorf("terminal open type is required")
	}
	if len(request.SessionID) > terminalMaxSessionIDLen {
		return fmt.Errorf("sessionId must be at most 128 characters")
	}
	return validateTerminalSize(request.Cols, request.Rows)
}

func validateTerminalSize(cols, rows int) error {
	if cols < terminalMinCols || cols > terminalMaxCols {
		return fmt.Errorf("terminal cols must be between %d and %d", terminalMinCols, terminalMaxCols)
	}
	if rows < terminalMinRows || rows > terminalMaxRows {
		return fmt.Errorf("terminal rows must be between %d and %d", terminalMinRows, terminalMaxRows)
	}
	return nil
}

func decodeTerminalOpenRequest(data []byte) (terminalOpenRequest, error) {
	var request terminalOpenRequest
	decoder := json.NewDecoder(strings.NewReader(string(data)))
	decoder.DisallowUnknownFields()
	if err := decoder.Decode(&request); err != nil {
		return terminalOpenRequest{}, fmt.Errorf("invalid terminal open request")
	}
	var extra any
	if err := decoder.Decode(&extra); err != io.EOF {
		return terminalOpenRequest{}, fmt.Errorf("terminal open request must contain exactly one JSON object")
	}
	if err := validateTerminalOpenRequest(request); err != nil {
		return terminalOpenRequest{}, err
	}
	return request, nil
}
