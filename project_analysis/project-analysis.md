# NexOS Project Analysis: Historical Audit and Current-State Pointer

> **Status note — 2026-10-18:** The detailed findings below are a historical
> recovery snapshot from before the resumed Phase 0–6 implementation work. Do
> not use its old “missing” labels as the current status. For current phase
> status and reproduced evidence, use `Complete_Phases_and_Summerized.md`,
> `NEXOS_DEVELOPMENT_MASTER.md`, and `phase-0-6-acceptance-matrix.md`.

The historical findings remain useful for understanding why the resumed work
was started and are preserved below rather than silently rewritten.

  Overview

  This document provides a detailed analysis of the current state of the NexOS project, identifying what's working, what's broken, what's missing, and categorizing each item by complexity,
  estimated time to fix, and difficulty.

  Current Working Features (Phase 3 - App Store)

  ✅ Backend (Committed in ada673b):
  - App Catalog Service with remote registry + bundled JSON fallback
  - App Installer Service with full install flow (validation → create dirs → pull → create/start → persist)
  - App Store Controller with all REST endpoints
  - Docker operations integrated (pullImage, createContainer, etc.)
  - JPA entities: InstalledApp, CatalogEntry, AppDefinition
  - Exception handling: AppNotFoundException, InstallFailedException
  - Unit tests for AppCatalogService and AppInstallerService
  - Bundled catalog (8 apps: nginx, jellyfin, pihole, portainer, calibre-web, whoogle, actualbudget, gotify)
  - Security: PathSandbox validation, image allow-list validation, container ownership checks

  ✅ Frontend (Committed):
  - App Store page with searchable grid and category filters
  - App Detail drawer with full description and requirements
  - Install Wizard (4-step: review → confirm → progress → success)
  - Installed Apps table with status and action buttons (Open/Stop/Start/Uninstall)
  - App Card component with install button
  - API clients and React hooks
  - Navigation and sidebar updated for Apps section

  Broken/Missing Features

  1. File Manager (Upload/Download Broken) - HIGH PRIORITY, EASY FIX

  Location:
  - Frontend: frontend/src/features/files/FilesPage.tsx
  - Backend: backend/src/main/java/com/nexos/files/FileController.java
  - Shared API: frontend/src/shared/api/files.ts

  Issues:
  1. Frontend-Backend Contract Mismatch:
     - FilesPage uses raw fetch() calls to endpoints like /api/files/upload, /api/files/folder, /api/files/move
     - But filesApi.ts has different method signatures (e.g., createFolder expects {path: string, name: string} while controller expects {path: string})
     - Upload endpoint in FilesPage: fetch('/api/files/upload', {method: 'POST', body: formData})
     - Upload in filesApi.ts: apiClient.post<FileInfo>('/api/files/upload', body) expecting {relativePath: string, filename: string}
     - Controller expects: @RequestPart("file") MultipartFile file, @RequestParam(value = "relativePath", defaultValue = "") String relativePath
  2. Missing Error Handling: No proper error states for failed uploads/downloads
  3. Stale File List: After upload/delete/rename, the file list doesn't always refresh properly

  Complexity: Easy (2-4 hours)
  Time Estimate: 2-4 hours
  Difficulty: Beginner
  Fix:
  - Update filesApi.ts to match actual controller endpoints
  - OR update FilesPage.tsx to use the filesApi hooks consistently
  - Add proper error boundaries and loading states
  - Ensure refresh after mutations

  2. Web Terminal (Placeholder Only) - HIGH PRIORITY, COMPLEX

  Location:
  - Frontend: frontend/src/features/terminal/TerminalPage.tsx (placeholder)
  - Backend: Missing entirely - no com.nexos.terminal package
  - Architecture: Requires WebSocket + PTY + privileged agent

  Issues:
  1. TerminalPage.tsx is just a placeholder with "Web terminal coming in Phase 4"
  2. Zero backend implementation: No TerminalWebSocketHandler, no WebSocket configuration, no session handling
  3. Missing privileged agent: No nexos-agent binary for PTY allocation (required per architecture doc 6)
  4. No authentication flow: No ticket system for WebSocket auth (see doc 6 §5)
  5. No PTY allocation: No real pseudo-terminal allocation (critical for vim/top/ssh)
  6. No security restrictions: No role checking (Admin-only by default)
  7. No resource limits: No concurrent session limits, idle timeouts

  Complexity: High (2-3 days)
  Time Estimate: 16-24 hours
  Difficulty: Advanced
  Required Components:
  1. Backend:
     - TerminalWebSocketHandler.java (WebSocket config + JWT ticket validation)
     - TerminalService.java (manages PTY sessions)
     - TerminalController.java (/api/terminal/ticket endpoint)
     - Audit logging for sessions
  2. Privileged Agent (Go/Rust):
     - Small binary listening on Unix socket (/run/nexos-agent.sock)
     - Handles: POST /v1/terminal/open {user, cols, rows} → returns session handle
     - Allocates real PTY, spawns shell as restricted user
     - Pipes bytes bidirectionally
  3. Frontend:
     - Replace TerminalPage.tsx with actual xterm.js implementation
     - WebSocket connection handling with resize support
     - Reconnect logic (30s grace window)
     - Security indicators (recording notice, user info)

  3. System/Network/Storage/Settings Pages (Nav Items Disabled) - MEDIUM PRIORITY, MEDIUM COMPLEXITY

  Location:
  - Sidebar: frontend/src/app/layout/Sidebar.tsx (lines 23-27 show disabled=true for System, Storage, Network, Settings)
  - Routes: Missing from frontend/src/App.tsx
  - Backend: Partial implementation exists but not fully wired

  Issues:
  1. Sidebar Navigation: System, Storage, Network, Settings items are hardcoded disabled: true
  2. Missing Routes: No routes for /system, /storage, /network, /settings in App.tsx
  3. Backend Endpoints Partial:
     - ✅ SystemController exists (/api/system/info, /api/system/stats)
     - ✅ SystemMetricsService exists (reads /proc, /sys)
     - ❌ Storage endpoint missing (should leverage FileService stats)
     - ❌ Network endpoint missing (should show interfaces, bandwidth, etc.)
     - ❌ Settings endpoint missing (user preferences, system config)
  4. Frontend Pages Missing: No SystemPage.tsx, StoragePage.tsx, NetworkPage.tsx, SettingsPage.tsx

  Complexity: Medium (1-2 days)
  Time Estimate: 8-16 hours
  Difficulty: Intermediate
  Required Work:
  1. Enable sidebar navigation items (remove disabled: true)
  2. Add routes in App.tsx
  3. Create frontend pages:
     - SystemPage: show hostname, kernel, OS, arch, uptime (from existing SystemController)
     - StoragePage: show storage metrics, allow browsing /DATA (reuse FilesPage logic)
     - NetworkPage: show interfaces, bandwidth, connection stats
     - SettingsPage: user profile, password change, 2FA, system preferences
  4. Enhance backend as needed:
     - Add storage endpoint to SystemController (reuse FileService.storageStats())
     - Add network interface details (beyond /proc/net/dev bytes)
     - Add settings management endpoints

  4. File Service Edge Cases & Security - LOW PRIORITY, MEDIUM COMPLEXITY

  Location: backend/src/main/java/com/nexos/files/

  Issues:
  1. PathSandbox Symlink Attacks: Current implementation checks Files.exists(path) then path.toRealPath() - TOCTOU race condition possible
  2. Hidden File Filter: FilesPage filters out dotfiles (good), but FileService doesn't - inconsistent behavior
  3. Symlink Following: FileService methods don't consistently check if resolved path stays within root after following symlinks
  4. No File Type Validation: No restriction on executable uploads (could upload malicious scripts)
  5. No Virus Scanning: No integration with ClamAV or similar
  6. Large File Handling: No multipart upload progress or chunking for large files

  Complexity: Medium
  Time Estimate: 4-8 hours
  Difficulty: Intermediate
  Fix:
  1. Replace PathSandbox symlink check with openat-based resolution or similar atomic operation
  2. Add consistent hidden file handling across all layers
  3. Add file type validation (block .exe, .sh, .py uploads by default)
  4. Add virus scanning hook (optional)
  5. Implement resumable uploads for large files

  5. Missing Audit Logging for File Operations - LOW PRIORITY, EASY

  Location: Backend file operations

  Issues: File create/upload/delete/rename operations are not logged to audit trail (required by security architecture doc 7 §9)

  Complexity: Easy
  Time Estimate: 2-4 hours
  Difficulty: Beginner
  Fix: Add audit log entries in FileService methods (after successful operations)

  6. Docker Socket Security - LOW PRIORITY, MEDIUM (DEPLOYMENT)

  Location: Deployment/Docker configuration

  Issues:
  1. Docker Group Access: Entrypoint adds app user to docker group (equivalent to root)
  2. No Rootless Docker: Not using rootless Docker mode (recommended in doc 5 §2)
  3. Socket Exposure: Docker socket mounted into container (necessary but risky)

  Complexity: Medium (deployment/config change)
  Time Estimate: 2-4 hours
  Difficulty: Intermediate
  Fix:
  1. Document the risk and mitigation strategies
  2. Provide rootless Docker setup instructions
  3. Consider adding Docker socket proxy or REST API layer in future

  7. Rate Limiting Gaps - LOW PRIORITY, EASY

  Location: Backend security

  Issues: Rate limiting only on /api/auth/login (from phase 2). Missing on:
  - File upload endpoints (DoS via large uploads)
  - System metrics endpoints (could be polled excessively)
  - App install endpoints (could trigger excessive Docker pulls)
  - Terminal endpoints (when implemented)

  Complexity: Easy
  Time Estimate: 4-6 hours
  Difficulty: Beginner
  Fix: Add rate limiting to sensitive endpoints using Spring Boot rate limiter or custom filter

  8. Session Management Improvements - LOW PRIORITY, MEDIUM

  Location: Auth service

  Issues:
  1. Refresh Token Rotation: Not implemented (refresh tokens should be rotated on use)
  2. Concurrent Session Limits: No limit on simultaneous sessions per user
  3. Session Invalidating on Password Change: Sessions persist after password change
  4. Remember Me Functionality: Not implemented (could be useful for trusted devices)

  Complexity: Medium
  Time Estimate: 6-10 hours
  Difficulty: Intermediate
  Fix:
  1. Implement refresh token rotation
  2. Add concurrent session limits (configurable)
  3. Invalidate all sessions on password/security change
  4. Add "remember me" with long-lived tokens (optional)

  Incomplete Phases

  Phase 1: ✅ COMPLETE

  - Basic Spring Boot + SQLite setup
  - Auth system (Argon2id, JWT, refresh cookies)
  - Basic security config
  - Docker integration basics
  - System metrics via /proc
  - Filesystem sandbox (PathSandbox)

  Phase 2: ✅ COMPLETE

  - Docker container management (list/start/stop/restart/logs)
  - Graceful Docker-unavailable states
  - Container card UI with logs viewer
  - Security tests for PathSandbox fuzzing
  - CI/CD pipelines
  - React 19 + Tailwind + design tokens

  Phase 3: ✅ MOSTLY COMPLETE (App Store)

  - Backend: 90% complete (all services, controllers, entities, tests)
  - Frontend: 90% complete (all pages, components, hooks, API)
  - Missing:
    - App update scheduling (check for newer images)
    - App rollback functionality (keep previous image)
    - Multi-registry support
    - Privileged app handling (typed confirmation for NET_ADMIN/etc)
    - App categories/tags filtering
    - Screenshot/video previews in app catalog

  Phase 4: ❌ INCOMPLETE (File Manager & Terminal)

  - File Manager: Upload/download broken, needs fixing
  - Web Terminal: Not started (placeholder only)
  - System/Network/Storage/Settings: Nav items disabled, pages missing
  - Privileged Agent: Not built (needed for terminal + system operations)

  Security Findings

  ✅ Strengths:

  - Argon2id password hashing (with BCrypt fallback)
  - Short-lived JWT access tokens (15min) + httpOnly refresh cookies
  - PathSandbox for all filesystem operations
  - RBAC enforcement server-side (not just UI-hidden)
  - Login rate limiting + exponential lockout
  - No default admin credentials (forced setup)
  - Audit logging for key actions (login, app install, etc.)
  - Dependency management with specific versions
  - CORS restricted to localhost origins
  - CSRF disabled (appropriate for SPA + JWT)
  - Session fixation protection (new session on login)

  ⚠️  Areas for Improvement:

  1. Docker Socket Privilege: App user in docker group = root equivalent
  2. Missing 2FA: TOTP not implemented (though recommended for Admin)
  3. No Security Headers: Missing HSTS, CSP, X-Frame-Options, etc.
  4. No Input Sanitization: Beyond PathSandbox, limited validation on strings
  5. Error Message Leakage: Some internal paths/messages might leak in errors
  6. No Automated Dependency Scanning: Dependabot/Renovate not configured
  7. No Backup/Restore Documentation: Critical for production use
  8. No Secrets Management: JWT key from env var but no example/vault integration

  Performance & Scalability

  ✅ Good:

  - Pagination not needed yet (small datasets expected)
  - Caching where appropriate (app catalog TTL)
  - Efficient JPA queries
  - Static file serving optimized
  - WebSocket would be efficient for terminal (when built)

  ⚠️  Concerns:

  1. File Service: Lists entire directory into memory (could be large)
  2. System Metrics: Polls /proc files on every request (could cache briefly)
  3. App Catalog: Fetches remote registry on cache miss (could be slow)
  4. No CDN: Static assets served directly from Spring Boot
  5. No Database Connection Pool Tuning: Using HikariCP defaults
  6. No Response Compression: Missing gzip/brotli for API responses

  Recommendations for Immediate Action

  Priority 1: Fix File Upload/Download (Today)

  1. Fix the frontend-backend contract mismatch in files API
  2. Ensure upload/download works with proper error handling
  3. Test with various file types and sizes

  Priority 2: Enable System/Network/Storage/Settings Nav (2-3 days)

  1. Remove disabled flags from sidebar
  2. Add missing routes
  3. Create basic pages consuming existing backend endpoints
  4. Enhance backend as needed for complete metrics

  Priority 3: Begin Terminal Implementation (1 week)

  1. Start with backend WebSocket handler and ticket system
  2. Build simple privileged agent for PTY allocation
  3. Create basic frontend terminal with xterm.js
  4. Implement security restrictions (Admin-only, session limits)

  Estimated Completion Timeline

  ┌─────────────────────────────────┬────────────────┬────────────────────────────────────┐
  │              Task               │ Estimated Time │            Dependencies            │
  ├─────────────────────────────────┼────────────────┼────────────────────────────────────┤
  │ Fix File Upload/Download        │ 2-4 hours      │ None                               │
  ├─────────────────────────────────┼────────────────┼────────────────────────────────────┤
  │ Enable System/Nav Pages         │ 8-16 hours     │ Backend endpoints mostly ready     │
  ├─────────────────────────────────┼────────────────┼────────────────────────────────────┤
  │ Implement Web Terminal          │ 16-24 hours    │ Requires building privileged agent │
  ├─────────────────────────────────┼────────────────┼────────────────────────────────────┤
  │ File Service Security Hardening │ 4-8 hours      │ None                               │
  ├─────────────────────────────────┼────────────────┼────────────────────────────────────┤
  │ Audit Logging for Files         │ 2-4 hours      │ None                               │
  ├─────────────────────────────────┼────────────────┼────────────────────────────────────┤
  │ Rate Limiting Expansion         │ 4-6 hours      │ None                               │
  ├─────────────────────────────────┼────────────────┼────────────────────────────────────┤
  │ Session Management Improvements │ 6-10 hours     │ None                               │
  ├─────────────────────────────────┼────────────────┼────────────────────────────────────┤
  │ Docker Security Docs            │ 2-4 hours      │ None                               │
  └─────────────────────────────────┴────────────────┴────────────────────────────────────┘

  Total Critical Path: ~2-3 weeks part-time work to have a fully functional system with working file manager, basic terminal, and all nav items enabled.

  Final Notes

  The project has excellent foundations:
  - Clean, well-structured code following architectural principles
  - Strong security mindset from the beginning (PathSandbox, least privilege, audit logging)
  - Good test coverage for core components
  - Clear separation of concerns (backend services, frontend components)
  - Proper use of modern Java 25 and React 19

  The main gaps are in completing Phase 4 features (file operations and terminal) and enabling the system monitoring pages that were stubbed out for later phases. Once these are complete,
  NexOS will be a functional self-hosted server management platform suitable for home/lab use.
