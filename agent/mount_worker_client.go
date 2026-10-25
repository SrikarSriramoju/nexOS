package main

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"time"
)

type unixWriteCloser interface {
	net.Conn
	CloseWrite() error
}

const mountWorkerSocketPath = "/run/nexos-mount-proxy.sock"
const mountWorkerIOTimeout = 20 * time.Second
const mountWorkerProtocolMaxBytes = 4096

type mountWorkerRequest struct {
	Version    string `json:"version"`
	RequestID  string `json:"requestId"`
	Action     string `json:"action"`
	Device     string `json:"device"`
	MountName  string `json:"mountName"`
	FileSystem string `json:"filesystem"`
}

type mountWorkerData struct {
	Device         string `json:"device"`
	ResolvedDevice string `json:"resolvedDevice"`
	FileSystem     string `json:"filesystem"`
	MountPoint     string `json:"mountPoint"`
	Mounted        bool   `json:"mounted"`
	ReadOnly       bool   `json:"readOnly"`
}

type mountWorkerResponse struct {
	Version   string           `json:"version"`
	RequestID string           `json:"requestId"`
	Status    string           `json:"status"`
	Error     *string          `json:"error"`
	Data      *mountWorkerData `json:"data,omitempty"`
}

const (
	mountWorkerProtocolVersion = "v1"
	mountWorkerActionMount     = "mount"
	mountWorkerActionUnmount   = "unmount"
	mountWorkerStatusSuccess   = "SUCCESS"
)

type mountWorkerClient interface {
	Mount(ctx context.Context, request mountWorkerRequest) (map[string]any, error)
	Unmount(ctx context.Context, request mountWorkerRequest) (map[string]any, error)
}

type unixMountWorkerClient struct {
	socketPath string
	dial       func(context.Context, string, string) (net.Conn, error)
}

func newMountWorkerClient() *unixMountWorkerClient {
	return &unixMountWorkerClient{
		socketPath: mountWorkerSocketPath,
		dial:       (&net.Dialer{}).DialContext,
	}
}

func (c *unixMountWorkerClient) Mount(ctx context.Context, request mountWorkerRequest) (map[string]any, error) {
	if ctx == nil {
		return nil, &actionError{code: errInternalError, message: "mount worker context is nil"}
	}
	conn, err := c.dial(ctx, "unix", c.socketPath)
	if err != nil {
		if ctx.Err() != nil {
			return nil, &actionError{code: errTimeout, message: "mount worker connection timed out"}
		}
		return nil, &actionError{code: errOperationFailed, message: "mount worker is unavailable"}
	}
	defer conn.Close()

	deadline := time.Now().Add(mountWorkerIOTimeout)
	if ctxDeadline, ok := ctx.Deadline(); ok && ctxDeadline.Before(deadline) {
		deadline = ctxDeadline
	}
	if err := conn.SetDeadline(deadline); err != nil {
		return nil, &actionError{code: errInternalError, message: "failed to set mount worker deadline"}
	}

	if err := json.NewEncoder(conn).Encode(request); err != nil {
		if ctx.Err() != nil || isMountWorkerTimeout(err) {
			return nil, &actionError{code: errTimeout, message: "mount worker request timed out"}
		}
		return nil, &actionError{code: errOperationFailed, message: "failed to send mount worker request"}
	}

	unixConn, ok := conn.(unixWriteCloser)
	if !ok {
		return nil, &actionError{code: errInternalError, message: "mount worker connection is not a Unix socket"}
	}
	if err := unixConn.CloseWrite(); err != nil {
		if ctx.Err() != nil || isMountWorkerTimeout(err) {
			return nil, &actionError{code: errTimeout, message: "mount worker request timed out"}
		}
		return nil, &actionError{code: errOperationFailed, message: "failed to close mount worker request"}
	}

	var response mountWorkerResponse
	if err := decodeMountWorkerResponse(conn, &response); err != nil {
		if ctx.Err() != nil || isMountWorkerTimeout(err) {
			return nil, &actionError{code: errTimeout, message: "mount worker response timed out"}
		}
		return nil, &actionError{code: errOperationFailed, message: "invalid mount worker response"}
	}

	if response.Version != mountWorkerProtocolVersion || response.RequestID != request.RequestID {
		return nil, &actionError{code: errOperationFailed, message: "mount worker response identity mismatch"}
	}
	if response.Status != mountWorkerStatusSuccess {
		code := errOperationFailed
		if response.Error != nil {
			code = normalizeWorkerErrorCode(*response.Error)
		}
		return nil, &actionError{code: code, message: "mount worker rejected the request"}
	}
	if response.Data == nil || !response.Data.Mounted || !response.Data.ReadOnly {
		return nil, &actionError{code: errInternalError, message: "mount worker returned an invalid success response"}
	}

	return map[string]any{
		"device":         response.Data.Device,
		"resolvedDevice": response.Data.ResolvedDevice,
		"mountPoint":     response.Data.MountPoint,
		"filesystem":     response.Data.FileSystem,
		"readOnly":       response.Data.ReadOnly,
		"mounted":        response.Data.Mounted,
	}, nil
}

func normalizeWorkerErrorCode(code string) string {
	switch code {
	case "INVALID_REQUEST":
		return errInvalidRequest
	case "INVALID_PAYLOAD":
		return errInvalidPayload
	case "UNAUTHORIZED":
		return errUnauthorized
	case "FORBIDDEN":
		return errForbidden
	case "NOT_FOUND":
		return errNotFound
	case "CONFLICT":
		return errConflict
	case "OPERATION_FAILED":
		return errOperationFailed
	case "TIMEOUT":
		return errTimeout
	case "INTERNAL_ERROR":
		return errInternalError
	case "NOT_IMPLEMENTED":
		return errNotImplemented
	default:
		return errOperationFailed
	}
}

func (c *unixMountWorkerClient) Unmount(ctx context.Context, request mountWorkerRequest) (map[string]any, error) {
	if ctx == nil {
		return nil, &actionError{code: errInternalError, message: "mount worker context is nil"}
	}
	conn, err := c.dial(ctx, "unix", c.socketPath)
	if err != nil {
		if ctx.Err() != nil {
			return nil, &actionError{code: errTimeout, message: "mount worker connection timed out"}
		}
		return nil, &actionError{code: errOperationFailed, message: "mount worker is unavailable"}
	}
	defer conn.Close()
	deadline := time.Now().Add(mountWorkerIOTimeout)
	if d, ok := ctx.Deadline(); ok && d.Before(deadline) {
		deadline = d
	}
	if err := conn.SetDeadline(deadline); err != nil {
		return nil, &actionError{code: errInternalError, message: "failed to set mount worker deadline"}
	}
	if err := json.NewEncoder(conn).Encode(request); err != nil {
		if ctx.Err() != nil || isMountWorkerTimeout(err) {
			return nil, &actionError{code: errTimeout, message: "mount worker request timed out"}
		}
		return nil, &actionError{code: errOperationFailed, message: "failed to send mount worker request"}
	}
	uconn, ok := conn.(unixWriteCloser)
	if !ok {
		return nil, &actionError{code: errInternalError, message: "mount worker connection is not a Unix socket"}
	}
	if err := uconn.CloseWrite(); err != nil {
		if ctx.Err() != nil || isMountWorkerTimeout(err) {
			return nil, &actionError{code: errTimeout, message: "mount worker request timed out"}
		}
		return nil, &actionError{code: errOperationFailed, message: "failed to close mount worker request"}
	}
	var response unmountWorkerResponse
	if err := decodeMountWorkerResponse(conn, &response); err != nil {
		if ctx.Err() != nil || isMountWorkerTimeout(err) {
			return nil, &actionError{code: errTimeout, message: "mount worker response timed out"}
		}
		return nil, &actionError{code: errOperationFailed, message: "invalid mount worker response"}
	}
	if response.Version != mountWorkerProtocolVersion || response.RequestID != request.RequestID {
		return nil, &actionError{code: errOperationFailed, message: "mount worker response identity mismatch"}
	}
	if response.Status != mountWorkerStatusSuccess {
		code := errOperationFailed
		if response.Error != nil {
			code = normalizeWorkerErrorCode(*response.Error)
		}
		return nil, &actionError{code: code, message: "mount worker rejected the request"}
	}
	if response.Data == nil || response.Data.Mounted {
		return nil, &actionError{code: errInternalError, message: "mount worker returned an invalid unmount success response"}
	}
	return map[string]any{"device": response.Data.Device, "resolvedDevice": response.Data.ResolvedDevice, "mountPoint": response.Data.MountPoint, "filesystem": response.Data.FileSystem, "mounted": response.Data.Mounted}, nil
}

func isMountWorkerTimeout(err error) bool {
	var netErr net.Error
	return errors.As(err, &netErr) && netErr.Timeout()
}

func decodeMountWorkerResponse(reader io.Reader, target any) error {
	data, err := io.ReadAll(io.LimitReader(reader, mountWorkerProtocolMaxBytes+1))
	if err != nil {
		return err
	}
	if len(data) == 0 || len(data) > mountWorkerProtocolMaxBytes {
		return fmt.Errorf("mount worker response exceeds %d bytes", mountWorkerProtocolMaxBytes)
	}

	decoder := json.NewDecoder(bytes.NewReader(data))
	var object map[string]json.RawMessage
	if err := decoder.Decode(&object); err != nil || object == nil {
		return fmt.Errorf("mount worker response must be one JSON object")
	}
	var extra json.RawMessage
	if err := decoder.Decode(&extra); err != io.EOF {
		return fmt.Errorf("mount worker response must contain exactly one JSON object")
	}

	decoder = json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	if err := decoder.Decode(target); err != nil {
		return fmt.Errorf("mount worker response does not match the expected schema: %w", err)
	}
	return nil
}

type unmountWorkerData struct {
	Device         string `json:"device"`
	ResolvedDevice string `json:"resolvedDevice"`
	FileSystem     string `json:"filesystem"`
	MountPoint     string `json:"mountPoint"`
	Mounted        bool   `json:"mounted"`
}
type unmountWorkerResponse struct {
	Version   string             `json:"version"`
	RequestID string             `json:"requestId"`
	Status    string             `json:"status"`
	Error     *string            `json:"error"`
	Data      *unmountWorkerData `json:"data,omitempty"`
}
