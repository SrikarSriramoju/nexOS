# Task 03: Web Terminal (xterm.js + WebSocket + PTY)

**Priority:** 🔴 High  
**Difficulty:** Advanced  
**Estimated time:** 16–24 hours  
**Dependencies:** Task 04 (nexos-agent) must be completed first — the terminal relies on the agent for PTY allocation.  
**Blocked on:** None besides the agent.

**Implementation status:** VERIFIED for the v1 scope. See
[`task-03-web-terminal-verification.md`](./task-03-web-terminal-verification.md)
for the automated, isolated-VM, and security evidence.

---

## 🎯 Goal
Deliver a functional, secure web-based terminal in the browser using xterm.js, WebSocket, and a privileged agent for PTY allocation.

**Success criteria:**
- Terminal page loads and shows a shell prompt.
- User can type commands (e.g., `ls`, `pwd`, `top`, `vim`) and see output.
- Terminal resizes correctly when browser window changes (updates PTY rows/cols).
- Reconnect logic: if WS drops, attempt to resume same session for 30s.
- Security: only Admin role can open a terminal (Operator/Viewer denied).
- Audit log: session open/close events with user, timestamp, source IP.
- No root shell by default; shell runs as restricted `nexos-shell` user (or same as backend).
- Resource limits: max 4 concurrent sessions per user, idle timeout 15m.

---

## 🔍 Root cause
1. **TerminalPage.tsx** is a stub (lines 1-19) with only a placeholder and xterm icon.
2. **Zero backend implementation:** No `com.nexos.terminal` package exists — missing:
   - `TerminalWebSocketHandler.java` (WebSocket config + JWT ticket validation)
   - `TerminalService.java` (manages PTY sessions)
   - `TerminalController.java` (`/api/terminal/ticket` endpoint)
3. **Missing privileged agent:** No `nexos-agent` binary listening on Unix socket (`/run/nexos-agent.sock`) to allocate PTYs.
4. **No authentication flow for WS:** No ticket system (short-lived, single-use) to upgrade WS securely.
5. **No PTY allocation:** No real pseudo-terminal allocation (critical for `top`, `vim`, `ssh`).
6. **No security restrictions:** No role checking (Admin-only by default).
7. **No resource/abuse protection:** No concurrent session limits, idle timeouts.

---

## 🐛 Bugs

| ID | Location | Issue |
|----|----------|-------|
| B1 | TerminalPage.tsx:1-19 | Placeholder only — no xterm.js instance, no WS connection. |
| B2 | backend: no `com.nexos.terminal` package | Zero files — missing WebSocket handler, service, controller. |
| B3 | backend: no `AgentClient` or `nexos-agent` binary | No way to allocate PTY or spawn shell as restricted user. |
| B4 | AuthController/WebSocket | No `/api/terminal/ticket` endpoint to issue short-lived ticket for WS auth. |
| B5 | SecurityConfig | No WebSocket security config (must validate ticket before upgrade). |
| B6 | No audit logging for terminal sessions | Required by security architecture doc 7 §9. |
| B7 | No PTY allocation logic | Commands like `top` fail without a real PTY. |
| B8 | No session limits / idle timeout | Open to DoS via terminal spam. |

---

## ⚙️ Efficient workflow

Because the terminal depends on the privileged agent (Task 04), we will build the **backend WebSocket layer and frontend first**, assuming the agent API is available (we’ll mock it initially, then replace with real agent calls once Task 04 is done).  
Alternatively, we can build the agent first (Task 04) and then the terminal — but the task description below assumes we are doing the terminal *after* the agent exists.  
We’ll note where agent calls go.

### Phase 0: Prerequisite — ensure Task 04 (nexos-agent) is done
- Agent binary built and running, listening on Unix socket `/run/nexos-agent.sock`.
- Agent exposes `/v1/terminal/open` (POST `{user, cols, rows}` → returns `{sessionId, ptyFd}` or similar).
- Agent handles PTY allocation, spawns shell as restricted user, pipes bytes.

### Phase 1: Backend WebSocket layer
1. **Create `TerminalController.java`** (`POST /api/terminal/ticket`):
   - Validate JWT, issue random UUID ticket (valid 10s), store ticket → userId in cache (e.g., Caffeine or Redis).
   - Return ticket string.
2. **Create `TerminalWebSocketHandler.java`** (extend `TextWebSocketHandler` or use `@ServerEndpoint`):
   - Before the WebSocket upgrade: extract the `ticket` query param, validate against cache, immediately delete the ticket (single-use), and bind the validated ticket to the handshake attributes.
   - Extract userId from ticket cache, enforce role: only `ADMIN` allowed.
   - Call `agent.openTerminal(userId, cols, rows)` → get session handle.
   - Set up bidirectional piping: 
     - WS → agent (stdin): on WS message, write bytes to agent's PTY input.
     - agent → WS (stdout/stderr): on PTY data, send binary WS message.
   - On WS close: tell agent to close session (via `agent.closeTerminal(sessionId)`).
   - Log session start/end to audit log (user, timestamp, source IP, duration).
3. **Create `TerminalService.java`**:
   - Thin wrapper over `AgentClient` (to be written in Task 04) that manages terminal sessions.
   - Methods: `openTerminal(userId, cols, rows)`, `writeInput(sessionId, data)`, `closeSession(sessionId)`.
   - Handles connection to agent via Unix socket (using `java.nio.channels.SocketChannel` or a library).
4. **Wire WebSocket config** – add `@Configuration` registering the WS endpoint.
5. **Audit log**: reuse existing audit mechanism (likely via `AuditService` or direct to file/table).

### Phase 2: Frontend (TerminalPage.tsx)
1. Replace placeholder with actual xterm.js terminal:
   - Import `Terminal` from `xterm` and `fit` addon.
   - Create terminal instance, fit to container.
2. **WS connection flow**:
   - User clicks Terminal in sidebar → frontend calls `/api/terminal/ticket` (POST) to get ticket.
   - Open WS to `wss://host/ws/terminal?ticket=<ticket>` (note: use `wss` if backend is https; in dev we may use `ws`).
   - On open: terminal ready.
   - On message (binary): write data to terminal (`terminal.write(data)`).
   - On keypress: send data via WS (`ws.send(data)`).
   - On resize (`terminal.onResize`): send `{type: "resize", cols, rows}` as JSON text message.
   - On close: show reconnect button or auto-retry for 30s.
3. **UI polish**:
   - Show "Connecting…" / "Reconnecting…" status.
   - Display user and host in header.
   - Show recording notice if audit logging is on (from config).
   - Add dropdown to kill session, clear terminal.

### Phase 3: Security & robustness
4. **Role check**: enforce Admin-only in `TerminalWebSocketHandler` (step 1 above).
5. **Ticket validation**: short-lived (10s), single-use, stored in cache with userId.
6. **Concurrent sessions**: track per-user count in `TerminalService` (reject if >4).
7. **Idle timeout**: server-side — if no WS activity for N minutes, close session.
8. **Error handling**: WS errors → show toast; terminal errors → display in UI.
9. **Cleanup on server restart**: agent should reclaim orphaned PTYs; backend should on startup close any stale sessions.

### Phase 4: Verify
10. Manual: open terminal, run `ls -la`, `top`, `vim`, resize window.
11. Roles: log in as Operator/Viewer → Terminal nav item should be disabled or return 403.
12. Audit: check log for session open/close entries.
13. Resource: open 5 terminals → 5th should be rejected.

---

## ✅ Checklist

- [x] `TerminalController.java` exists with `/api/terminal/ticket` POST.
- [x] `TerminalWebSocketHandler.java` exists and is registered for `/ws/terminal`.
- [x] A dedicated AF_UNIX terminal bridge replaces a generic shell service.
- [x] Agent terminal stream allocates a real PTY and responds to `terminal.open`.
- [x] Frontend TerminalPage.tsx:
    - Creates xterm.js instance.
    - Gets ticket via POST `/api/terminal/ticket`.
    - Opens WS to `/ws/terminal?ticket=<ticket>`.
    - Writes WS binary data to terminal.
    - Sends keystrokes via WS.
    - Handles resize via WS JSON message.
    - Shows connection/status UI.
- [x] Role check: only Admin can open WS (non-Admins get 403).
- [x] Ticket is single-use and short-lived (10s).
- [x] Concurrent session limit per user (4).
- [x] Idle timeout (15m) enforced server-side.
- [x] Audit log contains terminal session open/close events.
- [x] No raw PTY allocation in Java — all via agent.
- [x] Shell runs as non-root user (verified via `whoami` inside terminal).

---

## 🧭 Routings checklist

| Endpoint | Method | Auth | Role | Purpose |
|----------|--------|------|------|---------|
| POST `/api/terminal/ticket` | POST | JWT cookie | any authenticated | Issue short-lived ticket |
| WS `/ws/terminal?ticket=<ticket>` | WS | ticket validation | Admin only | Binary stdin/stdout + JSON control |
| (Agent) POST `/v1/terminal/open` | POST | local socket trust | — | Allocate PTY, spawn shell |
| (Agent) POST `/v1/terminal/close/{id}` | POST | local socket trust | — | Close PTY/shell |
| (Agent) binary stream | — | — | — | PTY input/output |

Frontend pages:
- `src/features/terminal/TerminalPage.tsx` — main terminal UI.

---

## 🔒 Security
- **PTY allocation must happen in agent** (doc 04 §5) — never `Runtime.exec("bash")` in Java.
- **Shell runs as restricted user** (doc 06 §6): default to dedicated `nexos-shell` or same as backend `nexos` user; root only as explicit, re-authenticated opt-in (out of scope for v1).
- **WS upgrade only after ticket validation** — the handshake interceptor rejects missing, expired, replayed, non-Admin, or source-mismatched tickets before the server returns `101 Switching Protocols`.
- **Ticket is single-use and short-lived** (10s) — mitigates theft.
- **RBAC enforcement server-side** (doc 07 §6) — `@PreAuthorize` or manual check in WS handler for `ADMIN` role.
- **Audit log** (doc 07 §9) — log session start/end (user, timestamp, source IP).
- **Resource limits** (doc 06 §8): max concurrent sessions per user, idle timeout.
- **Input validation** (doc 07 §7): ticket must be valid UUID; cols/rows within sane range (e.g., 1-200).
- **No error leakage** — WS errors show generic "Connection failed" to client; logs contain details on server.

---

## ⚠️ Errors

| Scenario | Expected response | Frontend handling |
|----------|-------------------|-------------------|
| Non-Admin tries WS | WS handshake fails with 403 | Show "Not authorized" toast |
| Missing/invalid ticket | WS handshake fails with 401 | Show "Session expired; try again" |
| Ticket reused | second WS handshake fails with 401 | Same as above |
| Agent not reachable | WS handler throws → 502 | Show "System temporarily unavailable" |
| PTY allocation fails (agent) | WS handler returns 500 | Show "Failed to start terminal" |
| WS idle timeout | server closes WS with 1000 | Show "Disconnected due to inactivity" |
| User closes tab | WS client closes → server cleans up | No UI needed |
| Max sessions reached | WS handler rejects → 429 | Show "Too many terminal sessions" |
| Resize values out of range | agent ignores or clamps | No UI impact |

---

**Next step:** After the terminal is working, consider Task 02 (system pages) or Task 07 (auth/session hardening) if not already done.
