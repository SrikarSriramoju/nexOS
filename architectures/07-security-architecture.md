# 07 — Security Architecture

This document is the authority for security decisions in every other doc. If another document's suggestion conflicts with something here, this one wins. **Do not expose NexOS to the public internet until every item in §10 is checked off.**

## 1. Threat model

NexOS, by design, gives a web UI control over: your files, your Docker daemon (which can trivially become root), a root-capable system agent, and — if you build the terminal — an interactive shell. That means:

```text
Primary assets to protect:
  - Root/system control (via the agent)
  - Docker socket (equivalent to root if reachable)
  - User data under /DATA
  - Credentials (passwords, tokens, session state)
  - Availability (this runs your home services — Pi-hole, media, etc.)

Primary attackers to defend against:
  - Unauthenticated internet scanners, if ever exposed publicly
  - A malicious/compromised third-party app installed from a
    non-curated App Store registry
  - XSS/CSRF against an authenticated admin's browser session
  - A vulnerability in a dependency (Spring Boot, docker-java, xterm.js,
    React deps) being exploited before you patch
  - Someone else on your LAN/Tailnet who isn't supposed to have access
```

## 2. Defense-in-depth layers

```text
1. Network exposure control    — don't expose more than necessary
2. Transport security          — TLS everywhere, no plaintext
3. Authentication               — strong password + optional 2FA
4. Authorization (RBAC)         — least privilege per user
5. Input validation & sandboxing — PathSandbox, schema-validated app defs
6. Privilege separation          — nexos user vs. nexos-agent (doc 4)
7. Container isolation           — rootless Docker, no unnecessary privileged apps
8. Audit logging                 — who did what, when
9. Dependency & patch hygiene    — keep the stack updated
10. Rate limiting & abuse control
```

## 3. Network exposure

```text
Default posture: LAN-only, or accessed remotely via Tailscale/WireGuard
   — NOT port-forwarded to the public internet.
If remote access without a VPN is genuinely required:
   - Put a reverse proxy (Caddy/Nginx) in front with TLS
   - Enforce 2FA for all users
   - Enable fail2ban or equivalent on the login endpoint
   - Consider putting it behind an additional auth layer
     (e.g., Cloudflare Access / Tailscale Funnel with its own auth)
The nexos-agent socket and the Docker socket must NEVER be reachable
   over the network under any configuration — Unix sockets only,
   verified in agent startup code (refuse to bind TCP even by mistake).
```

## 4. Transport security

```text
- All browser↔backend traffic over HTTPS/WSS, even on the LAN
  (self-signed or Tailscale-issued cert is fine for LAN-only)
- HSTS header once you're confident TLS is always available
- No mixed content: WebSocket URLs must be wss:// when the page is https://
```

## 5. Authentication

```text
Password storage:   argon2id (preferred) or bcrypt with a strong cost
                     factor — never plain, never a fast hash (MD5/SHA1/SHA256 alone)
Session model:       short-lived JWT access token (~15 min) + longer-lived
                     refresh token stored as an httpOnly, Secure,
                     SameSite=Strict cookie
Access token storage on frontend: in-memory only (see doc 2 §4) —
                     never localStorage/sessionStorage, to limit XSS impact
2FA:                 TOTP (RFC 6238), strongly recommended for Admin role,
                     mandatory if remote access is enabled
Brute-force defense:  rate limit + exponential lockout on /api/auth/login,
                     generic error messages (don't reveal whether the
                     username exists)
First-run setup:     force creation of the initial Admin account with a
                     strong password on first boot — never ship a
                     default admin/admin credential
```

## 6. Authorization (RBAC)

```text
Roles:
  Admin     — full access: users, system settings, terminal, storage,
              privileged app installs, reboot/shutdown
  Operator  — manage apps/containers, files, view monitoring; NO
              terminal by default, NO user management, NO system reboot
  Viewer    — read-only: dashboard, monitoring, file browsing (no write)

Enforcement happens server-side on every endpoint via a method-level
   check (e.g., Spring Security @PreAuthorize), NOT just hidden in the
   frontend UI. The frontend hiding a button is a UX nicety, not a
   security control.

Resource-level checks: if you ever support multiple simultaneous users
   managing "their own" installed apps, each API call must confirm
   the authenticated user owns/can-access the specific containerId,
   fileId, etc. — not just that they're logged in.
```

## 7. Input validation & sandboxing (recap, enforced here as policy)

```text
- PathSandbox (doc 4) is mandatory on every filesystem operation, no exceptions.
- App deployment definitions (doc 5) are treated as untrusted input:
    schema-validated, volumes resolved through PathSandbox, "privileged"
    apps require explicit confirmation and are restricted to the
    curated registry by default.
- All REST inputs validated with Bean Validation (@Valid + constraints)
    at the controller boundary — reject malformed requests before they
    reach any service logic.
- No string-built shell commands anywhere, ever (doc 4 §4) — this is
    the single most common way this class of app gets popped.
- File uploads: enforce size limits, and store uploaded files with
    randomized/sanitized names on disk even if the display name is
    user-controlled, to avoid path or extension trickery.
```

## 8. Privilege separation & container isolation (recap)

```text
- Spring Boot runs as an unprivileged "nexos" user (doc 4).
- Root-capable operations only via nexos-agent, over a Unix socket
  restricted by filesystem permissions to the nexos user (doc 4 §5).
- Prefer rootless Docker (doc 5 §2) so Docker-socket access doesn't
  equal host root.
- Managed app containers get resource limits and run on an isolated
  bridge network by default, not host networking, unless explicitly
  required and confirmed (doc 5 §6).
- Terminal shells run as a restricted user by default, root only as
  an explicit, re-authenticated, audited opt-in (doc 6 §6).
```

## 9. Audit logging

```text
Log at minimum: login success/failure, role changes, app
   install/uninstall, file delete, storage pool operations,
   terminal session open/close (with byte-stream recording, doc 6 §7),
   reboot/shutdown, user creation/deletion.
Each entry: userId, action, target, result, timestamp, source IP.
Make the audit log visible in Settings (Admin-only) and exportable.
Protect the audit log itself from tampering — append-only from the
   application's perspective; regular users, including Operators,
   cannot delete or edit entries.
```

## 10. Pre-launch hardening checklist

Work through this before NexOS is reachable from anything beyond your own trusted LAN:

```text
[ ] Default admin credentials replaced / forced setup flow works
[ ] TLS enabled (even self-signed on LAN), no plaintext HTTP fallback
[ ] Access tokens never persisted to localStorage/sessionStorage
[ ] Refresh token cookie is httpOnly + Secure + SameSite=Strict
[ ] Docker socket and agent socket confirmed unreachable over network
[ ] Rootless Docker in use, or the risk explicitly accepted and documented
[ ] PathSandbox unit tests cover ../, symlink escapes, absolute-path
    injection, and URL-encoded traversal attempts
[ ] App install pipeline rejects unknown/extra fields in deployment
    definitions (no silent pass-through to Docker config)
[ ] "Privileged" app installs require typed confirmation and are
    gated to the curated registry unless explicitly overridden
[ ] Terminal defaults to a non-root shell user; root access is an
    explicit, re-authenticated, logged opt-in
[ ] RBAC checks are enforced server-side on every endpoint, not just
    hidden in the UI
[ ] Rate limiting on /api/auth/login and other sensitive endpoints
[ ] Audit logging covers the full list in §9 and is tamper-resistant
[ ] Dependency scanning (see doc 8) wired into CI
[ ] Backups (see doc 8) configured and a restore has actually been tested
[ ] Secrets (JWT key, DB creds) come from env vars / a secrets file,
    never committed to git
[ ] Error responses never leak stack traces or internal paths
```

## 11. Ongoing hygiene

- Subscribe to security advisories for Spring Boot, the Docker Engine, and any base images used by curated apps.
- Automate dependency updates (Dependabot/Renovate for both `frontend/` and `backend/`).
- Periodically re-run the checklist in §10 — hardening decays as the codebase grows.
