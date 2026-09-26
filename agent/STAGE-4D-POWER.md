# Phase 5 Stage 4 — Controlled System Power Operations

## Scope

This slice adds two explicit privileged operations:

- `system.reboot`
- `system.shutdown`

Both are Admin-only and require the trusted `nexos-backend` Unix peer.

## Execution boundary

`Spring Boot → AF_UNIX → nexos-agent (root) → /usr/bin/systemctl`

The agent does not accept a command string, unit name, delay, target, or arbitrary arguments.

Fixed argv:

- reboot: `/usr/bin/systemctl reboot`
- shutdown: `/usr/bin/systemctl poweroff`

Execution uses Go `exec.CommandContext`; no shell is involved.

## Safety

- Application role must be Admin.
- Unix peer UID must match the configured trusted backend UID.
- Operation receives the same bounded privileged-operation timeout.
- Audit records are written before and after execution.
- Audit target is the fixed operation name.
- Backend endpoints are Admin-only:
  - `POST /api/system/power/reboot`
  - `POST /api/system/power/shutdown`

## Verification

Unit tests cover:

- exact executable and argv;
- runner failure handling;
- Admin-only authorization;
- trusted OS peer enforcement;
- backend endpoint authorization and response handling.

Runtime verification must be performed only in an isolated test environment because successful execution intentionally changes the host power state.

CI verification remains blocked while the repository's GitHub Actions billing/spending restriction prevents jobs from starting.
