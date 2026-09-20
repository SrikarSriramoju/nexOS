package worker

import (
	"fmt"
	"net"
	"os/user"
	"strconv"
	"syscall"
)

// AuthenticatePeer verifies that the Unix domain socket connection comes from the allowed user.
func AuthenticatePeer(conn *net.UnixConn, allowedUser string) error {
	f, err := conn.File()
	if err != nil {
		return fmt.Errorf("failed to get connection file: %w", err)
	}
	defer f.Close()

	ucred, err := syscall.GetsockoptUcred(int(f.Fd()), syscall.SOL_SOCKET, syscall.SO_PEERCRED)
	if err != nil {
		return fmt.Errorf("failed to get SO_PEERCRED: %w", err)
	}

	u, err := user.Lookup(allowedUser)
	if err != nil {
		return fmt.Errorf("failed to lookup allowed user %s: %w", allowedUser, err)
	}

	allowedUID, err := strconv.ParseUint(u.Uid, 10, 32)
	if err != nil {
		return fmt.Errorf("failed to parse allowed UID: %w", err)
	}

	if uint32(allowedUID) != ucred.Uid {
		return fmt.Errorf("peer UID %d does not match allowed UID %d", ucred.Uid, allowedUID)
	}

	return nil
}
