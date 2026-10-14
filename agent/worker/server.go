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

	var envelope struct {
		Version    string `json:"version"`
		RequestID  string `json:"requestId"`
		Action     string `json:"action"`
		Device     string `json:"device"`
		MountName  string `json:"mountName"`
		FileSystem string `json:"filesystem"`
	}
	if err := decoder.Decode(&envelope); err != nil {
		sendError(conn, "req-unknown", ErrInvalidRequest)
		return
	}
	var dummy json.RawMessage
	if err := decoder.Decode(&dummy); err != io.EOF {
		sendError(conn, envelope.RequestID, ErrInvalidRequest)
		return
	}

	switch envelope.Action {
	case ActionMount:
		req := MountRequest{Version: envelope.Version, RequestID: envelope.RequestID, Action: envelope.Action, Device: envelope.Device, MountName: envelope.MountName, FileSystem: envelope.FileSystem}
		if errCode := ValidateRequest(&req); errCode != nil {
			sendError(conn, req.RequestID, errCode.Code)
			return
		}
		result, errCode := PerformMount(req)
		if errCode != nil {
			sendError(conn, req.RequestID, errCode.Code)
			return
		}
		resp := MountResponse{Version: ProtocolVersion, RequestID: req.RequestID, Status: StatusSuccess, Data: &MountData{Device: result.Device, ResolvedDevice: result.ResolvedDevice, FileSystem: result.Filesystem, MountPoint: result.MountPoint, Mounted: result.Mounted, ReadOnly: result.ReadOnly}}
		if err := json.NewEncoder(conn).Encode(resp); err != nil {
			log.Printf("worker response write error request=%s: %v", req.RequestID, err)
		}
	case ActionUnmount:
		req := UnmountRequest{Version: envelope.Version, RequestID: envelope.RequestID, Action: envelope.Action, Device: envelope.Device, MountName: envelope.MountName, FileSystem: envelope.FileSystem}
		if errCode := ValidateUnmountRequest(&req); errCode != nil {
			sendError(conn, req.RequestID, errCode.Code)
			return
		}
		result, errCode := PerformUnmount(req)
		if errCode != nil {
			sendError(conn, req.RequestID, errCode.Code)
			return
		}
		resp := UnmountResponse{Version: ProtocolVersion, RequestID: req.RequestID, Status: StatusSuccess, Data: &UnmountData{Device: result.Device, ResolvedDevice: result.ResolvedDevice, FileSystem: result.Filesystem, MountPoint: result.MountPoint, Mounted: result.Mounted}}
		if err := json.NewEncoder(conn).Encode(resp); err != nil {
			log.Printf("worker response write error request=%s: %v", req.RequestID, err)
		}
	default:
		sendError(conn, envelope.RequestID, ErrInvalidRequest)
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
