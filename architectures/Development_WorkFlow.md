# NexOS: Master AI Agentic Build Workflow

**Objective:** Autonomous, durable, and secure end-to-end construction of the NexOS server management platform by an AI agent.

## Core Reference Resources
Before executing any phase, the AI must ingest and strictly adhere to the following contracts:
*   `UI_UX_Design.md` (Apple/Nvidia-inspired glassmorphism and spatial hierarchy)
*   `01-frontend-ui-design.md` & `02-frontend-architecture.md`
*   `03-backend-architecture.md` & `04-linux-bridge-architecture.md`
*   `05-docker-integration-architecture.md` & `06-web-terminal-architecture.md`
*   `07-security-architecture.md` & `08-additional-architectures.md`

---

## Phase 1: Zero-Trust Foundations & CI/CD
**Goal:** Establish deployment pipelines, authentication, and security boundaries.
*   **Planning & Prerequisites:** Parse `07-security-architecture.md`. Initialize Git repository, configure CI/CD pipelines (unit tests, vulnerability scans, multi-arch builds), and install Java 21 / Node.js.
*   **Base Setup:** Bootstrap Spring Boot 3 (SQLite in WAL mode) and Vite/React 18.
*   **Coding & Integrations:** Implement `argon2id` password hashing, JWT memory tokens, and `httpOnly` refresh cookies. Define the `PathSandbox.java` constraints.
*   **Recursive & Security Testing:** Fuzz the `PathSandbox` with directory traversal vectors (`../`). Verify rate-limiting on login endpoints.

## Phase 2: Interface Shell & OS Telemetry
**Goal:** Build the UI/UX foundation and stream live system metrics.
*   **Planning & Prerequisites:** Parse `UI_UX_Design.md` and `01-frontend-ui-design.md`. 
*   **Base Setup:** Configure Tailwind CSS for the deep obsidian and neon accent palette. 
*   **Coding & Integrations:** 
    *   *Frontend:* Build the Topbar, Sidebar, and `StatCard` components using glassmorphism. Manage transient state with Zustand.
    *   *Backend:* Construct `SystemMetricsService` to parse `/proc` files and stream data via `MetricsWebSocketHandler`.
*   **Recursive & Security Testing:** Verify the backend runs as the unprivileged `nexos` user and WebSockets reconnect successfully using exponential backoff.

## Phase 3: The Linux Bridge & App Orchestration
**Goal:** Safely execute root-level OS operations and manage Docker containers.
*   **Planning & Prerequisites:** Parse `04-linux-bridge-architecture.md` and `05-docker-integration-architecture.md`. Verify rootless Docker daemon status.
*   **Base Setup:** Scaffold the Go/Rust `nexos-agent` sub-project.
*   **Coding & Integrations:**
    *   *Agent:* Implement direct syscalls for disk mounting (rejecting shell string concatenation). 
    *   *Backend:* Wire the `DockerService` using the Docker Engine API. Build the `AppInstallerService` to translate JSON deployment definitions.
    *   *Frontend:* Build the App Store grid and installation modal wizard.
*   **Recursive & Security Testing:** Use Testcontainers to simulate deployments. Enforce JSON schema validation on app definitions.

## Phase 4: Web Terminal, Hardening, & AI Ops
**Goal:** Finalize interactive control, immutable logging, and AI integration.
*   **Planning & Prerequisites:** Parse `06-web-terminal-architecture.md` and `08-additional-architectures.md`.
*   **Coding & Integrations:**
    *   *Terminal:* Implement `xterm.js`. The agent must allocate real PTY sessions requested via single-use WebSocket tickets.
    *   *Audit & AI:* Deploy `AuditLogService` for an append-only ledger of destructive actions. Map backend services to AI tool functions.
*   **Recursive & Security Testing:** Confirm the AI operates strictly within the authenticated user's Role-Based Access Control (RBAC) limits. Validate that destructive AI proposals require manual UI confirmation.