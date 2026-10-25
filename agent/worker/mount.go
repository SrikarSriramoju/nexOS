package worker

import (
	"bufio"
	"context"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"time"
)

var (
	mountBaseDir  = "/DATA/nexos-mounts"
	mountinfoPath = "/proc/self/mountinfo"
	execCommand   = exec.CommandContext
)

const mountRollbackTimeout = 5 * time.Second

type MountResult struct {
	Device         string
	ResolvedDevice string
	Filesystem     string
	MountPoint     string
	Mounted        bool
	ReadOnly       bool
}

func PerformMount(req MountRequest) (*MountResult, *ErrorCode) {
	// 1. Resolve and verify device
	resolvedDevice, ec := ResolveAndVerifyUSB(req.Device)
	if ec != nil {
		return nil, ec
	}

	// 2. Prepare target directory
	target := filepath.Join(mountBaseDir, req.MountName)

	// Ensure base dir exists
	if err := os.MkdirAll(mountBaseDir, 0755); err != nil {
		return nil, NewErrorCode(ErrInternalError, "failed to create mount base directory")
	}

	// Verify base dir is not a symlink
	baseInfo, err := os.Lstat(mountBaseDir)
	if err != nil {
		return nil, NewErrorCode(ErrInternalError, "failed to lstat mount base directory")
	}
	if baseInfo.Mode()&os.ModeSymlink != 0 {
		return nil, NewErrorCode(ErrForbidden, "mount base directory is a symlink")
	}

	// Ensure target exists and is a directory
	err = os.Mkdir(target, 0755)
	if err != nil && !os.IsExist(err) {
		return nil, NewErrorCode(ErrInternalError, "failed to create mount point")
	}

	targetInfo, err := os.Lstat(target)
	if err != nil {
		return nil, NewErrorCode(ErrInternalError, "failed to lstat mount target")
	}
	if targetInfo.Mode()&os.ModeSymlink != 0 {
		return nil, NewErrorCode(ErrForbidden, "mount target is a symlink")
	}
	if !targetInfo.IsDir() {
		return nil, NewErrorCode(ErrForbidden, "mount target is not a directory")
	}

	// 3. Check if already mounted
	mounted, _, _ := verifyMountinfo(target, resolvedDevice, req.FileSystem)
	if mounted {
		return nil, NewErrorCode(ErrForbidden, "mount point is already mounted")
	}

	// 4. Execute mount
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()

	cmd := execCommand(ctx, "/usr/bin/mount", "-r", "-t", req.FileSystem, resolvedDevice, target)
	if err := cmd.Run(); err != nil {
		if ctx.Err() == context.DeadlineExceeded {
			return nil, NewErrorCode(ErrTimeout, "mount execution timed out")
		}
		// Clean up the empty target directory on failure if safe
		os.Remove(target) // Ignore errors, as we only want to attempt removal of newly created empty dirs
		return nil, NewErrorCode(ErrInternalError, "mount execution failed")
	}

	// 5. Verify mount succeeded and is read-only
	mounted, readOnly, err := verifyMountinfo(target, resolvedDevice, req.FileSystem)
	if err != nil {
		rollbackMount(target)
		return nil, NewErrorCode(ErrInternalError, "failed to verify mount state")
	}
	if !mounted {
		rollbackMount(target)
		return nil, NewErrorCode(ErrInternalError, "mount command succeeded but mount was not found in mountinfo")
	}
	if !readOnly {
		rollbackMount(target)
		return nil, NewErrorCode(ErrInternalError, "mount succeeded but is not read-only")
	}

	return &MountResult{
		Device:         req.Device,
		ResolvedDevice: resolvedDevice,
		Filesystem:     req.FileSystem,
		MountPoint:     target,
		Mounted:        true,
		ReadOnly:       true,
	}, nil
}

func rollbackMount(target string) {
	ctx, cancel := context.WithTimeout(context.Background(), mountRollbackTimeout)
	defer cancel()

	// Keep rollback to the fixed, managed target. Any rollback failure is
	// intentionally best-effort because the mount verification error is the
	// operation's authoritative failure.
	if err := unmountExecCommand(ctx, "/usr/bin/umount", target).Run(); err != nil {
		return
	}
	// Once the rollback unmount succeeds, the fixed managed target should be
	// empty again. Remove it only after the mount is gone; a non-empty or
	// otherwise unsafe target is intentionally left in place for inspection.
	_ = os.Remove(target)
}

func verifyMountinfo(target, source, fsType string) (mounted bool, readOnly bool, err error) {
	file, err := os.Open(mountinfoPath)
	if err != nil {
		return false, false, fmt.Errorf("failed to open mountinfo: %w", err)
	}
	defer file.Close()

	scanner := bufio.NewScanner(file)
	for scanner.Scan() {
		line := scanner.Text()
		fields := strings.Split(line, " ")

		if len(fields) < 10 {
			continue
		}

		// target is field index 4
		mountPoint := fields[4]

		// Find the "-" separator
		separatorIdx := -1
		for i, f := range fields {
			if f == "-" {
				separatorIdx = i
				break
			}
		}

		if separatorIdx == -1 || separatorIdx+2 >= len(fields) {
			continue
		}

		actualFsType := fields[separatorIdx+1]
		actualSource := fields[separatorIdx+2]

		if mountPoint == target && actualSource == source {
			mounted = true

			// Also checking fsType - depending on the FS, the reported type might slightly differ,
			// but for vfat, ext4, ntfs3 it should match exactly.
			if actualFsType != fsType {
				// If there are fs aliases, this might be strict. We'll stick to exact match.
				return false, false, fmt.Errorf("fsType mismatch: expected %s got %s", fsType, actualFsType)
			}

			// mount options is field index 5
			mountOptions := strings.Split(fields[5], ",")
			for _, opt := range mountOptions {
				if opt == "ro" {
					readOnly = true
					break
				}
			}

			// super options could also have ro
			if !readOnly && separatorIdx+3 < len(fields) {
				superOptions := strings.Split(fields[separatorIdx+3], ",")
				for _, opt := range superOptions {
					if opt == "ro" {
						readOnly = true
						break
					}
				}
			}

			return mounted, readOnly, nil
		}
	}

	return false, false, scanner.Err()
}
