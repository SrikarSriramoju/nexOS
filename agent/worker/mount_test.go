package worker

import (
	"context"
	"os"
	"os/exec"
	"path/filepath"
	"syscall"
	"testing"
)

func TestPerformMount(t *testing.T) {
	// Mock device resolution
	oldEval := evalSymlinks
	oldStat := osStat
	defer func() {
		evalSymlinks = oldEval
		osStat = oldStat
	}()

	evalSymlinks = func(path string) (string, error) {
		if path == "/dev/disk/by-id/usb-test" {
			return "/dev/sda1", nil
		}
		if path == "/sys/dev/block/8:1" {
			return "/sys/devices/pci0000/usb/sda1", nil
		}
		return "", os.ErrNotExist
	}

	syscallStat := syscall.Stat_t{Rdev: (8 << 8) | 1}

	osStat = func(name string) (os.FileInfo, error) {
		if name == "/dev/sda1" {
			return mockFileInfo{mode: os.ModeDevice, sys: &syscallStat}, nil
		}
		return nil, os.ErrNotExist
	}

	// Make a temporary dir for mountBaseDir
	tmpBase, err := os.MkdirTemp("", "nexos-mount-test")
	if err != nil {
		t.Fatal(err)
	}
	defer os.RemoveAll(tmpBase)

	oldMountBaseDir := mountBaseDir
	mountBaseDir = tmpBase
	defer func() { mountBaseDir = oldMountBaseDir }()

	// Create a dummy mountinfo file
	tmpMountinfo, err := os.CreateTemp("", "mountinfo")
	if err != nil {
		t.Fatal(err)
	}
	defer os.Remove(tmpMountinfo.Name())

	oldMountinfoPath := mountinfoPath
	mountinfoPath = tmpMountinfo.Name()
	defer func() { mountinfoPath = oldMountinfoPath }()

	// 1. Success case
	t.Run("success", func(t *testing.T) {
		tmpMountinfo.Truncate(0)
		tmpMountinfo.Seek(0, 0)

		oldExec := execCommand
		execCommand = func(ctx context.Context, name string, args ...string) *exec.Cmd {
			// Write to our dummy mountinfo to simulate success
			content := "36 35 8:1 / " + filepath.Join(tmpBase, "usb1") + " ro,relatime - vfat /dev/sda1 ro,uid=0\n"
			tmpMountinfo.WriteString(content)

			// Return a dummy successful command. In go tests we often run a helper.
			return exec.Command("true")
		}
		defer func() { execCommand = oldExec }()

		req := MountRequest{
			Device:     "/dev/disk/by-id/usb-test",
			MountName:  "usb1",
			FileSystem: "vfat",
		}

		res, ec := PerformMount(req)
		if ec != nil {
			t.Fatalf("expected success, got %v", ec)
		}
		if res.MountPoint != filepath.Join(tmpBase, "usb1") {
			t.Errorf("wrong mount point: %s", res.MountPoint)
		}
		if !res.Mounted || !res.ReadOnly {
			t.Errorf("expected mounted and readonly, got mounted=%v ro=%v", res.Mounted, res.ReadOnly)
		}
	})

	// 2. Target already mounted
	t.Run("already mounted", func(t *testing.T) {
		tmpMountinfo.Truncate(0)
		tmpMountinfo.Seek(0, 0)
		tmpMountinfo.WriteString("36 35 8:1 / " + filepath.Join(tmpBase, "usb2") + " rw,relatime - vfat /dev/sda1 rw,uid=0\n")

		req := MountRequest{
			Device:     "/dev/disk/by-id/usb-test",
			MountName:  "usb2",
			FileSystem: "vfat",
		}

		res, ec := PerformMount(req)
		if ec == nil {
			t.Fatalf("expected error, got success: %v", res)
		}
		if ec.Code != ErrForbidden {
			t.Errorf("expected FORBIDDEN, got %s", ec.Code)
		}
	})

	t.Run("verification failure rolls back", func(t *testing.T) {
		cases := []struct {
			name            string
			mountinfo       string
			verificationErr bool
		}{
			{name: "missing", verificationErr: true},
			{name: "not-read-only", mountinfo: "36 35 8:1 / " + filepath.Join(tmpBase, "usb-not-read-only") + " rw,relatime - vfat /dev/sda1 rw\n"},
		}

		for _, tc := range cases {
			tc := tc
			t.Run(tc.name, func(t *testing.T) {
				oldExec := execCommand
				oldRollback := unmountExecCommand
				oldInfoPath := mountinfoPath
				defer func() {
					execCommand = oldExec
					unmountExecCommand = oldRollback
					mountinfoPath = oldInfoPath
				}()

				if tc.verificationErr {
					mountinfoPath = filepath.Join(tmpBase, "missing-mountinfo")
				} else {
					mountinfoPath = tmpMountinfo.Name()
					tmpMountinfo.Truncate(0)
					tmpMountinfo.Seek(0, 0)
				}

				execCommand = func(ctx context.Context, name string, args ...string) *exec.Cmd {
					if tc.mountinfo != "" {
						tmpMountinfo.WriteString(tc.mountinfo)
					}
					return exec.Command("true")
				}
				rollbackCalled := false
				unmountExecCommand = func(ctx context.Context, name string, args ...string) *exec.Cmd {
					if name != "/usr/bin/umount" || len(args) != 1 || args[0] != filepath.Join(tmpBase, "usb-"+tc.name) {
						t.Fatalf("unexpected rollback command %q %#v", name, args)
					}
					if _, ok := ctx.Deadline(); !ok {
						t.Fatal("rollback command must have a deadline")
					}
					rollbackCalled = true
					return exec.Command("true")
				}

				_, ec := PerformMount(MountRequest{
					Device:     "/dev/disk/by-id/usb-test",
					MountName:  "usb-" + tc.name,
					FileSystem: "vfat",
				})
				if ec == nil || ec.Code != ErrInternalError {
					t.Fatalf("error=%v, want INTERNAL_ERROR", ec)
				}
				if !rollbackCalled {
					t.Fatal("expected rollback unmount")
				}
				if _, err := os.Stat(filepath.Join(tmpBase, "usb-"+tc.name)); !os.IsNotExist(err) {
					t.Fatalf("expected empty rollback target to be removed, err=%v", err)
				}
			})
		}
	})
}
