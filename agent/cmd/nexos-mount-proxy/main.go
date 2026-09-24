package main

import (
	"bufio"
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
	ioTimeout = 20 * time.Second
	workerSocketPath = "/run/nexos-mount-worker.sock"
)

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

	response, err := io.ReadAll(io.LimitReader(worker, protocolMaxBytes+1))
	if err != nil {
		log.Printf("proxy failed to read worker response: %v", err)
		return
	}
	if len(response) == 0 || len(response) > protocolMaxBytes {
		log.Printf("proxy received invalid worker response size: %d", len(response))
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

func readSingleJSON(conn net.Conn) ([]byte, error) {
	data, err := io.ReadAll(io.LimitReader(conn, protocolMaxBytes+1))
	if err != nil {
		return nil, fmt.Errorf("read request: %w", err)
	}
	if len(data) == 0 || len(data) > protocolMaxBytes {
		return nil, fmt.Errorf("request exceeds %d bytes", protocolMaxBytes)
	}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	var raw json.RawMessage
	if err := decoder.Decode(&raw); err != nil {
		return nil, fmt.Errorf("invalid JSON request")
	}
	var extra any
	if err := decoder.Decode(&extra); err != io.EOF {
		return nil, fmt.Errorf("request must contain exactly one JSON object")
	}
	if len(bytes.TrimSpace(raw)) == 0 || bytes.Equal(bytes.TrimSpace(raw), []byte("null")) {
		return nil, fmt.Errorf("request must be a JSON object")
	}
	return data, nil
}

// Keep bufio imported in the same build target so the proxy protocol remains
// explicitly line-oriented compatible with the worker/client JSON framing.
var _ = bufio.ErrInvalidUnreadByte
