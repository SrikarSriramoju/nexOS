package main

import (
	"bufio"
	"context"
	"encoding/json"
	"errors"
	"net"
	"time"
)

type unixWriteCloser interface {
	net.Conn
	CloseWrite() error
}

const mountWorkerSocketPath = "/run/nexos-mount-proxy.sock"
const mountWorkerIOTimeout = 20 * time.Second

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

func mountWorkerIOError(ctx context.Context, err error, message string) error {
	if ctx != nil && ctx.Err() != nil {
		return &actionError{code: errTimeout, message: message}
	}
	var netErr net.Error
	if errors.As(err, &netErr) && netErr.Timeout() {
		return &actionError{code: errTimeout, message: message}
	}
	return nil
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
		if timeoutErr := mountWorkerIOError(ctx, err, "mount worker request timed out"); timeoutErr != nil {
			return nil, timeoutErr
		}
		return nil, &actionError{code: errOperationFailed, message: "failed to send mount worker request"}
	}

	unixConn, ok := conn.(unixWriteCloser)
	if !ok {
		return nil, &actionError{code: errInternalError, message: "mount worker connection is not a Unix socket"}
	}
	if err := unixConn.CloseWrite(); err != nil {
		if timeoutErr := mountWorkerIOError(ctx, err, "mount worker request close timed out"); timeoutErr != nil {
			return nil, timeoutErr
		}
		return nil, &actionError{code: errOperationFailed, message: "failed to close mount worker request"}
	}

	var response mountWorkerResponse
	if err := json.NewDecoder(bufio.NewReader(conn)).Decode(&response); err != nil {
		if timeoutErr := mountWorkerIOError(ctx, err, "mount worker response timed out"); timeoutErr != nil {
			return nil, timeoutErr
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
		if timeoutErr := mountWorkerIOError(ctx, err, "mount worker request timed out"); timeoutErr != nil {
			return nil, timeoutErr
		}
		return nil, &actionError{code: errOperationFailed, message: "failed to send mount worker request"}
	}
	unixConn, ok := conn.(unixWriteCloser)
	if !ok {
		return nil, &actionError{code: errInternalError, message: "mount worker connection is not a Unix socket"}
	}
	if err := unixConn.CloseWrite(); err != nil {
		if timeoutErr := mountWorkerIOError(ctx, err, "mount worker request close timed out"); timeoutErr != nil {
			return nil, timeoutErr
		}
		return nil, &actionError{code: errOperationFailed, message: "failed to close mount worker request"}
	}
	var response unmountWorkerResponse
	if err := json.NewDecoder(bufio.NewReader(conn)).Decode(&response); err != nil {
		if timeoutErr := mountWorkerIOError(ctx, err, "mount worker response timed out"); timeoutErr != nil {
			return nil, timeoutErr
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
