# NexOS — Resumed Development Roadmap

> **This is the authoritative roadmap for continuing development from the interrupted repository state.**
> It is intentionally separate from the original architecture roadmap in `../architectures/`.

## 1. Purpose

NexOS is a lightweight, self-hosted Linux server management platform: a browser-based control plane for managing a Linux server, including low-power hardware such as a Raspberry Pi.

The product is intended to provide:

- system dashboard and live metrics
- Docker container management
- CasaOS-style application catalog and installation
- sandboxed file management under `/DATA`
- storage and network administration
- secure browser terminal
- security-hardened privileged operations through `nexos-agent`
- later: monitoring history, backups, notifications, reverse proxy management, self-updates, and an AI operations assistant

For product/design architecture, use `../architectures/`.
For documentation hierarchy, use `../DOCUMENTATION.md`.

## 2. How This Roadmap Relates to the Architecture Roadmap

The architecture documents describe the original planned product progression. The repository was developed through several stages before work was paused.

The original architecture build order is:

1. Auth + Dashboard shell
2. Docker container management
3. App Store + installer
4. File manager
5. Storage management
6. Web terminal
7. Network management
8. Security hardening
9. AI ops assistant

This file does not renumber or rewrite that history. The resumed roadmap begins from the observed repository state.

## 3. Repository State at the Time Development Was Paused

The recovery analysis found substantial existing implementation, including Spring Boot backend, React frontend, authentication/session infrastructure, dashboard metrics, Docker management, App Store, `/DATA` file management, `PathSandbox`, and frontend static-build integration.

The recovery analysis also identified unfinished or risky areas:

- File Manager contract/reliability
- auth cookie and refresh-token correctness
- file-service security hardening and audit logging
- System / Storage / Network / Settings pages
- privileged `nexos-agent`
- Web Terminal
- broader Docker/deployment hardening
- production security checklist

See `project-analysis.md` for the detailed audit and evidence.

## 4. Resumed Development Phases

### Resumed Phase 0 — Baseline Stabilization

**Status: VERIFIED**

Backend tests and frontend production build passed. Repository artifacts and baseline state were reviewed, and resumed development was started from a clean tracked state.

### Resumed Phase 1 — File Manager Completion

**Status: VERIFIED**

The `/DATA` file manager was verified for listing, upload, download, folder creation, rename/move, delete, refresh, timestamp display, and frontend/backend path-contract consistency.

The final navigation fix normalizes frontend folder paths as backend-relative paths, preventing requests such as `/Srikar` from being rejected by the filesystem sandbox.

**Primary task:** `task-01-files-upload-download.md`

### Resumed Phase 2 — Auth and Session Correctness

**Status: VERIFIED**

**Goal:** Make authentication reliable in local HTTP development and secure in HTTPS deployment.

**Completed scope**

- refresh cookie uses `HttpOnly`
- refresh cookie uses `SameSite=Strict`
- `Secure` is enabled according to the connection security state, allowing local HTTP development
- refresh-token rotation implemented
- old refresh sessions are revoked during rotation
- logout revokes the refresh session and clears the cookie
- `/api/auth/me` works with the access JWT
- browser reload can restore authentication through the refresh cookie
- password-change endpoint is implemented
- password changes revoke the user's existing sessions
- frontend auth flow restores the session when the in-memory access token is unavailable
- backend tests pass
- frontend lint and production build pass
- manual password-change test returned `200 OK`

**Verification evidence**

- local HTTP login works
- refresh endpoint returned `200 OK`
- refresh response set a 30-day `refresh_token` cookie with `HttpOnly; SameSite=Strict` and no `Secure` flag on local HTTP
- `/api/auth/me` returned `200 OK`
- browser reload restored the authenticated session
- logout returned the browser to `/login`
- password-change request returned `200 OK`

**Primary task:** `task-07-auth-session-cookie-fixes.md`

### Resumed Phase 3 — File Security Hardening and Audit Foundation

**Status: PLANNED**

**Goal:** Strengthen file operations against traversal/symlink attacks, unsafe uploads, resource abuse, and missing audit records.

**Scope**

- symlink/path handling
- hidden-file policy
- blocked executable extensions / optional allow-list
- upload-size limits
- structured audit events
- authenticated user propagation

**Primary task:** `task-05-file-service-hardening-audit.md`

**Completion criteria**

- [ ] Symlink escape tests pass.
- [ ] Hidden-file behavior is consistent.
- [ ] Risky extensions are controlled.
- [ ] Maximum upload size is enforced.
- [ ] File mutations produce audit entries.
- [ ] User/action/target/time are recorded.
- [ ] Existing file-manager behavior does not regress.

### Resumed Phase 4 — System, Storage, Network, and Settings UI

**Status: PLANNED**

**Goal:** Turn the disabled management pages into real, authenticated screens while keeping privileged writes out of Spring Boot.

**Scope:** `/system`, `/storage`, `/network`, `/settings`, system/network/storage read APIs, profile/password management, and role-aware navigation.

**Primary task:** `task-02-system-storage-network-settings-pages.md`

**Important architecture boundary:** read-only metrics may stay in Spring Boot. Operations that modify mounts, network state, system state, or other root-owned resources must use `nexos-agent` according to `../architectures/04-linux-bridge-architecture.md`.

### Resumed Phase 5 — Privileged `nexos-agent`

**Status: PLANNED**

**Goal:** Create the narrow root-capable Linux bridge required for privileged operations.

**Architecture authority:** `../architectures/04-linux-bridge-architecture.md` and `../architectures/07-security-architecture.md`.

**Primary task:** `task-04-nexos-agent.md`

### Resumed Phase 6 — Web Terminal

**Status: PLANNED**

**Goal:** Provide a real browser terminal using xterm.js + authenticated WebSocket + real PTY allocation through `nexos-agent`.

**Primary task:** `task-03-web-terminal.md`

**Dependencies:** Resumed Phase 5 (`nexos-agent`).

### Resumed Phase 7 — Agent-Backed Storage and Network Management

**Status: PLANNED**

Move privileged storage/network operations behind the agent with strong confirmation and auditability.

### Resumed Phase 8 — Docker and App Store Hardening

**Status: PLANNED**

**Primary task:** `task-08-docker-socket-security.md`

### Resumed Phase 9 — Monitoring, Notifications, and Backups

**Status: PLANNED**

Build historical monitoring, notifications, database/configuration backups, and restore testing.

### Resumed Phase 10 — Production Security Gate

**Status: PLANNED**

Complete TLS/WSS, 2FA, RBAC, audit logging, dependency scanning, secrets management, error sanitization, socket exposure verification, backup/restore verification, and rate limiting before exposure beyond a trusted LAN/Tailnet.

### Resumed Phase 11 — Reverse Proxy, Updates, and Self-Management

**Status: PLANNED**

Add validated reverse-proxy management, TLS integration, self-update checks, integrity verification, health checks, and rollback.

### Resumed Phase 12 — AI Operations Assistant

**Status: PLANNED**

Add AI tools over already-authorized services. AI must inherit the logged-in user's RBAC and must never receive raw shell or unrestricted filesystem access.

## 5. Recommended Resumed Sequence

```text
Phase 0  Baseline stabilization        VERIFIED
   ↓
Phase 1  File Manager                  VERIFIED
   ↓
Phase 2  Auth/session                  VERIFIED
   ↓
Phase 3  File hardening + audit        PLANNED  ← NEXT
   ↓
Phase 4  System/Storage/Network/Settings
   ↓
Phase 5  nexos-agent
   ↓
Phase 6  Web Terminal
   ↓
Phase 7  Privileged Storage/Network
   ↓
Phase 8  Docker/App Store hardening
   ↓
Phase 9  Monitoring/Notifications/Backups
   ↓
Phase 10 Production security gate
   ↓
Phase 11 Reverse proxy + self-management
   ↓
Phase 12 AI ops assistant
```

## 6. Task Mapping

| Resumed phase | Primary task/reference | Status |
|---|---|---|
| Phase 0 | Repository baseline | VERIFIED |
| Phase 1 | `task-01-files-upload-download.md` | VERIFIED |
| Phase 2 | `task-07-auth-session-cookie-fixes.md` | VERIFIED |
| Phase 3 | `task-05-file-service-hardening-audit.md` | PLANNED |
| Phase 4 | `task-02-system-storage-network-settings-pages.md` | PLANNED |
| Phase 5 | `task-04-nexos-agent.md` | PLANNED |
| Phase 6 | `task-03-web-terminal.md` | PLANNED |
| Phase 7 | `task-02` + `task-04` + architecture docs | PLANNED |
| Phase 8 | `task-08-docker-socket-security.md` + architecture 05/07 | PLANNED |
| Phase 9 | architecture 08 | PLANNED |
| Phase 10 | architecture 07 + task 06/07/08 | PLANNED |
| Phase 11 | architecture 08 | PLANNED |
| Phase 12 | architecture 08 + architecture 07 | PLANNED |

## 7. Status Rules

- **PLANNED** — documented but not started.
- **IN PROGRESS** — code changes are actively being made.
- **IMPLEMENTED** — code exists, but final verification is pending.
- **VERIFIED** — implementation plus required tests/checks completed.
- **BLOCKED** — cannot proceed because a prerequisite is missing.
- **DEFERRED** — intentionally postponed with a documented reason.

Do not mark a phase `VERIFIED` simply because files were created.

## 8. Current Resume Point

**Resumed Phase 3 — File Security Hardening and Audit Foundation** is now the next development phase.

## 9. Decision Rule for Future Agents

```text
What is the product supposed to be?
        → ../architectures/

Where is the project now / what was unfinished?
        → this file + project-analysis.md

What are the implementation details for a particular task?
        → task-*.md

Which security design wins when documents conflict?
        → ../architectures/07-security-architecture.md
```

This is the intended documentation contract for resumed NexOS development.
