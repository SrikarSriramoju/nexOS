package worker

import (
	"net"
	"os/user"
	"strconv"
	"syscall"
)

func AuthenticatePeer(conn *net.UnixConn, allowedUser string) *ErrorCode {
	raw, err := conn.SyscallConn()
	if err != nil {
		return NewErrorCode(ErrInternalError, "failed to get syscall conn")
	}

	var ucred *syscall.Ucred
	var sockErr error

	err = raw.Control(func(fd uintptr) {
		ucred, sockErr = syscall.GetsockoptUcred(int(fd), syscall.SOL_SOCKET, syscall.SO_PEERCRED)
	})
	if err != nil {
		return NewErrorCode(ErrInternalError, "failed to execute control function")
	}
	if sockErr != nil {
		return NewErrorCode(ErrInternalError, "failed to get SO_PEERCRED")
	}

	u, err := user.Lookup(allowedUser)
	if err != nil {
		return NewErrorCode(ErrUnauthorized, "failed to lookup allowed user")
	}

	allowedUID, err := strconv.ParseUint(u.Uid, 10, 32)
	if err != nil {
		return NewErrorCode(ErrInternalError, "failed to parse allowed UID")
	}

	if uint32(allowedUID) != ucred.Uid {
		return NewErrorCode(ErrUnauthorized, "peer UID does not match allowed UID")
	}

	return nil
}
