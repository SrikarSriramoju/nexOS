package main

import (
    "bytes"
    "context"
    "encoding/json"
    "fmt"
    "io"
    "os"
    "os/exec"
    "path/filepath"
    "strings"
    "syscall"
    "unicode"
)

type ActionHandler func(ctx context.Context, request Request) (map[string]any, error)

type ActionRegistry struct { handlers map[string]ActionHandler }

type mountTargetPreparer func(path string) error

type mountDeviceValidator func(string) (string, error)

func NewActionRegistry() *ActionRegistry {
    return NewActionRegistryWithDependencies(execCommandRunner{}, prepareMountTarget, validateUSBBlockDevice)
}

func NewActionRegistryWithRunner(runner commandRunner) *ActionRegistry {
    return NewActionRegistryWithDependencies(runner, prepareMountTarget, validateUSBBlockDevice)
}

func NewActionRegistryWithDependencies(runner commandRunner, prepare mountTargetPreparer, validateDevice mountDeviceValidator) *ActionRegistry {
    return &ActionRegistry{handlers: map[string]ActionHandler{
        actionPing: handlePing,
        actionServiceRestart: handleServiceRestart(runner),
        actionMount: handleMount(runner, prepare, validateDevice),
    }}
}

func (r *ActionRegistry) Handler(action string) (ActionHandler, bool) {
    handler, ok := r.handlers[action]
    return handler, ok
}

func handlePing(ctx context.Context, request Request) (map[string]any, error) {
    return map[string]any{"pong": true}, nil
}

type serviceRestartPayload struct { Service string `json:"service"` }

var allowedServices = map[string]struct{}{"nexos-agent-test.service": {}}

func decodeServiceRestartPayload(raw json.RawMessage) (string, error) {
    trimmed := bytes.TrimSpace(raw)
    if len(trimmed) == 0 || bytes.Equal(trimmed, []byte("null")) {
        return "", &actionError{code: errInvalidPayload, message: "payload must be a JSON object"}
    }
    decoder := json.NewDecoder(bytes.NewReader(trimmed))
    decoder.DisallowUnknownFields()
    var payload serviceRestartPayload
    if err := decoder.Decode(&payload); err != nil {
        return "", &actionError{code: errInvalidPayload, message: "payload must contain only the service field"}
    }
    var extra any
    if err := decoder.Decode(&extra); err != io.EOF {
        return "", &actionError{code: errInvalidPayload, message: "payload must contain exactly one JSON object"}
    }
    if payload.Service == "" { return "", &actionError{code: errInvalidPayload, message: "service is required"} }
    if _, ok := allowedServices[payload.Service]; !ok {
        return "", &actionError{code: errForbidden, message: "service is not allowed"}
    }
    return payload.Service, nil
}

type commandRunner interface { Run(ctx context.Context, name string, args ...string) error }
type execCommandRunner struct{}
func (execCommandRunner) Run(ctx context.Context, name string, args ...string) error {
    return exec.CommandContext(ctx, name, args...).Run()
}

func handleServiceRestart(runner commandRunner) ActionHandler {
    return func(ctx context.Context, request Request) (map[string]any, error) {
        service, err := decodeServiceRestartPayload(request.Payload)
        if err != nil { return nil, err }
        command, args := buildServiceRestartCommand(service)
        if err := runner.Run(ctx, command, args...); err != nil {
            if ctx.Err() != nil { return nil, &actionError{code: errTimeout, message: "service restart timed out"} }
            return nil, &actionError{code: errOperationFailed, message: "service restart failed"}
        }
        return map[string]any{"service": service, "restarted": true}, nil
    }
}

type mountPayload struct {
    Device     string `json:"device"`
    MountName  string `json:"mountName"`
    Filesystem string `json:"filesystem"`
}

const (
    mountRoot = "/DATA/nexos-mounts"
    mountCommandPath = "/usr/bin/mount"
    maxMountNameLength = 64
    maxDevicePathLength = 256
)

var allowedMountFilesystems = map[string]struct{}{
    "ext4": {}, "vfat": {}, "exfat": {}, "ntfs3": {},
}

func decodeMountPayload(raw json.RawMessage) (mountPayload, error) {
    trimmed := bytes.TrimSpace(raw)
    if len(trimmed) == 0 || bytes.Equal(trimmed, []byte("null")) {
        return mountPayload{}, &actionError{code: errInvalidPayload, message: "payload must be a JSON object"}
    }
    decoder := json.NewDecoder(bytes.NewReader(trimmed))
    decoder.DisallowUnknownFields()
    var payload mountPayload
    if err := decoder.Decode(&payload); err != nil {
        return mountPayload{}, &actionError{code: errInvalidPayload, message: "payload must contain only device, mountName and filesystem"}
    }
    var extra any
    if err := decoder.Decode(&extra); err != io.EOF {
        return mountPayload{}, &actionError{code: errInvalidPayload, message: "payload must contain exactly one JSON object"}
    }
    if err := validateMountPayload(payload); err != nil { return mountPayload{}, err }
    return payload, nil
}

func validateMountPayload(payload mountPayload) error {
    if payload.Device == "" || len(payload.Device) > maxDevicePathLength {
        return &actionError{code: errInvalidPayload, message: "device is required and must be at most 256 characters"}
    }
    if !strings.HasPrefix(payload.Device, "/dev/disk/by-id/usb-") {
        return &actionError{code: errForbidden, message: "device must be a USB persistent device path"}
    }
    if strings.ContainsAny(payload.Device, "\x00\r\n") {
        return &actionError{code: errInvalidPayload, message: "device contains forbidden characters"}
    }
    if !validMountName(payload.MountName) {
        return &actionError{code: errInvalidPayload, message: "mountName is invalid"}
    }
    if _, ok := allowedMountFilesystems[payload.Filesystem]; !ok {
        return &actionError{code: errForbidden, message: "filesystem is not allowed"}
    }
    return nil
}

func validMountName(name string) bool {
    if name == "" || len(name) > maxMountNameLength || name == "." || name == ".." { return false }
    for _, r := range name {
        if r > unicode.MaxASCII || !(unicode.IsLetter(r) || unicode.IsDigit(r) || r == '.' || r == '_' || r == '-') {
            return false
        }
    }
    return true
}

func mountTargetPath(name string) string { return filepath.Join(mountRoot, name) }

func prepareMountTarget(target string) error {
    if err := ensureMountRoot(); err != nil { return err }
    info, err := os.Lstat(target)
    if os.IsNotExist(err) {
        if err := os.Mkdir(target, 0750); err != nil { return fmt.Errorf("create mount target: %w", err) }
        return nil
    }
    if err != nil { return fmt.Errorf("inspect mount target: %w", err) }
    if info.Mode()&os.ModeSymlink != 0 { return fmt.Errorf("mount target must not be a symlink") }
    if !info.IsDir() { return fmt.Errorf("mount target must be a directory") }
    return fmt.Errorf("mount target already exists")
}

func ensureMountRoot() error {
    info, err := os.Lstat(mountRoot)
    if os.IsNotExist(err) {
        if err := os.MkdirAll(mountRoot, 0750); err != nil { return fmt.Errorf("create mount root: %w", err) }
        return nil
    }
    if err != nil { return fmt.Errorf("inspect mount root: %w", err) }
    if info.Mode()&os.ModeSymlink != 0 || !info.IsDir() { return fmt.Errorf("mount root is not a real directory") }
    return nil
}

func validateUSBBlockDevice(device string) (string, error) {
    resolved, err := filepath.EvalSymlinks(device)
    if err != nil { return "", &actionError{code: errNotFound, message: "USB device path cannot be resolved"} }
    info, err := os.Stat(resolved)
    if err != nil { return "", &actionError{code: errNotFound, message: "USB block device cannot be inspected"} }
    stat, ok := info.Sys().(*syscall.Stat_t)
    if !ok || stat.Mode&syscall.S_IFMT != syscall.S_IFBLK {
        return "", &actionError{code: errInvalidPayload, message: "device is not a block device"}
    }
    if !isUSBBlockDevice(resolved) {
        return "", &actionError{code: errForbidden, message: "resolved device is not on a USB transport"}
    }
    return resolved, nil
}

var sysfsClassBlockPath = "/sys/class/block"

func isUSBBlockDevice(resolved string) bool {
    base := filepath.Base(resolved)
    if base == "" { return false }
    sysfsPath := filepath.Join(sysfsClassBlockPath, base)
    canonical, err := filepath.EvalSymlinks(sysfsPath)
    if err != nil { return false }

    devicePath := filepath.Join(canonical, "device")
    if _, err := os.Stat(devicePath); err != nil {
        devicePath = filepath.Join(filepath.Dir(canonical), "device")
    }

    resolvedSysfs, err := filepath.EvalSymlinks(devicePath)
    if err != nil { return false }
    return strings.Contains(filepath.ToSlash(resolvedSysfs), "/usb")
}

func buildMountCommand(device, target, filesystem string) (string, []string) {
    return mountCommandPath, []string{"-r", "-t", filesystem, device, target}
}

func handleMount(runner commandRunner, prepare mountTargetPreparer, validateDevice mountDeviceValidator) ActionHandler {
    return func(ctx context.Context, request Request) (map[string]any, error) {
        payload, err := decodeMountPayload(request.Payload)
        if err != nil { return nil, err }
        resolved, err := validateDevice(payload.Device)
        if err != nil { return nil, err }
        target := mountTargetPath(payload.MountName)
        if err := prepare(target); err != nil {
            return nil, &actionError{code: errConflict, message: err.Error()}
        }
        command, args := buildMountCommand(resolved, target, payload.Filesystem)
        if err := runner.Run(ctx, command, args...); err != nil {
            _ = os.Remove(target)
            if ctx.Err() != nil { return nil, &actionError{code: errTimeout, message: "mount timed out"} }
            return nil, &actionError{code: errOperationFailed, message: "mount failed"}
        }
        return map[string]any{"device": payload.Device, "resolvedDevice": resolved, "mountPoint": target, "filesystem": payload.Filesystem, "readOnly": true, "mounted": true}, nil
    }
}

type actionError struct { code string; message string }
func (e *actionError) Error() string { return e.message }
func buildServiceRestartCommand(service string) (string, []string) { return systemctlPath, []string{"restart", service} }
const systemctlPath = "/usr/bin/systemctl"
