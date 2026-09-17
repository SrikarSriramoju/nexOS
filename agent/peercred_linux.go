//go:build linux

package main

import (
	"fmt"
	"net"
	"syscall"
)

// PeerCredentials identifies the operating-system process that connected to the
// Unix socket. It is transport identity, not the application user identity.
type PeerCredentials struct {
	PID uint32
	UID uint32
	GID uint32
}

func getPeerCredentials(conn net.Conn) (PeerCredentials, error) {
	unixConn, ok := conn.(*net.UnixConn)
	if !ok {
		return PeerCredentials{}, fmt.Errorf("connection is not a Unix socket")
	}

	raw, err := unixConn.SyscallConn()
	if err != nil {
		return PeerCredentials{}, fmt.Errorf("get socket control: %w", err)
	}

	var creds *syscall.Ucred
	var controlErr error
	err = raw.Control(func(fd uintptr) {
		creds, controlErr = syscall.GetsockoptUcred(int(fd), syscall.SOL_SOCKET, syscall.SO_PEERCRED)
	})
	if err != nil {
		return PeerCredentials{}, fmt.Errorf("access socket control: %w", err)
	}
	if controlErr != nil {
		return PeerCredentials{}, fmt.Errorf("read peer credentials: %w", controlErr)
	}
	if creds == nil {
		return PeerCredentials{}, fmt.Errorf("peer credentials unavailable")
	}

	return PeerCredentials{
		PID: uint32(creds.Pid),
		UID: creds.Uid,
		GID: creds.Gid,
	}, nil
}
