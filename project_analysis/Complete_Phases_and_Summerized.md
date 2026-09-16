1. Main aim of NexOS

  NexOS is intended to be a lightweight, self-hosted Linux server management platform: CasaOS-style, browser-based, usable on low-power hardware such as a Raspberry Pi, with React frontend +
  Spring Boot backend. Its core purpose is to manage:

  - System dashboard and live metrics
  - Docker containers and app installation
  - Sandboxed file management under /DATA
  - Storage and network administration
  - Browser terminal
  - Security-hardened privileged operations through a narrow nexos-agent
  - Later: backups, observability, reverse proxy, update system, and AI ops assistant

  Primary reference: architectures/README.md:1.

  The architecture’s intended build order is:

  1. Auth + dashboard shell
  2. Docker container management
  3. App Store + installer
  4. File manager
  5. Storage management through privileged agent
  6. Web terminal
  7. Network management
  8. Security hardening
  9. AI ops assistant

  Reference: architectures/README.md:71.

  ---

  2. Current project state

  Implemented or mostly implemented

  ┌──────────────────┬────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┐
  │       Area       │                                                                           Current status                                                                           │
  ├──────────────────┼────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ Backend stack    │ Spring Boot 4.1.1, Java 25, SQLite, JPA, Spring Security, docker-java. See backend/pom.xml:6.                                                                      │
  ├──────────────────┼────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ Frontend stack   │ React 19, Vite 8, TypeScript 6, Tailwind, TanStack Query, Zustand, xterm dependency installed. See frontend/package.json:12.                                       │
  ├──────────────────┼────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ Auth/setup       │ Login, setup flow, JWT access token, refresh cookie, sessions, Argon2 password hashing exist.                                                                      │
  ├──────────────────┼────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ Dashboard        │ Polling /api/system/info and /api/system/stats; system metrics visible. See frontend/src/features/dashboard/DashboardPage.tsx:86.                                  │
  ├──────────────────┼────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ Docker           │ Raw Docker status/list/start/stop/restart/logs implemented. See backend/src/main/java/com/nexos/docker/DockerController.java:30.                                   │
  ├──────────────────┼────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ App Store        │ Catalog, install, installed apps, uninstall endpoints exist. See backend/src/main/java/com/nexos/apps/AppStoreController.java:37.                                  │
  ├──────────────────┼────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ File manager     │ New backend FileController, FileService, DTOs, tests, and frontend integration are present as uncommitted work. See                                                │
  │                  │ backend/src/main/java/com/nexos/files/FileController.java:36 and frontend/src/features/files/FilesPage.tsx:20.                                                     │
  ├──────────────────┼────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ Path sandbox     │ PathSandbox exists and is used for file operations. See backend/src/main/java/com/nexos/files/PathSandbox.java:21.                                                 │
  ├──────────────────┼────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ Static frontend  │ Vite builds into backend/src/main/resources/static.                                                                                                                │
  │ build            │                                                                                                                                                                    │
  └──────────────────┴────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┘

  Verified during this review

  - Backend tests passed with ./mvnw -q test.
  - Frontend build passed with npm run build.
  - Running the frontend build generated a new static asset in backend/src/main/resources/static/assets/.

  Important current gaps

  ┌───────────────────────────────────────────────────┬───────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┐
  │                        Gap                        │                                                             Evidence                                                              │
  ├───────────────────────────────────────────────────┼───────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ System, Storage, Network, Settings pages are      │ frontend/src/app/layout/Sidebar.tsx:23                                                                                            │
  │ disabled in sidebar                               │                                                                                                                                   │
  ├───────────────────────────────────────────────────┼───────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ Routes only exist for dashboard, apps, docker,    │ frontend/src/App.tsx:55                                                                                                           │
  │ files, terminal                                   │                                                                                                                                   │
  ├───────────────────────────────────────────────────┼───────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ Terminal page is only a placeholder               │ frontend/src/features/terminal/TerminalPage.tsx:3                                                                                 │
  ├───────────────────────────────────────────────────┼───────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ No nexos-agent exists yet                         │ Architecture requires it for root operations: architectures/04-linux-bridge-architecture.md:70                                    │
  ├───────────────────────────────────────────────────┼───────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ No terminal backend package / ticket / WebSocket  │ Terminal architecture requires ticketed WS + agent PTY: architectures/06-web-terminal-architecture.md:54                          │
  │ PTY flow yet                                      │                                                                                                                                   │
  ├───────────────────────────────────────────────────┼───────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ Security is incomplete for production/public      │ Pre-launch hardening checklist is still mostly future work: architectures/07-security-architecture.md:155                         │
  │ exposure                                          │                                                                                                                                   │
  ├───────────────────────────────────────────────────┼───────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ No .github/workflows CI found                     │ Dashboard says CI done, but repository check found no workflow files.                                                             │
  ├───────────────────────────────────────────────────┼───────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ Auth cookie logic likely still breaks plain HTTP  │ AuthController sets Secure cookie unconditionally at backend/src/main/java/com/nexos/auth/AuthController.java:39.                 │
  │ dev                                               │                                                                                                                                   │
  ├───────────────────────────────────────────────────┼───────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
  │ Refresh token rotation not implemented            │ SessionService.refreshAccessToken() returns new access token but keeps refresh token/session valid at                             │
  │                                                   │ backend/src/main/java/com/nexos/auth/SessionService.java:43.                                                                      │
  └───────────────────────────────────────────────────┴───────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┘

  ---

  Phase-wise development roadmap from current state

  Phase 0 — Stabilize and freeze current baseline

  Aim

  Establish a trustworthy baseline before starting new feature work. This phase confirms what actually works, separates completed work from uncommitted work, and prevents building later
  phases on unstable assumptions.

  Status before starting

  Current branch is main with many uncommitted changes:

  - Modified security/config/static frontend files
  - New files feature backend/frontend files
  - New project_analysis/
  - Generated SQLite database at backend/src/main/resources/nexos.db
  - Static build asset changes

  Tests/build currently pass, but the working tree is not clean.

  Requirements to check

  - Decide whether current file manager work is intended to become the next commit.
  - Decide whether backend/src/main/resources/nexos.db should be committed or ignored.
  - Decide whether generated static assets should be committed after each frontend build.
  - Add or confirm .gitignore rules for local databases/build artifacts if needed.

  Planning

  1. Run full backend tests.
  2. Run frontend build.
  3. Review git status.
  4. Remove accidental artifacts if any.
  5. Commit a stable milestone, probably: Phase 4 start / File Manager baseline.
  6. Create a clean branch or continue from clean main.

  Outcome checklist

  - [ ] Backend tests pass.
  - [ ] Frontend build passes.
  - [ ] Working tree reviewed.
  - [ ] Accidental local DB/build artifacts removed or intentionally committed.
  - [ ] Current feature state committed.
  - [ ] Clear label: current app is approximately Phase 3 complete + Phase 4 file manager in progress.

  ---

  Phase 1 — File Manager completion and contract stabilization

  Aim

  Make the sandboxed /DATA file manager fully reliable: list, upload, download, create folder, rename/move, delete, and storage stats.

  This satisfies the architecture’s Phase 4 / File Manager target from architectures/README.md:78.

  Status before starting

  File backend and frontend now exist and tests pass, but this area is new and uncommitted. The current implementation already uses:

  - FileController
  - FileService
  - PathSandbox
  - filesApi
  - React Query mutations in FilesPage

  Requirements to check

  - All file paths must stay inside configured root: nexos.filesystem.root.
  - Frontend and backend request shapes must match exactly.
  - Upload must support current directory.
  - Download must preserve file name.
  - Delete must require confirmation.
  - Directory traversal must return safe errors.
  - File operations must not expose host paths.

  Planning

  1. Verify filesApi method signatures against FileController.
  2. Manually test:
     - Upload at root and nested directory
     - Download
     - Rename
     - Delete file
     - Recursive delete folder
     - Create folder
  3. Confirm PathSandbox rejects:
     - ../
     - absolute paths
     - symlink escapes
  4. Add/extend integration tests if missing.
  5. Ensure frontend does not use raw fetch for file operations.

  Outcome checklist

  - [ ] Upload works in current folder.
  - [ ] Download works with original filename/content.
  - [ ] Create folder works.
  - [ ] Rename/move works.
  - [ ] Delete works with confirmation.
  - [ ] Recursive delete works only when requested.
  - [ ] File list refreshes after mutations.
  - [ ] No raw fetch duplication in FilesPage.
  - [ ] FileServiceTest and PathSandboxTest pass.
  - [ ] No internal filesystem paths leak in API errors.

  ---

  Phase 2 — Auth/session correctness and dev login reliability

  Aim

  Fix the auth/session model so it works in local HTTP development while preserving HTTPS security in production.

  This supports the security architecture requirement for JWT access tokens + httpOnly refresh cookies from architectures/07-security-architecture.md:67.

  Status before starting

  Auth exists, but:

  - Refresh cookie is always Secure.
  - On plain HTTP dev, browser can drop the cookie.
  - Refresh token rotation is not implemented.
  - Password-change/session-invalidation flow is incomplete.
  - Frontend apiClient does not automatically refresh on 401, despite architecture expecting that behavior.

  Requirements to check

  - Dev: http://localhost:5173 → http://localhost:8080 login must work.
  - Prod: HTTPS must keep Secure, httpOnly, SameSite=Strict.
  - Access token remains in memory only.
  - Refresh token remains cookie-only.
  - Refresh token must rotate on use.
  - Logout must clear cookie in both HTTP and HTTPS contexts.

  Planning

  1. Change login/logout cookie Secure flag to depend on request security or trusted proxy headers.
  2. Add refresh token rotation:
     - Old token consumed/revoked.
     - New refresh token cookie issued.
  3. Add frontend 401 retry once via /api/auth/refresh.
  4. Add password change flow later through Settings.
  5. Add tests for HTTP and HTTPS cookie behavior.

  Outcome checklist

  - [ ] Local HTTP login persists session.
  - [ ] HTTPS cookie has Secure.
  - [ ] HTTP dev cookie omits Secure.
  - [ ] Refresh rotates token.
  - [ ] Reusing old refresh token fails.
  - [ ] Logout clears cookie.
  - [ ] GET /api/auth/me works after login.
  - [ ] Frontend retries once on 401, then logs out on refresh failure.
  - [ ] Auth tests pass.

  ---

  Phase 3 — File service hardening and audit foundation

  Aim

  Turn file management from “works” into “safe enough for a server admin tool” by adding audit logging, stricter path/symlink behavior, upload limits, and consistent hidden-file handling.

  This supports architecture security requirements: sandboxing and audit logging from architectures/07-security-architecture.md:108 and architectures/07-security-architecture.md:141.

  Status before starting

  PathSandbox exists. FileService logs via SLF4J, but no structured audit log exists yet. Hidden files are filtered during listing but not necessarily consistently across
  download/delete/rename.

  Requirements to check

  - Audit log design:
    - DB table, append-only file, or both?
  - Which operations must be audited:
    - Upload
    - Download
    - Delete
    - Rename
    - Folder create
  - Hidden file policy:
    - Block all dotfiles?
    - Allow Admin override?
  - Upload limits:
    - Max size
    - Blocked executable extensions
    - Optional future antivirus hook

  Planning

  1. Add AuditLogEntry entity/service or append-only JSON audit file.
  2. Pass authenticated user identity into file service operations.
  3. Harden symlink checks.
  4. Add hidden-file guard for all file operations.
  5. Add upload size and blocked extension validation.
  6. Add tests for each hardening rule.

  Outcome checklist

  - [ ] Audit service exists.
  - [ ] File mutations write audit events.
  - [ ] File delete is always audited.
  - [ ] Hidden files are consistently blocked or explicitly allowed by policy.
  - [ ] Symlink escape tests pass.
  - [ ] Upload size limit enforced.
  - [ ] Risky extensions blocked or controlled by config.
  - [ ] API errors remain generic and safe.
  - [ ] Existing file manager UI still works.

  ---

  Phase 4 — Enable System, Storage, Network, and Settings pages

  Aim

  Turn the disabled sidebar items into real pages and provide the minimum non-privileged system management UI.

  This advances the UI screen inventory from architectures/01-frontend-ui-design.md:69.

  Status before starting

  - Sidebar has System, Storage, Network, Settings disabled.
  - App.tsx has no routes for those pages.
  - Backend has basic system info/stats.
  - No storage/network/settings controllers yet, except basic file storage stats.

  Requirements to check

  - Which roles can access each page:
    - Viewer can view dashboard/system/storage/network?
    - Operator can manage apps/files?
    - Admin can change settings?
  - What settings are needed first:
    - Profile/password
    - Data root
    - Theme
    - Backup config later
  - Network page initially read-only or writable?
  - Storage page initially read-only or agent-powered?

  Planning

  1. Add frontend routes:
     - /system
     - /storage
     - /network
     - /settings
  2. Add page components under frontend/src/features.
  3. Add API methods for:
     - System info/stats
     - File/storage stats
     - Network interfaces
     - Current user/settings
  4. Add backend endpoints:
     - /api/system/storage
     - /api/system/network/interfaces
     - /api/settings/user
  5. Add server-side @PreAuthorize / RBAC checks.
  6. Enable sidebar items.

  Outcome checklist

  - [ ] /system page renders hostname, OS, kernel, uptime, CPU/RAM/storage.
  - [ ] /storage page renders /DATA usage and links to file browser.
  - [ ] /network page renders interface list and RX/TX stats.
  - [ ] /settings page renders current user/profile.
  - [ ] Sidebar items enabled.
  - [ ] Routes do not redirect to dashboard.
  - [ ] Server-side RBAC exists for new endpoints.
  - [ ] Viewer cannot access write/admin settings.
  - [ ] Frontend handles 403.
  - [ ] Backend and frontend builds pass.

  ---

  Phase 5 — Build the privileged nexos-agent

  Aim

  Implement the root-capable local agent required for storage, terminal, network changes, system reboot/shutdown, package/service operations, and future safe AI actions.

  This is the key security boundary in architectures/04-linux-bridge-architecture.md:7.

  Status before starting

  No agent exists. Spring Boot currently cannot safely perform privileged operations. Architecture explicitly says Spring Boot must not run as root and must not have unrestricted shell
  access.

  Requirements to check

  - Choose language: Go or Rust.
  - Confirm target platform:
    - Linux x86_64
    - Linux arm64 / Raspberry Pi
  - Decide agent API format:
    - HTTP-like JSON over Unix socket
    - gRPC over Unix socket
  - Decide audit path and log format.
  - Define allowed operations for v1.

  Planning

  1. Create agent/ directory.
  2. Implement Unix socket listener only.
  3. Add /v1/ping.
  4. Add strict request validation.
  5. Implement minimal v1 operations:
     - terminal open/close
     - mount/unmount
     - reboot/shutdown
     - service restart allow-list
     - package install allow-list
  6. Add systemd service.
  7. Add socket permissions:
     - /run/nexos-agent.sock
     - 0660
     - root:nexos-agent-clients
  8. Add Java AgentClient.
  9. Add tests for agent validation and Java client behavior.

  Outcome checklist

  - [ ] agent/ module exists.
  - [ ] Agent binds Unix socket only.
  - [ ] Agent refuses TCP mode.
  - [ ] /v1/ping works.
  - [ ] Socket permission is 0660.
  - [ ] Spring Boot can call AgentClient.ping().
  - [ ] No exec(anyString) pattern exists.
  - [ ] All shell-outs use fixed argv arrays.
  - [ ] Operations are allow-listed.
  - [ ] Agent logs user/action/result/timestamp.
  - [ ] systemd service file exists.
  - [ ] Agent can be installed and started on boot.

  ---

  Phase 6 — Web terminal with xterm.js, WebSocket ticketing, and PTY

  Aim

  Deliver a real browser terminal safely: xterm.js frontend, ticket-authenticated WebSocket backend, real PTY from nexos-agent, non-root shell by default.

  This implements architectures/06-web-terminal-architecture.md:5.

  Status before starting

  Terminal frontend is a placeholder. Backend has no terminal controller, WebSocket handler, ticket system, or PTY service. Agent must exist first.

  Requirements to check

  - Admin-only or Admin + Operator?
  - Shell user:
    - nexos-shell
    - backend nexos
    - root only as explicit future opt-in
  - Session recording:
    - on by default?
    - output only or input+output?
  - Limits:
    - max sessions/user
    - idle timeout
    - reconnect grace period

  Planning

  1. Add POST /api/terminal/ticket.
  2. Ticket must be:
     - random
     - single-use
     - short-lived, around 10 seconds
  3. Add /ws/terminal?ticket=....
  4. On WS connect:
     - validate ticket
     - enforce Admin role
     - call agent PTY open
  5. Pipe browser input/output to agent PTY.
  6. Add xterm.js frontend with resize handling.
  7. Add audit events for session open/close.
  8. Add resource limits.

  Outcome checklist

  - [ ] Terminal page creates xterm instance.
  - [ ] Frontend requests short-lived ticket.
  - [ ] WebSocket opens only with valid ticket.
  - [ ] Ticket cannot be reused.
  - [ ] Non-Admin is denied.
  - [ ] Shell prompt appears.
  - [ ] whoami shows non-root user.
  - [ ] Resize works.
  - [ ] top/vim work because PTY is real.
  - [ ] Idle timeout enforced.
  - [ ] Max terminal sessions enforced.
  - [ ] Session open/close audited.
  - [ ] Agent cleans up PTY on disconnect.

  ---

  Phase 7 — Storage and network management with agent-backed write operations

  Aim

  Move beyond read-only status pages into real server management: mounts, pools, network configuration, service restart, reboot/shutdown — all routed through nexos-agent.

  Status before starting

  Basic metrics exist. No privileged agent-backed storage/network operations exist. Storage and network frontend pages should exist by now from Phase 4.

  Requirements to check

  - Which storage features are v1:
    - list disks
    - mount/unmount
    - create pool
    - format disk?
  - Whether destructive storage operations are allowed in v1.
  - Confirmation style:
    - typed confirmation for format/reboot/unmount
  - Network features:
    - read-only interface list first
    - up/down?
    - IP config?
    - Tailscale integration later?

  Planning

  1. Add StorageController.
  2. Add NetworkController.
  3. Implement read-only disk/interface inventory first.
  4. Add agent-backed operations one at a time:
     - mount
     - unmount
     - service restart
     - reboot/shutdown
  5. Add typed confirmations in frontend.
  6. Add audit entries for every privileged operation.
  7. Add rollback/partial failure reporting for multi-step storage operations.

  Outcome checklist

  - [ ] Disk list renders.
  - [ ] Mount list renders.
  - [ ] Mount/unmount goes through agent.
  - [ ] Reboot/shutdown requires typed confirmation.
  - [ ] Network interface details render.
  - [ ] Any network write goes through agent.
  - [ ] No controller shells out.
  - [ ] All privileged operations are audited.
  - [ ] Partial failures show structured progress/errors.
  - [ ] Storage operations cannot target paths outside allowed root/policy.

  ---

  Phase 8 — App Store and Docker hardening

  Aim

  Make Docker/app management production-safe: schema-validated app definitions, curated registry, sandboxed volumes, rootless Docker guidance, privileged app warnings, update/rollback path.

  This strengthens the existing app work against the Docker threat model in architectures/05-docker-integration-architecture.md:86.

  Status before starting

  Docker and App Store endpoints exist. App installer exists. But production hardening is incomplete.

  Requirements to check

  - App registry source and trust model.
  - JSON schema for app definitions.
  - Whether third-party registries are allowed.
  - Privileged app policy.
  - Rootless Docker or socket proxy deployment strategy.
  - Container ownership model:
    - only NexOS-created containers?
    - arbitrary host containers?

  Planning

  1. Validate app definitions against strict schema.
  2. Reject unknown fields.
  3. Ensure all volume host paths resolve inside /DATA.
  4. Add typed confirmation for privileged apps.
  5. Add rootless Docker documentation.
  6. Add runtime warning if Docker socket is root-equivalent.
  7. Add app update check and rollback design.
  8. Add audit logs for install/uninstall/update.

  Outcome checklist

  - [ ] App definitions schema-validated.
  - [ ] Unknown fields rejected.
  - [ ] Volumes cannot mount outside /DATA.
  - [ ] Docker socket mount is never silently allowed.
  - [ ] Privileged apps require typed confirmation.
  - [ ] App install writes audit log.
  - [ ] App uninstall writes audit log.
  - [ ] Rootless Docker deployment documented.
  - [ ] Docker unavailable state remains graceful.
  - [ ] App install rollback works on failure.

  ---

  Phase 9 — Monitoring, observability, notifications, and backups

  Aim

  Make NexOS operationally useful beyond “right now” metrics by adding history, notifications, backups, and recovery.

  This follows additional architecture needs from architectures/08-additional-architectures.md:5.

  Status before starting

  Dashboard polls live stats. No historical metrics store, notifications, backup/restore, or Prometheus export are visible.

  Requirements to check

  - Metrics retention:
    - 1 min for 48h?
    - 1 hour for 30 days?
    - 1 day for 1 year?
  - Notification destinations:
    - in-app only first
    - email/Discord/Telegram/ntfy later
  - Backup destinations:
    - local disk
    - S3-compatible
    - rsync
  - Restore requirements:
    - DB restore
    - app config volumes
    - settings

  Planning

  1. Add metrics rollup table.
  2. Add scheduled metrics collector.
  3. Add Monitoring page for history.
  4. Add notification event bus.
  5. Add in-app notification center.
  6. Add backup job model.
  7. Add manual backup.
  8. Add restore flow and test it.
  9. Optional: Prometheus endpoint.

  Outcome checklist

  - [ ] Historical metrics stored.
  - [ ] Monitoring page reads historical metrics, not live buffer.
  - [ ] Retention cleanup job exists.
  - [ ] Notifications generated for disk threshold/container crash/login failures.
  - [ ] Backup job can snapshot NexOS DB.
  - [ ] Backup job can archive app config volumes.
  - [ ] Restore has been tested.
  - [ ] Backup/restore events audited.
  - [ ] Failed backup produces visible notification.

  ---

  Phase 10 — Production security hardening and public-readiness gate

  Aim

  Complete the security checklist before NexOS is exposed outside a trusted LAN/Tailnet.

  This directly implements architectures/07-security-architecture.md:155.

  Status before starting

  Basic auth and rate limiting exist. Many hardening items are incomplete or unverified:

  - TLS not integrated
  - 2FA not implemented
  - RBAC annotations incomplete
  - audit logging incomplete
  - refresh token rotation incomplete
  - Docker socket risk remains
  - no CI/dependency scan found
  - backups/restore not done

  Requirements to check

  - Is public internet exposure allowed at all?
  - If yes:
    - mandatory TLS
    - mandatory 2FA
    - reverse proxy
    - fail2ban/additional auth
  - Dependency scanning choice:
    - Dependabot/Renovate
    - OWASP Dependency-Check
    - npm audit / osv-scanner
  - Secret management:
    - env vars
    - mounted secrets file

  Planning

  1. Work through security checklist item by item.
  2. Add method-level RBAC to all sensitive endpoints.
  3. Add audit log coverage.
  4. Add global error sanitization.
  5. Add 2FA for Admin.
  6. Add TLS/reverse proxy deployment docs.
  7. Add dependency scanning.
  8. Add CI workflow.
  9. Run security review.

  Outcome checklist

  - [ ] No default credentials.
  - [ ] TLS configured for production.
  - [ ] 2FA available, mandatory for remote access.
  - [ ] Access token never persisted to localStorage/sessionStorage.
  - [ ] Refresh cookie is httpOnly/Secure/SameSite in HTTPS.
  - [ ] Docker socket and agent socket are not network-reachable.
  - [ ] RBAC enforced server-side.
  - [ ] Audit log is complete and tamper-resistant.
  - [ ] Dependency scans run in CI.
  - [ ] Backups and restore tested.
  - [ ] Secrets not committed.
  - [ ] Errors do not leak stack traces/internal paths.
  - [ ] Security review passes before internet exposure.

  ---

  Phase 11 — Reverse proxy, updates, and self-management

  Aim

  Add the platform features expected from a serious self-hosted server manager: clean app URLs, TLS routing, NexOS self-update, release channels, and rollback.

  Status before starting

  No reverse proxy management or self-update flow is visible. Docker App Store exists, so this is the next layer of app usability.

  Requirements to check

  - Caddy or Nginx?
  - Reverse proxy as:
    - NexOS-managed container
    - host service via agent
  - Domain/TLS provider:
    - local LAN
    - Tailscale certs
    - public ACME
  - Self-update packaging:
    - Docker image
    - systemd jar
    - Debian package later

  Planning

  1. Implement reverse proxy rule model.
  2. Add UI for domain → container:port.
  3. Generate validated proxy config.
  4. Reload proxy through agent or Docker API.
  5. Add NexOS version check.
  6. Add signed update download.
  7. Add health-check and rollback.

  Outcome checklist

  - [ ] App can be exposed as domain/subdomain.
  - [ ] Proxy config validation prevents injection.
  - [ ] TLS mode supported.
  - [ ] Proxy reload audited.
  - [ ] NexOS update check exists.
  - [ ] Update verifies checksum/signature.
  - [ ] Failed update rolls back.
  - [ ] User confirmation required for updates.

  ---

  Phase 12 — AI ops assistant

  Aim

  Add an AI assistant that helps operate the server without bypassing security boundaries.

  This must follow architectures/08-additional-architectures.md:122: the AI gets only fixed service tools and never raw shell/filesystem access.

  Status before starting

  No AI assistant implementation exists. Backend services are not yet fully mature/audited enough to expose as tools safely.

  Requirements to check

  - Which model/provider to use.
  - Local vs cloud inference.
  - Tool set:
    - read stats
    - list containers
    - restart container
    - list files
    - suggest cleanup
  - Confirmation policy:
    - all destructive actions require manual user click
  - Audit policy:
    - AI suggestions
    - AI tool calls
    - user-approved actions

  Planning

  1. Define AI tool interface mapping to existing service methods.
  2. Enforce same RBAC as REST endpoints.
  3. Add “proposal then confirm” pattern for destructive operations.
  4. Add audit log entries for AI actions.
  5. Add UI chat panel.
  6. Add tests proving AI cannot bypass PathSandbox/RBAC.

  Outcome checklist

  - [ ] AI has no raw shell access.
  - [ ] AI has no unrestricted filesystem access.
  - [ ] Tools map to existing services.
  - [ ] RBAC enforced for AI tool calls.
  - [ ] Destructive action requires user confirmation.
  - [ ] AI actions audited.
  - [ ] Prompt/tool outputs do not leak secrets.
  - [ ] Security review passes.

  ---

  Recommended immediate next order

  Given the current repository state, I would proceed in this order:

  1. Phase 0 — Baseline cleanup and commit current work
  2. Phase 1 — Finish File Manager
  3. Phase 2 — Fix auth/session/cookies
  4. Phase 3 — Add file hardening + audit foundation
  5. Phase 4 — Enable System/Storage/Network/Settings pages
  6. Phase 5 — Build nexos-agent
  7. Phase 6 — Implement Web Terminal

  That order gives the fastest path from the current app to a stable, usable NexOS while respecting the architecture’s main security rule: Spring Boot must remain unprivileged; root-level
  operations must go through a narrow local agent, never arbitrary shell execution.
