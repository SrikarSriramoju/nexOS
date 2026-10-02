package main

import (
	"context"
	"os/user"
	"testing"
)

func TestStartTerminalPTYRejectsInvalidSize(t *testing.T) {
	if _, _, err := startTerminalPTY(context.Background(), 0, 24); err == nil {
		t.Fatal("expected invalid column count to be rejected")
	}
	if _, _, err := startTerminalPTY(context.Background(), 80, terminalMaxRows+1); err == nil {
		t.Fatal("expected invalid row count to be rejected")
	}
}

func TestTerminalShellUserIsNotRoot(t *testing.T) {
	shellUser, err := user.Lookup(terminalShellUser)
	if err != nil {
		t.Skip("nexos-shell is not present in this test environment")
	}
	if shellUser.Uid == "0" || shellUser.Gid == "0" {
		t.Fatalf("nexos-shell must not use root uid/gid: uid=%s gid=%s", shellUser.Uid, shellUser.Gid)
	}
}

func TestTerminalShellCommandUsesFixedShell(t *testing.T) {
	cmd, err := terminalShellCommand(context.Background(), terminalShellUser)
	if err != nil {
		t.Skip("nexos-shell is not present in this test environment")
	}
	if cmd.Path != terminalShellPath {
		t.Fatalf("unexpected shell path: %q", cmd.Path)
	}
	if len(cmd.Args) != 2 || cmd.Args[0] != terminalShellPath || cmd.Args[1] != "--login" {
		t.Fatalf("unexpected shell args: %#v", cmd.Args)
	}
}
