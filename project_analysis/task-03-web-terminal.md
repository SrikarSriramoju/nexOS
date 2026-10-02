# Task 03: Web Terminal (xterm.js + WebSocket + PTY)

**Priority:** 🔴 High  
**Difficulty:** Advanced  
**Estimated time:** 16–24 hours  
**Dependencies:** Task 04 (nexos-agent) must be completed first — the terminal relies on the agent for PTY allocation.  
**Blocked on:** None besides the agent.

> **Stage 5 transport decision:** the frozen NexOS v1 request/response RPC on `/run/nexos-agent.sock` is not reused for interactive PTY bytes. The agent uses a dedicated Unix-only terminal stream socket (`/run/nexos-terminal.sock`) with a strict JSON open handshake followed by session-scoped terminal I/O. The older `/v1/terminal/open` HTTP-style agent examples below are historical task wording and must not be implemented as a second HTTP/TCP API.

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
3. **Missing privileged agent:** No PTY session listener/manager is implemented yet.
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
| B3 | `agent/` | No PTY session listener or PTY allocation implementation. |
| B4 | AuthController/WebSocket | No `/api/terminal/ticket` endpoint to issue short-lived ticket for WS auth. |
| B5 | SecurityConfig | No WebSocket security config (must validate ticket before upgrade). |
| B6 | No audit logging for terminal sessions | Required by security architecture doc 7 §9. |
| B7 | No PTY allocation logic | Commands like `top` fail without a real PTY. |
| B8 | No session limits / idle timeout | Open to DoS via terminal spam. |

---

## ⚙️ Efficient workflow

Build the **agent PTY/session layer first**, then the backend WebSocket layer, then the frontend. The agent is the only component allowed to allocate the PTY and spawn the restricted shell.

### Phase 0: Prerequisite — establish the agent terminal transport
- Agent exposes `/run/nexos-terminal.sock` as a Unix-only stream socket; it must never bind TCP.
- Caller is restricted by Unix socket permissions and `SO_PEERCRED` to the trusted `nexos-backend` identity.
- The first frame is a strict JSON `open` request containing `version`, `requestId`, `userId`, `role`, `type`, `cols`, and `rows`.
- v1 policy is Admin-only; the agent independently rejects Operator/Viewer before spawning a PTY.
- PTY allocation, shell spawning, resize, input, output, and close are handled by the agent-side session manager.
- The shell runs as a restricted non-root user by default.
- Interactive terminal bytes are session data and are not parsed as NexOS RPC requests or shell command strings by the agent.

### Phase 1: Backend WebSocket layer
1. **Create `TerminalController.java`** (`POST /api/terminal/ticket`):
   - Validate JWT, issue random single-use ticket (valid 10s), store ticket → authenticated user identity.
   - Return ticket string.
2. **Create `TerminalWebSocketHandler.java`** (Spring WebSocket handler):
   - On handshake: extract `ticket`, validate it, immediately invalidate it (single-use).
   - Enforce role: only `Admin` may open a terminal in v1.
   - Connect to the agent terminal Unix socket and send the authenticated `open` frame.
   - Pipe browser terminal input to the agent session and agent PTY output back to the browser.
   - Forward resize control messages after validating rows/cols.
   - On WS close: close the agent session and record the session end.
3. **Create `TerminalService.java`**:
   - Manage the backend side of the agent terminal stream.
   - Enforce max 4 concurrent sessions per user and coordinate the 30s reconnect grace period.
   - Never allocate the PTY in Java.
4. **Wire WebSocket config** – register the WS endpoint.
5. **Audit log**: reuse existing audit mechanism for terminal session start/end with user, timestamp, source IP, target/session id, and outcome.

### Phase 2: Frontend (TerminalPage.tsx)
1. Replace placeholder with actual xterm.js terminal:
   - Import `Terminal` from `xterm` and fit addon.
   - Create terminal instance, fit to container.
2. **WS connection flow**:
   - User clicks Terminal in sidebar → frontend calls `/api/terminal/ticket` (POST) to get ticket.
   - Open WSS to `/ws/terminal?ticket=<ticket>` when the application uses HTTPS (WS is acceptable for local development).
   - On open: terminal ready.
   - On message (binary): write data to terminal (`terminal.write(data)`).
   - On keypress: send data via WS.
   - On resize: send `{type:"resize",cols,rows}` control message.
   - On close: attempt resume for up to 30s, then show a terminal-session-ended state.
3. **UI polish**:
   - Show "Connecting…" / "Reconnecting…" status.
   - Display user and host in header.
   - Show recording notice if audit logging is on.
   - Add controls to close session and clear terminal.

### Phase 3: Security & robustness
4. **Role check**: enforce Admin-only in both backend and agent.
5. **Ticket validation**: short-lived (10s), single-use, stored with authenticated identity.
6. **Concurrent sessions**: track per-user count in `TerminalService`; reject above 4.
7. **Idle timeout**: server-side — close session after 15m without terminal activity.
8. **Error handling**: WS errors are generic to the browser; detailed diagnostics stay server-side.
9. **Cleanup on server restart**: agent reclaims orphaned PTYs; backend closes stale session state.
10. **Agent resource protection**: enforce limits before PTY creation and after session creation.

### Phase 4: Verify
11. Manual: open terminal, run `ls -la`, `top`, `vim`, resize window.
12. Roles: log in as Operator/Viewer → terminal open must be rejected.
13. Transport: confirm the agent has no TCP terminal listener and terminal socket is Unix-only.
14. Audit: check log for session open/close events.
15. Resource: open 5 terminals → 5th should be rejected.
16. Security: verify `whoami` inside terminal is non-root.

---

## ✅ Checklist

- [ ] `TerminalController.java` exists with `/api/terminal/ticket` POST.
- [ ] `TerminalWebSocketHandler.java` exists and is registered for `/ws/terminal`.
- [ ] `TerminalService.java` wraps the agent terminal stream.
- [ ] Agent terminal socket exists at `/run/nexos-terminal.sock` and is Unix-only.
- [ ] Agent validates the open frame before PTY creation.
- [ ] Frontend TerminalPage.tsx:
    - Creates xterm.js instance.
    - Gets ticket via POST `/api/terminal/ticket`.
    - Opens WS to `/ws/terminal?ticket=<ticket>`.
    - Writes WS binary data to terminal.
    - Sends keystrokes via WS.
    - Handles resize via WS JSON control message.
    - Shows connection/status UI.
- [ ] Role check: only Admin can open a terminal (backend + agent).
- [ ] Ticket is single-use and short-lived (10s).
- [ ] Concurrent session limit per user (4).
- [ ] Idle timeout (15m) enforced server-side.
- [ ] Audit log contains terminal session open/close events.
- [ ] No raw PTY allocation in Java — all via agent.
- [ ] Shell runs as non-root user (verified via `whoami` inside terminal).

---

## 🧭 Routings checklist

| Endpoint | Method | Auth | Role | Purpose |
|----------|--------|------|------|---------|
| POST `/api/terminal/ticket` | POST | JWT cookie | any authenticated | Issue short-lived ticket |
| WS `/ws/terminal?ticket=<ticket>` | WS | ticket validation | Admin only | Terminal browser stream |
| Agent `/run/nexos-terminal.sock` | Unix stream | local socket trust + Admin open-frame policy | Admin only | Allocate and stream PTY |

Frontend pages:
- `src/features/terminal/TerminalPage.tsx` — main terminal UI.

---

## 🔒 Security
- **PTY allocation must happen in agent** — never `Runtime.exec("bash")` in Java.
- **Shell runs as restricted user**: default to dedicated `nexos-shell` or same as backend `nexos` user; root is out of scope for v1.
- **WS upgrade only after ticket validation** — prevents unauthenticated WS connections.
- **Ticket is single-use and short-lived** (10s) — mitigates theft.
- **RBAC enforcement server-side** — backend and agent both enforce Admin-only in v1.
- **Audit log** — log session start/end (user, timestamp, source IP, session id, outcome).
- **Resource limits** — max concurrent sessions per user and idle timeout.
- **Input validation** — ticket validation plus terminal cols/rows bounded to the agent's protocol limits.
- **No error leakage** — WS errors show generic messages to the client; detailed diagnostics stay server-side.
- **No TCP terminal transport** — agent terminal transport is Unix-only.

## ⚠️ Errors

| Scenario | Expected response | Frontend handling |
|----------|-------------------|-------------------|
| Non-Admin tries WS | WS handshake fails with 403 | Show "Not authorized" toast |
| Missing/invalid ticket | WS handshake fails with 401 | Show "Session expired; try again" |
| Ticket reused | second WS handshake fails with 401 | Same as above |
| Agent not reachable | WS handler reports temporary unavailability | Show "System temporarily unavailable" |
| PTY allocation fails (agent) | terminal open fails | Show "Failed to start terminal" |
| WS idle timeout | server closes WS with 1000 | Show "Disconnected due to inactivity" |
| User closes tab | WS client closes → server cleans up | No UI needed |
| Max sessions reached | WS handler rejects → 429 | Show "Too many terminal sessions" |
| Resize values out of range | agent rejects invalid control frame | No shell input is generated |

---

**Next step:** Complete and verify the agent-side Stage 5A PTY/session implementation before building the Spring Boot and React terminal surfaces.
