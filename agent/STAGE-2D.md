# Stage 2D — systemd Privileged Service Boundary

## Goal

Package `nexos-agent` as a root-owned systemd service and establish the host-level Unix-socket boundary used by the future unprivileged Spring Boot backend.

## Boundary

```text
Spring Boot (unprivileged)
        |
        | AF_UNIX
        v
/run/nexos-agent.sock
  root:nexos-agent-clients
        |
        v
nexos-agent.service (root)
        |
        v
Linux privileged APIs
```

The socket is local-only. There is no TCP listener and no network-facing agent endpoint.

## Packaging

- Binary: `/usr/local/bin/nexos-agent`
- Service: `nexos-agent.service`
- Client group: `nexos-agent-clients`
- Socket: `/run/nexos-agent.sock`
- Socket mode: `0660`
- Audit log: `/var/lib/nexos-agent/audit.jsonl`, mode `0600`

The root agent creates the socket, sets mode `0660`, and assigns the `nexos-agent-clients` group before it begins accepting connections. Socket ownership is therefore established synchronously inside the privileged process; the systemd unit does not use a separate `ExecStartPost` ownership command, avoiding a startup race between socket creation and post-start execution.

## Service hardening

The unit runs as root because this is the deliberate privileged boundary. It also enables conservative systemd sandboxing: private temporary storage, protected system/kernel surfaces, restricted namespaces/SUID operations, and a private network namespace. `StateDirectory=nexos-agent` provides the agent's writable state area for audit logging.

Hardening must be revisited whenever a new privileged action requires additional kernel/filesystem access. It must never be weakened merely to make an action convenient.

## Audit

Every currently privileged action is audited immediately before execution and after execution. The audit event contains request identity, application role, Unix peer PID/UID/GID, phase, outcome, and error code when applicable. Request payloads are intentionally not logged.

Failure to write the pre-execution audit event fails closed and prevents the privileged action from running. Audit writes require a successful write, `fsync`/`Sync`, and close. If the privileged operation has already completed but its completion event cannot be durably persisted, the agent does not report success or retry/rollback the operation; it returns the explicit `AUDIT_FAILURE` outcome and logs the condition to the service journal. The operation's actual state must be reconciled separately.

Requests rejected after a trusted backend peer is identified (for example, a
wrong application role) receive a `phase=rejected`, `outcome=denied` audit
event using the trusted Unix peer credentials. Malformed requests and
untrusted peers are not written to the privileged audit file because their
application identity is untrusted and they could otherwise flood the audit
store; they are rejected fail-closed and logged only through normal service
diagnostics.

## Trusted caller model

 The systemd socket's `root:nexos-agent-clients` ownership and `0660` mode establish the production transport boundary. The temporary UID environment gate must be replaced/removed when the Spring Boot systemd identity is finalized and the AgentClient integration is implemented.

## Verification gate

Before Stage 2D can be marked VERIFIED:

1. `gofmt -w *.go` produces no formatting changes.
2. `go test -count=1 ./...` passes.
3. The binary builds successfully.
4. `systemd-analyze verify` accepts the unit.
5. On a disposable Linux test environment, the service starts as root without a socket-ownership startup race.
6. `/run/nexos-agent.sock` is `root:nexos-agent-clients` with mode `0660`.
7. A member of the client group can reach `ping`.
8. A harmless `nexos-agent-test.service` can be restarted through the allow-listed action from an authorized caller.
9. A disallowed service remains rejected.
10. Audit JSONL contains both before and after events for the privileged action.
11. No TCP listener is present.
12. No destructive system operation is used during verification.
