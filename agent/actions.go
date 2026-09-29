package main

import (
    "bytes"
    "context"
    "encoding/json"
    "io"
    "os/exec"
    "strings"
    "unicode"
)

type ActionHandler func(ctx context.Context, request Request) (map[string]any, error)

type ActionRegistry struct { handlers map[string]ActionHandler }

func NewActionRegistry() *ActionRegistry {
    return NewActionRegistryWithDependencies(execCommandRunner{}, newMountWorkerClient(), newNetworkWorkerClient())
}

func NewActionRegistryWithRunner(runner commandRunner) *ActionRegistry {
    return NewActionRegistryWithDependencies(runner, newMountWorkerClient(), newNetworkWorkerClient())
}

func NewActionRegistryWithDependencies(runner commandRunner, mountClient mountWorkerClient, networkClients ...networkWorkerClient) *ActionRegistry {
    var networkClient networkWorkerClient
    if len(networkClients) > 0 { networkClient = networkClients[0] }
    if networkClient == nil { networkClient = newNetworkWorkerClient() }
    return &ActionRegistry{handlers: map[string]ActionHandler{
        actionPing: handlePing,
        actionServiceRestart: handleServiceRestart(runner),
        actionMount: handleMount(mountClient),
        actionUnmount: handleUnmount(mountClient),
        actionSystemReboot: handleSystemPower(runner, "reboot"),
        actionSystemShutdown: handleSystemPower(runner, "poweroff"),
        actionNetworkConfigure: handleNetworkConfigure(networkClient),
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

type unmountPayload struct { Device string `json:"device"`; MountName string `json:"mountName"`; Filesystem string `json:"filesystem"` }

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

func handleMount(client mountWorkerClient) ActionHandler {
    return func(ctx context.Context, request Request) (map[string]any, error) {
        payload, err := decodeMountPayload(request.Payload)
        if err != nil {
            return nil, err
        }
        return client.Mount(ctx, mountWorkerRequest{
            Version: mountWorkerProtocolVersion,
            RequestID: request.RequestID,
            Action: mountWorkerActionMount,
            Device: payload.Device,
            MountName: payload.MountName,
            FileSystem: payload.Filesystem,
        })
    }
}

type actionError struct { code string; message string }
func (e *actionError) Error() string { return e.message }
func buildServiceRestartCommand(service string) (string, []string) { return systemctlPath, []string{"restart", service} }
const systemctlPath = "/usr/bin/systemctl"

func decodeUnmountPayload(raw json.RawMessage) (unmountPayload, error) {
 trimmed:=bytes.TrimSpace(raw); if len(trimmed)==0||bytes.Equal(trimmed,[]byte("null")) { return unmountPayload{},&actionError{code:errInvalidPayload,message:"payload must be a JSON object"} }
 decoder:=json.NewDecoder(bytes.NewReader(trimmed)); decoder.DisallowUnknownFields(); var p unmountPayload
 if err:=decoder.Decode(&p);err!=nil{return p,&actionError{code:errInvalidPayload,message:"payload must contain only device, mountName and filesystem"}}
 var extra any; if err:=decoder.Decode(&extra);err!=io.EOF{return p,&actionError{code:errInvalidPayload,message:"payload must contain exactly one JSON object"}}
 if p.Device==""||len(p.Device)>maxDevicePathLength||!strings.HasPrefix(p.Device,"/dev/disk/by-id/usb-"){return p,&actionError{code:errForbidden,message:"device must be a USB persistent device path"}}
 if !validMountName(p.MountName){return p,&actionError{code:errInvalidPayload,message:"mountName is invalid"}}
 if _,ok:=allowedMountFilesystems[p.Filesystem];!ok{return p,&actionError{code:errForbidden,message:"filesystem is not allowed"}}
 return p,nil
}
func handleUnmount(client mountWorkerClient) ActionHandler {
 return func(ctx context.Context, request Request)(map[string]any,error){
  p,err:=decodeUnmountPayload(request.Payload);if err!=nil{return nil,err}
  return client.Unmount(ctx,mountWorkerRequest{Version:mountWorkerProtocolVersion,RequestID:request.RequestID,Action:mountWorkerActionUnmount,Device:p.Device,MountName:p.MountName,FileSystem:p.Filesystem})
 }
}


type networkConfigurePayload struct {
	Interface string `json:"interface"`
	Method string `json:"method"`
	Address string `json:"address,omitempty"`
	Gateway string `json:"gateway,omitempty"`
	Up *bool `json:"up,omitempty"`
}

func decodeNetworkConfigurePayload(raw json.RawMessage) (networkConfigurePayload, error) {
	trimmed := bytes.TrimSpace(raw)
	if len(trimmed) == 0 || bytes.Equal(trimmed, []byte("null")) { return networkConfigurePayload{}, &actionError{code: errInvalidPayload, message: "payload must be a JSON object"} }
	decoder := json.NewDecoder(bytes.NewReader(trimmed)); decoder.DisallowUnknownFields()
	var p networkConfigurePayload
	if err := decoder.Decode(&p); err != nil { return p, &actionError{code: errInvalidPayload, message: "invalid network configuration payload"} }
	var extra any; if err := decoder.Decode(&extra); err != io.EOF { return p, &actionError{code: errInvalidPayload, message: "payload must contain exactly one JSON object"} }
	if p.Interface == "" || len(p.Interface) > 15 || p.Interface == "." || p.Interface == ".." { return p, &actionError{code: errInvalidPayload, message: "interface is required and must be a valid Linux interface name"} }
	for i := 0; i < len(p.Interface); i++ { c := p.Interface[i]; if !((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-') { return p, &actionError{code: errInvalidPayload, message: "interface contains invalid characters"} } }
	if p.Method != "static" && p.Method != "dhcp" && p.Method != "manual" { return p, &actionError{code: errForbidden, message: "network method is not allowed"} }
	if p.Method == "static" && p.Address == "" { return p, &actionError{code: errInvalidPayload, message: "address is required for static configuration"} }
	if p.Method != "static" && (p.Address != "" || p.Gateway != "") { return p, &actionError{code: errInvalidPayload, message: "address and gateway are only valid for static configuration"} }
	if p.Method == "manual" && p.Up == nil { return p, &actionError{code: errInvalidPayload, message: "up is required for manual configuration"} }
	return p, nil
}

func handleNetworkConfigure(client networkWorkerClient) ActionHandler {
	return func(ctx context.Context, request Request) (map[string]any, error) {
		p, err := decodeNetworkConfigurePayload(request.Payload); if err != nil { return nil, err }
		return client.Configure(ctx, networkWorkerRequest{Version: networkWorkerProtocolVersion, RequestID: request.RequestID, Action: networkWorkerActionConfigure, Interface: p.Interface, Method: p.Method, Address: p.Address, Gateway: p.Gateway, Up: p.Up})
	}
}


const systemPowerCommand = "/usr/bin/systemctl"

func validateSystemPowerPayload(raw json.RawMessage) error {
    trimmed := bytes.TrimSpace(raw)
    if len(trimmed) == 0 || bytes.Equal(trimmed, []byte("null")) {
        return &actionError{code: errInvalidPayload, message: "power operation payload must be an empty JSON object"}
    }
    if bytes.Equal(trimmed, []byte("{}")) {
        return nil
    }
    decoder := json.NewDecoder(bytes.NewReader(trimmed))
    decoder.DisallowUnknownFields()
    var payload map[string]any
    if err := decoder.Decode(&payload); err != nil {
        return &actionError{code: errInvalidPayload, message: "power operation payload must be an empty JSON object"}
    }
    var extra any
    if err := decoder.Decode(&extra); err != io.EOF {
        return &actionError{code: errInvalidPayload, message: "power operation payload must contain exactly one JSON object"}
    }
    if len(payload) != 0 {
        return &actionError{code: errInvalidPayload, message: "power operation does not accept payload fields"}
    }
    return nil
}

func handleSystemPower(runner commandRunner, operation string) ActionHandler {
    return func(ctx context.Context, request Request) (map[string]any, error) {
        if err := validateSystemPowerPayload(request.Payload); err != nil {
            return nil, err
        }
        if err := runner.Run(ctx, systemPowerCommand, operation); err != nil {
            if ctx.Err() != nil {
                return nil, &actionError{code: errTimeout, message: "system power operation timed out"}
            }
            return nil, &actionError{code: errOperationFailed, message: "system power operation failed"}
        }
        return map[string]any{"operation": operation, "accepted": true}, nil
    }
}
