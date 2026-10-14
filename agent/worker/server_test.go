package worker

import (
	"net"
	"os"
	"os/user"
	"strings"
	"testing"
	"time"
)

func runServerTest(t *testing.T, input string, allowedUser string) string {
	l, err := net.Listen("unix", "test.sock")
	if err != nil {
		t.Fatalf("Failed to listen: %v", err)
	}
	defer l.Close()
	defer os.Remove("test.sock")

	var serverConn net.Conn
	errCh := make(chan error)
	go func() {
		var err error
		serverConn, err = l.Accept()
		errCh <- err
	}()

	clientConn, err := net.Dial("unix", "test.sock")
	if err != nil {
		t.Fatalf("Failed to dial: %v", err)
	}
	defer clientConn.Close()

	if err := <-errCh; err != nil {
		t.Fatalf("Failed to accept: %v", err)
	}

	go func() {
		clientConn.Write([]byte(input))
		uClient := clientConn.(*net.UnixConn)
		uClient.CloseWrite()
	}()

	handleConnection(serverConn, allowedUser)

	clientConn.SetReadDeadline(time.Now().Add(1 * time.Second))
	buf := make([]byte, 4096)
	n, _ := clientConn.Read(buf)
	return string(buf[:n])
}

func TestHandleConnection(t *testing.T) {
	currentUser, err := user.Current()
	if err != nil {
		t.Fatal(err)
	}
	allowedUser := currentUser.Username

	tests := []struct {
		name     string
		input    string
		wantCode string
	}{
		{
			name:     "trailing garbage",
			input:    `{"version":"v1","requestId":"req-123","action":"mount","device":"/dev/disk/by-id/usb-123","mountName":"physical-usb","filesystem":"vfat"}garbage`,
			wantCode: ErrInvalidRequest,
		},
		{
			name:     "double object",
			input:    `{"version":"v1","requestId":"req-123","action":"mount","device":"/dev/disk/by-id/usb-123","mountName":"physical-usb","filesystem":"vfat"}{}`,
			wantCode: ErrInvalidRequest,
		},
		{
			name:     "malformed json",
			input:    `{"version":"v1",`,
			wantCode: ErrInvalidRequest,
		},
		{
			name:     "unknown field",
			input:    `{"version":"v1","requestId":"req-123","action":"mount","device":"/dev/disk/by-id/usb-123","mountName":"physical-usb","filesystem":"vfat","unknown":true}`,
			wantCode: ErrInvalidRequest,
		},
		{
			name:     "oversized request",
			input:    `{"version":"v1","requestId":"req-123","action":"mount","device":"/dev/disk/by-id/usb-123","mountName":"physical-usb","filesystem":"vfat", "padding": "` + strings.Repeat("a", 5000) + `"}`,
			wantCode: ErrInvalidRequest,
		},
		{
			name:     "valid request but device not found",
			input:    `{"version":"v1","requestId":"req-123","action":"mount","device":"/dev/disk/by-id/usb-doesnotexist","mountName":"physical-usb","filesystem":"vfat"}`,
			wantCode: ErrNotFound,
		},
	}

	for _, tc := range tests {
		t.Run(tc.name, func(t *testing.T) {
			respStr := runServerTest(t, tc.input, allowedUser)
			if !strings.Contains(respStr, tc.wantCode) {
				t.Errorf("Expected response to contain %s, got %s", tc.wantCode, respStr)
			}
		})
	}
}

func TestHandleConnectionReceivesEOFWithoutWaitingForTimeout(t *testing.T) {
	currentUser, _ := user.Current()
	l, err := net.Listen("unix", "test_eof.sock")
	if err != nil {
		t.Fatalf("Failed to listen: %v", err)
	}
	defer l.Close()
	defer os.Remove("test_eof.sock")
	serverConnCh := make(chan net.Conn, 1)
	go func() {
		conn, acceptErr := l.Accept()
		if acceptErr == nil {
			serverConnCh <- conn
		}
	}()
	clientConn, err := net.Dial("unix", "test_eof.sock")
	if err != nil {
		t.Fatalf("Failed to dial: %v", err)
	}
	defer clientConn.Close()
	serverConn := <-serverConnCh
	defer serverConn.Close()
	start := time.Now()
	done := make(chan struct{})
	go func() { handleConnection(serverConn, currentUser.Username); close(done) }()
	_, err = clientConn.Write([]byte(`{"version":"v1","requestId":"req-eof","action":"mount","device":"/dev/disk/by-id/usb-doesnotexist","mountName":"physical-usb","filesystem":"vfat"}` + "\n"))
	if err != nil {
		t.Fatalf("write: %v", err)
	}
	if err := clientConn.(*net.UnixConn).CloseWrite(); err != nil {
		t.Fatalf("CloseWrite: %v", err)
	}
	select {
	case <-done:
		if elapsed := time.Since(start); elapsed >= workerIOTimeout {
			t.Fatalf("handler waited %v; expected immediate EOF processing", elapsed)
		}
	case <-time.After(2 * time.Second):
		t.Fatal("handler did not process EOF promptly")
	}
}

func TestHandleConnectionTimeout(t *testing.T) {
	currentUser, _ := user.Current()

	l, err := net.Listen("unix", "test_timeout.sock")
	if err != nil {
		t.Fatalf("Failed to listen: %v", err)
	}
	defer l.Close()
	defer os.Remove("test_timeout.sock")

	var serverConn net.Conn
	errCh := make(chan error)
	go func() {
		var err error
		serverConn, err = l.Accept()
		errCh <- err
	}()

	clientConn, err := net.Dial("unix", "test_timeout.sock")
	if err != nil {
		t.Fatalf("Failed to dial: %v", err)
	}
	defer clientConn.Close()

	if err := <-errCh; err != nil {
		t.Fatalf("Failed to accept: %v", err)
	}

	start := time.Now()
	done := make(chan bool, 1)
	go func() {
		handleConnection(serverConn, currentUser.Username)
		done <- true
	}()

	select {
	case <-done:
		elapsed := time.Since(start)
		min := workerIOTimeout - 500*time.Millisecond
		max := workerIOTimeout + 2*time.Second
		if elapsed < min || elapsed > max {
			t.Fatalf("handler returned after %v, want roughly %v", elapsed, workerIOTimeout)
		}
	case <-time.After(workerIOTimeout + 3*time.Second):
		t.Fatalf("handler did not return after %v", workerIOTimeout)
	}
}
