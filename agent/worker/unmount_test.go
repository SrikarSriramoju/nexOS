package worker

import (
	"context"
	"os"
	"os/exec"
	"path/filepath"
	"syscall"
	"testing"
)

func setupUnmountDevice(t *testing.T) (string, string) {
	t.Helper()
	oldEval, oldStat := evalSymlinks, osStat
	oldBase, oldInfo := mountBaseDir, mountinfoPath
	t.Cleanup(func() { evalSymlinks = oldEval; osStat = oldStat; mountBaseDir = oldBase; mountinfoPath = oldInfo })
	evalSymlinks = func(path string) (string, error) {
		if path == "/dev/disk/by-id/usb-test" {
			return "/dev/sda1", nil
		}
		if path == "/sys/dev/block/8:1" {
			return "/sys/devices/usb/sda1", nil
		}
		return "", os.ErrNotExist
	}
	st := syscall.Stat_t{Rdev: (8 << 8) | 1}
	osStat = func(name string) (os.FileInfo, error) {
		if name == "/dev/sda1" {
			return mockFileInfo{mode: os.ModeDevice, sys: &st}, nil
		}
		return nil, os.ErrNotExist
	}
	base, _ := os.MkdirTemp("", "nexos-unmount-test")
	t.Cleanup(func() { os.RemoveAll(base) })
	info, _ := os.CreateTemp("", "mountinfo")
	t.Cleanup(func() { os.Remove(info.Name()) })
	mountBaseDir = base
	mountinfoPath = info.Name()
	return base, info.Name()
}

func TestPerformUnmountRejectsMissingMount(t *testing.T) {
	base, _ := setupUnmountDevice(t)
	_, ec := PerformUnmount(UnmountRequest{Device: "/dev/disk/by-id/usb-test", MountName: "usb1", FileSystem: "vfat"})
	if ec == nil || ec.Code != ErrNotFound {
		t.Fatalf("error=%v, want NOT_FOUND", ec)
	}
	_ = base
}

func TestPerformUnmountSuccessUsesFixedTarget(t *testing.T) {
	base, infoPath := setupUnmountDevice(t)
	target := filepath.Join(base, "usb1")
	if err := os.Mkdir(target, 0755); err != nil {
		t.Fatal(err)
	}
	info, err := os.OpenFile(infoPath, os.O_WRONLY|os.O_TRUNC, 0600)
	if err != nil {
		t.Fatal(err)
	}
	_, _ = info.WriteString("36 35 8:1 / " + target + " ro,relatime - vfat /dev/sda1 ro\n")
	info.Close()
	oldExec := unmountExecCommand
	t.Cleanup(func() { unmountExecCommand = oldExec })
	unmountExecCommand = func(ctx context.Context, name string, args ...string) *exec.Cmd {
		if name != "/usr/bin/umount" || len(args) != 1 || args[0] != target {
			t.Fatalf("unexpected command %q %#v", name, args)
		}
		f, _ := os.OpenFile(infoPath, os.O_WRONLY|os.O_TRUNC, 0600)
		f.Close()
		return exec.Command("true")
	}
	res, ec := PerformUnmount(UnmountRequest{Device: "/dev/disk/by-id/usb-test", MountName: "usb1", FileSystem: "vfat"})
	if ec != nil {
		t.Fatalf("error=%v", ec)
	}
	if res == nil || res.Mounted {
		t.Fatalf("result=%#v, want unmounted", res)
	}
	if _, err := os.Stat(target); !os.IsNotExist(err) {
		t.Fatalf("mount target still exists after successful unmount: err=%v", err)
	}
}

func TestPerformUnmountReportsTargetCleanupFailure(t *testing.T) {
	base, infoPath := setupUnmountDevice(t)
	target := filepath.Join(base, "usb1")
	if err := os.Mkdir(target, 0755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(target, "leftover"), []byte("data"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(infoPath, []byte("36 35 8:1 / "+target+" ro,relatime - vfat /dev/sda1 ro\n"), 0600); err != nil {
		t.Fatal(err)
	}
	oldExec := unmountExecCommand
	t.Cleanup(func() { unmountExecCommand = oldExec })
	unmountExecCommand = func(ctx context.Context, name string, args ...string) *exec.Cmd {
		if err := os.WriteFile(infoPath, nil, 0600); err != nil {
			t.Fatalf("clear mountinfo: %v", err)
		}
		return exec.Command("true")
	}

	_, ec := PerformUnmount(UnmountRequest{Device: "/dev/disk/by-id/usb-test", MountName: "usb1", FileSystem: "vfat"})
	if ec == nil || ec.Code != ErrInternalError {
		t.Fatalf("error=%v, want INTERNAL_ERROR", ec)
	}
	if _, err := os.Stat(target); err != nil {
		t.Fatalf("target should remain when cleanup fails: %v", err)
	}
}

func TestPerformUnmountRejectsSymlinkTarget(t *testing.T) {
	base, _ := setupUnmountDevice(t)
	real := filepath.Join(base, "real")
	if err := os.Mkdir(real, 0755); err != nil {
		t.Fatal(err)
	}
	if err := os.Symlink(real, filepath.Join(base, "usb1")); err != nil {
		t.Fatal(err)
	}
	_, ec := PerformUnmount(UnmountRequest{Device: "/dev/disk/by-id/usb-test", MountName: "usb1", FileSystem: "vfat"})
	if ec == nil || ec.Code != ErrForbidden {
		t.Fatalf("error=%v, want FORBIDDEN", ec)
	}
}
