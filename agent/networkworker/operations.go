package networkworker

import (
	"context"
	"fmt"
	"os/exec"
	"time"
)

const (
	ipCommand   = "/usr/sbin/ip"
	dhcpCommand = "/sbin/dhclient"
)

type commandRunner interface {
	Run(ctx context.Context, command string, args ...string) error
}

type execCommandRunner struct{}

func (execCommandRunner) Run(ctx context.Context, command string, args ...string) error {
	return exec.CommandContext(ctx, command, args...).Run()
}

func Perform(ctx context.Context, req Request) (Data, error) {
	return PerformWithRunner(ctx, req, execCommandRunner{})
}

func PerformWithRunner(ctx context.Context, req Request, runner commandRunner) (Data, error) {
	switch req.Method {
	case "manual":
		args := []string{"link", "set", "dev", req.Interface}
		if *req.Up {
			args = append(args, "up")
		} else {
			args = append(args, "down")
		}
		if err := run(ctx, runner, ipCommand, args...); err != nil {
			return Data{}, err
		}
	case "static":
		if err := run(ctx, runner, ipCommand, "addr", "replace", req.Address, "dev", req.Interface); err != nil {
			return Data{}, err
		}
		if req.Gateway != "" {
			if err := run(ctx, runner, ipCommand, "route", "replace", "default", "via", req.Gateway, "dev", req.Interface); err != nil {
				return Data{}, err
			}
		}
		if req.Up == nil || *req.Up {
			if err := run(ctx, runner, ipCommand, "link", "set", "dev", req.Interface, "up"); err != nil {
				return Data{}, err
			}
		} else {
			if err := run(ctx, runner, ipCommand, "link", "set", "dev", req.Interface, "down"); err != nil {
				return Data{}, err
			}
		}
	case "dhcp":
		if err := run(ctx, runner, ipCommand, "link", "set", "dev", req.Interface, "up"); err != nil {
			return Data{}, err
		}
		if err := run(ctx, runner, dhcpCommand, "-r", req.Interface); err != nil {
			return Data{}, err
		}
		if err := run(ctx, runner, dhcpCommand, "-1", req.Interface); err != nil {
			return Data{}, err
		}
	default:
		return Data{}, fmt.Errorf("FORBIDDEN")
	}
	return Data{Interface: req.Interface, Method: req.Method, Configured: true}, nil
}

func run(ctx context.Context, runner commandRunner, command string, args ...string) error {
	cctx, cancel := context.WithTimeout(ctx, 20*time.Second)
	defer cancel()
	if err := runner.Run(cctx, command, args...); err != nil {
		if cctx.Err() != nil {
			return fmt.Errorf("TIMEOUT")
		}
		return fmt.Errorf("OPERATION_FAILED")
	}
	return nil
}
