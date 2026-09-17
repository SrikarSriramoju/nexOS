package main

import (
	"context"
	"fmt"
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

		return map[string]any{
			"service":  service,
			"restarted": true,
		}, nil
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

func formatServiceRestartError(service string, err error) error {
	return fmt.Errorf("service %q restart failed: %w", service, err)
}
