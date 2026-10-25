# NexOS — Complete Development, Phase, Stage and Verification Specification

> Master specification for resumed development. This document defines the hierarchy Phase → Stage → Sub-stage → Requirements → Procedure → Verification → Outcome. Architecture documents remain the design authority; project_analysis remains the current-state and implementation authority.

---

## 1. Purpose

NexOS is a lightweight, self-hosted Linux server-management platform providing a browser control plane for a Linux server, including low-power hardware.

The intended product surface is:

- system dashboard and live telemetry
- Docker container management
- CasaOS-style application catalog and installer
- sandboxed file management under /DATA
- storage administration
- network administration
- secure browser terminal
- security-hardened privileged operations through nexos-agent
- monitoring history
- notifications
- backups and restore
- reverse-proxy management
- self-updates
- AI operations assistant

Core privilege boundary:

    Browser
      |
      v
    React
      |
      v
    Spring Boot — unprivileged
      |
      +---- normal application operations
      |
      +---- AF_UNIX RPC
                |
                v
           nexos-agent — root
                |
                v
             Linux OS

Spring Boot must not become a root process for convenience. Root-capable operations belong behind the narrow nexos-agent interface.

---

# 2. Documentation Authority

## 2.1 Architecture authority

The architectures/ directory defines what NexOS is supposed to be and the constraints implementations must respect.

Important documents:

| Document | Responsibility |
|---|---|
| architectures/README.md | Product architecture index |
| architectures/01-frontend-ui-design.md | UI/UX and screen design |
| architectures/02-frontend-architecture.md | React architecture |
| architectures/03-backend-architecture.md | Spring Boot architecture |
| architectures/04-linux-bridge-architecture.md | Privileged Linux bridge |
| architectures/05-docker-integration-architecture.md | Docker/App Store |
| architectures/06-web-terminal-architecture.md | WebSocket/PTY terminal |
| architectures/07-security-architecture.md | Security authority |
| architectures/08-additional-architectures.md | Future features |
| architectures/Development_WorkFlow.md | Development workflow |

## 2.2 Current-state authority

The project_analysis/ directory records:

- actual repository state
- recovery findings
- implementation tasks
- verification evidence
- current development sequence

Primary documents:

- project_analysis/Complete_Phases_and_Summerized.md
- project_analysis/project-analysis.md
- project_analysis/README.md
- project_analysis/task-*.md

## 2.3 Decision rule

    Product/design question
        -> architectures/

    Current repository state
        -> project_analysis/

    Concrete implementation task
        -> task document + architecture

    Current next step
        -> Complete_Phases_and_Summerized.md

    Security conflict
        -> architectures/07-security-architecture.md

---

# 3. Original and Resumed Phase Systems

NexOS has two intentionally different phase numbering systems.

## Original product roadmap

1. Auth + Dashboard
2. Docker management
3. App Store + installer
4. File manager
5. Storage
6. Web terminal
7. Network
8. Security hardening
9. AI operations assistant

These numbers describe the original product evolution.

## Resumed development roadmap

The repository already contained substantial implementation when development resumed, so the continuation plan uses separate milestones:

| Phase | Name | Status |
|---|---|---|
| 0 | Baseline Stabilization | VERIFIED |
| 1 | File Manager Completion | VERIFIED |
| 2 | Auth & Session Correctness | VERIFIED |
| 3 | File Security Hardening & Audit | VERIFIED |
| 4 | System / Storage / Network / Settings / Hardware | VERIFIED |
| 5 | Privileged nexos-agent | VERIFIED for implemented current scope |
| 6 | Web Terminal | VERIFIED |
| 7 | Agent-backed Storage & Network | PLANNED |
| 8 | Docker & App Store Hardening | PLANNED |
| 9 | Monitoring / Notifications / Backups | PLANNED |
| 10 | Production Security Gate | PLANNED |
| 11 | Reverse Proxy / Updates / Self-management | PLANNED |
| 12 | AI Operations Assistant | PLANNED |

Do not interpret resumed Phase 5 as original architecture Phase 5. They are different numbering systems.

---

# 4. Status Definitions

| Status | Meaning |
|---|---|
| PLANNED | Defined but not started |
| IN PROGRESS | Active implementation |
| IMPLEMENTED | Code exists; verification incomplete |
| VERIFIED | Required implementation and verification evidence complete |
| BLOCKED | A dependency prevents safe continuation |
| DEFERRED | Intentionally postponed |

Mandatory rule:

> Code existing is not equivalent to VERIFIED.

A phase or stage becomes VERIFIED only after its verification gate passes.

---

# 5. Standard Development Hierarchy

Every future work item follows:

    PHASE
      |
      +-- Objective
      |
      +-- STAGE
            |
            +-- Sub-stage
                  |
                  +-- Requirements
                  +-- Implementation
                  +-- Tests
                  +-- Runtime verification
                  +-- Security verification
                  +-- Evidence
                  +-- Outcome
            |
            +-- Stage completion gate
      |
      +-- Phase completion gate

A stage should be small enough to understand and verify independently.

---

# 6. Standard Stage Documentation Contract

Every stage document should contain:

1. Objective
2. Why the stage exists
3. Dependencies
4. Scope
5. Out of scope
6. Functional requirements
7. API/protocol requirements
8. Security requirements
9. Runtime requirements
10. Performance/compatibility requirements where applicable
11. Architecture
12. Implementation procedure
13. Files/components affected
14. Unit tests
15. Integration tests
16. Runtime tests
17. Security tests
18. VM/isolation tests where required
19. Exact verification commands
20. Expected results
21. Failure conditions
22. Evidence
23. Known limitations
24. Outcome
25. Next stage

This contract is intended to make work resumable by another developer or AI coding agent without hidden context.

---

# 7. Phase 0 — Baseline Stabilization

Status: VERIFIED

## Objective

Establish a known repository baseline before resumed feature work.

## Completed

- repository recovery analysis
- backend baseline verification
- frontend dependency/build verification
- authentication review
- dashboard review
- Docker review
- file-management review
- current-state documentation

## Verification

- backend tests passed
- frontend lint passed
- frontend production build passed
- runtime behavior checked before later modifications

## Outcome

Development resumed from a known implementation state rather than treating the repository as new.

---

# 8. Phase 1 — File Manager Completion

Status: VERIFIED

## Objective

Complete the /DATA file-management workflow.

## Requirements

- listing
- navigation
- upload
- download
- folder creation
- rename
- move
- delete
- refresh
- timestamps
- frontend/backend path contract consistency

## Security

All filesystem paths remain inside the existing sandbox boundary.

## Verification

The core frontend/backend file workflow was exercised, including correction of a folder-navigation path mapping issue.

## Outcome

The /DATA file manager is operational and verified.

---

# 9. Phase 2 — Authentication & Session Correctness

Status: VERIFIED

## Requirements

- login
- JWT authentication
- refresh token
- secure cookie behavior
- refresh-token rotation
- logout invalidation
- browser reload restoration
- password change
- frontend 401 refresh/retry
- authenticated API access

## Security behavior verified

- HttpOnly refresh cookie
- SameSite=Strict
- conditional Secure cookie behavior
- old refresh-session revocation
- server-side user identity
- session invalidation after password change

## Outcome

Authentication and session behavior is verified.

---

# 10. Phase 3 — File Security Hardening & Audit

Status: VERIFIED

## Requirements

### Path security

- lexical validation
- real-path validation
- nearest-existing-ancestor validation
- symlink/path substitution protection
- /DATA sandbox

### Hidden files

- hidden names blocked for protected operations
- hidden files excluded from listings
- . and .. preserve traversal-error precedence

### Upload security

Blocked extensions include:

    exe dll bat cmd sh bash py pl rb msi scr pif com
    vbs ps1 so dylib app

Optional allow-list:

    NEXOS_ALLOWED_EXTENSIONS

### Resource limits

- default upload maximum: 100 MB
- multipart limits aligned with filesystem limit
- oversized upload returns HTTP 413

### Audit

JSONL audit events contain:

- timestamp
- user
- action
- target
- result
- source IP
- optional metadata

## Verification evidence

- 128 backend tests
- 0 failures
- 0 errors
- 0 skipped
- frontend lint passed
- frontend build passed
- traversal/symlink tests passed
- hidden-file tests passed
- blocked-extension tests passed
- allow-list tests passed
- upload-limit tests passed
- audit tests passed
- runtime startup passed
- SQLite/JPA initialization passed

## Outcome

The file security boundary and audit foundation are verified.

---

# 11. Phase 4 — System, Storage, Network, Settings & Hardware

Status: VERIFIED

## Objective

Provide authenticated management screens and reliable read-only host telemetry without moving privileged host configuration into Spring Boot.

## Requirements

### System

- system information
- CPU
- memory
- storage
- network
- hardware

### Storage

- storage statistics
- /DATA information

### Network

- interface discovery
- interface information

### Settings

- profile
- password
- RBAC

### Hardware

Where Linux exposes reliable values:

- GPU detection
- utilization
- VRAM
- temperature
- power
- status
- CPU thermal sensors
- battery-side power

## Telemetry rule

Linux telemetry varies by vendor, driver, kernel, firmware and hardware generation. NexOS therefore reports Unavailable when a reliable metric is not exposed rather than estimating or fabricating it.

NVIDIA telemetry uses nvidia-smi where supported.

CPU thermal telemetry uses Linux thermal zones/hwmon sources.

Battery-side power is explicitly not wall-power measurement.

## Verification

- backend 128-test clean suite
- frontend lint passed
- frontend build passed
- CPU thermal telemetry observed
- NVIDIA RTX 3050 utilization/power/temperature/VRAM observed
- Intel GPU detected with unsupported metrics shown unavailable
- battery-side power telemetry observed

## Outcome

The non-privileged system-management surface is verified.

---

# 12. Phase 5 — Privileged nexos-agent

Status: IN PROGRESS

## Objective

Create the only root-capable NexOS bridge for operations requiring Linux privileges.

## Core architecture

    Spring Boot — unprivileged
             |
             | versioned AF_UNIX RPC
             v
    /run/nexos-agent.sock
             |
             v
    nexos-agent — root/systemd
             |
             v
          Linux

## Security prohibitions

Never implement:

- Spring Boot -> root shell
- exec(anyString)
- sh -c with user-controlled input
- TCP root API
- unrestricted root shell
- unrestricted executable selection
- unrestricted argv

## Phase 5 stage map

| Stage | Name | Status |
|---|---|---|
| 1 | Agent Skeleton | VERIFIED |
| 2A | Protocol Freeze | VERIFIED |
| 2B | Authorization Boundary | VERIFIED |
| 2C | First Privileged Action | VERIFIED |
| 2D | Systemd + Audit + VM Verification | VERIFIED |
| 2E | Spring Boot AgentClient | VERIFIED |
| 2E-B | Backend Integration / E2E | VERIFIED |
| 3 | Production OS Peer Identity | VERIFIED |
| 4 | Additional Privileged Operations | PLANNED |
| 5 | PTY / Session Infrastructure | PLANNED |
| Future | Additional privileged operations | PLANNED |
| Future | PTY/session infrastructure | PLANNED |

---

# 13. Phase 5 Stage 1 — Agent Skeleton

Status: VERIFIED

## Requirements

- standalone Go module under agent/
- Unix-domain socket
- /run/nexos-agent.sock
- strict JSON request
- strict JSON response
- bounded request size
- bounded fields
- exactly one request object
- graceful shutdown
- ping
- no TCP listener

## Procedure

1. create Go module
2. create Unix listener
3. remove stale socket safely
4. set socket permissions
5. decode one request
6. validate request
7. dispatch action
8. return structured response
9. close connection
10. gracefully stop on SIGTERM

## Verification

- go test ./...
- Go build
- runtime ping
- graceful shutdown

## Outcome

The minimal agent transport is operational.

---

# 14. Phase 5 Stage 2A — Protocol Freeze

Status: VERIFIED

## Request envelope

    {
      "version": "v1",
      "requestId": "...",
      "userId": "...",
      "action": "...",
      "payload": {}
    }

## Response envelope

    {
      "version": "v1",
      "requestId": "...",
      "ok": true,
      "data": {}
    }

## Requirements

- strict unknown-field rejection
- bounded fields
- bounded payload
- exactly one request
- stable error codes
- explicit action registry
- compatibility policy

## Stable error codes

    INVALID_JSON
    INVALID_REQUEST
    INVALID_PAYLOAD
    NOT_IMPLEMENTED
    UNAUTHORIZED
    FORBIDDEN
    NOT_FOUND
    CONFLICT
    OPERATION_FAILED
    TIMEOUT
    INTERNAL_ERROR

## Outcome

The protocol was frozen before privileged operations were expanded.

---

# 15. Phase 5 Stage 2B — Authorization Boundary

Status: VERIFIED by runtime checks

## Roles

- ADMIN
- OPERATOR
- VIEWER

## Authorization layers

    Application identity/role
             |
             v
       action policy
             |
             v
       Unix peer credentials
             |
             v
       privileged handler

A request body containing role ADMIN is not sufficient to obtain root authority.

Linux SO_PEERCRED is used for the Unix peer identity.

## Verified

- missing identity
- authenticated ping
- Viewer ping
- missing role
- invalid role
- Viewer forbidden from privileged operation
- Admin allowed with trusted peer
- Operator allowed with trusted peer
- wrong peer UID rejected
- missing trusted UID fails closed
- unknown action
- unknown JSON field

## Outcome

Application identity and OS-level peer identity are separated.

---

# 16. Phase 5 Stage 2C — First Privileged Action

Status: VERIFIED by unit tests

## First action

    service.restart

## Execution pipeline

    Request
      ↓
    protocol validation
      ↓
    application authorization
      ↓
    SO_PEERCRED authorization
      ↓
    payload validation
      ↓
    service allow-list
      ↓
    fixed executable
      ↓
    fixed arguments
      ↓
    bounded timeout
      ↓
    systemctl
      ↓
    structured result/error
      ↓
    audit

## Development allow-list

    nexos-agent-test.service

## Security rules

No arbitrary:

- executable
- shell
- command string
- argv list

The command is fixed to the systemctl restart operation and an allow-listed service.

## Tests

- valid service
- empty service
- disallowed service
- shell metacharacters
- unknown fields
- trailing JSON
- fixed command construction
- execution failure
- timeout
- runner behavior

## Outcome

The first root operation has a constrained execution path.

---

# 17. Phase 5 Stage 2D — Systemd + Audit + Isolated VM

Status: VERIFIED

## Systemd

Service:

    nexos-agent.service

Binary:

    /usr/local/bin/nexos-agent

Socket:

    /run/nexos-agent.sock

## Socket boundary

    owner: root
    group: nexos-agent-clients
    mode: 0660
    family: AF_UNIX

## Hardening

The service uses:

- NoNewPrivileges=yes
- PrivateTmp=yes
- ProtectSystem=strict
- ProtectHome=yes
- ProtectKernelTunables=yes
- ProtectKernelModules=yes
- ProtectControlGroups=yes
- LockPersonality=yes
- RestrictRealtime=yes
- RestrictSUIDSGID=yes
- RestrictNamespaces=yes
- PrivateNetwork=yes
- RestrictAddressFamilies=AF_UNIX

## Audit

    /var/lib/nexos-agent/audit.jsonl

Mode:

    0600

Events include:

- timestamp
- request ID
- action
- user ID
- role
- peer PID
- peer UID
- peer GID
- phase
- outcome
- error code when applicable

Request payloads are not written to the audit record.

## Isolated VM verification

Verified:

- service startup
- Unix socket creation
- owner/group/mode
- client connectivity
- ping
- harmless service restart
- audit before/after events
- disallowed service rejection
- no NexOS TCP listener
- systemd hardening properties

A startup race caused by the earlier ExecStartPost socket-ownership approach was identified and corrected. Socket ownership/permissions are now established by the agent itself.

## Outcome

The privileged bridge operates as a root systemd service with a controlled local Unix boundary and audit trail.

---

# 18. Phase 5 Stage 2E — Spring Boot AgentClient

Status: VERIFIED

## Objective

Connect unprivileged Spring Boot to nexos-agent over Unix-domain RPC.

## Requirements

- Java NIO Unix socket
- no TCP fallback
- one request per connection
- request ID
- protocol version
- bounded request
- bounded response
- read/write timeout
- response validation
- request-ID matching
- agent error mapping
- unavailable-agent exception
- fail-closed behavior

## Components

    backend/src/main/java/com/nexos/agent/AgentClient.java
    backend/src/main/java/com/nexos/agent/AgentException.java
    backend/src/main/java/com/nexos/agent/AgentUnavailableException.java

## Client flow

    AgentOperationsService
           ↓
       AgentClient
           ↓
       Unix socket
           ↓
       v1 request
           ↓
       bounded response
           ↓
       validation
           ↓
       result/error

## Dedicated tests

- Unix socket ping
- request ID mismatch
- agent error mapping
- timeout
- invalid socket path
- invalid timeout

---

# 19. Phase 5 Stage 2E-B — Backend Integration / E2E

Status: VERIFIED

## Objective

Prove one authenticated Spring Boot operation crosses the entire privilege boundary.

## Endpoint

    POST /api/system/services/{service}/restart

## Intended flow

    HTTP
      ↓
    Spring Security
      ↓
    authenticated User
      ↓
    RBAC
      ↓
    AgentOperationsService
      ↓
    AgentClient
      ↓
    AF_UNIX socket
      ↓
    nexos-agent
      ↓
    SO_PEERCRED
      ↓
    agent authorization
      ↓
    service allow-list
      ↓
    /usr/bin/systemctl
      ↓
    audit

## Identity rule

Identity must come from the authenticated Spring Security principal.

The frontend must not be trusted to supply:

- username
- role
- privileged identity

## Error behavior

Agent unavailable:

    HTTP 502
    system operations temporarily unavailable

Agent refusal:

    HTTP 403
    agent refused the requested operation

Other agent failures fail closed without exposing privileged execution details.

## Final E2E gate

A disposable VM must prove:

    HTTP request
       ↓
    Spring authentication
       ↓
    authenticated user
       ↓
    AgentOperationsService
       ↓
    AgentClient
       ↓
    Unix socket permissions
       ↓
    SO_PEERCRED
       ↓
    root agent
       ↓
    allow-listed systemctl
       ↓
    harmless service PID changes
       ↓
    audit record

## Current verification issue

A fresh VM run exposed Linux supplementary-group behavior: changing /etc/group with usermod does not retroactively change the already-running shell's supplementary groups.

This must be handled by the test harness, not by weakening the socket boundary.

The verification harness must:

- run direct RPC clients in the correct group context
- launch Spring Boot in the correct group context
- verify the Java process supplementary groups
- then perform the HTTP E2E operation

---

# 20. Remaining Phase 5 Work

Phase 5 is not complete when Stage 2E-B passes. Additional agent architecture remains.

## 20. Remaining Phase 5 Work

Phase 5 is not complete after Stage 3. The next work is incremental privileged-operation expansion followed by PTY/session infrastructure and the Phase 5 security gate.

### 20.1 Stage 4 — Additional Privileged Operations

Status: VERIFIED for implemented current scope — Stage 4B physical mount-worker lifecycle and controlled runtime rollback, Stage 4C, and Stage 4D are verified; audit policy is closed in code/tests

Initial safe sequence:

    ping
      ↓
    service.restart
      ↓
    mount/unmount
      ↓
    network changes
      ↓
    reboot/shutdown

Each operation requires its own strict payload schema, authorization rule, allow-list or direct syscall/library boundary, timeout, audit coverage, unit tests, and isolated VM verification where appropriate.

Destructive operations must be tested in an isolated VM before real-host use.

The first Stage 4 operation should be `mount`, implemented narrowly rather than as a generic arbitrary mount interface.

### 20.2 Stage 5 — PTY / Session Infrastructure

Status: PLANNED

PTY allocation belongs behind `nexos-agent`; the browser terminal itself remains Phase 6. Terminal shells must run as a restricted non-root user.

### 20.3 Production peer identity

Status: VERIFIED in Stage 3.

The temporary `NEXOS_AGENT_ALLOWED_PEER_UID` development mechanism has been removed. Production privileged authorization now requires the configured `--allowed-peer-user` account and matching Linux `SO_PEERCRED` UID for privileged operations.

### 20.4 Capability minimization

Reduce root authority to the minimum Linux capabilities required by each operation where practical.

### 20.5 Complete audit coverage

Every privileged mutation must record:

- caller identity
- action
- target/resource
- result
- timestamp

---

# 21. Phase 6 — Web Terminal

Status: VERIFIED for the implemented v1 scope

## Objective

Provide a secure browser terminal using xterm.js, authenticated WebSocket transport and a real PTY.

## Architecture

    Browser
      ↓
    xterm.js
      ↓
    authenticated WebSocket
      ↓
    Spring Boot
      ↓
    AgentClient
      ↓
    nexos-agent
      ↓
    PTY
      ↓
    restricted non-root shell

## Requirements

- xterm.js
- authenticated WebSocket
- session lifecycle
- PTY allocation
- input/output streaming
- resize
- disconnect cleanup
- idle timeout
- RBAC
- audit
- restricted non-root shell

The terminal must never become an unrestricted root shell.

## Verification evidence

See `project_analysis/task-03-web-terminal-verification.md` for the exact
automated commands, isolated-VM runtime evidence, socket/capability checks,
audit records, and known production-gate boundary.

---

# 22. Phase 7 — Agent-backed Storage & Network

Status: PLANNED — roadmap audit complete; implementation not started

Phase 5 already implements and verifies the following primitives and they are
dependencies, not Phase 7 rebuild targets:

| Existing primitive | Evidence | Phase 7 treatment |
|---|---|---|
| Read-only USB mount/unmount | `backend/.../storage/StorageController.java`, `agent/worker/*`, Stage 4B physical and rollback receipts | Integrate into UI and add explicit confirmation/state visibility |
| Interface discovery/state | `SystemController`, `NetworkInterfaceService`, Phase 4 tests/UI | Reuse as pre/post state and inventory data |
| Manual/static/DHCP interface configuration | `NetworkController`, `AgentOperationsService`, `agent/networkworker`, `agent/STAGE-4C-NETWORK.md` | Integrate into UI and add confirmation/recovery evidence |
| Peer identity, validation, AF_UNIX, audit | `agent/main.go`, proxy/worker units, protocol tests | Preserve; add backend source-IP correlation where needed |

## Capability gap matrix

### Storage

| Capability | Status | Evidence / gap |
|---|---|---|
| Mount and unmount | **IMPLEMENTED AND VERIFIED** | Admin-only REST endpoints, strict Bean Validation, agent/proxy/worker path, physical read-only lifecycle and runtime rollback receipts; no frontend workflow yet |
| Storage discovery and device information | **MISSING** | Current `/api/system/storage` reports aggregate `/DATA` totals only; no device/partition/inventory endpoint or UI |
| Filesystem information and privileged filesystem operations | **IMPLEMENTED BUT INCOMPLETE** | Filesystem allow-list and requested-type verification exist for mount; no general filesystem inventory, repair, formatting, or configuration API—and those should not be assumed safe defaults |
| Storage configuration | **MISSING** | No storage-configuration controller, service, UI, or agent action beyond managed mount/unmount |
| Storage pools and lifecycle | **MISSING** | No pool model, API, worker action, rollback model, or isolated acceptance evidence |
| Authorization, confirmation, audit, rollback, recovery | **IMPLEMENTED BUT INCOMPLETE** | Admin authorization, peer checks, durable agent audit, and mount rollback exist; no Phase 7 UI confirmation, source-IP-correlated backend audit workflow, or pool/network-style recovery model |

### Network

| Capability | Status | Evidence / gap |
|---|---|---|
| Interface discovery and state | **IMPLEMENTED AND VERIFIED** | `NetworkInterfaceService`, `/api/system/network/interfaces`, Network page, Phase 4 tests and runtime evidence |
| Interface configuration | **IMPLEMENTED AND VERIFIED** | Admin-only `/api/system/network/configure`; manual/static/DHCP worker operations; Stage 4C isolated-VM verification |
| IP addresses and routes | **IMPLEMENTED BUT INCOMPLETE** | Addresses are exposed read-only; static IPv4 and optional default-route replacement are supported; no route inventory or general route lifecycle API |
| DNS configuration | **MISSING** | No DNS action, controller, UI, validation, or recovery design |
| Apply, validate, and recover from network changes | **IMPLEMENTED BUT INCOMPLETE** | Input and worker validation plus bounded command errors exist; automatic rollback/recovery is explicitly not claimed by Stage 4C |
| Authorization, confirmation, auditing, failure recovery | **IMPLEMENTED BUT INCOMPLETE** | Admin/RBAC, trusted peer, strict schemas, and agent audit exist; no explicit confirmation workflow, backend source-IP correlation, or automatic recovery for changes that disconnect the host |

## Smallest justified Phase 7 scope

1. Add read-only storage inventory and managed-mount state endpoints/UI; do not
   expose arbitrary block devices or formatting.
2. Add Admin-only mount/unmount UI workflows over the existing REST endpoints,
   including a server-issued, single-use confirmation for each high-impact
   mutation and clear target/filesystem/read-only presentation.
3. Add Admin-only network configuration UI over the existing manual/static/DHCP
   endpoint, with a pre-change state view, explicit confirmation, and a
   post-change verification view.
4. Add backend audit correlation for these workflows so authenticated user,
   source IP, target/interface, requested change, result, and uncertainty are
   visible together without trusting client-supplied identity.
5. Add isolated-VM acceptance procedures for storage inventory/mount/unmount
   and network manual/static/DHCP flows, including cleanup and recovery checks.

## Explicit exclusions for this slice

- no new root commands or generic `agent.exec` API;
- no rebuild of mount/unmount/network primitives;
- no storage pools, RAID/mergerfs lifecycle, formatting, fsck, or read-write mounts;
- no DNS, arbitrary routes, firewall, VLAN, Wi-Fi, bridge, or NetworkManager API;
- no automatic rollback claim for externally managed network state;
- no Phase 8 Docker/App Store work.

## Mandatory flow

    UI
      ↓
    Spring
      ↓
    authorization
      ↓
    AgentClient
      ↓
    agent validation
      ↓
    allow-list/direct API
      ↓
    Linux
      ↓
    audit

High-impact operations require explicit confirmation and safe failure.

---

# 23. Phase 8 — Docker & App Store Hardening

Status: PLANNED

## Objective

Harden the existing Docker/App Store functionality.

## Requirements

- Docker socket security
- container lifecycle authorization
- image handling
- application installation/removal
- volume security
- network security
- resource limits
- malicious-app analysis
- privilege-escalation analysis

Docker access must be treated as a highly privileged host capability.

---

# 24. Phase 9 — Monitoring, Notifications & Backups

Status: PLANNED

## Monitoring

- historical CPU
- RAM
- storage
- network
- temperature
- health state

## Notifications

- alert rules
- delivery channels
- failure handling
- notification history

## Backups

- configuration backup
- database backup
- application-data strategy
- restore procedure
- restore verification

A backup feature is incomplete until restore has been tested.

---

# 25. Phase 10 — Production Security Gate

Status: PLANNED

This is a release gate, not merely another feature.

## Authentication

- TLS
- secure cookies
- token expiration
- refresh rotation
- password security
- 2FA

## Authorization

- RBAC
- server-side enforcement
- no client-trusted role
- privileged identity separation

## Agent

- AF_UNIX only
- no TCP
- strict protocol
- allow-lists
- peer authentication
- audit
- systemd hardening
- minimal capabilities
- no arbitrary shell

## Application

- rate limiting
- dependency scanning
- secret handling
- error sanitization
- WebSocket security
- CSRF review

## Recovery

- backup
- restore
- rollback
- failure testing

## Deployment

- TLS
- firewall
- socket permissions
- service isolation

---

# 26. Phase 11 — Reverse Proxy, Updates & Self-management

Status: PLANNED

## Requirements

- reverse proxy management
- TLS integration
- certificate management
- update discovery
- update verification
- integrity verification
- health checks
- rollback

Self-update must have a recovery path.

---

# 27. Phase 12 — AI Operations Assistant

Status: PLANNED

## Objective

Add AI-assisted operations without bypassing NexOS authorization.

## Architecture

    User
      ↓
    AI assistant
      ↓
    authenticated user identity
      ↓
    RBAC
      ↓
    approved tool
      ↓
    Spring service
      ↓
    AgentClient where necessary
      ↓
    nexos-agent

AI must never receive:

- unrestricted root shell
- arbitrary command execution
- unrestricted filesystem access
- unrestricted Docker socket access

AI operations must inherit the user's authorization boundary.

---

# 28. Universal Verification Gate

A phase or stage becomes VERIFIED only when applicable checks pass.

## Requirements

- [ ] Functional requirements implemented
- [ ] Dependencies satisfied
- [ ] Out-of-scope items remain out of scope

## Code quality

- [ ] Formatting passes
- [ ] Compilation/build passes
- [ ] No known correctness-affecting build errors
- [ ] No accidental unrelated changes

## Automated tests

- [ ] Unit tests
- [ ] Integration tests
- [ ] Error-path tests
- [ ] Authorization tests
- [ ] Security tests

## Runtime

- [ ] Service starts
- [ ] Expected endpoint/socket exists
- [ ] Expected operation succeeds
- [ ] Expected failures fail correctly
- [ ] Logs are correct

## Security

- [ ] Privilege boundary preserved
- [ ] Authorization enforced server-side
- [ ] Invalid input rejected
- [ ] Injection/path attacks tested where relevant
- [ ] Resource limits tested
- [ ] Audit behavior verified
- [ ] No unintended network exposure

## Isolation

For root-capable or destructive functionality:

- [ ] Disposable VM used
- [ ] Harmless resource tested first
- [ ] Destructive operations not tested first on development host
- [ ] Cleanup completed

## Documentation

- [ ] Current status updated
- [ ] Verification commands recorded
- [ ] Evidence recorded
- [ ] Limitations recorded
- [ ] Next stage defined

---

# 29. Standard Verification Procedure

## Step 1 — Read authority

    DOCUMENTATION.md
        ↓
    Complete_Phases_and_Summerized.md
        ↓
    relevant task document
        ↓
    relevant architecture

## Step 2 — Inspect reality

Check:

- current source
- tests
- branch
- configuration
- runtime
- actual installed artifacts

Documentation never substitutes for source verification.

## Step 3 — Implement only the current scope

Do not silently implement future stages.

## Step 4 — Run automated tests

Run focused tests first, then the appropriate complete suite.

## Step 5 — Build

Build every affected component.

## Step 6 — Runtime verification

Exercise the real API/service/UI path.

## Step 7 — Security verification

Test invalid, unauthorized, malformed and boundary cases.

## Step 8 — Isolated verification

Use a disposable VM for privileged or destructive operations.

## Step 9 — Record evidence

Record:

- branch
- commit
- command
- environment
- result
- important output

## Step 10 — Update documentation

Only after evidence exists:

    IN PROGRESS
         ↓
    IMPLEMENTED
         ↓
    VERIFIED

---

# 30. Phase Dependency Graph

    Phase 0
      ↓
    Phase 1
      ↓
    Phase 2
      ↓
    Phase 3
      ↓
    Phase 4
      ↓
    Phase 5
      ├── Stage 1
      ├── Stage 2A
      ├── Stage 2B
      ├── Stage 2C
      ├── Stage 2D
      └── Stage 2E / 2E-B
              ↓
          Phase 6
              ↓
          Phase 7
              ↓
          Phase 8
              ↓
          Phase 9
              ↓
          Phase 10
              ↓
          Phase 11
              ↓
          Phase 12

Some non-privileged future work may be developed independently, but privileged host operations must respect the Phase 5 dependency.

---

# 31. Current Project State

At the time this document is written:

    Phase 0   VERIFIED
    Phase 1   VERIFIED
    Phase 2   VERIFIED
    Phase 3   VERIFIED
    Phase 4   VERIFIED

    Phase 5   VERIFIED for implemented current scope
      Stage 1      VERIFIED
      Stage 2A     VERIFIED
      Stage 2B     VERIFIED
      Stage 2C     VERIFIED
      Stage 2D     VERIFIED
      Stage 2E     VERIFIED
      Stage 2E-B   VERIFIED
      Stage 3      VERIFIED
      Stage 4B     VERIFIED for physical mount/unmount lifecycle and runtime rollback
      Stage 4C     VERIFIED
      Stage 4D     VERIFIED

    Phase 6   VERIFIED for implemented v1 scope
    Phase 7   PLANNED
    Phase 8   PLANNED
    Phase 9   PLANNED
    Phase 10  PLANNED
    Phase 11  PLANNED
    Phase 12  PLANNED

## Immediate resume point

1. Preserve the verified Stage 2E/2E-B transport and production peer-identity boundary.
2. Preserve the verified Phase 6 v1 terminal boundary and its isolated-VM evidence.
3. Preserve the verified Phase 5 privileged-agent boundary and its isolated-VM
   evidence for the implemented current scope.
4. Keep TLS/WSS, 2FA, production reverse-proxy controls, broader rate limiting,
   Docker hardening, and backup/restore verification in the later Phase 10
   production security gate.

---

# 32. AI Coding Agent Rules

Every future AI coding agent working on NexOS must:

1. Read DOCUMENTATION.md.
2. Read the current resumed roadmap.
3. Read the relevant task document.
4. Read the relevant architecture document.
5. Inspect actual source before modifying it.
6. Preserve completed functionality unless change is justified.
7. Never mark work VERIFIED without evidence.
8. Never bypass RBAC.
9. Never trust a role supplied by the frontend.
10. Never expose unrestricted root execution.
11. Never introduce a TCP root-agent interface.
12. Never use shell evaluation with user-controlled input.
13. Keep privileged operations allow-listed and validated.
14. Use isolated environments for dangerous operations.
15. Update current-state documentation when implementation status changes.
16. Preserve unrelated user changes.
17. Distinguish planned design from verified implementation.
18. If a test fails because of the verification environment, fix the harness/environment rather than weakening security.
19. Keep the next resume point explicit.
20. Leave enough evidence for another agent to continue without conversation history.

---

# 33. Completion Record Template

Use this structure for every completed stage:

    ## Stage X — Name

    Status: VERIFIED

    ### Implementation
    - ...

    ### Tests
    - command
    - result

    ### Runtime
    - command
    - result

    ### Security
    - check
    - result

    ### Isolated verification
    - environment
    - operation
    - result

    ### Evidence
    - branch:
    - commit:
    - logs:

    ### Known limitations
    - ...

    ### Outcome
    ...

    ### Next stage
    ...

---

# 34. Final Product Completion Definition

NexOS should not be called production complete merely because all feature pages exist.

Production readiness requires:

    Required product features
            +
    Security boundaries
            +
    Verification gates
            +
    Backup/restore verification
            +
    Deployment hardening
            +
    Failure/recovery testing
            +
    Documentation consistency
            +
    No unresolved critical security issue
            =
    Production-ready candidate

Phase 10 remains the production security gate even if feature development continues through Phases 11 and 12.

---

# 35. Source-of-Truth Summary

    WHAT SHOULD NEXOS BE?
        -> architectures/

    WHAT EXISTS RIGHT NOW?
        -> project_analysis/project-analysis.md

    WHAT DO WE DO NEXT?
        -> project_analysis/Complete_Phases_and_Summerized.md

    HOW DO WE IMPLEMENT A WORKSTREAM?
        -> project_analysis/task-*.md

    WHAT IS THE COMPLETE DEVELOPMENT/VERIFICATION MODEL?
        -> project_analysis/NEXOS_DEVELOPMENT_MASTER.md

    WHAT OVERRIDES CONVENIENCE IN SECURITY QUESTIONS?
        -> architectures/07-security-architecture.md

This specification exists so NexOS development can continue deterministically by humans or AI agents without depending on undocumented conversation history.
