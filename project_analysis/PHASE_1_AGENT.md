# NexOS Agent — Phase 1 Completion Record

## Goal

Phase 1 establishes the minimal executable `nexos-agent` transport boundary without implementing privileged host operations.

## Completed

- [x] Go entrypoint in `agent/main.go`.
- [x] Unix-domain-socket listener only; no TCP listener is created.
- [x] Default socket path: `/run/nexos-agent.sock`.
- [x] Optional `--socket PATH` development override.
- [x] Socket mode initialized to `0660`.
- [x] Concurrent client handling using goroutines.
- [x] Bounded request payload (`16 KiB`).
- [x] JSON request/response envelope.
- [x] Version field with `v1` protocol validation.
- [x] Required method/path validation.
- [x] Explicit dispatch allow-list; unknown operations are rejected.
- [x] `/v1/ping` POST health operation.
- [x] JSON structured logging through `log/slog`.
- [x] SIGINT/SIGTERM graceful listener shutdown.
- [x] Stale socket cleanup on startup and shutdown.
- [x] Unit tests covering ping, rejection, version validation, required fields, and JSON shape.

## Security boundary

Phase 1 intentionally exposes only `/v1/ping`. It does not execute commands, modify networking, mount filesystems, reboot the machine, install packages, allocate PTYs, or expose a TCP port.

Production socket ownership/group setup, systemd sandboxing, privilege/capability policy, audit persistence, and privileged handlers remain later work.

## Verification

The source is dependency-free beyond Go's standard library, so it can be verified with:

```bash
cd agent
go test ./...
go build -o nexos-agent .
```

For a development smoke test, run the binary with a writable temporary socket:

```bash
./nexos-agent --socket /tmp/nexos-agent.sock
```

Then send one JSON request over the Unix socket. `/v1/ping` must return a successful `pong` response.

## Next phase

Phase 2 should formalize the request schema and dispatcher into separate packages, add strict endpoint-specific validation, define error codes, and introduce the first privileged handler only after the security architecture and deployment policy are reviewed.
