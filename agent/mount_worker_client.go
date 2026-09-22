package main

import (
    "bufio"
    "context"
    "encoding/json"
    "errors"
    "fmt"
    "net"
    "time"

    "github.com/SrikarSriramoju/nexOS/agent/worker"
)

const mountWorkerSocketPath = "/run/nexos-mount-worker.sock"

type mountWorkerClient interface {
    Mount(ctx context.Context, request worker.MountRequest) (map[string]any, error)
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

func (c *unixMountWorkerClient) Mount(ctx context.Context, request worker.MountRequest) (map[string]any, error) {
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

    deadline := time.Now().Add(5 * time.Second)
    if ctxDeadline, ok := ctx.Deadline(); ok && ctxDeadline.Before(deadline) {
        deadline = ctxDeadline
    }
    if err := conn.SetDeadline(deadline); err != nil {
        return nil, &actionError{code: errInternalError, message: "failed to set mount worker deadline"}
    }

    if err := json.NewEncoder(conn).Encode(request); err != nil {
        if ctx.Err() != nil {
            return nil, &actionError{code: errTimeout, message: "mount worker request timed out"}
        }
        return nil, &actionError{code: errOperationFailed, message: "failed to send mount worker request"}
    }

    var response worker.MountResponse
    decoder := json.NewDecoder(bufio.NewReader(conn))
    if err := decoder.Decode(&response); err != nil {
        if ctx.Err() != nil {
            return nil, &actionError{code: errTimeout, message: "mount worker response timed out"}
        }
        return nil, &actionError{code: errOperationFailed, message: "invalid mount worker response"}
    }

    if response.Version != worker.ProtocolVersion || response.RequestID != request.RequestID {
        return nil, &actionError{code: errOperationFailed, message: "mount worker response identity mismatch"}
    }

    if response.Status != worker.StatusSuccess {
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
    case worker.ErrInvalidRequest:
        return errInvalidRequest
    case worker.ErrUnauthorized:
        return errUnauthorized
    case worker.ErrForbidden:
        return errForbidden
    case worker.ErrNotFound:
        return errNotFound
    case worker.ErrConflict:
        return errConflict
    case worker.ErrOperationFailed:
        return errOperationFailed
    case worker.ErrTimeout:
        return errTimeout
    case worker.ErrInternalError:
        return errInternalError
    case worker.ErrNotImplemented:
        return errNotImplemented
    default:
        return errOperationFailed
    }
}

func validateMountWorkerSocketPath(path string) error {
    if path != mountWorkerSocketPath {
        return fmt.Errorf("mount worker socket path is fixed")
    }
    return nil
}

var _ mountWorkerClient = (*unixMountWorkerClient)(nil)

var _ = errors.Is
