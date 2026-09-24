package worker

import (
	"encoding/json"
	"io"
	"log"
	"net"
	"time"
)

const workerIOTimeout = 20 * time.Second

func handleConnection(conn net.Conn, allowedUser string) {
	defer conn.Close()
	_ = conn.SetDeadline(time.Now().Add(workerIOTimeout))

	uConn, ok := conn.(*net.UnixConn)
	if !ok {
		sendError(conn, "req-unknown", ErrInternalError)
		return
	}

	if errCode := AuthenticatePeer(uConn, allowedUser); errCode != nil {
		sendError(conn, "req-unknown", errCode.Code)
		return
	}

	limitedReader := io.LimitReader(conn, 4096)
	decoder := json.NewDecoder(limitedReader)
	decoder.DisallowUnknownFields()

	var req MountRequest
	if err := decoder.Decode(&req); err != nil {
		sendError(conn, "req-unknown", ErrInvalidRequest)
		return
	}

	var dummy json.RawMessage
	err := decoder.Decode(&dummy)
	if err != io.EOF {
		sendError(conn, req.RequestID, ErrInvalidRequest)
		return
	}

	if errCode := ValidateRequest(&req); errCode != nil {
		sendError(conn, req.RequestID, errCode.Code)
		return
	}

	result, errCode := PerformMount(req)
	if errCode != nil {
		sendError(conn, req.RequestID, errCode.Code)
		return
	}

	resp := MountResponse{
		Version:   ProtocolVersion,
		RequestID: req.RequestID,
		Status:    StatusSuccess,
		Data: &MountData{
			Device:         result.Device,
			ResolvedDevice: result.ResolvedDevice,
			FileSystem:     result.Filesystem,
			MountPoint:     result.MountPoint,
			Mounted:        result.Mounted,
			ReadOnly:       result.ReadOnly,
		},
	}
	enc := json.NewEncoder(conn)
	if err := enc.Encode(resp); err != nil {
		log.Printf("worker response write error request=%s: %v", req.RequestID, err)
	}
}

func sendError(conn net.Conn, reqID string, code string) {
	resp := MountResponse{
		Version:   ProtocolVersion,
		RequestID: reqID,
		Status:    StatusFailure,
		Error:     &code,
	}
	enc := json.NewEncoder(conn)
	if err := enc.Encode(resp); err != nil {
		log.Printf("worker error response write error request=%s: %v", reqID, err)
	}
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
