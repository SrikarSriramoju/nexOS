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

GitHub Actions CI verification is currently blocked by the repository/account billing restriction shown in the GitHub Actions UI.
