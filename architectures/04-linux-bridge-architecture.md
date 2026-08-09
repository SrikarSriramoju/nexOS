# 04 — Backend ↔ Linux OS Bridge Architecture

This is the most security-critical document in the set. It defines exactly how Spring Boot is allowed to touch the operating system, and — just as importantly — how it is *not* allowed to.

## 1. The core design decision

**Spring Boot never runs as root, and never has unrestricted shell access.** Two tiers:

```text
Tier 1 — Spring Boot (unprivileged "nexos" user)
    Handles: reading /proc & /sys, java.nio.file operations inside
    /DATA, talking to the Docker socket via a scoped group membership.

Tier 2 — nexos-agent (small Go/Rust binary, runs as root via systemd,
    listens ONLY on a local Unix domain socket, never on the network)
    Handles: mount/unmount, reboot/shutdown, network interface changes,
    package install, systemd service control.
```

Spring Boot talks to the agent over the Unix socket using a small, versioned, whitelisted API — never by asking it to run an arbitrary command string.

```text
React → Spring Boot (nexos user) → nexos-agent (root, local socket only) → Linux
```

## 2. What Spring Boot does directly (no agent needed)

### 2.1 Filesystem — `java.nio.file`

```java
Files.list(path);
Files.createDirectories(path);
Files.delete(path);
Files.move(src, dst);
Files.copy(src, dst);
Files.getFileStore(path);   // disk usage for a given mount
```

**Every path passed to these must go through `PathSandbox`** before use:

```text
Requested: "/Movies/../../etc/passwd"
     ↓ resolve against configured root (/DATA)
     ↓ normalize (java.nio.file.Path#normalize)
     ↓ verify result.startsWith(configuredRoot)
     → NOT inside /DATA → reject with 400, log as a security event
```

`PathSandbox` is a single, heavily unit-tested class. No controller or service constructs a `Path` from user input without routing through it first.

### 2.2 System metrics — `/proc`, `/sys`

```text
/proc/stat          → CPU utilization (delta between two reads)
/proc/meminfo        → RAM used/available/cached
/proc/uptime         → uptime
/proc/net/dev        → per-interface RX/TX byte counters (delta-based rate)
/proc/loadavg        → load average
/sys/class/thermal   → CPU temperature (useful on a Pi)
```

These are plain-text files under `/proc`; Spring Boot reads them with normal file I/O — no special privilege required, no agent involved.

### 2.3 Docker — via the Docker Engine API, not the CLI

The `nexos` user is added to the `docker` group (or, more restrictively, Spring Boot talks to a **rootless Docker** daemon — recommended, see doc 5 & 7) so it can reach `/var/run/docker.sock` and call the Docker Engine HTTP API (via `docker-java` or raw HTTP) directly. This is *not* a shell — it's a structured API (create container, start, stop, inspect, logs, stats). See doc 5 for full detail.

**Do not** call `ProcessBuilder("docker", ...)` in production. It's fine for a day-1 prototype but should be replaced before this leaves your LAN.

## 3. What requires the privileged agent

Anything that needs root on a real Linux system:

```text
Mount / unmount a filesystem
Create/format a storage pool (mergerfs config, mkfs)
Reboot / shutdown
Change network interface configuration
Install a system package (apt)
Start/stop/enable a systemd unit
Open the PTY for the web terminal (the shell itself typically
   should run as a restricted, non-root system user — see doc 6 —
   but the PTY allocation and process spawn happens agent-side)
```

## 4. Agent API design

The agent exposes a **small, explicit, versioned set of operations** — never `agent.exec(anyCommand)`.

```text
POST /v1/mount        { device, mountPoint, filesystem, options }
POST /v1/unmount       { mountPoint }
POST /v1/pool/create    { name, devices[], strategy: mergerfs|raid }
POST /v1/system/reboot
POST /v1/system/shutdown
POST /v1/network/interface  { name, config }
POST /v1/package/install    { name }   # allow-listed package names only
POST /v1/service/restart     { unit }  # allow-listed unit names only
POST /v1/terminal/open        { user, cols, rows } → returns a session handle
```

Each handler on the agent side:
1. Validates the request against a strict schema (types, ranges, allow-lists for package/unit names — free-text shell strings never reach `exec`).
2. Performs the operation using direct syscalls or well-known Go/Rust libraries (e.g., `golang.org/x/sys/unix.Mount`) rather than shelling out wherever avoidable.
3. Where shelling out is unavoidable (e.g., `mkfs.ext4`), builds the argv array programmatically — never string-concatenates user input into a shell command (no `sh -c "..."`, ever).
4. Logs the action with the calling user identity (passed through from Spring Boot) for the audit trail.

## 5. Transport between Spring Boot and the agent

```text
Unix domain socket: /run/nexos-agent.sock
Permissions: 0660, owned by root:nexos-agent-clients
"nexos" user added to nexos-agent-clients group — nothing else can reach it
No TCP listener, ever — this must never be reachable from the network,
   even accidentally via 0.0.0.0 binding.
Optional extra hardening: mTLS over the socket, or a shared HMAC secret
   per request, if you want defense-in-depth beyond filesystem permissions.
```

## 6. Failure modes to design for

```text
Agent process crashed/not running  → AgentClient throws
   AgentUnavailableException → 502 to frontend, "system operations
   temporarily unavailable," metrics/docker/files keep working since
   they don't depend on the agent.

Agent socket permission misconfigured → fail loud at Spring Boot
   startup with a clear error, don't silently degrade.

Partial failure mid-operation (e.g., pool creation fails after
   formatting one disk) → agent must report structured partial-progress
   state so the UI can show "failed at step 2 of 4" rather than a
   generic error.
```

## 7. Why not just run Spring Boot as root?

Because Spring Boot is the process directly reachable from the browser and thus from the internet if you ever port-forward or misconfigure the reverse proxy. Any request-handling bug, dependency vulnerability, or deserialization issue in that process would otherwise be an instant full-system compromise. Splitting root-capable operations into a tiny, narrowly-scoped agent means the attack surface that actually has root is a few hundred lines of reviewable code, not an entire web framework and its dependency tree.
