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

**Primary task:** `task-01-files-upload-download.md`

### Resumed Phase 2 — Auth and Session Correctness

**Status: VERIFIED**

Authentication/session behavior was implemented and manually verified for local HTTP development and secure HTTPS deployment, including refresh-cookie behavior, token rotation, logout invalidation, reload restoration, password changes, and frontend retry behavior.

**Primary task:** `task-07-auth-session-cookie-fixes.md`

### Resumed Phase 3 — File Security Hardening and Audit Foundation

**Status: VERIFIED**

The file-management layer was hardened against traversal/symlink attacks, unsafe uploads, resource abuse, and missing audit records. Automated security tests and runtime startup verification passed.

**Verification evidence:** backend clean test completed with **128 tests, 0 failures, 0 errors, 0 skipped**; frontend lint/build passed; filesystem security tests and runtime startup passed.

**Primary task:** `task-05-file-service-hardening-audit.md`

### Resumed Phase 4 — System, Storage, Network, Settings, and Hardware Telemetry

**Status: VERIFIED**

**Goal:** Turn the system-management screens into real authenticated interfaces and provide read-only host hardware telemetry without moving privileged system configuration into Spring Boot.

**Completed scope:**

- `/system`, `/storage`, `/network`, and `/settings` routes and UI
- role-aware sidebar navigation
- system information and live CPU/memory/storage/network metrics
- storage statistics and `/DATA` browsing
- per-interface network information
- profile and password management
- server-side RBAC for Phase 4 read endpoints and settings operations
- integrated and dedicated GPU detection/status
- GPU utilization where exposed by Linux
- GPU VRAM used/total where exposed
- GPU temperature where exposed
- GPU power draw where exposed
- NVIDIA `nvidia-smi` telemetry for supported NVIDIA drivers
- CPU thermal monitoring through Linux thermal zones with `coretemp`, `k10temp`, and `zenpower` hwmon fallback
- system battery-side power telemetry when Linux exposes it
- Dashboard Hardware Telemetry section showing CPU and GPU usage, power, status, thermal readings and VRAM
- explicit `Unavailable` handling instead of fabricated telemetry

**Hardware telemetry behavior and reasons for unavailable values:**

Linux does not provide one universal telemetry interface that guarantees utilization, VRAM, power and temperature for every GPU. The values depend on the GPU vendor, kernel driver, firmware, hardware generation, and which sensor interfaces the driver exposes. Therefore NexOS reports `Unavailable` when a reliable metric is not exposed instead of estimating or fabricating it.

On the development Dell G15, the NVIDIA RTX 3050 exposes utilization, power, temperature and VRAM through `nvidia-smi`, so those values are available. The Intel integrated GPU is detected and reported as online, but the current Linux `i915`/sysfs interfaces used by NexOS do not expose all of the requested utilization, power, thermal and dedicated-VRAM metrics in a reliable common form, so those fields remain `Unavailable`. This is expected behavior rather than a telemetry failure.

CPU thermal readings are available through Linux thermal-zone/hwmon interfaces. Multiple sensors can exist because Linux may expose package, core, SoC, firmware, or related thermal sensors; NexOS reports the CPU-relevant sensors it can identify rather than assuming every thermal zone is a CPU sensor.

System power is explicitly described as **battery-side power, not wall power**. On laptops, `power_now` or voltage/current from the battery interface measures battery-side charge/discharge power and does not represent exact electrical consumption at the AC wall outlet. True wall-power measurement requires an external power meter.

**Verification evidence:**

- backend `./mvnw clean test`: **128 tests, 0 failures, 0 errors, 0 skipped**
- frontend `npm run lint`: passed
- frontend `npm run build`: passed
- Dashboard hardware telemetry manually verified on the development Dell G15
- CPU thermal telemetry observed successfully
- NVIDIA RTX 3050 utilization, power, temperature and VRAM observed successfully
- Intel integrated GPU detected and reported online with unsupported/unexposed metrics shown as `Unavailable`
- system battery-side power telemetry observed successfully

**Security boundary:** Phase 4 adds read-only system/hardware telemetry. Root-capable system, storage, network, terminal, and other privileged operations remain reserved for `nexos-agent`.

**Primary task:** `task-02-system-storage-network-settings-pages.md`

### Resumed Phase 5 — Privileged `nexos-agent`

**Status: VERIFIED for implemented current scope**

**Goal:** Create the narrow root-capable Linux bridge required for privileged operations while preserving the central privilege boundary: Spring Boot remains unprivileged and the agent is the only root-capable NexOS process.

**Architecture authority:** `../architectures/04-linux-bridge-architecture.md` and `../architectures/07-security-architecture.md`.

**Primary task:** `task-04-nexos-agent.md`

**Historical starting condition:** no existing `nexos-agent` implementation was found during the original Phase 5 recovery analysis. Phase 5 has since been implemented and verified incrementally.

**Completed Phase 5 stages:**

- **Stage 1 — Agent skeleton: VERIFIED.** Unix socket server, strict single-request JSON framing, bounded input, ping, graceful shutdown, and Go tests/runtime verification completed.
- **Stage 2A — Protocol freeze: VERIFIED.** Versioned envelope, strict schema/field bounds, stable error codes, action registry, and security invariants documented and tested.
- **Stage 2B — Authorization boundary: VERIFIED by runtime checks.** Application-level role policy is separated from privileged Unix peer-credential authorization; forged JSON roles cannot grant root authority; wrong/missing trusted peer identity fails closed.
- **Stage 2C — First privileged action: VERIFIED in unit tests.** `service.restart` uses a strict service allow-list, fixed `/usr/bin/systemctl` argv, no shell, bounded execution, and structured error/timeout mapping.
- **Stage 2D — Systemd + audit + isolated VM verification: VERIFIED.** Root systemd service, Unix-only socket, `root:nexos-agent-clients` 0660 boundary, conservative hardening, JSONL audit trail, harmless service restart, disallowed-service rejection, and no TCP listener were verified in an isolated Ubuntu VM. A startup race in `ExecStartPost` was fixed by having the agent set socket group/permissions itself.
- **Stage 2E — Spring Boot AgentClient: VERIFIED.** Unix-domain transport, bounded request/response handling, timeout, response validation, fail-closed exception types, backend tests, and live privileged E2E verification are complete.
- **Stage 2E-B — Backend Integration / E2E: VERIFIED.** Authenticated Spring Boot requests successfully crossed the AF_UNIX boundary to the root agent and restarted the allow-listed test service in an isolated systemd environment.
- **Stage 3 — Production OS peer identity: VERIFIED.** The temporary UID environment override was removed; the agent now requires `--allowed-peer-user` and enforces matching Linux `SO_PEERCRED` UID. Rogue same-group users were rejected in isolated verification while the legitimate `nexos-backend` caller succeeded.
- **Stage 4 — Additional privileged operations: VERIFIED for implemented current scope.** The isolated VM evidence covers the production mount peer path for safe failure cases (`nexos-agent` → worker, root rejection, root proxy path, and backend → agent → proxy → worker audit/error propagation), the authenticated physical USB mount/unmount lifecycle, and a controlled runtime rollback after a real USB mount command returned success. The physical lifecycle showed HTTP 200 responses, host-visible `vfat` `ro,relatime` state, `EROFS` write rejection, automatic target cleanup, and matching audit success pairs. The runtime rollback showed a bounded unmount rollback, no remaining mount, safe target cleanup, and a matching failed audit pair. Stage 4C constrained network configuration and Stage 4D fixed-argv power operations are also verified. The audit policy is implemented and tested with write/sync/close durability checks, fail-closed pre-audit behavior, explicit `AUDIT_FAILURE` completion semantics, and trusted-peer denied-attempt records.

**Phase 5 implementation sequence:**

1. Freeze the protocol and security boundary before implementation.
2. Create the root-level `agent/` Go module and minimal Unix-socket server skeleton.
3. Implement versioned JSON RPC framing, strict request validation, bounded payloads, and structured responses.
4. Implement `/v1/ping` first as a harmless health-check operation.
5. Implement the narrow privileged handlers incrementally, with allow-lists and direct syscalls/libraries where practical.
6. Implement agent-side audit events containing caller identity, action, target/resource, result, and timestamp.
7. Add PTY/session infrastructure for the future Web Terminal, ensuring terminal shells run as a restricted non-root user.
8. Add the Spring Boot `AgentClient` over the Unix socket only; keep connection handling bounded and fail closed when the agent is unavailable.
9. Add systemd packaging with a root service, socket ownership `root:nexos-agent-clients`, mode `0660`, and host-only execution.
10. Apply systemd/runtime hardening and explicitly verify that no TCP listener exists.
11. Add Go unit/integration tests and backend AgentClient tests.
12. Perform VM-based privileged-operation verification before enabling destructive operations on a real host.

**Initial safe implementation order:** `ping` → validation/error model → service restart/package allow-list operations → mount/unmount → network changes → reboot/shutdown → PTY proxy. Destructive operations should not be tested first on the development host.

**Expected Phase 5 outcome:**

```text
React / future management UI
          |
          v
Spring Boot (unprivileged nexos user)
          |
          | versioned structured RPC
          v
/run/nexos-agent.sock   (Unix only, 0660)
          |
          v
nexos-agent (root, systemd)
          |
          +--> validated privileged operation
          +--> structured result/error
          +--> audit event
          v
       Linux host
```

The agent must never expose `exec(anyString)`, `sh -c` with user-controlled input, a TCP listener, or an unrestricted root shell. The terminal capability is an exception only in transport purpose: the shell itself must run under a restricted non-root account and remain subject to the terminal security architecture.

**Verification gate for Phase 5:** the implementation is not `VERIFIED` until Go tests pass, backend AgentClient tests pass, Unix socket ownership/permissions are verified, systemd service behavior is verified, no network listener is observed, validation/allow-list tests pass, audit events are verified, and privileged operations are tested safely in an isolated environment.

### Resumed Phase 6 — Web Terminal

**Status: VERIFIED**

**Goal:** Provide a real browser terminal using xterm.js + authenticated WebSocket + real PTY allocation through `nexos-agent`.

**Primary task:** `task-03-web-terminal.md`

**Verification report:** `task-03-web-terminal-verification.md`

**Dependencies:** Resumed Phase 5 (`nexos-agent`).

### Resumed Phase 7 — Agent-Backed Storage and Network Management

**Status: PLANNED — roadmap audit complete; implementation not started**

Phase 5 already supplies the narrow privileged primitives for the current
scope: authenticated read-only USB mount/unmount, constrained manual/static/
DHCP network configuration, reboot/shutdown, peer authentication, strict
validation, audit records, and isolated-VM evidence. Phase 7 must not rebuild
those operations. Its smallest justified scope is the missing product
integration and safety layer: read-only storage/device inventory, Admin-only
mount/unmount workflows, Admin-only network-configuration workflows, explicit
confirmation, source-IP-aware backend audit correlation, pre/post state
display, and recovery-oriented isolated-VM acceptance tests.

The following remain outside this initial Phase 7 slice: storage pools,
formatting, general filesystem repair/configuration, DNS management, arbitrary
route/firewall/VLAN/Wi-Fi operations, and automatic rollback of externally
managed network state. Those require separate design and recovery gates.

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
Phase 0  Baseline stabilization                    VERIFIED
   ↓
Phase 1  File Manager                              VERIFIED
   ↓
Phase 2  Auth/session                              VERIFIED
   ↓
Phase 3  File hardening + audit                    VERIFIED
   ↓
Phase 4  System/Storage/Network/Settings/Hardware VERIFIED
   ↓
Phase 5  nexos-agent                               VERIFIED for implemented current scope
   ├─ Stage 1                                    VERIFIED
   ├─ Stage 2A                                   VERIFIED
   ├─ Stage 2B                                   VERIFIED
   ├─ Stage 2C                                   VERIFIED
   ├─ Stage 2D                                   VERIFIED
   ├─ Stage 2E                                   VERIFIED
   ├─ Stage 2E-B                                 VERIFIED
   ├─ Stage 3                                   VERIFIED
   └─ Stage 4                                   VERIFIED for implemented current scope
   ↓
Phase 6  Web Terminal                              VERIFIED
   ↓
Phase 7  Privileged Storage/Network                PLANNED
   ↓
Phase 8  Docker/App Store hardening                PLANNED
   ↓
Phase 9  Monitoring/Notifications/Backups          PLANNED
   ↓
Phase 10 Production security gate                  PLANNED
   ↓
Phase 11 Reverse proxy + self-management            PLANNED
   ↓
Phase 12 AI ops assistant                          PLANNED
```

## 6. Task Mapping

| Resumed phase | Primary task/reference | Status |
|---|---|---|
| Phase 0 | Repository baseline | VERIFIED |
| Phase 1 | `task-01-files-upload-download.md` | VERIFIED |
| Phase 2 | `task-07-auth-session-cookie-fixes.md` | VERIFIED |
| Phase 3 | `task-05-file-service-hardening-audit.md` | VERIFIED |
| Phase 4 | `task-02-system-storage-network-settings-pages.md` | VERIFIED |
| Phase 5 | `task-04-nexos-agent.md` | VERIFIED for implemented current scope |
| Phase 6 | `task-03-web-terminal.md` + `task-03-web-terminal-verification.md` | VERIFIED |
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

**Resumed Phase 7 — Agent-backed Storage and Network Management** is the next
implementation phase. Phase 5's mount/unmount and network primitives are
verified for their implemented current scope; Phase 7 should add integration,
confirmation, state visibility, and recovery evidence without changing the
privileged architecture.

Stage 3 (production OS peer identity), Stage 4C network configuration, and Stage 4D power operations are VERIFIED. Stage 4D was exercised only in the disposable isolated VM; no host power operation was run.

Phase 6 — Web Terminal is verified for the implemented v1 scope. Production TLS/reverse-proxy and 2FA controls remain in the later production security gate.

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
## Stage 3 Status: VERIFIED
