package main

import (
	"encoding/json"
	"net"
	"time"
)

type terminalOpenError struct {
	Version string `json:"version"`
	Type    string `json:"type"`
	Code    string `json:"code"`
	Error   string `json:"error"`
}

func writeTerminalError(conn net.Conn, code, message string) {
	_ = conn.SetWriteDeadline(time.Now().Add(terminalOpenReadTimeout))
	_ = json.NewEncoder(conn).Encode(terminalOpenError{
		Version: terminalProtocolVersion,
		Type:    terminalErrorMessage,
		Code:    code,
		Error:   message,
	})
}
