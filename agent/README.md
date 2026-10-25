# NexOS Privileged Agent

## Phase 5 — Privileged agent

The agent provides the versioned Unix-socket RPC boundary and the narrowly
scoped privileged operations documented in `PROTOCOL.md`. Interactive PTYs use
a separate AF_UNIX stream so terminal bytes do not share ordinary RPC framing.

### Current capabilities

- Go module under `agent/`.
- Unix-domain socket listener only.
- Default socket: `/run/nexos-agent.sock`.
- Absolute socket-path validation.
- Socket mode set to `0660` after creation.
- Concurrent connection handling.
- Graceful SIGINT/SIGTERM shutdown.
- Versioned `v1` JSON request/response envelope.
- Bounded request size (`64 KiB`).
- Five-second read/write deadlines.
- Unknown JSON fields rejected.
- Exactly one JSON request object accepted per connection.
- Request validation for protocol version, request ID, action and caller ID length.
- Structured errors.
- Privileged actions are explicit, validated, audited, and delegated to
  constrained workers where required.
- Audit records are accepted only after write, sync, and close succeed. A
  completion-audit failure returns `AUDIT_FAILURE` rather than a misleading
  success; the agent never retries an operation that may already have taken
  effect.
- The terminal stream is Admin-only and starts a non-root `nexos-shell` PTY.

### Request envelope

```json
{
  "version": "v1",
  "requestId": "req-001",
  "userId": "admin",
  "action": "ping",
  "payload": {}
}
```

### Successful response

```json
{
  "version": "v1",
  "requestId": "req-001",
  "ok": true,
  "data": {
    "pong": true
  }
}
```

### Security boundary

The agent never accepts a shell command or executable path from a request. Its
interactive terminal exception is a fixed `/bin/bash --noprofile --norc -i`
child started with a fixed minimal environment and credentials for the
non-root `nexos-shell` user. It enforces bounded frames, Admin authorization,
four sessions per user, a fifteen-minute input-idle timeout, and audit events.
There is no TCP listener.

## Local development

From the repository root:

```bash
cd agent
go test ./...
go build -o nexos-agent .
```

For a safe local socket test without `/run` privileges:

```bash
./nexos-agent --socket=/tmp/nexos-agent.sock
```

The default production sockets are `/run/nexos-agent.sock` and
`/run/nexos-terminal.sock`; both are managed by systemd and restricted to the
trusted backend peer.
