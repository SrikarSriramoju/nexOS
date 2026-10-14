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
	workerSocketPath = "/run/nexos-network-worker.sock"
)

func main() {
	pid := os.Getenv("LISTEN_PID")
	fds := os.Getenv("LISTEN_FDS")
	if pid == "" || fds != "1" {
		log.Fatal("network proxy must be run via systemd socket activation")
	}
	p, err := strconv.Atoi(pid)
	if err != nil || p != os.Getpid() {
		log.Fatalf("invalid LISTEN_PID: %s", pid)
	}
	f := os.NewFile(3, "network-proxy-socket")
	if f == nil {
		log.Fatal("failed to retrieve socket fd")
	}
	defer f.Close()
	l, err := net.FileListener(f)
	if err != nil {
		log.Fatalf("failed to create listener: %v", err)
	}
	defer l.Close()
	log.Printf("nexos-network-proxy started, worker=%s", workerSocketPath)
	for {
		conn, err := l.Accept()
		if err != nil {
			log.Printf("accept failed: %v", err)
			continue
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
		log.Printf("worker unavailable: %v", err)
		return
	}
	defer worker.Close()
	_ = worker.SetDeadline(time.Now().Add(ioTimeout))
	if _, err := worker.Write(request); err != nil {
		log.Printf("forward failed: %v", err)
		return
	}
	if u, ok := worker.(*net.UnixConn); ok {
		if err := u.CloseWrite(); err != nil {
			log.Printf("worker half-close failed: %v", err)
			return
		}
	}
	response, err := io.ReadAll(io.LimitReader(worker, protocolMaxBytes+1))
	if err != nil || len(response) == 0 || len(response) > protocolMaxBytes {
		log.Printf("invalid worker response: %v", err)
		return
	}
	if _, err := conn.Write(response); err != nil {
		log.Printf("response write failed: %v", err)
	}
}

func authenticateRootPeer(conn net.Conn) error {
	u, ok := conn.(*net.UnixConn)
	if !ok {
		return fmt.Errorf("connection is not AF_UNIX")
	}
	raw, err := u.SyscallConn()
	if err != nil {
		return err
	}
	var cred *syscall.Ucred
	var inner error
	if err := raw.Control(func(fd uintptr) {
		cred, inner = syscall.GetsockoptUcred(int(fd), syscall.SOL_SOCKET, syscall.SO_PEERCRED)
	}); err != nil {
		return err
	}
	if inner != nil {
		return inner
	}
	if cred == nil || cred.Uid != 0 {
		return fmt.Errorf("peer UID is not root")
	}
	return nil
}

func readSingleJSON(r io.Reader) ([]byte, error) {
	data, err := io.ReadAll(io.LimitReader(r, protocolMaxBytes+1))
	if err != nil || len(data) == 0 || len(data) > protocolMaxBytes {
		return nil, fmt.Errorf("invalid request size")
	}
	dec := json.NewDecoder(bytes.NewReader(data))
	dec.DisallowUnknownFields()
	var obj map[string]json.RawMessage
	if err := dec.Decode(&obj); err != nil || obj == nil {
		return nil, fmt.Errorf("invalid JSON request")
	}
	var extra any
	if err := dec.Decode(&extra); err != io.EOF {
		return nil, fmt.Errorf("request must contain exactly one JSON object")
	}
	return data, nil
}
