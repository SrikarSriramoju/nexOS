package worker

import (
	"context"
	"os"
	"os/exec"
	"path/filepath"
	"time"
)

var unmountExecCommand = exec.CommandContext

type UnmountResult struct {
	Device         string
	ResolvedDevice string
	Filesystem     string
	MountPoint     string
	Mounted        bool
}

func PerformUnmount(req UnmountRequest) (*UnmountResult, *ErrorCode) {
	resolved, ec := ResolveAndVerifyUSB(req.Device)
	if ec != nil {
		return nil, ec
	}
	target := filepath.Join(mountBaseDir, req.MountName)
	info, err := os.Lstat(target)
	if err != nil {
		if os.IsNotExist(err) {
			return nil, NewErrorCode(ErrNotFound, "mount target does not exist")
		}
		return nil, NewErrorCode(ErrInternalError, "failed to inspect mount target")
	}
	if info.Mode()&os.ModeSymlink != 0 || !info.IsDir() {
		return nil, NewErrorCode(ErrForbidden, "mount target is invalid")
	}
	mounted, _, err := verifyMountinfo(target, resolved, req.FileSystem)
	if err != nil {
		return nil, NewErrorCode(ErrInternalError, "failed to verify mount state")
	}
	if !mounted {
		return nil, NewErrorCode(ErrNotFound, "requested USB mount is not mounted")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	if err := unmountExecCommand(ctx, "/usr/bin/umount", target).Run(); err != nil {
		if ctx.Err() == context.DeadlineExceeded {
			return nil, NewErrorCode(ErrTimeout, "unmount execution timed out")
		}
		return nil, NewErrorCode(ErrOperationFailed, "unmount execution failed")
	}
	mounted, _, err = verifyMountinfo(target, resolved, req.FileSystem)
	if err != nil {
		return nil, NewErrorCode(ErrInternalError, "failed to verify unmount state")
	}
	if mounted {
		return nil, NewErrorCode(ErrInternalError, "unmount command succeeded but mount remains")
	}
	if err := os.Remove(target); err != nil {
		return nil, NewErrorCode(ErrInternalError, "failed to remove mount target")
	}
	return &UnmountResult{Device: req.Device, ResolvedDevice: resolved, Filesystem: req.FileSystem, MountPoint: target, Mounted: false}, nil
}
