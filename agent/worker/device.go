package worker

import (
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"syscall"
)

var sysfsBlockDir = "/sys/dev/block"
var osStat = os.Stat
var evalSymlinks = filepath.EvalSymlinks

func ResolveAndVerifyUSB(persistentPath string) (string, *ErrorCode) {
	resolved, err := evalSymlinks(persistentPath)
	if err != nil {
		return "", NewErrorCode(ErrNotFound, "failed to resolve persistent device path")
	}

	info, err := osStat(resolved)
	if err != nil {
		return "", NewErrorCode(ErrNotFound, "failed to stat resolved device")
	}

	if info.Mode()&os.ModeDevice == 0 || info.Mode()&os.ModeCharDevice != 0 {
		return "", NewErrorCode(ErrForbidden, "resolved path is not a block device")
	}

	sys, ok := info.Sys().(*syscall.Stat_t)
	if !ok {
		return "", NewErrorCode(ErrInternalError, "failed to read device stat_t")
	}

	// Linux dev_t major/minor extraction
	rdev := uint64(sys.Rdev)
	major := (rdev >> 8) & 0xfff
	major |= (rdev >> 32) & 0xfffff000
	minor := rdev & 0xff
	minor |= (rdev >> 12) & 0xffffff00

	sysfsPath := filepath.Join(sysfsBlockDir, fmt.Sprintf("%d:%d", major, minor))
	realSysfs, err := evalSymlinks(sysfsPath)
	if err != nil {
		return "", NewErrorCode(ErrForbidden, "device not found in sysfs")
	}

	if !strings.Contains(realSysfs, "/usb") {
		return "", NewErrorCode(ErrForbidden, "device is not a USB block device")
	}

	return resolved, nil
}
