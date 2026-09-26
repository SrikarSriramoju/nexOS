package main

import (
	"bytes"
	"encoding/json"
	"net"
	"os"
	"testing"
)

func TestReadSingleJSONAcceptsOneObject(t *testing.T) {
	data, err := readSingleJSON(bytes.NewBufferString(`{"version":"v1","requestId":"r1","action":"mount"}`))
	if err != nil {
		t.Fatal(err)
	}
	var got map[string]any
	if err := json.Unmarshal(data, &got); err != nil {
		t.Fatal(err)
	}
	if got["action"] != "mount" {
		t.Fatalf("action=%v", got["action"])
	}
}

func TestReadSingleJSONRejectsTrailingObject(t *testing.T) {
	_, err := readSingleJSON(bytes.NewBufferString(`{"version":"v1"}{}`))
	if err == nil {
		t.Fatal("expected trailing object rejection")
	}
}

func TestReadSingleJSONRejectsOversizedRequest(t *testing.T) {
	_, err := readSingleJSON(bytes.NewBufferString(`{"payload":"` + string(bytes.Repeat([]byte("a"), protocolMaxBytes)) + `"}`))
	if err == nil {
		t.Fatal("expected oversized request rejection")
	}
}

func TestMountProxySocketPathAndWorkerPath(t *testing.T) {
	if workerSocketPath != "/run/nexos-mount-worker.sock" {
		t.Fatalf("worker socket=%s", workerSocketPath)
	}
}

func TestAuthenticateRootPeer(t *testing.T) {
	if os.Geteuid() != 0 {
		t.Skip("root peer authentication requires a root test process")
	}
	path := t.TempDir() + "/proxy.sock"
	listener, err := net.Listen("unix", path)
	if err != nil {
		t.Fatal(err)
	}
	defer listener.Close()

	done := make(chan error, 1)
	go func() {
		conn, err := listener.Accept()
		if err != nil {
			done <- err
			return
		}
		defer conn.Close()
		done <- authenticateRootPeer(conn)
	}()

	conn, err := net.Dial("unix", path)
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Close()

	if err := <-done; err != nil {
		t.Fatalf("root peer rejected: %v", err)
	}
}
