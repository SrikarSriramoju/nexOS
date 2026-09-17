package main

import (
	"bufio"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"log"
	"net"
	"os"
	"os/signal"
	"path/filepath"
	"strings"
	"sync"
	"syscall"
	"time"
)

const (
	protocolVersion = "v1"
	maxRequestSize = 64 * 1024
	readTimeout    = 5 * time.Second
)

type Request struct {
	Version   string          `json:"version"`
	RequestID string          `json:"requestId"`
	UserID    string          `json:"userId,omitempty"`
	Action    string          `json:"action"`
	Payload   json.RawMessage `json:"payload,omitempty"`
}

type Response struct {
	Version   string         `json:"version"`
	RequestID string         `json:"requestId,omitempty"`
	OK        bool           `json:"ok"`
	Data      map[string]any `json:"data,omitempty"`
	Error     *ErrorResponse `json:"error,omitempty"`
}

type ErrorResponse struct {
	Code    string `json:"code"`
	Message string `json:"message"`
}

var (
	ErrInvalidRequest = errors.New("invalid request")
)

func main() {
	socketPath := flag.String("socket", "/run/nexos-agent.sock", "Unix domain socket path")
	flag.Parse()

	if err := validateSocketPath(*socketPath); err != nil {
		log.Fatalf("invalid socket path: %v", err)
	}

	if err := os.Remove(*socketPath); err != nil && !os.IsNotExist(err) {
		log.Fatalf("remove stale socket: %v", err)
	}
	if err := os.MkdirAll(filepath.Dir(*socketPath), 0755); err != nil {
		log.Fatalf("create socket directory: %v", err)
	}

	listener, err := net.Listen("unix", *socketPath)
	if err != nil {
		log.Fatalf("listen on unix socket: %v", err)
	}
	defer listener.Close()

	if err := os.Chmod(*socketPath, 0660); err != nil {
		log.Fatalf("set socket permissions: %v", err)
	}

	log.Printf("nexos-agent started version=%s socket=%s", protocolVersion, *socketPath)

	stop := make(chan os.Signal, 1)
	signal.Notify(stop, syscall.SIGINT, syscall.SIGTERM)

	var wg sync.WaitGroup
	go func() {
		<-stop
		_ = listener.Close()
	}()

	for {
		conn, err := listener.Accept()
		if err != nil {
			select {
			case <-stop:
				wg.Wait()
				_ = os.Remove(*socketPath)
				log.Printf("nexos-agent stopped")
				return
			default:
				log.Printf("accept error: %v", err)
				continue
			}
		}

		wg.Add(1)
		go func() {
			defer wg.Done()
			handleConnection(conn)
		}()
	}
}

func handleConnection(conn net.Conn) {
	defer conn.Close()
	_ = conn.SetReadDeadline(time.Now().Add(readTimeout))

	reader := bufio.NewReader(ioLimitedReader(conn, maxRequestSize))
	decoder := json.NewDecoder(reader)
	decoder.DisallowUnknownFields()

	var request Request
	if err := decoder.Decode(&request); err != nil {
		writeResponse(conn, Response{
			Version: protocolVersion,
			OK:      false,
			Error: &ErrorResponse{
				Code:    "INVALID_JSON",
				Message: "request must contain one valid JSON object",
			},
		})
		return
	}

	if err := validateRequest(request); err != nil {
		writeResponse(conn, Response{
			Version:   protocolVersion,
			RequestID: request.RequestID,
			OK:        false,
			Error: &ErrorResponse{
				Code:    "INVALID_REQUEST",
				Message: err.Error(),
			},
		})
		return
	}

	if request.Action != "ping" {
		writeResponse(conn, Response{
			Version:   protocolVersion,
			RequestID: request.RequestID,
			OK:        false,
			Error: &ErrorResponse{
				Code:    "NOT_IMPLEMENTED",
				Message: "action is not implemented in Stage 1",
			},
		})
		return
	}

	if request.Payload == nil || string(request.Payload) == "null" {
		request.Payload = json.RawMessage(`{}`)
	}
	var payload map[string]any
	if err := json.Unmarshal(request.Payload, &payload); err != nil || payload == nil {
		writeResponse(conn, Response{
			Version:   protocolVersion,
			RequestID: request.RequestID,
			OK:        false,
			Error: &ErrorResponse{
				Code:    "INVALID_PAYLOAD",
				Message: "payload must be a JSON object",
			},
		})
		return
	}

	writeResponse(conn, Response{
		Version:   protocolVersion,
		RequestID: request.RequestID,
		OK:        true,
		Data: map[string]any{
			"pong": true,
		},
	})
}

func validateRequest(request Request) error {
	if request.Version != protocolVersion {
		return fmt.Errorf("unsupported protocol version")
	}
	if request.RequestID == "" || len(request.RequestID) > 128 {
		return fmt.Errorf("requestId is required and must be at most 128 characters")
	}
	if strings.TrimSpace(request.Action) == "" || len(request.Action) > 128 {
		return fmt.Errorf("action is required and must be at most 128 characters")
	}
	if request.UserID != "" && len(request.UserID) > 128 {
		return fmt.Errorf("userId must be at most 128 characters")
	}
	if request.Payload != nil && len(request.Payload) > maxRequestSize {
		return fmt.Errorf("payload exceeds request size limit")
	}
	return nil
}

func validateSocketPath(path string) error {
	if strings.TrimSpace(path) == "" {
		return fmt.Errorf("socket path is required")
	}
	if strings.Contains(path, "://") || strings.Contains(path, "tcp") {
		return fmt.Errorf("TCP/network socket paths are forbidden")
	}
	if !filepath.IsAbs(path) {
		return fmt.Errorf("socket path must be absolute")
	}
	return nil
}

func writeResponse(conn net.Conn, response Response) {
	_ = conn.SetWriteDeadline(time.Now().Add(readTimeout))
	encoder := json.NewEncoder(conn)
	if err := encoder.Encode(response); err != nil {
		log.Printf("response write error: %v", err)
	}
}

type limitedReader struct {
	r     *bufio.Reader
	limit int
	read  int
}

func ioLimitedReader(conn net.Conn, limit int) *limitedReader {
	return &limitedReader{r: bufio.NewReader(conn), limit: limit}
}

func (r *limitedReader) Read(p []byte) (int, error) {
	if r.read >= r.limit {
		return 0, fmt.Errorf("request exceeds maximum size")
	}
	remaining := r.limit - r.read
	if len(p) > remaining {
		p = p[:remaining]
	}
	n, err := r.r.Read(p)
	r.read += n
	return n, err
}
