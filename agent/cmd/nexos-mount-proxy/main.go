package main

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net"
	"os"
	"strconv"
	"syscall"
	"time"
)

const (
	protocolMaxBytes = 4096
	ioTimeout        = 20 * time.Second
	workerSocketPath = "/run/nexos-mount-worker.sock"
	protocolVersion  = "v1"
)

type mountProxyRequest struct {
	Version    string `json:"version"`
	RequestID  string `json:"requestId"`
	Action     string `json:"action"`
	Device     string `json:"device"`
	MountName  string `json:"mountName"`
	FileSystem string `json:"filesystem"`
}

type mountProxyResponseData struct {
	Device         string `json:"device"`
	ResolvedDevice string `json:"resolvedDevice"`
	FileSystem     string `json:"filesystem"`
	MountPoint     string `json:"mountPoint"`
	Mounted        bool   `json:"mounted"`
	ReadOnly       bool   `json:"readOnly"`
}

type mountProxyResponse struct {
	Version   string                  `json:"version"`
	RequestID string                  `json:"requestId"`
	Status    string                  `json:"status"`
	Error     *string                 `json:"error"`
	Data      *mountProxyResponseData `json:"data,omitempty"`
}

func main() {
	listenPIDStr := os.Getenv("LISTEN_PID")
	listenFDSStr := os.Getenv("LISTEN_FDS")
	if listenPIDStr == "" || listenFDSStr == "" {
		log.Fatal("missing LISTEN_PID or LISTEN_FDS; must be run via systemd socket activation")
	}
	listenPID, err := strconv.Atoi(listenPIDStr)
	if err != nil || listenPID != os.Getpid() {
		log.Fatalf("invalid LISTEN_PID: expected %d, got %s", os.Getpid(), listenPIDStr)
	}
	listenFDS, err := strconv.Atoi(listenFDSStr)
	if err != nil || listenFDS != 1 {
		log.Fatalf("invalid LISTEN_FDS: expected 1, got %s", listenFDSStr)
	}

	f := os.NewFile(3, "systemd-socket")
	if f == nil {
		log.Fatal("failed to retrieve file descriptor 3")
	}
	defer f.Close()

	listener, err := net.FileListener(f)
	if err != nil {
		log.Fatalf("failed to create listener: %v", err)
	}
	defer listener.Close()

	log.Printf("nexos-mount-proxy started, worker=%s", workerSocketPath)
	for {
		conn, err := listener.Accept()
		if err != nil {
			return
		}
		go handleConnection(conn)
	}
}

func handleConnection(conn net.Conn) {
	defer conn.Close()
	_ = conn.SetDeadline(time.Now().Add(ioTimeout))

	if err := authenticateRootPeer(conn); err != nil {
		log.Printf("proxy rejected peer: %v", err)
		return
	}

	request, err := readSingleJSON(conn)
	if err != nil {
		log.Printf("proxy rejected request: %v", err)
		return
	}
	var requestEnvelope mountProxyRequest
	if err := decodeSingleJSONObject(request, &requestEnvelope); err != nil {
		log.Printf("proxy rejected request: %v", err)
		return
	}

	worker, err := net.DialTimeout("unix", workerSocketPath, ioTimeout)
	if err != nil {
		log.Printf("proxy worker unavailable: %v", err)
		return
	}
	defer worker.Close()
	_ = worker.SetDeadline(time.Now().Add(ioTimeout))

	if _, err := worker.Write(request); err != nil {
		log.Printf("proxy failed to forward request: %v", err)
		return
	}
	if uconn, ok := worker.(*net.UnixConn); ok {
		if err := uconn.CloseWrite(); err != nil {
			log.Printf("proxy failed to half-close worker request: %v", err)
			return
		}
	}

	response, err := readWorkerResponse(worker, requestEnvelope.RequestID)
	if err != nil {
		log.Printf("proxy received invalid worker response: %v", err)
		return
	}
	if _, err := conn.Write(response); err != nil {
		log.Printf("proxy failed to return worker response: %v", err)
	}
}

func authenticateRootPeer(conn net.Conn) error {
	uconn, ok := conn.(*net.UnixConn)
	if !ok {
		return fmt.Errorf("connection is not AF_UNIX")
	}
	raw, err := uconn.SyscallConn()
	if err != nil {
		return fmt.Errorf("get syscall connection: %w", err)
	}
	var cred *syscall.Ucred
	var sockErr error
	if err := raw.Control(func(fd uintptr) {
		cred, sockErr = syscall.GetsockoptUcred(int(fd), syscall.SOL_SOCKET, syscall.SO_PEERCRED)
	}); err != nil {
		return fmt.Errorf("read peer credentials: %w", err)
	}
	if sockErr != nil {
		return fmt.Errorf("read peer credentials: %w", sockErr)
	}
	if cred == nil || cred.Uid != 0 {
		return fmt.Errorf("peer UID is not root")
	}
	return nil
}

func readSingleJSON(reader io.Reader) ([]byte, error) {
	data, err := readBoundedJSON(reader)
	if err != nil {
		return nil, fmt.Errorf("read request: %w", err)
	}
	var request mountProxyRequest
	if err := decodeSingleJSONObject(data, &request); err != nil {
		return nil, fmt.Errorf("invalid JSON request: %w", err)
	}
	return data, nil
}

func readWorkerResponse(reader io.Reader, requestID string) ([]byte, error) {
	data, err := readBoundedJSON(reader)
	if err != nil {
		return nil, fmt.Errorf("read response: %w", err)
	}
	var response mountProxyResponse
	if err := decodeSingleJSONObject(data, &response); err != nil {
		return nil, fmt.Errorf("invalid JSON response: %w", err)
	}
	if response.Version != protocolVersion {
		return nil, fmt.Errorf("response version mismatch")
	}
	if response.RequestID != requestID {
		return nil, fmt.Errorf("response requestId mismatch")
	}
	return data, nil
}

func readBoundedJSON(reader io.Reader) ([]byte, error) {
	data, err := io.ReadAll(io.LimitReader(reader, protocolMaxBytes+1))
	if err != nil {
		return nil, err
	}
	if len(data) == 0 || len(data) > protocolMaxBytes {
		return nil, fmt.Errorf("JSON exceeds %d bytes", protocolMaxBytes)
	}
	return data, nil
}

func decodeSingleJSONObject(data []byte, target any) error {
	decoder := json.NewDecoder(bytes.NewReader(data))
	var object map[string]json.RawMessage
	if err := decoder.Decode(&object); err != nil {
		return fmt.Errorf("expected a JSON object")
	}
	var extra json.RawMessage
	if err := decoder.Decode(&extra); err != io.EOF {
		return fmt.Errorf("must contain exactly one JSON object")
	}
	if object == nil {
		return fmt.Errorf("expected a JSON object")
	}

	decoder = json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	if err := decoder.Decode(target); err != nil {
		return fmt.Errorf("does not match the expected schema")
	}
	return nil
}
