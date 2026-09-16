# NexOS — Task Breakdown & Execution Plan

This directory breaks the `project-analysis.md` findings into **independent, sequenced workstreams**. Each task file is self-contained and includes the sections below so work can be picked up in any order (respecting the dependency graph).

**Every task file contains:**
- 🎯 **Goal** — what "done" looks like
- 🔍 **Root cause** — the verified, code-level reason the feature is broken/missing
- 🐛 **Bugs** — concrete defects with file:line references
- ⚙️ **Efficient workflow** — ordered implementation steps (backend → frontend → verify)
- ✅ **Checklist** — verification gates
- 🧭 **Routings checklist** — exact API + frontend routes involved
- 🔒 **Security** — threat considerations and required controls (per architecture doc 07)
- ⚠️ **Errors** — expected error responses and failure handling

---

## Task index (dependency-aware)

| # | Task | Priority | Difficulty | Est. time | Depends on |
|---|------|----------|------------|-----------|------------|
| [01](task-01-files-upload-download.md) | Fix File Manager (upload/download/contract) | 🔴 High | Beginner | 2–4 h | — |
| [02](task-02-system-storage-network-settings-pages.md) | Enable System/Storage/Network/Settings pages | 🟠 Med | Intermediate | 8–16 h | 05 (storage) |
| [03](task-03-web-terminal.md) | Web Terminal (xterm.js + WS + PTY) | 🔴 High | Advanced | 16–24 h | 04 (agent) |
| [04](task-04-nexos-agent.md) | nexos-agent privileged bridge (Unix socket) | 🔴 High | Advanced | 12–20 h | — |
| [05](task-05-file-service-hardening-audit.md) | FileService security hardening + audit log | 🟠 Med | Intermediate | 4–8 h | 01 |
| [06](task-06-rate-limiting.md) | Expand rate limiting to sensitive endpoints | 🟢 Low | Beginner | 4–6 h | — |
| [07](task-07-auth-session-cookie-fixes.md) | Auth/session/cookie fixes (login on HTTP, rotation) | 🟠 Med | Intermediate | 6–10 h | — |
| [08](task-08-docker-socket-security.md) | Docker socket / rootless hardening (deploy) | 🟢 Low | Intermediate | 2–4 h | — |

---

## Suggested execution order

```text
Wave 1  (make the app usable again)
  01 → Fix Files            ─ 2–4 h
  07 → Fix auth/cookies     ─ 6–10 h   (login may already be broken over plain HTTP)

Wave 2  (foundation for system features)
  05 → Harden FileService   ─ 4–8 h
  06 → Rate limiting        ─ 4–6 h
  04 → nexos-agent          ─ 12–20 h  (needed before 02-storage-ops & 03-terminal)

Wave 3  (new feature surface)
  02 → System/Storage/Network/Settings pages  ─ 8–16 h
  03 → Web Terminal                           ─ 16–24 h

Wave 4  (ops hardening)
  08 → Docker socket / rootless              ─ 2–4 h
```

**Critical path estimate:** ~2–3 weeks part-time as documented in `project-analysis.md`.

---

## Cross-cutting facts (verified against the current tree)

- **Stack:** Spring Boot 4.1.1 / Java 25 · React 19 + Tailwind + TanStack Query + xterm 5.3 · SQLite (WAL) at `/DATA/nexos.db` · docker-java over `/var/run/docker.sock`.
- **Two-tier privilege model (doc 04):** Spring Boot runs unprivileged (`nexos`); root ops go through a `nexos-agent` binary over Unix socket `/run/nexos-agent.sock`. **The agent does not exist yet** — required by tasks 03 and 04.
- **Auth model (doc 07):** short-lived JWT access token (15 min, in-memory) + httpOnly refresh cookie. Roles: `Admin` / `Operator` / `Viewer`. Server-side RBAC via Spring Security.
- **Uncommitted work in tree:** `backend/src/main/java/com/nexos/files/**`, `backend/src/main/java/com/nexos/system/**`, `backend/src/main/java/com/nexos/security/SecurityConfig.java`, `frontend/src/features/files/**`, `frontend/src/shared/api/files.ts`. `git` is on `main` @ `ada673b` (Phase 3). Commit Wave 1 work as a Phase 4 milestone.
- **Dev runs over plain HTTP** (Vite :5173 → Spring :8080). `setSecure(true)` cookies will be dropped by the browser → **auth breaks locally**. See task 07.

### Current API surface (implemented today)

| Group | Endpoints |
|-------|-----------|
| Auth | `POST /api/auth/login` `POST /api/auth/refresh` `POST /api/auth/logout` `GET /api/auth/me` |
| Setup | `GET/POST /api/setup/**` (first-run admin) |
| Docker | `GET /api/docker/status` `GET /api/docker/containers` `POST .../{id}/start|stop|restart` `GET .../{id}/logs` |
| Apps | `GET /api/apps` `GET /api/apps/{id}` `GET /api/apps/installed` `POST /api/apps/install` `POST /api/apps/{id}/uninstall` |
| Files | `GET /api/files` `POST /api/files/folder` `POST /api/files/upload` `GET /api/files/download` `POST /api/files/move` `DELETE /api/files` `GET /api/files/stats` |
| System | `GET /api/system/info` `GET /api/system/stats` |
| Public | `/`, `/index.html`, `/assets/**`, `/manifest.json`, `/robots.txt`, `/health`, `/actuator/**`, `/ws/**` |

### Missing (targets for tasks 02/03/04)
- Routes `/system` `/storage` `/network` `/settings` (frontend `App.tsx` has none; Sidebar hardcodes them `disabled: true`).
- `com.nexos.terminal` package (empty). WebSocket handler, ticket system, PTY wiring all absent.
- `nexos-agent` binary + Java `AgentClient`. Agent endpoints `/v1/mount` `/v1/unmount` `/v1/pool/create` `/v1/system/reboot` `/v1/system/shutdown` `/v1/network/interface` `/v1/package/install` `/v1/service/restart` `/v1/terminal/open` (doc 04 §4).