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
			name:     "valid request",
			input:    `{"version":"v1","requestId":"req-123","action":"mount","device":"/dev/disk/by-id/usb-123","mountName":"physical-usb","filesystem":"vfat"}`,
			wantCode: ErrNotImplemented,
		},
		{
			name:     "trailing whitespace is allowed",
			input:    `{"version":"v1","requestId":"req-123","action":"mount","device":"/dev/disk/by-id/usb-123","mountName":"physical-usb","filesystem":"vfat"}   ` + "\n\n",
			wantCode: ErrNotImplemented,
		},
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

	done := make(chan bool)
	go func() {
		handleConnection(serverConn, currentUser.Username)
		done <- true
	}()
	
	select {
	case <-done:
		// Passed
	case <-time.After(6 * time.Second):
		t.Fatalf("Connection did not time out after 5 seconds")
	}
}
