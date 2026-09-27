package main

import (
    "context"
    "testing"
)

type recordingPowerRunner struct {
    name string
    args []string
    err error
}

func (r *recordingPowerRunner) Run(ctx context.Context, name string, args ...string) error {
    r.name = name
    r.args = append([]string(nil), args...)
    return r.err
}

func TestSystemPowerUsesFixedRebootArgv(t *testing.T) {
    r := &recordingPowerRunner{}
    handler := handleSystemPower(r, "reboot")
    data, err := handler(context.Background(), Request{Payload: []byte("{}")})
    if err != nil { t.Fatal(err) }
    if r.name != "/usr/bin/systemctl" { t.Fatalf("command=%q", r.name) }
    if len(r.args) != 1 || r.args[0] != "reboot" { t.Fatalf("argv=%v", r.args) }
    if !data["accepted"].(bool) { t.Fatal("expected accepted response") }
}

func TestSystemPowerUsesFixedShutdownArgv(t *testing.T) {
    r := &recordingPowerRunner{}
    handler := handleSystemPower(r, "poweroff")
    if _, err := handler(context.Background(), Request{Payload: []byte("{}")}); err != nil { t.Fatal(err) }
    if r.name != "/usr/bin/systemctl" { t.Fatalf("command=%q", r.name) }
    if len(r.args) != 1 || r.args[0] != "poweroff" { t.Fatalf("argv=%v", r.args) }
}

func TestSystemPowerAcceptsExplicitEmptyObject(t *testing.T) {
    r := &recordingPowerRunner{}
    handler := handleSystemPower(r, "reboot")
    _, err := handler(context.Background(), Request{Payload: []byte("{}")})
    if err != nil { t.Fatal(err) }
    if r.name != "/usr/bin/systemctl" || len(r.args) != 1 || r.args[0] != "reboot" {
        t.Fatalf("unexpected command: %q %v", r.name, r.args)
    }
}

func TestSystemPowerRejectsMissingPayload(t *testing.T) {
    r := &recordingPowerRunner{}
    handler := handleSystemPower(r, "reboot")
    _, err := handler(context.Background(), Request{})
    if err == nil { t.Fatal("expected missing payload rejection") }
    actionErr, ok := err.(*actionError)
    if !ok || actionErr.code != errInvalidPayload { t.Fatalf("unexpected error: %#v", err) }
    if r.name != "" { t.Fatal("command should not execute without explicit empty object") }
}

func TestSystemPowerRejectsNullPayload(t *testing.T) {
    r := &recordingPowerRunner{}
    handler := handleSystemPower(r, "reboot")
    _, err := handler(context.Background(), Request{Payload: []byte("null")})
    if err == nil { t.Fatal("expected null payload rejection") }
    actionErr, ok := err.(*actionError)
    if !ok || actionErr.code != errInvalidPayload { t.Fatalf("unexpected error: %#v", err) }
    if r.name != "" { t.Fatal("command should not execute for null payload") }
}

func TestSystemPowerRejectsPayloadFields(t *testing.T) {
    r := &recordingPowerRunner{}
    handler := handleSystemPower(r, "reboot")
    _, err := handler(context.Background(), Request{Payload: []byte(`{"delay":10}`)})
    if err == nil { t.Fatal("expected payload rejection") }
    actionErr, ok := err.(*actionError)
    if !ok || actionErr.code != errInvalidPayload { t.Fatalf("unexpected error: %#v", err) }
    if r.name != "" { t.Fatal("command should not execute after payload rejection") }
}

func TestSystemPowerRejectsTimeout(t *testing.T) {
    ctx, cancel := context.WithCancel(context.Background())
    cancel()
    r := &recordingPowerRunner{err: context.Canceled}
    handler := handleSystemPower(r, "reboot")
    _, err := handler(ctx, Request{Payload: []byte("{}")})
    if err == nil { t.Fatal("expected timeout") }
    actionErr, ok := err.(*actionError)
    if !ok || actionErr.code != errTimeout { t.Fatalf("unexpected error: %#v", err) }
}

func TestSystemPowerRejectsRunnerFailure(t *testing.T) {
    r := &recordingPowerRunner{err: context.Canceled}
    handler := handleSystemPower(r, "reboot")
    _, err := handler(context.Background(), Request{Payload: []byte("{}")})
    if err == nil { t.Fatal("expected operation failure") }
    actionErr, ok := err.(*actionError)
    if !ok || actionErr.code != errOperationFailed { t.Fatalf("unexpected error: %#v", err) }
}
