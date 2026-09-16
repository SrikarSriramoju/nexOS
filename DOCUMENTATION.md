# NexOS Documentation Guide

> **Purpose of this file:** make the NexOS documentation unambiguous for humans and AI coding agents.
>
> **Important:** This file is a navigation/index document. It does not replace the architecture documents or the resumed-development plan.

## 1. What NexOS Is

NexOS is a lightweight, self-hosted Linux server management platform designed to provide a browser-based control plane for a single Linux server, including low-power hardware such as a Raspberry Pi.

The intended product surface includes:

- system dashboard and live telemetry
- Docker container management
- a CasaOS-style application catalog and installer
- sandboxed file management under `/DATA`
- storage and network administration
- a secure browser terminal
- security-hardened privileged operations through a narrow `nexos-agent`
- future operational features such as monitoring history, backups, reverse proxy management, self-updates, and an AI operations assistant

The core security boundary is:

```text
Browser
   |
   v
Spring Boot API (unprivileged `nexos` user)
   |                         \
   |                          +--> Docker Engine API
   |
   +--> Unix socket
          |
          v
     nexos-agent (root, local Unix socket only)
          |
          v
       Linux OS
```

Spring Boot must **not** become the root process for convenience. Root-capable operations are isolated behind the small, explicitly defined agent interface.

## 2. Documentation Authority Model

NexOS currently has two documentation layers with different responsibilities.

### Layer A — `architectures/`: product design authority

`architectures/` describes **what NexOS is supposed to be and how it is supposed to be designed**.

Use these documents when making architectural, security, UI/UX, API-boundary, technology, or long-term design decisions.

| Document | Responsibility |
|---|---|
| `architectures/README.md` | Architecture index, system overview, original product build order |
| `architectures/UI_UX_Design.md` | Product visual direction and UI/UX principles |
| `architectures/01-frontend-ui-design.md` | Screen inventory, layout, components, visual tokens, accessibility |
| `architectures/02-frontend-architecture.md` | React structure, routing, data flow, state management |
| `architectures/03-backend-architecture.md` | Spring Boot modules, service boundaries, APIs, database, errors |
| `architectures/04-linux-bridge-architecture.md` | Linux boundary and privileged-agent security model |
| `architectures/05-docker-integration-architecture.md` | Docker Engine integration and App Store design |
| `architectures/06-web-terminal-architecture.md` | xterm.js, WebSocket, PTY and terminal security |
| `architectures/07-security-architecture.md` | Security authority, threat model, RBAC, hardening gate |
| `architectures/08-additional-architectures.md` | Future observability, backup, notifications, updates, reverse proxy, AI |
| `architectures/Development_WorkFlow.md` | Original AI-oriented construction workflow |

### Layer B — `project_analysis/`: recovery and implementation authority

`project_analysis/` was created after development had been paused. It records the **observed state of the existing codebase**, identified bugs, missing functionality, implementation tasks, and a resumed-development phase plan.

Use these documents when answering:

- Where did development stop?
- What already exists in code?
- What is broken or incomplete?
- What should be implemented next from the current repository state?
- What task documents explain a specific unfinished workstream?

The central resumed-development roadmap is:

`project_analysis/Complete_Phases_and_Summerized.md`

The task index is:

`project_analysis/README.md`

The individual task files (`task-01` through `task-08`) provide implementation-level bug analysis and checklists.

## 3. Two Different Meanings of “Phase”

This is the most important clarification in the repository.

### Original architecture phases

The documents in `architectures/` describe the **original planned construction sequence**:

1. Auth + Dashboard shell
2. Docker container management
3. App Store + installer
4. File manager
5. Storage management
6. Web terminal
7. Network management
8. Security hardening
9. AI ops assistant

These numbers describe the **product's original intended evolution**.

### Resumed-development phases

`project_analysis/Complete_Phases_and_Summerized.md` defines a second sequence that starts from the **actual interrupted repository state**.

Its phases are recovery phases, not a replacement history of the original roadmap:

0. Stabilize and freeze current baseline
1. Complete File Manager
2. Fix auth/session correctness
3. File-service hardening and audit foundation
4. Enable System / Storage / Network / Settings
5. Build `nexos-agent`
6. Build Web Terminal
7. Agent-backed Storage and Network management
8. Docker/App Store hardening
9. Monitoring, observability, notifications, backups
10. Production security hardening gate
11. Reverse proxy, updates, self-management
12. AI ops assistant

Therefore:

> **Do not interpret resumed-development Phase 0 as original architecture Phase 0.**
>
> NexOS already contains substantial implementation from the earlier build. The resumed phases are a repair/continuation plan built around the repository's real current state.

## 4. Current Verified Development State

Development was resumed from the interrupted repository state and the first four resumed milestones have now been completed and verified.

### Resumed Phase 0 — Baseline Stabilization — VERIFIED

The repository baseline was established and reviewed. The backend test suite and frontend production build pass, and the resumed-development sequence has a documented starting point.

### Resumed Phase 1 — File Manager Completion — VERIFIED

The `/DATA` file manager was brought to reliable end-to-end operation and manually verified for the core file/folder workflow:

- file listing and navigation
- upload
- download
- folder creation
- rename/move
- delete
- refresh
- frontend/backend API contract alignment
- folder path normalization during navigation

A frontend folder-navigation mapping issue was found during manual verification: the UI could send an absolute-looking path such as `/Srikar` to the backend, while the filesystem API expects a backend-relative path. That mapping was corrected without changing the underlying security boundary.

### Resumed Phase 2 — Auth and Session Correctness — VERIFIED

Authentication/session behavior was implemented and manually verified:

- local HTTP login works
- refresh-token cookie is `HttpOnly`
- refresh-token cookie uses `SameSite=Strict`
- `Secure` is conditional so local HTTP development works while HTTPS deployment can use secure cookies
- refresh endpoint returns a new access token
- refresh sessions are rotated and old sessions are revoked
- `/api/auth/me` returns `200 OK`
- browser reload restores the authenticated session through the refresh cookie
- logout returns the browser to `/login` and invalidates the refresh session
- password-change request returned `200 OK`
- password changes invalidate existing user sessions
- frontend auth initialization handles missing/expired access tokens through the refresh flow

The expected `401 Unauthorized` from `/api/auth/refresh` when no valid refresh session exists is not treated as an authentication failure of the application; it is the correct response for an anonymous/no-session state.

### Resumed Phase 3 — File Security Hardening and Audit Foundation — VERIFIED

The file-management layer was hardened against the main filesystem risks identified during recovery and given an audit foundation.

**Completed implementation**

- `PathSandbox` performs lexical and real-path validation, including validation of the nearest existing ancestor for new paths.
- filesystem operations revalidate paths before performing the operation to mitigate symlink/path substitution attacks.
- hidden filesystem names are blocked consistently for protected file operations and hidden files are excluded from directory listings.
- path-navigation components `.` and `..` retain traversal-error precedence instead of being misclassified as hidden files.
- risky executable/script extensions are blocked by default, including `exe`, `dll`, `bat`, `cmd`, `sh`, `bash`, `py`, `pl`, `rb`, `msi`, `scr`, `pif`, `com`, `vbs`, `ps1`, `so`, `dylib`, and `app`.
- an optional extension allow-list can be configured through `NEXOS_ALLOWED_EXTENSIONS`.
- upload size is configurable and defaults to 100 MB.
- Spring multipart request limits are aligned with the filesystem upload limit.
- oversized multipart uploads are returned as HTTP `413 Payload Too Large`.
- append-only JSONL audit logging records filesystem mutation/download events with timestamp, user, action, target, result, source IP, and optional metadata.
- audit storage is protected with owner-only POSIX permissions where supported, and audit-write failures do not break the primary filesystem operation.
- authenticated user/source-IP context is propagated into the file-service audit layer.

**Verification completed**

- backend clean test: **128 tests, 0 failures, 0 errors, 0 skipped**
- frontend lint: passed
- frontend production build: passed
- symlink/path traversal tests: passed
- hidden-file security tests: passed
- blocked-extension tests: passed
- allow-list tests: passed
- maximum-upload-size tests: passed
- audit event/JSONL/permission tests: passed
- manual normal file upload: passed
- manual hidden-file/folder operation: rejected with `400 Bad Request`
- manual oversized upload: rejected with `413 Payload Too Large`
- backend runtime startup: passed
- SQLite connection and JPA initialization: passed
- Hibernate automatically detected `SQLiteDialect` after removing the invalid explicit dialect configuration
- Spring Boot/Tomcat started successfully on port 8080

The Hibernate startup issue encountered during Phase 3 verification was caused by the explicit `org.hibernate.community.dialects.SQLiteDialect` configuration. Removing that explicit dialect allowed Hibernate 7 to determine the SQLite dialect automatically. The SQLite JDBC connection itself was working correctly.

**Primary task:** `task-05-file-service-hardening-audit.md`

### Verification baseline after Phase 3

```text
Resumed Phase 0   VERIFIED
Resumed Phase 1   VERIFIED
Resumed Phase 2   VERIFIED
Resumed Phase 3   VERIFIED

Next: Resumed Phase 4 — System / Storage / Network / Settings UI
```

The detailed evidence and phase status are maintained in `project_analysis/Complete_Phases_and_Summerized.md`.

## 5. Current Repository State

The repository had reached the App Store stage before work was paused. The recovery analysis reports these areas as implemented or mostly implemented:

- Spring Boot backend and React frontend
- authentication/setup/session infrastructure
- dashboard and system telemetry
- Docker container operations
- App Store catalog and installer
- `/DATA` file-manager backend/frontend work
- `PathSandbox`
- frontend build integrated into Spring Boot static resources
- CI workflow present in the repository

The recovery analysis also identifies unfinished or risky areas, including:

- System / Storage / Network / Settings UI
- privileged `nexos-agent`
- Web Terminal
- additional deployment and production security hardening

For the detailed code-level findings, use `project_analysis/project-analysis.md` and the task files.

## 6. What Each Directory Means

```text
nexOS/
│
├── architectures/                 # DESIGN — how the finished product should work
│   ├── README.md
│   ├── UI_UX_Design.md
│   ├── 01-frontend-ui-design.md
│   ├── 02-frontend-architecture.md
│   ├── 03-backend-architecture.md
│   ├── 04-linux-bridge-architecture.md
│   ├── 05-docker-integration-architecture.md
│   ├── 06-web-terminal-architecture.md
│   ├── 07-security-architecture.md
│   ├── 08-additional-architectures.md
│   └── Development_WorkFlow.md
│
├── project_analysis/              # RECOVERY — what exists, what's broken, what remains
│   ├── README.md                   # task index and dependency map
│   ├── project-analysis.md         # detailed repository audit
│   ├── Complete_Phases_and_Summerized.md
│   └── task-*.md                   # implementation workstreams
│
├── backend/                        # Spring Boot application
├── frontend/                       # React application
├── agent/                          # nexos-agent implementation
└── DOCUMENTATION.md               # this map / starting point
```

## 7. Recommended Reading Order

### When you are new to NexOS

1. `DOCUMENTATION.md` — this file
2. `architectures/README.md` — product overview
3. `architectures/UI_UX_Design.md` — product experience
4. `architectures/01` → `08` — detailed technical architecture
5. `project_analysis/Complete_Phases_and_Summerized.md` — resumed roadmap
6. `project_analysis/README.md` — task dependency map
7. Relevant `task-*.md` — only for the work being implemented

### When continuing development from the current repository

1. `DOCUMENTATION.md`
2. `project_analysis/Complete_Phases_and_Summerized.md`
3. The current phase's task file(s)
4. Relevant `architectures/` documents
5. Existing source code and tests

This order prevents a common failure mode: following the original architecture sequence as though the repository were empty, or following task documents without checking the architectural contracts.

## 8. Rules for AI Coding Agents

Before changing code:

1. Determine whether the request is about **product design**, **current implementation state**, or **a concrete task**.
2. For design questions, consult `architectures/` first.
3. For current-state questions, consult `project_analysis/` first.
4. For implementation work, read both the relevant architecture document and the relevant task document.
5. Never assume a `project_analysis` checklist is already completed merely because it is written there. Verify against the current source tree, tests, commits, and build status.
6. Never reinterpret the original architecture phase numbers as the resumed-development phase numbers.
7. Treat `architectures/07-security-architecture.md` as the security authority when documents conflict.
8. Preserve the central privilege boundary: browser → unprivileged Spring Boot → narrow local `nexos-agent` for root operations.
9. Prefer incremental, testable changes that do not silently rewrite existing completed functionality.
10. Update the relevant current-state/resumed-development documentation when a phase is genuinely completed.

## 9. Definition of Completion

A resumed-development phase is not complete merely because code was written.

A phase is complete when:

- its documented implementation requirements are satisfied,
- relevant automated tests/builds pass,
- important manual or integration checks are performed where required,
- security constraints are verified,
- the repository state is recorded accurately, and
- the next phase can start without relying on undocumented assumptions.

## 10. Current Next-Step Rule

At any point, the single source for **what to do next from the interrupted repository state** is:

`project_analysis/Complete_Phases_and_Summerized.md`

The source for **how that functionality should be architected** is:

`architectures/`

The source for **how to perform a particular workstream** is:

`project_analysis/task-*.md`

That separation is intentional and should be maintained as NexOS evolves.
