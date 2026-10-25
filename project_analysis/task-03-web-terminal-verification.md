# Resumed Phase 6 — Web Terminal Verification

## Status

**VERIFIED for the implemented v1 scope.**

The final runtime pass also covered the intermittent-stream fixes: process exit
is observed independently of client input, backend WebSocket sends are
serialized, and ticket validation/consumption occurs before the upgrade.

The terminal path is implemented as an authenticated, ticketed WebSocket that
bridges to a dedicated AF_UNIX PTY stream owned by `nexos-agent`. The shell is
always started as the non-root `nexos-shell` account; Java never allocates a
PTY or executes a shell.

## Implemented flow

```text
React/xterm.js
    ↓ short-lived single-use ticket
Spring Boot /ws/terminal
    ↓ trusted local AF_UNIX stream
nexos-agent
    ↓ real PTY
/bin/bash --noprofile --norc -i as nexos-shell
```

The stream uses bounded length-prefixed frames. Input, resize, and close are
validated by both the backend and agent. Sessions are Admin-only, limited to
four concurrent sessions per user, closed after fifteen minutes without input,
and resumable for thirty seconds after a browser disconnect. Session open and
close events include the authenticated user ID and original source IP in the
backend audit JSONL file.

## Security checks

- The ticket endpoint rejects unauthenticated callers and non-Admin callers.
- Tickets expire after ten seconds, are removed on first consumption, are
  bound to the issuing source IP, and are capped at 256 pending tickets.
- The handshake interceptor consumes a valid ticket before `101 Switching
  Protocols`; replayed, invalid, expired, non-Admin, or source-mismatched
  tickets cannot establish a WebSocket.
- WebSocket origins are explicit and configurable through
  `NEXOS_ALLOWED_ORIGINS`; no wildcard origin is used.
- The WebSocket cannot supply identity, role, or a shell command. Identity and
  role are copied from the server-side ticket into the trusted agent request.
- The agent accepts terminal connections only from the configured
  `nexos-backend` UID using `SO_PEERCRED`.
- `/run/nexos-terminal.sock` is AF_UNIX-only and is `root:nexos-agent-clients`
  with mode `0660`.
- The agent service has `PrivateNetwork=yes`,
  `RestrictAddressFamilies=AF_UNIX`, `NoNewPrivileges=yes`, and only
  `CAP_CHOWN`, `CAP_KILL`, `CAP_SETUID`, and `CAP_SETGID` in its capability
  sets.
- The shell command, working directory, and environment are fixed; the child
  is rejected if the configured terminal account resolves to UID 0.

## Automated verification

Commands run from the repository:

```text
backend/./mvnw -B -ntp test -q                         PASS
backend/./mvnw -B -ntp -DskipTests package -q         PASS
agent/go test ./...                                    PASS
agent/go vet ./...                                     PASS
agent/go test -race ./...                              PASS
agent/go test -run 'TestTerminal' -count=100 ./...      PASS
agent/go build ./...                                   PASS
frontend/npm run lint                                  PASS
frontend/npm run build                                 PASS
frontend/npm audit --omit=dev --audit-level=high        PASS (0 runtime vulnerabilities)
```

The Go tests cover terminal request validation, strict JSON framing, frame
bounds, short/partial writes, dimension limits, idle policy, process cleanup,
and the four-session limit. The backend tests cover ticket expiry, single-use
behavior, source binding, resume-session metadata, concurrent WebSocket send
serialization, and pre-upgrade ticket replay/source rejection.

## Isolated VM verification

The disposable Ubuntu VM was used for the runtime gate. Evidence collected:

```text
systemctl is-active nexos-agent.service                    active
/run/nexos-agent.sock                                      root:nexos-agent-clients 0660
/run/nexos-terminal.sock                                   root:nexos-agent-clients 0660
systemd capability boundary                                CHOWN KILL SETGID SETUID
network listeners                                          SSH/DNS only; no NexOS TCP listener
```

An authenticated Admin login issued a ticket, completed a real WebSocket
upgrade, received session metadata, typed a command through the PTY, and
observed:

```text
PHASE6_WS_OK
nexos-shell
995
```

The final runtime pass additionally completed 20 sequential authenticated PTY
sessions with the expected non-root shell identity, resumed a live PTY within
the reconnect grace period, applied a `30 x 90` PTY resize, rejected a replayed
ticket before `101 Switching Protocols`, and rejected an untrusted Origin.
The audit file ended with 49 `terminal.open` and 49 matching
`terminal.close` records, with no unmatched sessions.

The backend audit file recorded `terminal.open` and `terminal.close` events
with `userId: 1` and `sourceIp: 127.0.0.1`. A direct trusted-agent stream also
verified the same shell identity and PTY behavior. A missing-auth ticket
request returned HTTP 403. Invalid terminal roles were rejected by the agent.

The full frontend audit still reports advisories in the existing Tailwind 3
build-time dependency chain (`braces` and `postcss-selector-parser`). The
runtime dependency set is clean (`npm audit --omit=dev`), and forcing the
Tailwind 4 major migration was not applied because it would change the
project's CSS toolchain outside this terminal scope.

## Configuration

The deployment must set `NEXOS_ALLOWED_ORIGINS` to the exact HTTPS origin(s)
used by the installation. The default list is intentionally limited to local
development origins. `NEXOS_TERMINAL_SOCKET` may override the local socket path
when the service layout requires it.

## Known boundary

This report verifies the resumed Phase 6 terminal scope. TLS termination,
external reverse-proxy configuration, 2FA, and production release controls
remain part of the later Phase 10 production security gate and are not claimed
by this phase.
