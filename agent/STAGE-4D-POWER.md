# Phase 5 Stage 4 — Controlled System Power Operations

## Scope

This slice adds two explicit privileged operations:

- `system.reboot`
- `system.shutdown`

Both are Admin-only and require the trusted `nexos-backend` Unix peer.

## Execution boundary

`Spring Boot → AF_UNIX → nexos-agent (root) → /usr/bin/systemctl`

Fixed argv:

- reboot: `/usr/bin/systemctl reboot`
- shutdown: `/usr/bin/systemctl poweroff`

Execution uses Go `exec.CommandContext`; no shell is involved.

## Validation and security

- Application role must be Admin.
- Unix peer UID must match the configured trusted backend UID.
- Power payload accepts no fields.
- Operation receives a bounded privileged-operation timeout.
- Audit records are written before and after execution.
- Audit target is the fixed operation name.
- Backend endpoints are Admin-only:
  - `POST /api/system/power/reboot`
  - `POST /api/system/power/shutdown`

## Verification

Unit tests cover fixed argv, payload rejection, runner failure handling, and backend endpoint authorization/response handling.

Runtime verification must be performed only in an isolated test environment because successful execution intentionally changes the host power state.

### Isolated VM runtime receipt — 2026-10-18

On the disposable Multipass VM `nexos-stage2e`, authenticated Admin requests
were sent through the running Spring Boot backend:

- `POST /api/system/power/reboot` caused the VM to enter `Restarting`, then
  return to `Running`.
- After the reboot, `nexos-agent.service` restarted with both Unix sockets
  present and the backend was safely started again.
- `POST /api/system/power/shutdown` caused the VM to enter `Stopped`.
- The VM was started again and the backend was safely started for post-gate
  verification.
- `/var/lib/nexos-agent/audit.jsonl` contained matching accepted/success
  before/after pairs for both operations, with peer UID `995`:

```text
system.reboot  target=reboot   before=accepted  after=success
system.shutdown target=poweroff before=accepted after=success
```

No power operation was executed on the development host.

GitHub Actions CI verification is currently blocked by the repository/account billing restriction shown in the GitHub Actions UI.
