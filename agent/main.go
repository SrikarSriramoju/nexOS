package main

import (
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net"
	"os"
	"os/signal"
	"path/filepath"
	"syscall"
	"time"
)

const (
	defaultSocketPath = "/run/nexos-agent.sock"
	protocolVersion   = "v1"
	maxRequestBytes   = 16 * 1024
)

type Request struct {
	Method  string          `json:"method"`
	Path    string          `json:"path"`
	UserID  string          `json:"userId,omitempty"`
	Version string          `json:"version,omitempty"`
	Body    json.RawMessage `json:"body,omitempty"`
}

type Response struct {
	OK      bool        `json:"ok"`
	Version string      `json:"version"`
	Body    interface{} `json:"body,omitempty"`
	Error   string      `json:"error,omitempty"`
}

type PingResponse struct {
	Pong bool `json:"pong"`
}

func main() {
	logger := slog.New(slog.NewJSONHandler(os.Stdout, nil))
	slog.SetDefault(logger)

	socketPath := defaultSocketPath
	if len(os.Args) == 3 && os.Args[1] == "--socket" {
		socketPath = os.Args[2]
	} else if len(os.Args) != 1 {
		logger.Error("invalid arguments", "usage", "nexos-agent [--socket PATH]")
		os.Exit(2)
	}
	if socketPath == "" || filepath.Base(socketPath) == "." {
		logger.Error("invalid socket path")
		os.Exit(2)
	}

	if err := os.Remove(socketPath); err != nil && !errors.Is(err, os.ErrNotExist) {
		logger.Error("remove stale socket", "error", err)
		os.Exit(1)
	}

	listener, err := net.Listen("unix", socketPath)
	if err != nil {
		logger.Error("bind unix socket", "path", socketPath, "error", err)
		os.Exit(1)
	}
	defer func() {
		_ = listener.Close()
		_ = os.Remove(socketPath)
	}()

	// Phase 1 development socket policy. Production ownership/group setup
	// belongs to the later systemd packaging phase.
	if err := os.Chmod(socketPath, 0660); err != nil {
		logger.Error("set socket permissions", "error", err)
		os.Exit(1)
	}

	logger.Info("nexos-agent started", "version", protocolVersion, "socket", socketPath)

	stop := make(chan os.Signal, 1)
	signal.Notify(stop, syscall.SIGINT, syscall.SIGTERM)
	go func() {
		<-stop
		logger.Info("nexos-agent stopping")
		_ = listener.Close()
	}()

	for {
		conn, err := listener.Accept()
		if err != nil {
			if errors.Is(err, net.ErrClosed) {
				return
			}
			logger.Error("accept unix connection", "error", err)
			continue
		}
		go handleConnection(conn)
	}
}

func handleConnection(conn net.Conn) {
	defer conn.Close()
	_ = conn.SetDeadline(time.Now().Add(10 * time.Second))

	payload, err := io.ReadAll(io.LimitReader(conn, maxRequestBytes+1))
	encoder := json.NewEncoder(conn)
	if err != nil || len(payload) > maxRequestBytes {
		writeResponse(encoder, Response{OK: false, Version: protocolVersion, Error: "invalid request"})
		slog.Error("request read failed", "error", err)
		return
	}

	var req Request
	if err := json.Unmarshal(payload, &req); err != nil {
		writeResponse(encoder, Response{OK: false, Version: protocolVersion, Error: "invalid request"})
		slog.Error("request decode failed", "error", err)
		return
	}

	resp := dispatch(req)
	if err := encoder.Encode(resp); err != nil {
		slog.Error("response write failed", "error", err)
		return
	}

	slog.Info("agent request", "userId", req.UserID, "method", req.Method, "path", req.Path, "ok", resp.OK)
}

func dispatch(req Request) Response {
	if req.Version != "" && req.Version != protocolVersion {
		return Response{OK: false, Version: protocolVersion, Error: "unsupported protocol version"}
	}
	if req.Method == "" || req.Path == "" {
		return Response{OK: false, Version: protocolVersion, Error: "method and path are required"}
	}
	if req.Path == "/v1/ping" && req.Method == "POST" {
		return Response{OK: true, Version: protocolVersion, Body: PingResponse{Pong: true}}
	}
	return Response{OK: false, Version: protocolVersion, Error: "unsupported operation"}
}

func writeResponse(encoder *json.Encoder, response Response) {
	if err := encoder.Encode(response); err != nil {
		slog.Error("response write failed", "error", err)
	}
}

var _ = fmt.Sprintf
