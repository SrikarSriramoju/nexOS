package main

import (
	"context"
	"encoding/json"
	"errors"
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
