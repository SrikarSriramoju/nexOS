# NexOS Privileged Agent

## Phase 5 — Stage 1

Stage 1 establishes the smallest possible `nexos-agent` foundation. It is intentionally limited to protocol and transport infrastructure; it does not perform privileged Linux operations.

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
- Only `ping` is implemented in Stage 1.
- All other actions return `NOT_IMPLEMENTED` rather than executing anything.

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

Stage 1 deliberately contains:

- no shell execution
- no `exec.Command`
- no reboot/shutdown
- no mount/unmount
- no network configuration
- no package installation
- no systemd control
- no PTY allocation
- no TCP listener

Those capabilities will only be introduced after the protocol, validation and testing foundation is stable.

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

The default production socket remains `/run/nexos-agent.sock` and will later be managed by systemd.
