package main

import (
	"bufio"
	"context"
	"encoding/json"
	"net"
	"time"
)

const (
	networkWorkerSocketPath      = "/run/nexos-network-proxy.sock"
	networkWorkerIOTimeout       = 20 * time.Second
	networkWorkerProtocolVersion = "v1"
	networkWorkerActionConfigure = "network.configure"
	networkWorkerStatusSuccess   = "SUCCESS"
)

type networkWorkerRequest struct {
	Version   string `json:"version"`
	RequestID string `json:"requestId"`
	Action    string `json:"action"`
	Interface string `json:"interface"`
	Method    string `json:"method"`
	Address   string `json:"address,omitempty"`
	Gateway   string `json:"gateway,omitempty"`
	Up        *bool  `json:"up,omitempty"`
}

type networkWorkerData struct {
	Interface  string `json:"interface"`
	Method     string `json:"method"`
	Configured bool   `json:"configured"`
}
type networkWorkerResponse struct {
	Version   string             `json:"version"`
	RequestID string             `json:"requestId"`
	Status    string             `json:"status"`
	Error     *string            `json:"error"`
	Data      *networkWorkerData `json:"data,omitempty"`
}

type networkWorkerClient interface {
	Configure(context.Context, networkWorkerRequest) (map[string]any, error)
}
type unixNetworkWorkerClient struct {
	socketPath string
	dial       func(context.Context, string, string) (net.Conn, error)
}

func newNetworkWorkerClient() *unixNetworkWorkerClient {
	return &unixNetworkWorkerClient{socketPath: networkWorkerSocketPath, dial: (&net.Dialer{}).DialContext}
}

func (c *unixNetworkWorkerClient) Configure(ctx context.Context, request networkWorkerRequest) (map[string]any, error) {
	if ctx == nil {
		return nil, &actionError{code: errInternalError, message: "network worker context is nil"}
	}
	conn, err := c.dial(ctx, "unix", c.socketPath)
	if err != nil {
		if ctx.Err() != nil {
			return nil, &actionError{code: errTimeout, message: "network worker connection timed out"}
		}
		return nil, &actionError{code: errOperationFailed, message: "network worker is unavailable"}
	}
	defer conn.Close()
	deadline := time.Now().Add(networkWorkerIOTimeout)
	if d, ok := ctx.Deadline(); ok && d.Before(deadline) {
		deadline = d
	}
	if err := conn.SetDeadline(deadline); err != nil {
		return nil, &actionError{code: errInternalError, message: "failed to set network worker deadline"}
	}
	if err := json.NewEncoder(conn).Encode(request); err != nil {
		return nil, &actionError{code: errOperationFailed, message: "failed to send network worker request"}
	}
	u, ok := conn.(interface{ CloseWrite() error })
	if !ok {
		return nil, &actionError{code: errInternalError, message: "network worker connection is not a Unix socket"}
	}
	if err := u.CloseWrite(); err != nil {
		return nil, &actionError{code: errOperationFailed, message: "failed to close network worker request"}
	}
	var response networkWorkerResponse
	if err := json.NewDecoder(bufio.NewReader(conn)).Decode(&response); err != nil {
		if ctx.Err() != nil {
			return nil, &actionError{code: errTimeout, message: "network worker response timed out"}
		}
		return nil, &actionError{code: errOperationFailed, message: "invalid network worker response"}
	}
	if response.Version != networkWorkerProtocolVersion || response.RequestID != request.RequestID {
		return nil, &actionError{code: errOperationFailed, message: "network worker response identity mismatch"}
	}
	if response.Status != networkWorkerStatusSuccess {
		code := errOperationFailed
		if response.Error != nil {
			code = normalizeWorkerErrorCode(*response.Error)
		}
		return nil, &actionError{code: code, message: "network worker rejected the request"}
	}
	if response.Data == nil || !response.Data.Configured || response.Data.Interface != request.Interface || response.Data.Method != request.Method {
		return nil, &actionError{code: errInternalError, message: "network worker returned an invalid success response"}
	}
	return map[string]any{"interface": response.Data.Interface, "method": response.Data.Method, "configured": response.Data.Configured}, nil
}
