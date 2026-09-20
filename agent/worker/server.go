package worker

import (
	"encoding/json"
	"io"
	"net"
	"time"
)

func handleConnection(conn net.Conn, allowedUser string) {
	defer conn.Close()

	conn.SetDeadline(time.Now().Add(5 * time.Second))

	// Ensure it's a UnixConn
	uConn, ok := conn.(*net.UnixConn)
	if !ok {
		sendError(conn, "req-unknown", ErrInternalError)
		return
	}

	if err := AuthenticatePeer(uConn, allowedUser); err != nil {
		sendError(conn, "req-unknown", ErrUnauthorized)
		return
	}

	decoder := json.NewDecoder(io.LimitReader(conn, 4096))
	decoder.DisallowUnknownFields()

	var req MountRequest
	if err := decoder.Decode(&req); err != nil {
		sendError(conn, "req-unknown", ErrInvalidRequest)
		return
	}

	if err := ValidateRequest(&req); err != nil {
		sendError(conn, req.RequestID, extractErrCode(err.Error()))
		return
	}

	// Important: NO MOUNT EXECUTION IN THIS STAGE
	sendError(conn, req.RequestID, ErrNotImplemented)
}

func extractErrCode(msg string) string {
	// Crude extraction for this stage since errors are formatted as "CODE: message"
	for _, code := range []string{ErrInvalidRequest, ErrForbidden, ErrUnauthorized} {
		if len(msg) >= len(code) && msg[:len(code)] == code {
			return code
		}
	}
	return ErrInternalError
}

func sendError(conn net.Conn, reqID string, code string) {
	resp := MountResponse{
		Version:   ProtocolVersion,
		RequestID: reqID,
		Status:    StatusFailure,
		Error:     &code,
	}
	enc := json.NewEncoder(conn)
	_ = enc.Encode(resp)
}

func Serve(l net.Listener, allowedUser string) error {
	for {
		conn, err := l.Accept()
		if err != nil {
			return err
		}
		// Handle one request and close
		handleConnection(conn, allowedUser)
	}
}
