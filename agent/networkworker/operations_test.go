package networkworker

import (
	"context"
	"errors"
	"testing"
)

type recordingRunner struct {
	calls []struct {
		command string
		args    []string
	}
	err error
}

func (r *recordingRunner) Run(_ context.Context, command string, args ...string) error {
	r.calls = append(r.calls, struct {
		command string
		args    []string
	}{command: command, args: append([]string(nil), args...)})
	return r.err
}

func TestPerformManualUsesFixedCommandAndArguments(t *testing.T) {
	up := true
	runner := &recordingRunner{}
	data, err := PerformWithRunner(context.Background(), Request{Interface: "eth0", Method: "manual", Up: &up}, runner)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if !data.Configured || data.Interface != "eth0" || data.Method != "manual" {
		t.Fatalf("unexpected result: %+v", data)
	}
	if len(runner.calls) != 1 {
		t.Fatalf("expected 1 command, got %d", len(runner.calls))
	}
	if runner.calls[0].command != ipCommand {
		t.Fatalf("unexpected command: %q", runner.calls[0].command)
	}
	want := []string{"link", "set", "dev", "eth0", "up"}
	if len(runner.calls[0].args) != len(want) {
		t.Fatalf("unexpected args: %#v", runner.calls[0].args)
	}
	for i := range want {
		if runner.calls[0].args[i] != want[i] {
			t.Fatalf("arg %d: got %q want %q", i, runner.calls[0].args[i], want[i])
		}
	}
}

func TestPerformStaticUsesFixedCommandSequence(t *testing.T) {
	up := true
	runner := &recordingRunner{}
	_, err := PerformWithRunner(context.Background(), Request{Interface: "eth0", Method: "static", Address: "192.0.2.10/24", Gateway: "192.0.2.1", Up: &up}, runner)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	want := [][]string{{"addr", "replace", "192.0.2.10/24", "dev", "eth0"}, {"route", "replace", "default", "via", "192.0.2.1", "dev", "eth0"}, {"link", "set", "dev", "eth0", "up"}}
	if len(runner.calls) != len(want) {
		t.Fatalf("expected %d commands, got %d", len(want), len(runner.calls))
	}
	for i := range want {
		if runner.calls[i].command != ipCommand {
			t.Fatalf("call %d command: %q", i, runner.calls[i].command)
		}
		if len(runner.calls[i].args) != len(want[i]) {
			t.Fatalf("call %d args: %#v", i, runner.calls[i].args)
		}
		for j := range want[i] {
			if runner.calls[i].args[j] != want[i][j] {
				t.Fatalf("call %d arg %d: got %q want %q", i, j, runner.calls[i].args[j], want[i][j])
			}
		}
	}
}

func TestPerformDHCPUsesFixedCommandSequence(t *testing.T) {
	runner := &recordingRunner{}
	_, err := PerformWithRunner(context.Background(), Request{Interface: "eth0", Method: "dhcp"}, runner)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	want := []struct {
		command string
		args    []string
	}{{ipCommand, []string{"link", "set", "dev", "eth0", "up"}}, {dhcpCommand, []string{"-r", "eth0"}}, {dhcpCommand, []string{"-1", "eth0"}}}
	if len(runner.calls) != len(want) {
		t.Fatalf("expected %d commands, got %d", len(want), len(runner.calls))
	}
	for i := range want {
		if runner.calls[i].command != want[i].command {
			t.Fatalf("call %d command: %q", i, runner.calls[i].command)
		}
		if len(runner.calls[i].args) != len(want[i].args) {
			t.Fatalf("call %d args: %#v", i, runner.calls[i].args)
		}
		for j := range want[i].args {
			if runner.calls[i].args[j] != want[i].args[j] {
				t.Fatalf("call %d arg %d: got %q want %q", i, j, runner.calls[i].args[j], want[i].args[j])
			}
		}
	}
}

func TestPerformStopsAfterCommandFailure(t *testing.T) {
	runner := &recordingRunner{err: errors.New("failed")}
	_, err := PerformWithRunner(context.Background(), Request{Interface: "eth0", Method: "dhcp"}, runner)
	if err == nil || err.Error() != "OPERATION_FAILED" {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(runner.calls) != 1 {
		t.Fatalf("expected 1 command, got %d", len(runner.calls))
	}
}
