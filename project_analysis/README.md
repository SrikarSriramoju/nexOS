# NexOS — Resumed Development Hub

This directory is the **recovery and implementation-planning layer** for NexOS.

It was created after development was paused so the existing repository could be analyzed and the unfinished work could be organized into a safe continuation path.

## What belongs here

This directory answers:

- What was already built?
- What is broken?
- What is incomplete?
- Where did the previous implementation stop?
- What should be done next from the current codebase?
- How should each unfinished workstream be implemented and verified?

It does **not** replace the architecture documentation.

The architecture and UI/UX contracts live under `../architectures/`.

See [`../DOCUMENTATION.md`](../DOCUMENTATION.md) for the complete documentation hierarchy.

## Start Here

### 1. Current phase and resumed roadmap

[`Complete_Phases_and_Summerized.md`](./Complete_Phases_and_Summerized.md)

This is the primary document for **resumed development sequencing**. It starts from the repository's actual interrupted state rather than pretending the project is empty.

### 2. Repository audit

[`project-analysis.md`](./project-analysis.md)

This contains the detailed recovery analysis: implemented features, missing features, bugs, security findings, performance observations, and evidence from the source tree.

### 3. Task index

The task files below turn the audit findings into independent implementation workstreams.

| Task | Workstream | Depends on |
|---|---|---|
| `task-01-files-upload-download.md` | File Manager contract and reliability | — |
| `task-02-system-storage-network-settings-pages.md` | System / Storage / Network / Settings UI and APIs | 05 recommended |
| `task-03-web-terminal.md` | Web Terminal, xterm.js, WebSocket, PTY | 04 |
| `task-04-nexos-agent.md` | Privileged Linux bridge | — |
| `task-05-file-service-hardening-audit.md` | File security hardening and audit trail | 01 recommended |
| `task-06-rate-limiting.md` | Rate limiting expansion | — |
| `task-07-auth-session-cookie-fixes.md` | Auth/session/cookie correctness | — |
| `task-08-docker-socket-security.md` | Docker socket/rootless deployment hardening | — |

## Important: Phase Naming

There are two independent phase systems in this repository.

### Original product roadmap

The original product architecture in `../architectures/README.md` describes the intended feature progression:

1. Auth + Dashboard
2. Docker management
3. App Store
4. File Manager
5. Storage
6. Web Terminal
7. Network
8. Security hardening
9. AI ops

These numbers describe the **original design history and product progression**.

### Resumed development roadmap

`Complete_Phases_and_Summerized.md` starts at **resumed Phase 0** because the repository already contains significant work from the original roadmap.

Resumed phases are therefore **continuation milestones**, not replacements for the original architecture history.

Never compare `resumed Phase 5` directly to `original Phase 5` as though they were the same stage.

## Suggested Reading for an AI Coding Agent

Before writing code:

```text
DOCUMENTATION.md
      ↓
project_analysis/Complete_Phases_and_Summerized.md
      ↓
relevant task-*.md
      ↓
relevant architectures/*.md
      ↓
actual source + tests
      ↓
implementation
      ↓
verification
      ↓
update current-state documentation
```

### Why both architecture and task documents are required

The task files describe **what is currently wrong and how to fix it**.

The architecture files describe **what the final system is supposed to look like and what constraints must not be violated**.

For example, a task may ask for a storage endpoint, while architecture 04 determines whether that endpoint is allowed to perform the operation directly or must go through `nexos-agent`.

## Task Execution Rules

1. Do not trust a task checklist blindly; verify the current source tree.
2. Do not rewrite completed modules merely to match an older architecture snippet if the current implementation already satisfies the same architectural contract.
3. Do not mark a phase complete without relevant tests/builds and required manual or integration verification.
4. Security constraints in `../architectures/07-security-architecture.md` take precedence over convenience.
5. Root-capable operations must remain behind the narrow `nexos-agent` boundary defined by architecture 04.
6. Update this documentation when implementation status materially changes.

## Current Task Waves

The task dependency map suggests this order:

```text
Wave 1: Usability recovery
  Task 01  File Manager
  Task 07  Auth/session

Wave 2: Foundations
  Task 05  File hardening
  Task 06  Rate limiting
  Task 04  nexos-agent

Wave 3: Feature surface
  Task 02  System/Storage/Network/Settings
  Task 03  Web Terminal

Wave 4: Deployment hardening
  Task 08  Docker socket / rootless
```

The exact **current** phase remains the authority of `Complete_Phases_and_Summerized.md`, not this task-wave diagram.
