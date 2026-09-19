# Task 04: nexos-agent Privileged Bridge (Unix Socket)

**Priority:** 🔴 High  
**Difficulty:** Advanced  
**Status:** HISTORICAL MASTER TASK — Phase 5 implementation has been completed incrementally; current work is tracked by the Phase 5 stage documents and `NEXOS_DEVELOPMENT_MASTER.md`.  
**Dependencies:** Spring Boot AgentClient and production OS peer identity are VERIFIED.  
**Required for:** Task 03 (Web Terminal) and Task 02 (system/storage/network settings that need privileged ops like mount/reboot).

---

## 🎯 Historical Goal
Build and deploy a small, hardened privileged agent (`nexos-agent`) that runs as root via systemd, listens ONLY on a local Unix domain socket (`/run/nexos-agent.sock`), and exposes a versioned, whitelisted API for Spring Boot to delegate root-capable operations.

**Success criteria:**
- Agent binary compiled and installed (location: `/usr/local/bin/nexos-agent` or similar).
- Systemd service unit (`nexos-agent.service`) runs the agent as root, restarts on failure.
- Unix socket at `/run/nexos-agent.sock` with permissions `0660`, owned by `root:nexos-agent-clients`, Spring Boot `nexos` user added to that group.
- Agent validates every request against a strict schema (types, ranges, allow-lists) — **no `exec(anyString)`**.
- Implements at least the subset needed for Phase 4:
    - `/v1/terminal/open` → allocate PTY, spawn shell as restricted user, return session handle.
    - `/v1/system/reboot` and `/v1/system/shutdown`.
    - `/v1/network/interface` → change interface config (IP, netmask, up/down).
    - `/v1/package/install` → install allow-listed package (apt).
    - `/v1/service/restart` → restart allow-listed systemd unit.
    - `/v1/mount` and `/v1/unmount` → mount/unmount filesystems (for Storage page).
    - `/v1/pool/create` → create mergerfs/storage pool.
- Agent logs every action (user, action, result, timestamp) to audit trail (same location/log format as Spring Boot).
- Agent drops privileges where possible (e.g., after PTY allocation, shells run as non-root user).
- No TCP listener, ever — agent refuses to bind TCP even by mistake.
- Health check: Spring Boot can ping agent via a no-op method (e.g., `/v1/ping`).

---

## 🔍 Historical root cause
- **Zero agent codebase:** The `com.nexos.agent` package (or equivalent) does not exist anywhere in the repository.
- **No Unix socket listener** — Spring Boot has no way to reach a privileged process.
- **Architecture doc 04** explicitly mandates this two-tier model: Spring Boot (unprivileged) → nexos-agent (root, local socket) → Linux. Currently all privileged-seeming operations (if any) would have to be done directly by Spring Boot, which is unacceptable per the threat model (doc 07 §1).
- **Missing dependencies**: The project currently has no Go or Rust toolchain configured; we must decide on implementation language and add it.

---

## 🐛 Bugs

| ID | Location | Issue |
|----|----------|-------|
| B1 | No `com.nexos.agent` package | Zero agent code — cannot perform any root operations. |
| B2 | No Unix socket listener | Spring Boot cannot talk to privileged process. |
| B3 | No systemd service | Agent would not start automatically on boot. |
| B4 | No PTY allocation logic | Terminal cannot work (Task 03 blocked). |
| B5 | No audit logging for agent actions | Violates security architecture doc 7 §9. |
| B6 | No input validation/schema enforcement | Risk of command injection if agent ever shells out. |
| B7 | No role/user propagation | Agent must know which Spring Boot user initiated the request for audit. |
| B8 | No health/ping endpoint | Spring Boot cannot detect agent downtime gracefully. |

---

## ⚙️ Efficient workflow

We need to select an implementation language. Given the existing JVM ecosystem, **Java** would allow sharing code (e.g., data models, validation) with the backend, but the agent needs to be tiny and have minimal attack surface. **Go** or **Rust** are excellent choices for a small, static binary with excellent syscall/Pty support. Since the architecture docs mention Go/Rust, we’ll use **Go** for its simplicity and standard library.

If the project already has a Go module, we’ll add to it; otherwise we’ll create `agent/` at the repo root.

### Phase 0: Layout & language choice
1. Create `agent/` directory at repo root (parallel to `backend/` and `frontend/`).
2. Initialize Go module: `go mod init github.com/yourorg/nexos-agent` (or similar).
3. Add `.gitignore` for agent (`/agent/` if not already ignored).
4. Ensure Dockerfile or dev setup can build the agent (we’ll handle later).

### Phase 1: Agent skeleton
5. Write `main.go`:
   - Parse flags: `--socket=/run/nexos-agent.sock` (default).
   - Set up Unix socket listener with `net.Listen("unix", socketPath)`.
   - Per connection: spawn a goroutine to handle requests.
   - Read JSON request, validate against schema, dispatch to handler.
   - Write JSON response.
   - Log every request (userId from header, verb, path, result) to stdout (to be captured by journald/syslog).
   - Graceful shutdown on SIGTERM.
6. Define request/response structs for each endpoint (we’ll start with the subset above).
7. Implement a `validate` function for each endpoint that checks:
   - Content-Type: `application/json`.
   - Required fields present and of correct type.
   - String lengths bounded.
   - Numeric ranges (e.g., cols/rows 1–200).
   - Allow-lists for package names, unit names, interface names, etc.

### Phase 2: Implement handlers (examples)
8. **`POST /v1/terminal/open`**
   - Extract `userId` (passed from Spring Boot via header, e.g., `X-Nexos-User-Id`).
   - Allocate PTY using `golang.org/x/sys/unix` or `github.com/creack/pty`.
   - Spawn shell (`/bin/bash`) attached to PTY, **as a restricted user**:
       - Option A: setuid to `nexos-shell` (precreated system user with same UID as backend `nexos`).
       - Option B: keep as root but drop capabilities via `prctl(PR_SET_KEEPCAPS, 0)` and use `CAP_DROP_ALL` — but better to run as non-root.
   - Return `{ sessionId: string, ptyIn: uintptr, ptyOut: uintptr }` or simpler: just a session identifier; the actual PTY fd passing will be via Unix file descriptor forwarding (`SCM_RIGHTS`) over the same socket.
       - Actually, we can avoid fd passing: after PTY allocation, the agent **keeps the PTY master fd open** and proxies bytes over the Unix socket (same connection or a multiplexed stream). Simpler: agent reads from PTY master and writes to socket, and vice-versa.
   - For v1, we can have the agent **hold the PTY and proxy** — the backend WebSocket handler will then talk to the agent over a dedicated Unix socket connection per terminal (not the main RPC socket). This avoids fd passing complexity.
   - So handler does: allocate PTY, spawn shell, then hijack the connection to become a bidirectional pipe (PTY <-> agent socket). When either side closes, clean up.
9. **`POST /v1/system/reboot`**
   - Validate: no body needed (or `{}`).
   - Call `syscall.Reboot(syscall.LINUX_REBOOT_CMD_RESTART)`.
10. **`POST /v1/system/shutdown`**
    - Similar, use `LINUX_REBOOT_CMD_POWER_OFF`.
11. **`POST /v1/network/interface`**
    - Body: `{ name: string, config: { address?: string, netmask?: string, gateway?: string, up?: boolean } }`
    - Use `netlink` or `golang.org/x/sys/unix` to set interface up/down and assign address.
12. **`POST /v1/package/install`**
    - Body: `{ name: string }`
    - Validate `name` against allow-list (e.g., `["curl", "htop", "vim", "git"]`).
    - Run `/usr/bin/apt-get update && /usr/bin/apt-get install -y <name>` (no shell — use `exec.Command` with argv array).
13. **`POST /v1/service/restart`**
    - Body: `{ name: string }`
    - Validate against allow-list of systemd units (e.g., `["nginx", "docker", "pihole"]`).
    - Run `/bin/systemctl restart <name>`.
14. **`POST /v1/mount`**
    - Body: `{ device: string, mountPoint: string, filesystem?: string, options?: string }`
    - Validate `mountPoint` starts with `/DATA/` (or use PathSandbox-equivalent logic — agent must have its own sandbox to `/DATA` if it ever touches files).
    - Call `mount(syscall, device, mountPoint, filesystem, options)`.
15. **`POST /v1/pool/create`** (mergerfs example)
    - Body: `{ name: string, devices: []string, strategy: "mergerfs"|"raid" }`
    - For mergerfs: create config file in `/etc/mergerfs/` and launch mergerfs daemon.
    - For simplicity, we can treat this as future work and leave stubbed.

### Phase 3: Security hardening
16. **Run agent as root** (required for PTY, mount, etc.) but:
    - Immediately after socket bind, call `prctl(PR_SET_DUMPABLE, 0)` to disable core dumps.
    - Keep only minimal capabilities needed (we can start with full cap set and drop via `capsh` later, but for v1 we accept root binary — note the risk and document mitigation).
17. **Socket permissions**: after creating socket, `chown(root:nexos-agent-clients)` and `chmod(0660)`.
18. **Input validation**: never `exec` with user input in a shell string. Always use `exec.Command` with argv array.
19. **Audit logging**: log to stdout in JSON format: `{timestamp, userId, action, resource, result, error?}`. Spring Boot can forward this to its audit log or agent can write to a file (`/var/log/nexos-agent/audit.log`) with append-only permissions.
20. **No TCP listener**: before `Listen`, assert `socketPath` does not contain `:` or is not a TCP address; optionally bind to Unix socket only and error if address looks like host:port.

### Phase 4: Spring Boot Java AgentClient
21. In `backend/src/main/java/com/nexos/agent/` create:
    - `AgentClient.java` — thin wrapper over Unix socket (`java.nio.channels.SocketChannel` or use `netty` if already in deps; otherwise plain Java).
    - Methods matching each endpoint: `openTerminal(String userId, int cols, int rows)`, `reboot()`, `shutdown()`, etc.
    - Each method: marshal JSON, write to socket, read response, unmarshal, throw on error.
    - Connection pooling: open socket per call or keep open; for simplicity, open/close per RPC (Unix socket connect is fast).
22. Update `SystemController`, future `TerminalController`, etc. to inject and use `AgentClient`.
23. Wire the Unix socket path via `@Value("${nexos.agent.socket:/run/nexos-agent.sock}")`.

### Phase 5: Systemd service & deployment
24. Create `packaging/nexos-agent.service`:
    ```ini
    [Unit]
    Description=NexOS Privileged Agent
    After=network.target

    [Service]
    Type=simple
    ExecStart=/usr/local/bin/nexos-agent --socket=/run/nexos-agent.sock
    RootDirectory=/var/run/nexos-agent
    PrivateTmp=yes
    ProtectSystem=full
    ProtectHome=yes
    NoNewPrivileges=yes
    PrivateDevices=yes
    ProtectKernelTunables=yes
    ProtectKernelModules=yes
    ProtectControlGroups=yes
    RestrictAddressFamilies=AF_UNIX AF_INET AF_INET6   # or just AF_UNIX if we want to be strict
    RestrictRealtime=yes
    RestrictNamespaces=yes
    SystemCallArchitectures=native
    MemoryDenyWriteExecute=yes
    RestrictSUIDSGID=yes
    User=root
    Group=root
    ```
25. Create packaging instructions in `DEPLOYMENT.md` or similar:
    - Build agent: `go build -o nexos-agent ./agent`
    - Copy binary to `/usr/local/bin/nexos-agent`.
    - Create group `nexos-agent-clients`: `groupadd -r nexos-agent-clients`.
    - Add `nexos` user to group: `usermod -a -G nexos-agent-clients nexos`.
    - Ensure `/run/nexos-agent.sock` directory exists (`tmpfiles.d` config or service RuntimeDirectory).
    - Enable and start: `systemctl enable --now nexos-agent.service`.
26. Update Dockerfile (if agent should run inside container) **or** note that agent runs on host and container accesses host Unix socket via bind-mount (`/run/nexos-agent.sock:/run/nexos-agent.sock`). Per doc 04, the agent runs on the host, so we will **not** put it in the container; instead we will modify the Docker run command to bind-mount the socket.

### Phase 6: Verify
27. Manual:
    - `systemctl status nexos-agent` → active.
    - `ls -l /run/nexos-agent.sock` → `srw-rw---- 1 root nexos-agent-clients`.
    - Spring Boot logs show successful agent connection on startup.
    - Trigger a terminal open → see shell prompt.
    - Trigger a reboot (in test VM only!) → agent calls reboot syscall.
    - Audit log contains entries for each agent action.
28. Automated:
    - Unit tests for AgentClient (mock socket).
    - Integration test: spin up agent, make RPC calls, validate responses.
    - `go test ./...` for agent logic.

---

## ✅ Checklist

- [ ] `agent/` directory with Go module (`go.mod`).
- [ ] `main.go` implements Unix socket server with JSON RPC.
- [ ] Agent validates every request against strict schema (no loose unmarshaling).
- [ ] Implements at least: `/v1/terminal/open`, `/v1/system/reboot`, `/v1/system/shutdown`, `/v1/network/interface`, `/v1/package/install`, `/v1/service/restart`, `/v1/mount`, `/v1/unmount`, `/v1/pool/create`.
- [ ] Agent logs each action (userId, verb, path, result) to stdout or audit file.
- [ ] Agent drops privileges where possible (e.g., shells run as non-root user).
- [ ] Unix socket permissions: `0660`, owned by `root:nexos-agent-clients`.
- [ ] Spring Boot `nexos` user is member of `nexos-agent-clients` group.
- [ ] `AgentClient.java` exists in backend and is used by controllers.
- [ ] Systemd service unit installed and enabled.
- [ ] Health check: `AgentClient.ping()` returns true when agent reachable.
- [ ] No TCP listener — agent only binds Unix socket.
- [ ] Audit log contains agent actions (user, action, timestamp).

---

## 🧭 Original routing specification

Agent RPC (Unix socket, JSON):

| Method | Path | Request shape | Response shape | Notes |
|--------|------|---------------|----------------|-------|
| POST | `/v1/terminal/open` | `{userId: string, cols: int, rows: int}` | `{sessionId: string}` or hijack connection for PTY proxy | PTY allocation + shell spawn |
| POST | `/v1/system/reboot` | `{}` | `{}` | Reboot syscall |
| POST | `/v1/system/shutdown` | `{}` | `{}` | Power-off syscall |
| POST | `/v1/network/interface` | `{name: string, config: {...}}` | `{}` | Set IP, netmask, up/down |
| POST | `/v1/package/install` | `{name: string}` | `{}` | Install via apt (allow-list) |
| POST | `/v1/service/restart` | `{name: string}` | `{}` | systemctl restart (allow-list) |
| POST | `/v1/mount` | `{device: string, mountPoint: string, fs?: string, opts?: string}` | `{}` | mount syscall |
| POST | `/v1/unmount` | `{mountPoint: string}` | `{}` | umount syscall (with MNT_FORCE?) |
| POST | `/v1/pool/create` | `{name: string, devices: [], strategy: string}` | `{}` | mergerfs raid |
| POST | `/v1/ping` | `{}` | `{pong: true}` | health check |

Backend → Agent (via `AgentClient.java`):
- `TerminalController` calls `agentClient.openTerminal(userId, cols, rows)`.
- `SystemController` (future) calls `agentClient.reboot()`, etc.
- `StoragePage` may call `agentClient.mount(...)`.

Frontend → TerminalPage (WebSocket) → TerminalController → AgentClient → Agent:
- Separate concern: terminal uses WebSocket + ticket system (Task 03) to talk to `TerminalController`, which then uses `AgentClient` to ask agent for PTY.

---

## 🔒 Security
- **Principle of least privilege**: agent runs as root but only performs explicitly whitelisted operations.
- **Input validation** (doc 07 §7): every field validated; no shell strings; use `exec.Command` with argv array.
- **Audit logging** (doc 07 §9): log userId (from header), action, resource, result.
- **Unix socket only** (doc 04 §5): no TCP listener; socket permissions restrict to `root:nexos-agent-clients`.
- **No command injection**: agent never concatenates user input into a shell command.
- **PTY allocation in agent** (doc 06 §5): never `Runtime.exec("bash")` in Java.
- **Shell runs as restricted user** (doc 06 §6): after PTY spawn, drop to `nexos-shell` or same UID as backend.
- **Resource limits**: agent could enforce max concurrent terminals per user (track in memory).
- **Error handling**: do not leak stack traces; return generic error messages to caller (but log details internally).
- **Secrets**: agent has no secrets of its own; trust is via socket filesystem permissions.

---

## ⚠️ Original error model

| Scenario | Expected agent response | Backend handling |
|----------|-------------------------|------------------|
| Invalid JSON | 400 Bad Request `{error: "Invalid JSON"}` | AgentClient throws → controller returns 502 |
| Missing required field | 400 `{error: "Missing field: userId"}` | same |
| Field out of range (cols=0) | 400 `{error: "cols must be between 1 and 200"}` | same |
| Command not in allow-list (e.g., `package install curl` if curl not allowed) | 400 `{error: "Package not allowed"}` | same |
| PTY allocation fails (system out of ptys) | 500 `{error: "Failed to allocate PTY"}` | same |
| Agent not running (socket connect refused) | dial error → AgentClient throws | Controller catches → 503 with "system temporarily unavailable" |
| Invalid mount path (outside /DATA) | 400 `{error: "Mount point not allowed"}` | same |
| Reboot/shutdown called by non-admin | 403 `{error: "Insufficient privileges"}` (agent checks X-Nexos-User-Id role via header) | same |
| Agent internal error (e.g., exec fails) | 500 `{error: "Internal error"}` (log contains details) | same |

---

**Next step:** After the agent is built and tested, proceed to Task 03 (Web Terminal) which uses it for PTY allocation, then Task 02 (system/storage/network pages) for mount/reboot/etc. Agent enables privileged features across multiple task streams.