package main

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"os/exec"
)

type ActionHandler func(ctx context.Context, request Request) (map[string]any, error)

type ActionRegistry struct {
	handlers map[string]ActionHandler
}

func NewActionRegistry() *ActionRegistry {
	return NewActionRegistryWithRunner(execCommandRunner{})
}

func NewActionRegistryWithRunner(runner commandRunner) *ActionRegistry {
	return &ActionRegistry{handlers: map[string]ActionHandler{
		actionPing:           handlePing,
		actionServiceRestart: handleServiceRestart(runner),
	}}
}

func (r *ActionRegistry) Handler(action string) (ActionHandler, bool) {
	handler, ok := r.handlers[action]
	return handler, ok
}

func handlePing(ctx context.Context, request Request) (map[string]any, error) {
	return map[string]any{"pong": true}, nil
}

type serviceRestartPayload struct {
	Service string `json:"service"`
}

var allowedServices = map[string]struct{}{
	"nexos-agent-test.service": {},
}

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
	if payload.Service == "" {
		return "", &actionError{code: errInvalidPayload, message: "service is required"}
	}
	if _, ok := allowedServices[payload.Service]; !ok {
		return "", &actionError{code: errForbidden, message: "service is not allowed"}
	}
	return payload.Service, nil
}

type commandRunner interface {
	Run(ctx context.Context, name string, args ...string) error
}

type execCommandRunner struct{}

func (execCommandRunner) Run(ctx context.Context, name string, args ...string) error {
	return exec.CommandContext(ctx, name, args...).Run()
}

func handleServiceRestart(runner commandRunner) ActionHandler {
	return func(ctx context.Context, request Request) (map[string]any, error) {
		service, err := decodeServiceRestartPayload(request.Payload)
		if err != nil {
			return nil, err
		}
		command, args := buildServiceRestartCommand(service)
		if err := runner.Run(ctx, command, args...); err != nil {
			if ctx.Err() != nil {
				return nil, &actionError{code: errTimeout, message: "service restart timed out"}
			}
			return nil, &actionError{code: errOperationFailed, message: "service restart failed"}
		}
		return map[string]any{"service": service, "restarted": true}, nil
	}
}

type actionError struct {
	code    string
	message string
}

func (e *actionError) Error() string { return e.message }

func buildServiceRestartCommand(service string) (string, []string) {
	return systemctlPath, []string{"restart", service}
}

const systemctlPath = "/usr/bin/systemctl"
