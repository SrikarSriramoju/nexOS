package main

import (
	"context"
	"fmt"
	"os"
	"os/exec"
	"os/user"
	"strconv"
	"syscall"

	"github.com/creack/pty"
)

func startTerminalPTY(ctx context.Context, cols, rows int) (*exec.Cmd, *os.File, error) {
	if err := validateTerminalSize(cols, rows); err != nil {
		return nil, nil, err
	}

	shellUser, err := user.Lookup(terminalShellUser)
	if err != nil {
		return nil, nil, fmt.Errorf("terminal shell user is unavailable")
	}
	uid, err := strconv.ParseUint(shellUser.Uid, 10, 32)
	if err != nil || uid == 0 {
		return nil, nil, fmt.Errorf("terminal shell user has invalid uid")
	}
	gid, err := strconv.ParseUint(shellUser.Gid, 10, 32)
	if err != nil || gid == 0 {
		return nil, nil, fmt.Errorf("terminal shell user has invalid gid")
	}
	groupIDs, err := shellUser.GroupIds()
	if err != nil {
		return nil, nil, fmt.Errorf("terminal shell user groups are unavailable")
	}
	groups := make([]uint32, 0, len(groupIDs))
	for _, groupID := range groupIDs {
		parsed, parseErr := strconv.ParseUint(groupID, 10, 32)
		if parseErr != nil {
			return nil, nil, fmt.Errorf("terminal shell user has invalid supplementary gid")
		}
		groups = append(groups, uint32(parsed))
	}

	cmd, err := terminalShellCommand(ctx, terminalShellUser)
	if err != nil {
		return nil, nil, err
	}
	cmd.SysProcAttr = &syscall.SysProcAttr{
		Credential: &syscall.Credential{
			Uid:    uint32(uid),
			Gid:    uint32(gid),
			Groups: groups,
		},
		Setsid:  true,
		Setctty: true,
	}

	ptmx, err := pty.StartWithSize(cmd, &pty.Winsize{Cols: uint16(cols), Rows: uint16(rows)})
	if err != nil {
		return nil, nil, fmt.Errorf("failed to allocate terminal PTY")
	}
	return cmd, ptmx, nil
}

func resizeTerminalPTY(ptmx *os.File, cols, rows int) error {
	if ptmx == nil {
		return fmt.Errorf("terminal PTY is unavailable")
	}
	if err := validateTerminalSize(cols, rows); err != nil {
		return err
	}
	return pty.Setsize(ptmx, &pty.Winsize{Cols: uint16(cols), Rows: uint16(rows)})
}
