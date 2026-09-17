package main

import (
	"context"
	"fmt"
)

type ActionHandler func(ctx context.Context, request Request) (map[string]any, error)

type ActionRegistry struct {
	handlers map[string]ActionHandler
}

func NewActionRegistry() *ActionRegistry {
	return &ActionRegistry{handlers: map[string]ActionHandler{
		actionPing:           handlePing,
		actionServiceRestart: handleServiceRestart,
	}}
}

func (r *ActionRegistry) Handler(action string) (ActionHandler, bool) {
	handler, ok := r.handlers[action]
	return handler, ok
}

func handlePing(ctx context.Context, request Request) (map[string]any, error) {
	return map[string]any{"pong": true}, nil
}

func handleServiceRestart(ctx context.Context, request Request) (map[string]any, error) {
	return nil, fmt.Errorf("service.restart handler is not implemented in Stage 2C")
}
