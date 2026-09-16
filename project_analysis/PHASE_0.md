# NexOS — Phase 0 Completion Record

## Purpose

Phase 0 establishes the repository boundary for the future privileged `nexos-agent`. It does **not** implement privileged behavior.

## Repository baseline reviewed

The architecture set defines NexOS as a self-hosted Linux server management platform with a React/Vite frontend, Spring Boot backend, Docker management, filesystem management, system telemetry, a future web terminal, and a privileged host agent. The architecture requires Spring Boot to remain unprivileged and delegate root-capable operations through a small agent over a Unix domain socket.

The current repository already contains the frontend, backend, Docker integration, authentication, filesystem sandboxing, system metrics, App Store work, CI configuration, and project-analysis/task documentation. The task breakdown identifies the missing agent as a prerequisite for the terminal and privileged system operations.

## Phase 0 scope

Completed:

- [x] Created `agent/` at repository root, parallel to `backend/` and `frontend/`.
- [x] Selected Go for the privileged agent implementation, consistent with the architecture/task specification.
- [x] Initialized `agent/go.mod` as a standalone Go module.
- [x] Added `agent/.gitignore` for Go build/test artifacts and local secrets/logs.
- [x] Added `agent/README.md` documenting the security boundary and Phase 0 limitation.
- [x] Kept the change isolated on `phase-0/agent-bootstrap`.

## Explicitly not implemented in Phase 0

The following belong to later agent phases and must not be considered complete:

- Unix socket listener at `/run/nexos-agent.sock`
- JSON RPC/request dispatch
- strict request schemas and validation
- `/v1/ping`
- terminal/PTy handling
- mount/unmount
- storage-pool creation
- reboot/shutdown
- network interface changes
- package installation
- systemd service/packaging
- Java `AgentClient`
- audit forwarding/recording
- privilege dropping and production hardening

## Next phase

Phase 1 of the agent task is the executable skeleton: a Go process that accepts only Unix-domain-socket connections, handles validated JSON requests, logs requests safely, and shuts down cleanly. No TCP listener and no arbitrary command execution should be introduced.

## Architecture contracts

Implementation must continue to follow:

- `architectures/04-linux-bridge-architecture.md` — privileged boundary
- `architectures/06-web-terminal-architecture.md` — PTY/session requirements
- `architectures/07-security-architecture.md` — security authority
- `project_analysis/task-04-nexos-agent.md` — agent execution plan

## Verification gate

Phase 0 is complete when the repository contains the standalone Go module and documentation above and no privileged runtime behavior has been introduced prematurely.
