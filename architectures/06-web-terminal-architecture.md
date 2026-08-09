# 06 — Web Terminal Architecture

A browser-based terminal is effectively **remote shell access to your server**. Treat it as the single highest-risk feature in the whole platform and design it last, after auth/RBAC (doc 7) is solid.

## 1. High-level flow

```text
Browser (xterm.js)
     │  WSS, authenticated
     ▼
Spring Boot TerminalWebSocketHandler
     │  validates auth + role BEFORE opening anything
     │  Unix socket request to agent
     ▼
nexos-agent
     │  allocates a real PTY, spawns a shell process
     ▼
Linux (bash/sh) running as a RESTRICTED system user, not root
```

## 2. Frontend

- **xterm.js** renders the terminal; it does not interpret commands — it's a display + input surface.
- One WebSocket connection per terminal tab; support multiple tabs by opening multiple sockets, each mapped to its own PTY session on the backend.
- On resize, send `{ type: "resize", cols, rows }` control messages over the same socket so the PTY's window size stays in sync (needed for `top`, `vim`, etc. to render correctly).
- Reconnect logic: on drop, attempt to resume the same session for a short grace window (e.g., 30s) rather than immediately killing the shell — mirrors how `tmux`/`screen` "detach" behavior feels, without needing to actually shell out to tmux.

## 3. Backend session handling

```text
TerminalWebSocketHandler
   onConnect(session):
      1. Verify JWT from the ticket (see §5) — reject unauthenticated
         connections before any process is spawned.
      2. Check role: only Admin (and optionally Operator, if you want
         that granularity) may open a terminal — see doc 7 RBAC.
      3. Call agent.openTerminal(userId, cols, rows) → returns a
         session id + a stream handle over the agent's Unix socket.
      4. Pipe bytes bidirectionally: browser → Spring Boot → agent →
         PTY, and PTY output → agent → Spring Boot → browser.
      5. Log session start (user, timestamp, source IP) to the audit log.

   onMessage(data): forward raw bytes to the PTY (input) or handle
      control messages (resize).

   onClose(): tell the agent to terminate the PTY/shell process,
      log session end + duration to the audit log.
```

## 4. PTY allocation — why it must be a real PTY

Commands like `top`, `vim`, `less`, `ssh`, and anything using readline need an actual pseudo-terminal, not just piped stdin/stdout — without one you get broken cursor control, no job control, and tools that detect "not a tty" and refuse to run interactively. The agent (Go/Rust) allocates this using the OS's PTY facilities (e.g., Go's `github.com/creack/pty`) and execs the shell attached to it — never `Runtime.exec("bash")` from Java treated as if it were a terminal.

## 5. Authentication for the WebSocket itself

WebSocket upgrade requests can't easily carry an `Authorization: Bearer` header from a browser in all cases, and you don't want a long-lived JWT sitting in a URL query string where it can leak into logs. Use a **short-lived, single-use ticket**:

```text
1. Frontend already has a valid session (access token in memory).
2. POST /api/terminal/ticket → backend issues a random, single-use
   ticket (valid ~10 seconds, tied to the userId).
3. Frontend opens wss://.../ws/terminal?ticket=<ticket>.
4. Backend validates + immediately invalidates the ticket, upgrades
   the connection, now treats it as an authenticated session tied
   to that userId for the socket's lifetime.
```

## 6. What user does the shell run as?

**Never root by default.** Options, from safest to most permissive:

```text
A. Dedicated "nexos-shell" system user, same privilege tier as the
   nexos backend user — good default. User can still `sudo` for
   specific pre-approved commands if you configure a narrow
   /etc/sudoers.d/nexos-shell allow-list (e.g., only `systemctl
   restart <specific units>`), rather than blanket sudo.

B. Root, only if the Admin explicitly opts in per-session via a
   "Run as root" toggle that requires re-authentication (password
   or 2FA prompt) immediately before that session opens. Log this
   distinctly and loudly in the audit log.
```

Default to A. Make B an explicit, friction-full opt-in — most day-to-day server admin (checking logs, restarting a container, editing a config file under `/DATA`) doesn't need root.

## 7. Session recording (recommended)

Log terminal sessions the same way `script(1)` or SSH bastion hosts do: capture the byte stream (input and/or output) to a file under a NexOS-managed audit directory, associated with the session id, user, and timestamp. This is invaluable for after-the-fact "what happened" investigation and is standard practice for any system offering shell access through a web UI. Make this configurable (on by default for Admin sessions) and be transparent about it in the UI ("This session is being logged for security auditing").

## 8. Resource/abuse protection

```text
- Limit concurrent terminal sessions per user (e.g., 4)
- Idle timeout: auto-close a PTY after N minutes of no input (configurable)
- The agent should refuse to spawn terminal sessions if system load
  is critically high, to avoid a terminal-spam DoS against a
  resource-constrained device like a Raspberry Pi
```
