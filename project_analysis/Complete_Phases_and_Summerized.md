# NexOS — Resumed Development Roadmap

> **This is the authoritative roadmap for continuing development from the interrupted repository state.**
>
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

For the product/design architecture, use `../architectures/`.
For the documentation hierarchy itself, use `../DOCUMENTATION.md`.

## 2. How This Roadmap Relates to the Architecture Roadmap

The architecture documents describe the **original planned product progression**. The repository was developed through several of those stages before work was paused.

The architecture build order is:

1. Auth + Dashboard shell
2. Docker container management
3. App Store + installer
4. File manager
5. Storage management
6. Web terminal
7. Network management
8. Security hardening
9. AI ops assistant

This file does **not** renumber or rewrite that history.

Instead, the resumed roadmap below begins with a new **Resumed Phase 0** that stabilizes the existing repository and then continues from the observed state.

### Phase naming rule

```text
Original architecture phases
        ≠
Resumed development phases
```

For example, `Resumed Phase 5 — nexos-agent` is not the same thing as `Original architecture phase 5 — Storage management`.

## 3. Repository State at the Time Development Was Paused

The recovery analysis found substantial existing implementation, including:

- Spring Boot backend with Java 25
- React frontend with Vite, TypeScript, Tailwind, TanStack Query and Zustand
- authentication/setup/session infrastructure
- dashboard and system metrics
- Docker container management
- App Store catalog and installer
- `/DATA` file-manager backend/frontend work
- `PathSandbox`
- frontend static build integration into Spring Boot

The recovery analysis also identified unfinished or risky areas:

- File Manager contract/reliability
- auth cookie and refresh-token correctness
- file-service security hardening and audit logging
- System / Storage / Network / Settings pages
- privileged `nexos-agent`
- Web Terminal
- broader Docker/deployment hardening
- production security checklist

See [`project-analysis.md`](./project-analysis.md) for the detailed audit and evidence.

## 4. Resumed Development Phases

### Resumed Phase 0 — Baseline Stabilization

**Goal:** Establish a trustworthy baseline before modifying feature behavior.

**Why it exists:** Development resumed from a repository containing a mixture of committed application work, generated artifacts, and unfinished feature work. The first step is to establish exactly what is part of the baseline.

**Required actions**

1. Run the full backend test suite.
2. Run the frontend production build.
3. Review `git status` and `git diff`.
4. Separate intentional application source from generated/local artifacts.
5. Decide repository policy for:
   - local SQLite database files
   - generated frontend assets
   - IDE/editor files
   - local environment files
6. Commit the intended baseline as a named milestone.
7. Start subsequent work from a clean repository state.

**Completion criteria**

- [ ] Backend tests pass.
- [ ] Frontend build passes.
- [ ] Working tree has been reviewed.
- [ ] Generated/local artifacts are intentionally tracked or ignored.
- [ ] Existing feature work is committed intentionally.
- [ ] The repository has a clearly identified resumed-development starting point.

**Expected outcome:** the repository can be handed to a new coding agent without ambiguity about whether a file is unfinished work or an accidental local artifact.

---

### Resumed Phase 1 — File Manager Completion

**Goal:** Make the `/DATA` file manager reliable end-to-end.

**Scope**

- list
- upload
- download
- create folder
- rename/move
- delete
- storage statistics
- frontend/backend contract consistency

**Dependencies:** none.

**Primary task:** [`task-01-files-upload-download.md`](./task-01-files-upload-download.md)

**Completion criteria**

- [ ] Upload works in the current directory.
- [ ] Download preserves filename/content.
- [ ] Create folder works.
- [ ] Rename/move works.
- [ ] Delete supports confirmation and recursive directory deletion where intended.
- [ ] File list refreshes after mutations.
- [ ] Frontend uses the shared file API rather than duplicated raw requests.
- [ ] File API shapes match the Spring Boot controller exactly.
- [ ] File service tests pass.

---

### Resumed Phase 2 — Auth and Session Correctness

**Goal:** Make authentication reliable in local HTTP development and secure in HTTPS deployment.

**Scope**

- secure refresh-cookie behavior by environment/connection security
- refresh-token rotation
- old refresh-token invalidation
- frontend one-time 401 refresh/retry
- logout cookie clearing
- session invalidation groundwork for later Settings/password changes

**Primary task:** [`task-07-auth-session-cookie-fixes.md`](./task-07-auth-session-cookie-fixes.md)

**Completion criteria**

- [ ] Local HTTP login works.
- [ ] HTTPS production cookie keeps `Secure`.
- [ ] Refresh token rotates.
- [ ] Reusing an old refresh token fails.
- [ ] Logout clears the cookie.
- [ ] `/api/auth/me` works after refresh.
- [ ] Frontend retries a failed request at most once through refresh.
- [ ] Auth tests pass.

---

### Resumed Phase 3 — File Security Hardening and Audit Foundation

**Goal:** Strengthen file operations against traversal/symlink attacks, unsafe uploads, resource abuse, and missing audit records.

**Scope**

- symlink/path handling
- hidden-file policy
- blocked executable extensions / optional allow-list
- upload-size limits
- structured audit events
- authenticated user propagation

**Primary task:** [`task-05-file-service-hardening-audit.md`](./task-05-file-service-hardening-audit.md)

**Completion criteria**

- [ ] Symlink escape tests pass.
- [ ] Hidden-file behavior is consistent.
- [ ] Risky extensions are controlled.
- [ ] Maximum upload size is enforced.
- [ ] File mutations produce audit entries.
- [ ] User/action/target/time are recorded.
- [ ] Existing file-manager behavior does not regress.

---

### Resumed Phase 4 — System, Storage, Network, and Settings UI

**Goal:** Turn the disabled management pages into real, authenticated screens while keeping privileged writes out of Spring Boot.

**Scope**

- `/system`
- `/storage`
- `/network`
- `/settings`
- system/network/storage read APIs
- profile/password management
- role-aware navigation

**Primary task:** [`task-02-system-storage-network-settings-pages.md`](./task-02-system-storage-network-settings-pages.md)

**Important architecture boundary:** read-only metrics may stay in Spring Boot. Operations that actually modify mounts, network state, system state, or other root-owned resources must use `nexos-agent` according to `../architectures/04-linux-bridge-architecture.md`.

**Completion criteria**

- [ ] Routes exist and render.
- [ ] Sidebar items are enabled where allowed by role.
- [ ] System page shows core host information/metrics.
- [ ] Storage page shows `/DATA` usage and browsing.
- [ ] Network page shows interface details.
- [ ] Settings page shows current user and supports intended profile/password flow.
- [ ] Server-side RBAC protects endpoints.
- [ ] Viewer cannot perform administrative writes.

---

### Resumed Phase 5 — Privileged `nexos-agent`

**Goal:** Create the narrow root-capable Linux bridge required for privileged operations.

**Architecture authority:** `../architectures/04-linux-bridge-architecture.md` and `../architectures/07-security-architecture.md`.

**Scope**

- standalone Go/Rust agent
- Unix-domain socket only
- strict versioned request protocol
- explicit operation allow-list
- `/v1/ping`
- future terminal, storage, network, reboot/shutdown, package/service operations
- audit logging
- Spring Boot `AgentClient`
- systemd deployment

**Primary task:** [`task-04-nexos-agent.md`](./task-04-nexos-agent.md)

**Important:** `task-04` contains its own internal implementation phases. Those internal phases describe how the agent itself is built; they are not the same as this resumed-development Phase 5.

**Completion criteria**

- [ ] Agent binds only a Unix socket.
- [ ] Protocol is versioned and explicitly validated.
- [ ] `/v1/ping` works.
- [ ] Unsupported operations are rejected.
- [ ] No arbitrary command-execution API exists.
- [ ] Root-required operations are allow-listed.
- [ ] Agent actions are audited.
- [ ] Spring Boot can call the agent through `AgentClient`.
- [ ] systemd packaging exists.
- [ ] Socket permissions restrict access to intended clients.

---

### Resumed Phase 6 — Web Terminal

**Goal:** Provide a real browser terminal using xterm.js + authenticated WebSocket + real PTY allocation through `nexos-agent`.

**Primary task:** [`task-03-web-terminal.md`](./task-03-web-terminal.md)

**Dependencies:** Resumed Phase 5 (`nexos-agent`).

**Completion criteria**

- [ ] Terminal page creates xterm.js instance.
- [ ] Short-lived single-use ticket authenticates the WebSocket.
- [ ] Only authorized roles can open sessions.
- [ ] Agent allocates a real PTY.
- [ ] Shell is non-root by default.
- [ ] Resize works.
- [ ] Reconnect/session grace behavior works.
- [ ] Idle timeout and concurrent-session limits work.
- [ ] Terminal sessions are audited.

---

### Resumed Phase 7 — Agent-Backed Storage and Network Management

**Goal:** Move from read-only management pages to carefully controlled privileged operations.

**Scope**

- disk/mount inventory
- mount/unmount
- storage pools where supported
- network interface configuration
- service restart
- reboot/shutdown
- typed confirmation for destructive operations
- structured partial-failure reporting

**Completion criteria**

- [ ] Read-only inventory works.
- [ ] Every privileged write goes through `nexos-agent`.
- [ ] Reboot/shutdown/destructive storage actions require strong confirmation.
- [ ] Operations are audited.
- [ ] Partial failures are represented explicitly.
- [ ] No controller directly shells out to the host.

---

### Resumed Phase 8 — Docker and App Store Hardening

**Goal:** Reduce the privilege and supply-chain risks of Docker/App Store management.

**Primary task:** [`task-08-docker-socket-security.md`](./task-08-docker-socket-security.md)

**Scope**

- app-definition schema validation
- unknown-field rejection
- volume-path sandboxing
- privileged-app confirmation
- rootless Docker deployment guidance
- app ownership checks
- update/rollback design
- audit coverage

---

### Resumed Phase 9 — Monitoring, Notifications, and Backups

**Goal:** Make NexOS operationally useful over time, not only for the current live state.

**Scope**

- historical metric storage/rollups
- Monitoring screen
- notifications/event bus
- DB backups
- application configuration backups
- restore testing
- optional Prometheus export

**Architecture reference:** `../architectures/08-additional-architectures.md`

---

### Resumed Phase 10 — Production Security Gate

**Goal:** Complete the security checklist before exposure beyond a trusted LAN/Tailnet.

**Architecture authority:** `../architectures/07-security-architecture.md`

**Scope**

- TLS/WSS
- 2FA
- complete RBAC
- complete audit logging
- dependency scanning
- secure secrets
- error sanitization
- Docker/agent socket exposure verification
- backup/restore verification
- rate limiting

**Completion rule:** this phase is a release gate, not merely another feature milestone.

---

### Resumed Phase 11 — Reverse Proxy, Updates, and Self-Management

**Goal:** Let NexOS manage hosted-app ingress and its own lifecycle.

**Scope**

- reverse-proxy rules
- validated proxy configuration
- TLS integration
- self-update checks
- signed/checksummed updates
- health-check and rollback

**Architecture reference:** `../architectures/08-additional-architectures.md`

---

### Resumed Phase 12 — AI Operations Assistant

**Goal:** Add an AI assistant without creating a privileged security bypass.

**Architecture rule:** AI gets fixed tools mapped to already-authorized backend services. It must never receive raw shell or unrestricted filesystem access.

**Scope**

- tool interface over existing services
- same RBAC as the logged-in user
- explicit confirmation for destructive actions
- audit trail for AI proposals/tool calls/user approvals
- tests proving the AI cannot bypass security boundaries

---

## 5. Recommended Resumed Sequence

```text
Phase 0  Baseline stabilization
   ↓
Phase 1  File Manager
   ↓
Phase 2  Auth/session
   ↓
Phase 3  File hardening + audit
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

The sequence may be changed when an implementation dependency requires it, but the architectural security boundary must not be weakened to make a phase easier.

## 6. Task Mapping

| Resumed phase | Primary task/reference |
|---|---|
| Phase 0 | Repository baseline; no single task file |
| Phase 1 | `task-01-files-upload-download.md` |
| Phase 2 | `task-07-auth-session-cookie-fixes.md` |
| Phase 3 | `task-05-file-service-hardening-audit.md` |
| Phase 4 | `task-02-system-storage-network-settings-pages.md` |
| Phase 5 | `task-04-nexos-agent.md` |
| Phase 6 | `task-03-web-terminal.md` |
| Phase 7 | `task-02` + `task-04` + architecture docs |
| Phase 8 | `task-08-docker-socket-security.md` + architecture 05/07 |
| Phase 9 | architecture 08 |
| Phase 10 | architecture 07 + task 06/07/08 |
| Phase 11 | architecture 08 |
| Phase 12 | architecture 08 + architecture 07 |

## 7. Status Rules

Use these status labels consistently:

- **PLANNED** — documented but not started.
- **IN PROGRESS** — code changes are actively being made.
- **IMPLEMENTED** — code exists, but final verification is still pending.
- **VERIFIED** — implementation plus required tests/checks completed.
- **BLOCKED** — cannot proceed because a prerequisite is missing.
- **DEFERRED** — intentionally postponed with a documented reason.

Do not mark a phase `VERIFIED` simply because files were created.

## 8. Current Resume Point

**Resumed Phase 0 — Baseline Stabilization** is the first phase of this continuation plan.

Before moving to Phase 1, establish and record a clean repository baseline. Do not use the old architecture numbering to decide what comes next.

## 9. Decision Rule for Future Agents

When a future AI coding agent starts work on NexOS:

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
