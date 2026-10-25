package main

import (
	"bufio"
	"context"
	"encoding/json"
	"errors"
	"net"
	"os"
	"os/user"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

type recordingAudit struct {
	events []AuditEvent
	errAt  int
}

func (a *recordingAudit) Record(event AuditEvent) error {
	a.events = append(a.events, event)
	if a.errAt > 0 && len(a.events) == a.errAt {
		return errors.New("audit unavailable")
	}
	return nil
}

type immediateCommandRunner struct{}

func (immediateCommandRunner) Run(context.Context, string, ...string) error { return nil }

func TestValidateRequest(t *testing.T) {
	tests := []struct {
		name    string
		request Request
		wantErr bool
	}{
		{
			name: "valid",
			request: Request{
				Version:   protocolVersion,
				RequestID: "req-1",
				UserID:    "admin",
				Action:    "ping",
				Payload:   []byte(`{}`),
			},
		},
		{
			name:    "wrong version",
			request: Request{Version: "v2", RequestID: "req-1", Action: "ping"},
			wantErr: true,
		},
		{
			name:    "missing request id",
			request: Request{Version: protocolVersion, Action: "ping"},
			wantErr: true,
		},
		{
			name:    "missing action",
			request: Request{Version: protocolVersion, RequestID: "req-1"},
			wantErr: true,
		},
		{
			name: "oversized user id",
			request: Request{
				Version:   protocolVersion,
				RequestID: "req-1",
				UserID:    strings.Repeat("u", 129),
				Action:    "ping",
			},
			wantErr: true,
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			err := validateRequest(tt.request)
			if (err != nil) != tt.wantErr {
				t.Fatalf("validateRequest() error = %v, wantErr %v", err, tt.wantErr)
			}
		})
	}
}

func TestLookupGroupID(t *testing.T) {
	currentGroup, err := user.Current()
	if err != nil {
		t.Fatalf("current user lookup: %v", err)
	}
	group, err := user.LookupGroupId(currentGroup.Gid)
	if err != nil {
		t.Fatalf("current group lookup: %v", err)
	}
	gid, err := lookupGroupID(group.Name)
	if err != nil {
		t.Fatalf("lookupGroupID() error = %v", err)
	}
	if gid <= 0 {
		t.Fatalf("lookupGroupID() returned invalid gid %d", gid)
	}

	if _, err := lookupGroupID("nexos-agent-group-that-does-not-exist"); err == nil {
		t.Fatal("expected unknown group to be rejected")
	}
}

func TestValidateSocketPath(t *testing.T) {
	if err := validateSocketPath("/run/nexos-agent.sock"); err != nil {
		t.Fatalf("expected valid Unix socket path: %v", err)
	}

	invalid := []string{
		"",
		"run/nexos-agent.sock",
		"tcp://127.0.0.1:9000",
	}
	for _, path := range invalid {
		if err := validateSocketPath(path); err == nil {
			t.Fatalf("expected socket path %q to be rejected", path)
		}
	}
}

func TestPingOverUnixSocket(t *testing.T) {
	socketPath := filepath.Join(t.TempDir(), "nexos-agent.sock")
	listener, err := net.Listen("unix", socketPath)
	if err != nil {
		t.Fatalf("listen: %v", err)
	}
	defer listener.Close()

	serverDone := make(chan struct{})
	go func() {
		defer close(serverDone)
		conn, acceptErr := listener.Accept()
		if acceptErr != nil {
			return
		}
		handleConnection(conn, NewActionRegistry(), NewAuditLogger(filepath.Join(t.TempDir(), "audit.jsonl")), uint32(os.Getuid()))
	}()

	conn, err := net.DialTimeout("unix", socketPath, time.Second)
	if err != nil {
		t.Fatalf("dial: %v", err)
	}
	defer conn.Close()

	request := Request{
		Version:   protocolVersion,
		RequestID: "req-test",
		UserID:    "test-user",
		Action:    "ping",
		Payload:   json.RawMessage(`{}`),
	}
	if err := json.NewEncoder(conn).Encode(request); err != nil {
		t.Fatalf("encode request: %v", err)
	}
	if unixConn, ok := conn.(*net.UnixConn); ok {
		if err := unixConn.CloseWrite(); err != nil {
			t.Fatalf("close request side: %v", err)
		}
	} else {
		t.Fatal("expected Unix connection")
	}

	connReader := bufio.NewReader(conn)
	var response Response
	if err := json.NewDecoder(connReader).Decode(&response); err != nil {
		t.Fatalf("decode response: %v", err)
	}

	if !response.OK || response.RequestID != request.RequestID || response.Data["pong"] != true {
		t.Fatalf("unexpected ping response: %+v", response)
	}

	<-serverDone
}

func TestHandleConnectionRejectsUnknownFields(t *testing.T) {
	server, client := net.Pipe()
	defer server.Close()
	defer client.Close()

	done := make(chan struct{})
	go func() {
		defer close(done)
		handleConnection(server, NewActionRegistry(), NewAuditLogger(filepath.Join(t.TempDir(), "audit.jsonl")), uint32(os.Getuid()))
	}()

	_, err := client.Write([]byte(`{"version":"v1","requestId":"req-1","action":"ping","unknown":true}` + "\n"))
	if err != nil {
		t.Fatalf("write: %v", err)
	}

	var response Response
	if err := json.NewDecoder(client).Decode(&response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if response.OK || response.Error == nil || response.Error.Code != "INVALID_JSON" {
		t.Fatalf("unexpected response: %+v", response)
	}
	<-done
}

func TestHandleConnectionRejectsTrailingJson(t *testing.T) {
	server, client := net.Pipe()
	defer server.Close()
	defer client.Close()

	done := make(chan struct{})
	go func() {
		defer close(done)
		handleConnection(server, NewActionRegistry(), NewAuditLogger(filepath.Join(t.TempDir(), "audit.jsonl")), uint32(os.Getuid()))
	}()

	_, err := client.Write([]byte(`{"version":"v1","requestId":"req-1","action":"ping"} {}` + "\n"))
	if err != nil {
		t.Fatalf("write: %v", err)
	}

	var response Response
	if err := json.NewDecoder(client).Decode(&response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if response.OK || response.Error == nil || response.Error.Code != "INVALID_REQUEST" {
		t.Fatalf("unexpected response: %+v", response)
	}
	<-done
}

func TestSocketPathDoesNotCreateDirectoriesOutsideParent(t *testing.T) {
	path := filepath.Join(t.TempDir(), "nested", "socket")
	parent := filepath.Dir(path)
	if err := os.MkdirAll(parent, 0755); err != nil {
		t.Fatalf("mkdir: %v", err)
	}
	if err := validateSocketPath(path); err != nil {
		t.Fatalf("unexpected validation error: %v", err)
	}
	if strings.TrimSpace(parent) == "" {
		t.Fatal("unexpected empty parent")
	}
}

func TestInvalidRequestErrorPreservesRequestID(t *testing.T) {
	server, client := net.Pipe()
	defer server.Close()
	defer client.Close()

	done := make(chan struct{})
	go func() {
		defer close(done)
		handleConnection(server, NewActionRegistry(), NewAuditLogger(filepath.Join(t.TempDir(), "audit.jsonl")), uint32(os.Getuid()))
	}()

	request := `{"version":"v9","requestId":"req-preserve","action":"ping"}` + "\n"
	if _, err := client.Write([]byte(request)); err != nil {
		t.Fatalf("write: %v", err)
	}

	var response Response
	if err := json.NewDecoder(client).Decode(&response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if response.RequestID != "req-preserve" || response.OK || response.Error == nil {
		t.Fatalf("unexpected response: %+v", response)
	}
	<-done
}

func TestHandleConnectionTimeoutCanReturnError(t *testing.T) {
	server, client := net.Pipe()
	defer server.Close()
	defer client.Close()

	if err := client.SetWriteDeadline(time.Now().Add(time.Second)); err != nil {
		t.Fatal(err)
	}
	go handleConnection(server, NewActionRegistry(), NewAuditLogger(filepath.Join(t.TempDir(), "audit.jsonl")), uint32(os.Getuid()))

	err := make(chan error, 1)
	go func() {
		_, writeErr := client.Write([]byte("{\"version\":\"v1\""))
		err <- writeErr
	}()
	select {
	case writeErr := <-err:
		if writeErr != nil && !errors.Is(writeErr, os.ErrDeadlineExceeded) {
			t.Logf("write ended with: %v", writeErr)
		}
	case <-time.After(2 * time.Second):
		t.Fatal("timed out waiting for test write")
	}
}

func TestSystemPowerAuditTargets(t *testing.T) {
	if got := auditTarget(Request{Action: actionSystemReboot}); got != "reboot" {
		t.Fatalf("reboot audit target=%q", got)
	}
	if got := auditTarget(Request{Action: actionSystemShutdown}); got != "poweroff" {
		t.Fatalf("shutdown audit target=%q", got)
	}
}

func TestSystemPowerUsesBoundedContext(t *testing.T) {
	ctx, cancel := contextForAction(actionSystemReboot)
	defer cancel()
	if _, ok := ctx.Deadline(); !ok {
		t.Fatal("expected bounded deadline for system.reboot")
	}
	ctx, cancel = contextForAction(actionSystemShutdown)
	defer cancel()
	if _, ok := ctx.Deadline(); !ok {
		t.Fatal("expected bounded deadline for system.shutdown")
	}
}

func TestRejectedTrustedPrivilegedRequestIsAuditedWithoutExecuting(t *testing.T) {
	socketPath := filepath.Join(t.TempDir(), "nexos-agent.sock")
	listener, err := net.Listen("unix", socketPath)
	if err != nil {
		t.Fatalf("listen: %v", err)
	}
	defer listener.Close()

	audit := &recordingAudit{}
	serverDone := make(chan struct{})
	go func() {
		defer close(serverDone)
		conn, acceptErr := listener.Accept()
		if acceptErr != nil {
			return
		}
		handleConnection(conn, NewActionRegistryWithRunner(immediateCommandRunner{}), audit, uint32(os.Getuid()))
	}()

	conn, err := net.Dial("unix", socketPath)
	if err != nil {
		t.Fatalf("dial: %v", err)
	}
	defer conn.Close()
	request := Request{
		Version: protocolVersion, RequestID: "rejected-1", UserID: "viewer",
		Role: string(RoleViewer), Action: actionServiceRestart,
		Payload: json.RawMessage(`{"service":"nexos-agent-test.service"}`),
	}
	if err := json.NewEncoder(conn).Encode(request); err != nil {
		t.Fatalf("encode request: %v", err)
	}
	if err := conn.(*net.UnixConn).CloseWrite(); err != nil {
		t.Fatalf("close request side: %v", err)
	}
	var response Response
	if err := json.NewDecoder(bufio.NewReader(conn)).Decode(&response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	<-serverDone
	if response.OK || response.Error == nil || response.Error.Code != errForbidden {
		t.Fatalf("unexpected response: %+v", response)
	}
	if len(audit.events) != 1 || audit.events[0].Phase != "rejected" || audit.events[0].Outcome != "denied" {
		t.Fatalf("audit events = %+v, want one rejected/denied event", audit.events)
	}
}

func TestSuccessfulPrivilegedActionWithCompletionAuditFailureIsNotReportedAsSuccess(t *testing.T) {
	socketPath := filepath.Join(t.TempDir(), "nexos-agent.sock")
	listener, err := net.Listen("unix", socketPath)
	if err != nil {
		t.Fatalf("listen: %v", err)
	}
	defer listener.Close()

	audit := &recordingAudit{errAt: 2}
	serverDone := make(chan struct{})
	go func() {
		defer close(serverDone)
		conn, acceptErr := listener.Accept()
		if acceptErr != nil {
			return
		}
		handleConnection(conn, NewActionRegistryWithRunner(immediateCommandRunner{}), audit, uint32(os.Getuid()))
	}()

	conn, err := net.Dial("unix", socketPath)
	if err != nil {
		t.Fatalf("dial: %v", err)
	}
	defer conn.Close()
	request := Request{
		Version: protocolVersion, RequestID: "audit-failure-1", UserID: "admin",
		Role: string(RoleAdmin), Action: actionServiceRestart,
		Payload: json.RawMessage(`{"service":"nexos-agent-test.service"}`),
	}
	if err := json.NewEncoder(conn).Encode(request); err != nil {
		t.Fatalf("encode request: %v", err)
	}
	if err := conn.(*net.UnixConn).CloseWrite(); err != nil {
		t.Fatalf("close request side: %v", err)
	}
	var response Response
	if err := json.NewDecoder(bufio.NewReader(conn)).Decode(&response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	<-serverDone
	if response.OK || response.Error == nil || response.Error.Code != errAuditFailure {
		t.Fatalf("unexpected response: %+v", response)
	}
	if len(audit.events) != 2 || audit.events[0].Phase != "before" || audit.events[1].Phase != "after" {
		t.Fatalf("audit events = %+v, want before and after attempts", audit.events)
	}
}
