# NexOS — Architecture Reference

This directory defines the **intended product architecture and design contracts** for NexOS.

It is not the current implementation status tracker.

For the current repository state and the resumed development sequence, read [`../DOCUMENTATION.md`](../DOCUMENTATION.md) and then [`../project_analysis/Complete_Phases_and_Summerized.md`](../project_analysis/Complete_Phases_and_Summerized.md).

## What NexOS Is

NexOS is a lightweight, web-based, self-hosted Linux server management platform inspired by tools such as CasaOS. It combines a browser UI with a Spring Boot control plane and a small privileged Linux agent.

The intended product surface includes:

- system dashboard and live metrics
- Docker container management
- App Store/catalog and installer
- sandboxed file management under `/DATA`
- storage management
- network management
- browser terminal
- security-hardened privileged operations through `nexos-agent`
- future monitoring history, backups, reverse-proxy management, self-updates, and an AI ops assistant

## Architecture Authority

The architecture documents describe the **target design**. When implementing a feature, read the relevant architecture document before changing the corresponding code.

For security decisions, [`07-security-architecture.md`](./07-security-architecture.md) is authoritative.

## Document Map

| # | Document | Authority / Purpose |
|---|---|---|
| 0 | `README.md` | This index and architecture authority guide |
| 1 | `UI_UX_Design.md` | Overall visual direction and interaction philosophy |
| 2 | `01-frontend-ui-design.md` | Screen inventory, shell, components, visual tokens, accessibility |
| 3 | `02-frontend-architecture.md` | React/Vite structure, routing, state, REST/WS data flow |
| 4 | `03-backend-architecture.md` | Spring Boot modules, service boundaries, APIs, database, errors |
| 5 | `04-linux-bridge-architecture.md` | Spring Boot ↔ Linux boundary and privileged-agent model |
| 6 | `05-docker-integration-architecture.md` | Docker Engine API and App Store/installer design |
| 7 | `06-web-terminal-architecture.md` | xterm.js, ticketed WebSocket, PTY and session model |
| 8 | `07-security-architecture.md` | Threat model, authentication, RBAC, sandboxing, hardening gate |
| 9 | `08-additional-architectures.md` | Observability, notifications, backups, updates, reverse proxy, multi-node, AI |
| 10 | `Development_WorkFlow.md` | Original AI-oriented build workflow |

## System Overview

```text
                              ┌───────────────────────────┐
                              │          Browser          │
                              │ React + Vite + Tailwind   │
                              │ Dashboard / Apps / Files  │
                              │ Storage / Network /       │
                              │ Terminal / Settings / …   │
                              └─────────────┬─────────────┘
                                            │ HTTPS / WSS
                                            ▼
                              ┌───────────────────────────┐
                              │       Reverse Proxy       │
                              │      Caddy / Nginx        │
                              └─────────────┬─────────────┘
                                            ▼
                              ┌───────────────────────────┐
                              │      Spring Boot API      │
                              │     unprivileged user     │
                              │           `nexos`         │
                              │                           │
                              │ Auth · Apps · Files ·     │
                              │ Docker · Metrics ·        │
                              │ Storage · Network ·       │
                              │ Terminal · Settings       │
                              └──────────┬─────────┬──────┘
                                         │         │
                           Docker Engine │         │ Unix socket
                                         ▼         ▼
                                 ┌────────────┐  ┌─────────────────┐
                                 │   Docker   │  │   nexos-agent   │
                                 │   Engine   │  │ root via systemd│
                                 └────────────┘  │ local socket    │
                                                 └────────┬────────┘
                                                          ▼
                                                     Linux OS
```

### Core privilege rule

**Spring Boot must never run as root and must never expose unrestricted shell execution.**

Normal operations stay inside Spring Boot:

- read `/proc` and `/sys`
- manipulate files through `java.nio.file` under the `/DATA` sandbox
- access Docker through its structured Engine API

Root-capable operations belong behind `nexos-agent` over a local Unix socket:

- mount/unmount
- storage-pool operations
- network changes
- reboot/shutdown
- allow-listed package operations
- allow-listed systemd service control
- PTY allocation for the browser terminal

The intended boundary is:

```text
Browser → Spring Boot (`nexos`) → `nexos-agent` (root, Unix socket only) → Linux
```

There is never an `agent.exec(anyCommand)` API.

## Original Product Build Order

The architecture was originally designed around this product progression:

1. Auth + Dashboard shell
2. Docker container management
3. App Store + installer
4. File manager
5. Storage management
6. Web terminal
7. Network management
8. Security hardening
9. AI ops assistant

These numbers describe the **original product roadmap**. They do not describe the current repository state.

The resumed repository roadmap is maintained separately in `project_analysis/Complete_Phases_and_Summerized.md` because NexOS had already progressed through several of these areas before development was paused.

## Implementation Rule

When implementing a resumed-development phase:

1. Read `DOCUMENTATION.md` to understand the documentation hierarchy.
2. Read `project_analysis/Complete_Phases_and_Summerized.md` to determine the current phase and next milestone.
3. Read the relevant `task-*.md` file for implementation details.
4. Read the relevant architecture document(s) here for design constraints.
5. Inspect the actual code and tests before deciding that a checklist item is complete.

This prevents architecture history, current state, and unfinished work from being mixed together.
