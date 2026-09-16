# NexOS — Original AI Agentic Build Workflow

> **Scope:** This document describes the **original construction workflow** used when NexOS was being designed and built from the beginning.
>
> It is historical architecture/build guidance, not the current “what should I implement next?” document.
>
> For resumed development from the interrupted repository, use `../DOCUMENTATION.md` and `../project_analysis/Complete_Phases_and_Summerized.md`.

## Purpose

Define a durable, security-conscious workflow for an AI coding agent constructing NexOS according to the architecture contracts.

## Core Reference Resources

Before implementing or changing a subsystem, the agent should read the relevant architecture contracts:

- `UI_UX_Design.md` — product visual language and interaction philosophy
- `01-frontend-ui-design.md` — screen inventory and design-system requirements
- `02-frontend-architecture.md` — frontend structure and data flow
- `03-backend-architecture.md` — backend modules, APIs, and service boundaries
- `04-linux-bridge-architecture.md` — Linux privilege boundary
- `05-docker-integration-architecture.md` — Docker and App Store design
- `06-web-terminal-architecture.md` — terminal/PTTY architecture
- `07-security-architecture.md` — security authority
- `08-additional-architectures.md` — future operational architecture

## Original Construction Workflow

### Original Phase 1 — Zero-Trust Foundations & CI/CD

**Goal:** establish deployment foundations, authentication, security boundaries, and the repository/toolchain.

- Parse the security architecture before implementing security-sensitive code.
- Bootstrap the Spring Boot and React applications.
- Implement password hashing, access/refresh token model, and initial authentication.
- Define and test the filesystem sandbox.
- Establish CI and baseline testing.

### Original Phase 2 — Interface Shell & OS Telemetry

**Goal:** build the main UI shell and system telemetry foundation.

- Implement Topbar, Sidebar, AppShell, and design tokens.
- Build system metric collection from Linux `/proc`/`/sys` sources.
- Establish live metric delivery and connection/reconnect behavior.
- Verify the backend remains unprivileged.

### Original Phase 3 — Linux Bridge & App Orchestration

**Goal:** separate privileged Linux operations from the web application and build Docker/App Store functionality.

- Scaffold the privileged agent.
- Keep root operations behind the local Unix-socket boundary.
- Integrate Docker through the structured Engine API.
- Build the App Store and installer around validated deployment definitions.
- Test isolation and app-definition validation.

### Original Phase 4 — Web Terminal, Hardening & AI Ops

**Goal:** complete high-risk interactive administration, security/audit foundations, and the AI operations layer.

- Implement xterm.js with ticket-authenticated WebSockets and real PTY allocation through the agent.
- Add audit logging for destructive and privileged actions.
- Map approved backend services to AI tools without giving the AI raw shell/filesystem access.
- Require explicit user confirmation for destructive AI proposals.

## Relationship to the Resumed Roadmap

The original phases above describe **how NexOS was intended to be constructed from the beginning**.

The repository later reached a substantial implementation state and development was paused. A recovery analysis was then created under `project_analysis/`.

The recovery plan therefore introduces a separate sequence called **Resumed Development Phases**. Those phases begin with baseline stabilization and continue from the existing codebase.

Do not merge the numbering of these two systems.

```text
Original architecture/build phases
       ↓
historical product construction sequence

Resumed development phases
       ↓
continuation sequence from the actual interrupted repository
```

## Agent Execution Rules

The workflow itself does not override the architecture contracts.

In particular:

- Read the relevant architecture before implementation.
- Treat the security architecture as authoritative for security decisions.
- Keep Spring Boot unprivileged.
- Never create an unrestricted `exec(anyCommand)` path.
- Validate all untrusted inputs at module boundaries.
- Keep filesystem operations inside the sandbox.
- Prefer structured APIs over shell commands.
- Test security-sensitive code, not only happy paths.
- Verify the result against the actual repository rather than trusting documentation alone.

## Where to Continue Today

This document is **not** the current task queue.

Use:

`../project_analysis/Complete_Phases_and_Summerized.md`

for the current resumed phase and next implementation milestone.
