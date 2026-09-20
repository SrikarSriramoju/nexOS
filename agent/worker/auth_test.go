package worker

import (
	"net"
	"os"
	"os/user"
	"syscall"
	"testing"
)

func TestAuthenticatePeer(t *testing.T) {
	fds, err := syscall.Socketpair(syscall.AF_UNIX, syscall.SOCK_STREAM, 0)
	if err != nil {
		t.Skip("Socketpair failed, skipping peer auth test")
	}
	defer syscall.Close(fds[0])
	defer syscall.Close(fds[1])

	f := os.NewFile(uintptr(fds[0]), "unix")
	defer f.Close()

	c, err := net.FileConn(f)
	if err != nil {
		t.Fatalf("FileConn failed: %v", err)
	}
	defer c.Close()

	uConn, ok := c.(*net.UnixConn)
	if !ok {
		t.Fatalf("Not a UnixConn")
	}

	currentUser, err := user.Current()
	if err != nil {
		t.Fatalf("Could not get current user: %v", err)
	}

	errCode := AuthenticatePeer(uConn, currentUser.Username)
	if errCode != nil {
		t.Errorf("Expected success, got %v", errCode)
	}

	wrongUser := "nobody"
	if currentUser.Username == "nobody" {
		wrongUser = "root"
	}
	errCode = AuthenticatePeer(uConn, wrongUser)
	if errCode == nil || errCode.Code != ErrUnauthorized {
		t.Errorf("Expected UNAUTHORIZED, got %v", errCode)
	}

	errCode = AuthenticatePeer(uConn, "nonexistent-user-1234")
	if errCode == nil || errCode.Code != ErrUnauthorized {
		t.Errorf("Expected UNAUTHORIZED, got %v", errCode)
	}
}
