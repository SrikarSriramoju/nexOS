# Stage 2C — Privileged Action Framework

## Goal

Introduce the first safe privileged-action execution framework without creating an arbitrary root shell.

## Security boundary

`service.restart` is the first privileged action. It must pass:

1. Protocol validation.
2. Application authorization (`Admin` or `Operator`).
3. Unix peer identity authorization (`SO_PEERCRED` + configured trusted UID during development).
4. Action-specific payload validation.
5. Explicit service-name allow-list validation.
6. Fixed executable and argument construction.
7. Bounded execution timeout.
8. Structured result/error mapping.
9. Audit event before/after privileged execution.

No request field may provide an arbitrary executable, shell command, shell fragment, or unrestricted argument list.

## First implementation target

Implement a reusable action dispatcher and a `service.restart` handler. The handler accepts a service name only from a compiled-in allow-list. The initial development allow-list must contain a deliberately safe test service rather than a critical host service.

The handler should invoke `systemctl` directly with a fixed executable path and fixed argument shape (`restart`, `<allowed-service>`), without `sh -c`, `bash -c`, or shell interpolation.

If the required executable path or test service is not suitable on the current development host, the operation must fail safely rather than falling back to arbitrary command execution.

## Error behavior

Use the existing stable protocol error codes. Invalid or disallowed service names return `FORBIDDEN` (or `INVALID_PAYLOAD` when the payload schema itself is malformed). Execution failures return `OPERATION_FAILED`; timeouts return `TIMEOUT`.

## Testing

Unit tests must cover:

- allowed service name
- unknown service name
- empty service name
- oversized service name
- shell metacharacters in service name
- arbitrary executable/command fields rejected by strict payload decoding
- authorization before handler execution
- command construction contains only the fixed executable and fixed arguments
- execution timeout/error mapping

Runtime verification must use a harmless development service and must not reboot, shut down, unmount storage, alter networking, or execute arbitrary commands.

## Deferred production work

The development trusted UID environment variable is temporary. Production deployment must use the planned systemd service/socket ownership and group boundary. Capabilities, systemd sandboxing, audit persistence, and Spring Boot `AgentClient` integration remain subsequent stages.
