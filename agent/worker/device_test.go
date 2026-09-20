package worker

import (
	"fmt"
	"io/fs"
	"os"
	"syscall"
	"testing"
	"time"
)

type mockFileInfo struct {
	name string
	mode os.FileMode
	sys  any
}

func (m mockFileInfo) Name() string       { return m.name }
func (m mockFileInfo) Size() int64        { return 0 }
func (m mockFileInfo) Mode() os.FileMode  { return m.mode }
func (m mockFileInfo) ModTime() time.Time { return time.Time{} }
func (m mockFileInfo) IsDir() bool        { return m.mode.IsDir() }
func (m mockFileInfo) Sys() any           { return m.sys }

func TestResolveAndVerifyUSB(t *testing.T) {
	oldStat := osStat
	oldEval := evalSymlinks
	oldSysfs := sysfsBlockDir
	defer func() {
		osStat = oldStat
		evalSymlinks = oldEval
		sysfsBlockDir = oldSysfs
	}()

	evalSymlinks = func(path string) (string, error) {
		if path == "/dev/disk/by-id/usb-test" {
			return "/dev/sda1", nil
		}
		if path == "/sys/dev/block/8:1" {
			return "/sys/devices/pci0000:00/0000:00:14.0/usb1/1-1/1-1:1.0/host4/target4:0:0/4:0:0:0/block/sda/sda1", nil
		}
		if path == "/sys/dev/block/8:2" {
			return "/sys/devices/pci0000:00/0000:00:1c.0/0000:01:00.0/nvme/nvme0/nvme0n1", nil
		}
		return "", fmt.Errorf("not found: %s", path)
	}

	osStat = func(name string) (fs.FileInfo, error) {
		if name == "/dev/sda1" {
			return mockFileInfo{
				name: "sda1",
				mode: os.ModeDevice,
				sys: &syscall.Stat_t{
					Rdev: (8 << 8) | 1, // major 8, minor 1
				},
			}, nil
		}
		if name == "/dev/nvme0n1" {
			return mockFileInfo{
				name: "nvme0n1",
				mode: os.ModeDevice,
				sys: &syscall.Stat_t{
					Rdev: (8 << 8) | 2, // fake major 8, minor 2
				},
			}, nil
		}
		if name == "/dev/tty" {
			return mockFileInfo{
				name: "tty",
				mode: os.ModeDevice | os.ModeCharDevice,
				sys:  &syscall.Stat_t{},
			}, nil
		}
		if name == "/tmp/file" {
			return mockFileInfo{
				name: "file",
				mode: 0644,
				sys:  &syscall.Stat_t{},
			}, nil
		}
		return nil, os.ErrNotExist
	}

	tests := []struct {
		name       string
		path       string
		overrideEv func(string) (string, error)
		wantErr    string
	}{
		{
			name: "valid usb block device",
			path: "/dev/disk/by-id/usb-test",
		},
		{
			name:    "not found persistent path",
			path:    "/dev/disk/by-id/unknown",
			wantErr: "failed to resolve persistent device path",
		},
		{
			name:       "regular file",
			path:       "/tmp/file",
			overrideEv: func(s string) (string, error) { return "/tmp/file", nil },
			wantErr:    "resolved path is not a block device",
		},
		{
			name:       "character device",
			path:       "/dev/tty",
			overrideEv: func(s string) (string, error) { return "/dev/tty", nil },
			wantErr:    "resolved path is not a block device",
		},
		{
			name:       "not usb",
			path:       "/dev/nvme0n1",
			overrideEv: func(s string) (string, error) { return "/dev/nvme0n1", nil },
			wantErr:    "device is not a USB block device",
		},
	}

	for _, tc := range tests {
		t.Run(tc.name, func(t *testing.T) {
			if tc.overrideEv != nil {
				evalSymlinks = tc.overrideEv
			} else {
				evalSymlinks = oldEval // reset to default mock
				evalSymlinks = func(path string) (string, error) {
					if path == "/dev/disk/by-id/usb-test" {
						return "/dev/sda1", nil
					}
					if path == "/sys/dev/block/8:1" {
						return "/sys/devices/pci0000:00/0000:00:14.0/usb1/1-1/1-1:1.0/host4/target4:0:0/4:0:0:0/block/sda/sda1", nil
					}
					if path == "/sys/dev/block/8:2" {
						return "/sys/devices/pci0000:00/0000:00:1c.0/0000:01:00.0/nvme/nvme0/nvme0n1", nil
					}
					return "", fmt.Errorf("not found: %s", path)
				}
			}

			resolved, err := ResolveAndVerifyUSB(tc.path)
			if tc.wantErr != "" {
				if err == nil || err.Message != tc.wantErr {
					t.Fatalf("expected error %q, got %v", tc.wantErr, err)
				}
			} else {
				if err != nil {
					t.Fatalf("unexpected error: %v", err)
				}
				if resolved == "" {
					t.Fatalf("expected resolved path")
				}
			}
		})
	}
}
