# NexOS Agent Protocol v1

## Purpose

This document freezes the transport, message, and caller-authorization contract between the unprivileged Spring Boot backend and the privileged `nexos-agent`.

The agent is a local privileged boundary. It is not a generic command executor and does not expose an HTTP or TCP API.

## Transport

- Transport: Unix domain stream socket (`AF_UNIX`, `SOCK_STREAM`).
- Production RPC socket: `/run/nexos-agent.sock`.
- Production permissions: `0660`, owned by `root:nexos-agent-clients`.
- The agent must never listen on TCP.
- One RPC connection carries one request followed by one response.
- The peer should close its write side after sending the request. The agent also enforces a read timeout.
- RPC messages are UTF-8 JSON objects.

### Terminal streaming transport

Interactive terminal I/O is intentionally **not** carried over the one-request/one-response RPC connection above. A PTY is a long-lived byte stream, so multiplexing it into the frozen RPC envelope would weaken message-boundary validation and complicate the existing privileged-action audit contract.

Stage 5 therefore uses a dedicated local Unix stream socket for terminal sessions:

- Terminal socket: `/run/nexos-terminal.sock`.
- The socket is Unix-only and must never bind TCP.
- Filesystem permissions and `SO_PEERCRED` must restrict the caller to the trusted `nexos-backend` Unix identity.
- The terminal connection begins with a strict JSON `open` frame, then switches to a framed terminal stream for the lifetime of that session.
- The backend remains responsible for browser authentication, the short-lived single-use WebSocket ticket, and application RBAC. The agent independently verifies the trusted OS peer and the authenticated `userId`/`role` carried in the open frame.
- Terminal input/output bytes are session-scoped; they are never interpreted as agent RPC requests or shell command strings.
- Session close is explicit and also occurs when the terminal stream disconnects, the PTY exits, or the agent's session limits/idle deadline are reached.

The dedicated socket is a transport separation, not a second privilege boundary: all terminal authorization, resource limits, audit requirements, and non-root shell restrictions remain mandatory.

## Request

```json
{
  "version": "v1",
  "requestId": "req-123",
  "userId": "admin",
  "role": "Admin",
  "action": "ping",
  "payload": {}
}
```

Fields:

| Field | Type | Required | Limit / rule |
|---|---|---:|---|
| `version` | string | yes | Must be exactly `v1` |
| `requestId` | string | yes | 1–128 characters |
| `userId` | string | yes for authenticated RPC | 1–128 characters; supplied by the authenticated backend |
| `role` | string | no for non-privileged operations; required by privileged handlers | At most 64 characters; must match a defined NexOS role when an operation requires RBAC |
| `action` | string | yes | 1–128 characters; must be an explicitly registered action |
| `payload` | object | no | JSON object; request size bounded to 64 KiB |

Unknown top-level fields are rejected. A request must contain exactly one JSON object; trailing JSON values are rejected.

`payload` is treated as `{}` when omitted or `null` for operations that accept an empty payload. Individual operations must apply their own strict schema and range/allow-list validation before execution.

## Caller identity and RBAC boundary

The Spring Boot backend authenticates the user and propagates the authenticated `userId` and, where required, the user's role to the agent.

The agent treats these fields as authorization inputs, not as permission to execute arbitrary operations. Socket filesystem permissions provide the transport boundary; the application role policy provides defense-in-depth at the RPC boundary.

Defined application roles are:

| Role | Intended application permissions |
|---|---|
| `Admin` | Full management access, including privileged system operations |
| `Operator` | App/container and file management plus monitoring; no user management or system reboot by default |
| `Viewer` | Read-only dashboard, monitoring and file browsing |

These roles mirror the application RBAC model.

Authorization rules:

1. Every request must have a valid caller identity before an action handler can execute.
2. `ping` is non-privileged and requires only a valid caller identity.
3. Privileged actions must define an explicit allowed-role set before implementation.
4. A missing, malformed, or disallowed role must fail closed with `UNAUTHORIZED` or `FORBIDDEN` as appropriate.
5. The agent must never infer elevated privileges from `userId`, action names, request ordering, or frontend state.
6. The backend remains responsible for user authentication and application-level authorization; the agent is an independent defense-in-depth boundary.
7. Resource-level authorization must be defined by the individual handler where a request targets a specific resource.
8. Terminal sessions are privileged operations and must independently enforce the Admin-only v1 policy plus trusted OS peer verification before a PTY is spawned.

No privileged action is authorized merely because its name appears in the protocol registry.

## Response

Success:

```json
{
  "version": "v1",
  "requestId": "req-123",
  "ok": true,
  "data": {
    "pong": true
  }
}
```

Failure:

```json
{
  "version": "v1",
  "requestId": "req-123",
  "ok": false,
  "error": {
    "code": "INVALID_REQUEST",
    "message": "request must contain exactly one JSON object"
  }
}
```

Rules:

- `version` is always `v1` in a response generated by this implementation.
- `requestId` is echoed when it can be safely recovered from the request.
- `ok` is always present.
- `data` is present only for successful responses that return data.
- `error` is present only when `ok` is `false`.
- Error codes are stable machine-readable identifiers; messages are human-readable and must not be treated as API identifiers.

## v1 error codes

| Code | Meaning |
|---|---|
| `INVALID_JSON` | Request is not one valid JSON object or contains an unknown field. |
| `INVALID_REQUEST` | Request envelope fails protocol validation. |
| `INVALID_PAYLOAD` | Operation payload is not a valid object or fails operation-specific validation. |
| `NOT_IMPLEMENTED` | Action is known to the protocol roadmap but is not implemented by the running agent. |
| `UNAUTHORIZED` | Caller identity or required authorization context is missing or invalid. |
| `FORBIDDEN` | Caller is authenticated but the action/resource is not allowed for that caller's role. |
| `NOT_FOUND` | Requested agent resource/session does not exist. Reserved for future handlers. |
| `CONFLICT` | Requested operation conflicts with current system state. Reserved for future handlers. |
| `OPERATION_FAILED` | A validated operation could not be completed. Reserved for privileged handlers. |
| `TIMEOUT` | An operation exceeded its defined execution deadline. Reserved for privileged handlers. |
| `INTERNAL_ERROR` | Unexpected agent-side failure. Internal details must not be exposed to the caller. |

## v1 action registry

Only actions explicitly registered by the agent may execute.

### Implemented in Stage 1

| Action | Payload | Result |
|---|---|---|
| `ping` | `{}` | `{ "pong": true }` |

### Privileged actions

`mount` is implemented as a narrowly constrained Stage 4 action. It is Admin-only, requires the trusted OS peer identity, accepts only a USB persistent device path, an allow-listed filesystem type, and a derived mount name, and always mounts read-only.

Mount payload:

```json
{
  "device": "/dev/disk/by-id/usb-<persistent-id>-part1",
  "mountName": "usb-test",
  "filesystem": "vfat"
}
```

The agent accepts only `/dev/disk/by-id/usb-...` device paths, resolves the path and verifies the resulting block device is USB-backed, allows only `ext4`, `vfat`, `exfat`, or `ntfs3`, derives the target under `/DATA/nexos-mounts/<mountName>`, and invokes `/usr/bin/mount -r -t <filesystem> <device> <target>`. Mount execution is bounded by a 15-second deadline. Read-write mounts, arbitrary mount options, arbitrary mount points, and non-USB devices are rejected.

Other names remain protocol reservations, not permission grants. They must not be implemented until their individual schemas, authorization rules, audit events, and tests are complete.

- `mount`
- `terminal.open`
- `system.reboot`
- `system.shutdown`
- `network.interface`
- `package.install`
- `service.restart`
- `unmount`
- `pool.create`

The external architecture maps these operations to versioned routes such as `/v1/system/reboot`; the socket protocol uses the `action` identifier without duplicating the `/v1/` route prefix.

For Stage 5, `terminal.open` remains a protocol reservation. It must not be registered in the ordinary RPC `ActionRegistry`; the interactive session uses the dedicated terminal streaming transport described above.

## Security invariants

1. No arbitrary command execution API exists.
2. No shell command string is accepted by the protocol.
3. Unknown actions are rejected before any privileged operation.
4. Unknown request fields are rejected.
5. Request size is bounded.
6. Request, response, and operation-specific fields are bounded.
7. Caller identity is validated before an action handler can execute.
8. Privileged operations require an explicit authorization policy.
9. Privileged operations must use direct syscalls/libraries where practical; unavoidable subprocesses must use fixed executable paths and argument arrays, never `sh -c`.
10. Every privileged action must produce an audit event.
11. The agent is reachable only through local Unix sockets.
12. Protocol and authorization failures are fail-closed: invalid input never falls through to a privileged handler.
13. Terminal sessions must never spawn a root shell by default.
14. Terminal input is data sent to the already-authorized PTY; it is never concatenated into a command string or passed to a shell parser by the agent.
15. Terminal sessions are subject to per-user concurrency and idle-time limits before and after PTY creation.

## Compatibility policy

`v1` is the protocol version in the envelope. Changes that alter field meaning, remove required fields, change error semantics, or break existing clients require a new protocol version rather than silently changing `v1` behavior.

Adding a new action does not by itself require a new protocol version, provided the existing envelope and error contract remain compatible.
