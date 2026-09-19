package main

import (
	"context"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"reflect"
	"testing"
	"time"
)

type fakeCommandRunner struct {
	name string
	args []string
	err  error
}

func (f *fakeCommandRunner) Run(ctx context.Context, name string, args ...string) error {
	f.name = name
	f.args = append([]string(nil), args...)
	if f.err != nil {
		return f.err
	}
	<-ctx.Done()
	return ctx.Err()
}

func TestDecodeServiceRestartPayload(t *testing.T) {
	tests := []struct {
		name string
		raw  string
		code string
		want string
	}{
		{name: "valid", raw: `{"service":"nexos-agent-test.service"}`, want: "nexos-agent-test.service"},
		{name: "null", raw: `null`, code: errInvalidPayload},
		{name: "empty", raw: `{}`, code: errInvalidPayload},
		{name: "unknown field", raw: `{"service":"nexos-agent-test.service","command":"reboot"}`, code: errInvalidPayload},
		{name: "trailing json", raw: `{"service":"nexos-agent-test.service"}{}`, code: errInvalidPayload},
		{name: "disallowed service", raw: `{"service":"ssh.service"}`, code: errForbidden},
		{name: "shell metacharacter", raw: `{"service":"nexos-agent-test.service;reboot"}`, code: errForbidden},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			service, err := decodeServiceRestartPayload(json.RawMessage(tt.raw))
			if tt.code == "" {
				if err != nil || service != tt.want {
					t.Fatalf("decodeServiceRestartPayload() = %q, %v", service, err)
				}
				return
			}
			if err == nil {
				t.Fatal("expected payload error")
			}
			var actionErr *actionError
			if !errors.As(err, &actionErr) || actionErr.code != tt.code {
				t.Fatalf("error = %v, want code %s", err, tt.code)
			}
		})
	}
}

func TestBuildServiceRestartCommandIsFixed(t *testing.T) {
	name, args := buildServiceRestartCommand("nexos-agent-test.service")
	if name != systemctlPath {
		t.Fatalf("command = %q, want %q", name, systemctlPath)
	}
	want := []string{"restart", "nexos-agent-test.service"}
	if !reflect.DeepEqual(args, want) {
		t.Fatalf("args = %#v, want %#v", args, want)
	}
}

func TestServiceRestartUsesRunnerWithoutShell(t *testing.T) {
	runner := &fakeCommandRunner{}
	registry := NewActionRegistryWithRunner(runner)
	handler, ok := registry.Handler(actionServiceRestart)
	if !ok {
		t.Fatal("service.restart handler not registered")
	}

	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	_, err := handler(ctx, Request{Payload: json.RawMessage(`{"service":"nexos-agent-test.service"}`)})
	if err == nil {
		t.Fatal("expected canceled context to stop command")
	}
	if runner.name != systemctlPath {
		t.Fatalf("runner command = %q, want %q", runner.name, systemctlPath)
	}
	if !reflect.DeepEqual(runner.args, []string{"restart", "nexos-agent-test.service"}) {
		t.Fatalf("runner args = %#v", runner.args)
	}
}

func TestServiceRestartMapsExecutionFailure(t *testing.T) {
	runner := &fakeCommandRunner{err: errors.New("exit status 1")}
	registry := NewActionRegistryWithRunner(runner)
	handler, _ := registry.Handler(actionServiceRestart)

	_, err := handler(context.Background(), Request{Payload: json.RawMessage(`{"service":"nexos-agent-test.service"}`)})
	if err == nil {
		t.Fatal("expected execution failure")
	}
	var actionErr *actionError
	if !errors.As(err, &actionErr) || actionErr.code != errOperationFailed {
		t.Fatalf("error = %v, want %s", err, errOperationFailed)
	}
}

func TestServiceRestartMapsTimeout(t *testing.T) {
	runner := &fakeCommandRunner{}
	registry := NewActionRegistryWithRunner(runner)
	handler, _ := registry.Handler(actionServiceRestart)

	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Millisecond)
	defer cancel()
	_, err := handler(ctx, Request{Payload: json.RawMessage(`{"service":"nexos-agent-test.service"}`)})
	if err == nil {
		t.Fatal("expected timeout")
	}
	var actionErr *actionError
	if !errors.As(err, &actionErr) || actionErr.code != errTimeout {
		t.Fatalf("error = %v, want %s", err, errTimeout)
	}
}

func TestDecodeMountPayload(t *testing.T) {
	valid := `{"device":"/dev/disk/by-id/usb-Test-1","mountName":"usb-test","filesystem":"ext4"}`
	payload, err := decodeMountPayload(json.RawMessage(valid))
	if err != nil || payload.MountName != "usb-test" { t.Fatalf("decode = %#v, %v", payload, err) }
	for _, raw := range []string{
		`{"device":"/dev/sda1","mountName":"usb-test","filesystem":"ext4"}`,
		`{"device":"/dev/disk/by-id/usb-Test-1","mountName":"../escape","filesystem":"ext4"}`,
		`{"device":"/dev/disk/by-id/usb-Test-1","mountName":"usb-test","filesystem":"tmpfs"}`,
		`{"device":"/dev/disk/by-id/usb-Test-1","mountName":"usb-test","filesystem":"ext4","options":"rw"}`,
	} {
		if _, err := decodeMountPayload(json.RawMessage(raw)); err == nil { t.Fatalf("expected rejection for %s", raw) }
	}
}

func TestBuildMountCommandIsReadOnlyAndFixed(t *testing.T) {
	name, args := buildMountCommand("/dev/sdb1", "/DATA/nexos-mounts/usb-test", "ext4")
	if name != mountCommandPath { t.Fatalf("command = %q", name) }
	want := []string{"-r", "-t", "ext4", "/dev/sdb1", "/DATA/nexos-mounts/usb-test"}
	if !reflect.DeepEqual(args, want) { t.Fatalf("args = %#v, want %#v", args, want) }
}

func TestMountUsesRunnerWithoutShell(t *testing.T) {
	runner := &fakeCommandRunner{}
	registry := NewActionRegistryWithDependencies(runner, func(string) error { return nil }, func(string) (string, error) { return "/dev/sdb1", nil })
	handler, ok := registry.Handler(actionMount)
	if !ok { t.Fatal("mount handler not registered") }
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	_, err := handler(ctx, Request{Payload: json.RawMessage(`{"device":"/dev/disk/by-id/usb-Test-1","mountName":"usb-test","filesystem":"ext4"}`)})
	if err == nil || runner.name != mountCommandPath { t.Fatalf("runner command=%q err=%v", runner.name, err) }
	if !reflect.DeepEqual(runner.args, []string{"-r","-t","ext4","/dev/sdb1","/DATA/nexos-mounts/usb-test"}) { t.Fatalf("runner args=%#v", runner.args) }
}

func TestMountMapsTimeout(t *testing.T) {
	runner := &fakeCommandRunner{}
	registry := NewActionRegistryWithDependencies(runner, func(string) error { return nil }, func(string) (string, error) { return "/dev/sdb1", nil })
	handler, _ := registry.Handler(actionMount)
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Millisecond)
	defer cancel()
	_, err := handler(ctx, Request{Payload: json.RawMessage(`{"device":"/dev/disk/by-id/usb-Test-1","mountName":"usb-test","filesystem":"ext4"}`)})
	if err == nil { t.Fatal("expected timeout") }
	var actionErr *actionError
	if !errors.As(err, &actionErr) || actionErr.code != errTimeout { t.Fatalf("error = %v, want %s", err, errTimeout) }
}

func TestIsUSBBlockDevice(t *testing.T) {
	tempDir := t.TempDir()
	originalSysfs := sysfsClassBlockPath
	sysfsClassBlockPath = tempDir
	defer func() { sysfsClassBlockPath = originalSysfs }()

	// 1. Fake a whole USB disk structure
	// /sys/class/block/sda -> ../../devices/pci.../usb.../block/sda
	usbParentDir := filepath.Join(tempDir, "../devices/pci0000:00/0000:00:14.0/usb3/3-4/3-4:1.0/host0/target0:0:0/0:0:0:0/block/sda")
	// Make the canonical path and its device symlink
	if err := os.MkdirAll(usbParentDir, 0755); err != nil { t.Fatal(err) }
	
	fakeUSBBusDir := filepath.Join(tempDir, "../devices/pci0000:00/0000:00:14.0/usb3/3-4/3-4:1.0")
	if err := os.MkdirAll(fakeUSBBusDir, 0755); err != nil { t.Fatal(err) }
	
	if err := os.Symlink(fakeUSBBusDir, filepath.Join(usbParentDir, "device")); err != nil { t.Fatal(err) }
	if err := os.Symlink(usbParentDir, filepath.Join(tempDir, "sda")); err != nil { t.Fatal(err) }

	if !isUSBBlockDevice("/dev/sda") {
		t.Errorf("expected true for whole USB disk")
	}

	// 2. Fake a USB partition structure
	usbPartDir := filepath.Join(usbParentDir, "sda1")
	if err := os.MkdirAll(usbPartDir, 0755); err != nil { t.Fatal(err) }
	if err := os.Symlink(usbPartDir, filepath.Join(tempDir, "sda1")); err != nil { t.Fatal(err) }

	if !isUSBBlockDevice("/dev/sda1") {
		t.Errorf("expected true for USB partition")
	}

	// 3. Fake a non-USB (e.g. SATA) structure
	sataParentDir := filepath.Join(tempDir, "../devices/pci0000:00/0000:00:1f.2/ata1/host1/target1:0:0/1:0:0:0/block/sdb")
	if err := os.MkdirAll(sataParentDir, 0755); err != nil { t.Fatal(err) }
	
	fakeSataBusDir := filepath.Join(tempDir, "../devices/pci0000:00/0000:00:1f.2/ata1/host1/target1:0:0/1:0:0:0")
	if err := os.MkdirAll(fakeSataBusDir, 0755); err != nil { t.Fatal(err) }
	if err := os.Symlink(fakeSataBusDir, filepath.Join(sataParentDir, "device")); err != nil { t.Fatal(err) }
	if err := os.Symlink(sataParentDir, filepath.Join(tempDir, "sdb")); err != nil { t.Fatal(err) }
	
	sataPartDir := filepath.Join(sataParentDir, "sdb1")
	if err := os.MkdirAll(sataPartDir, 0755); err != nil { t.Fatal(err) }
	if err := os.Symlink(sataPartDir, filepath.Join(tempDir, "sdb1")); err != nil { t.Fatal(err) }

	if isUSBBlockDevice("/dev/sdb") {
		t.Errorf("expected false for SATA disk")
	}
	if isUSBBlockDevice("/dev/sdb1") {
		t.Errorf("expected false for SATA partition")
	}

	// 4. Fake an invalid device (no device symlink at all)
	loopDir := filepath.Join(tempDir, "../devices/virtual/block/loop0")
	if err := os.MkdirAll(loopDir, 0755); err != nil { t.Fatal(err) }
	if err := os.Symlink(loopDir, filepath.Join(tempDir, "loop0")); err != nil { t.Fatal(err) }

	if isUSBBlockDevice("/dev/loop0") {
		t.Errorf("expected false for loop device")
	}
}
