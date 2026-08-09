# 08 — Additional Architectures You'll Need

Things not covered in the original request but that any real deployment of this system will require sooner than you'd expect.

## 1. Observability / metrics pipeline (beyond live dashboard numbers)

The live WebSocket metrics (doc 3/4) are great for "right now" but you'll also want history for troubleshooting ("was this server actually struggling last Tuesday at 3am?").

```text
SystemMetricsService samples every 1s (in-memory ring buffer for
   the live WebSocket) AND writes a downsampled record every 1 min
   to a small time-series table (or embed something like an
   append-only SQLite table with periodic rollups: 1min → 1hr → 1day).
Retention: keep 1-min granularity for 48h, 1hr granularity for 30
   days, 1-day granularity for a year — purge older via a scheduled job.
Monitoring screen (doc 1 §3.8) reads from this rollup store, not
   the live ring buffer.
```

For a more serious deployment, consider exporting metrics in Prometheus format (`/actuator/prometheus` via Micrometer) so power users can point an existing Grafana/Prometheus stack at NexOS instead of you reinventing charting.

## 2. Notifications system

Users will want to know things without watching the dashboard:

```text
Event bus inside the backend (simple Spring ApplicationEvent or a
   small pub/sub) → NotificationService → fan-out to:
     - In-app toast/notification center (via the existing WebSocket)
     - Optional: email (SMTP), push (ntfy.sh, Pushover, Discord
       webhook, Telegram bot) — configurable per-event-type in Settings
Trigger events: container crashed/restarted unexpectedly, disk usage
   above threshold, app update available, failed login attempts,
   backup succeeded/failed, agent unreachable.
```

## 3. Backup & disaster recovery

Critical and easy to forget until it's too late:

```text
What needs backing up:
  - NexOS's own database (users, installed-app records, audit log)
  - App config volumes (e.g., Jellyfin's /config) — NOT necessarily
    the bulk media itself, which the user may back up separately
  - NexOS's own configuration (application.yml overrides, TLS certs)

Approach:
  - Scheduled job (doc 3 §7) that snapshots the DB (SQLite: simple
    file copy while using WAL mode; Postgres: pg_dump) and tars
    up configured app config directories.
  - Store backups either locally on a separate disk/pool, or push
    to a remote target (S3-compatible, rsync to another host) —
    make the destination pluggable.
  - Expose in Settings → Backups: schedule, destination, manual
    "Backup now," and critically — a "Restore" flow that you have
    actually tested end-to-end, not just written.
  - Before any risky operation (app update, storage pool change),
    consider an automatic pre-operation snapshot of the relevant
    config volume so a bad update is trivially reversible.
```

## 4. Update mechanism for NexOS itself

CasaOS-style platforms update themselves, not just the apps they manage:

```text
NexOS release channel (stable/beta) → Settings → System shows
   "Update available: vX.Y.Z" → click to download + apply.
Since this is a single-binary Spring Boot app (with the built React
   app embedded), updating is: download new jar → verify signature/
   checksum → stop service → swap binary → restart via systemd →
   health-check → roll back automatically if health-check fails.
Never auto-apply updates silently for a system with this much
   privilege — always require explicit user confirmation, though
   you can auto-download and just prompt to apply.
```

## 5. Reverse proxy / ingress management for hosted apps

You mentioned Nginx/reverse-proxy in passing — this deserves to be a real feature, since most self-hosted apps benefit from clean URLs and TLS:

```text
NexOS manages a Caddy or Nginx instance (itself likely running as a
   NexOS-managed container) and exposes a UI:
     domain/subdomain → target container:port, TLS on/off
   Writing the actual proxy config file is done through the same
   FileService/agent boundary as everything else — never by
   string-concatenating user input into a config file that's then
   reloaded with elevated privilege without validation.
Integrates naturally with the App Store: installing an app can
   optionally offer "Expose via reverse proxy at app.yourdomain.com".
```

## 6. Multi-node / fleet management (future, optional)

If NexOS ever needs to manage more than one physical box (e.g., a Pi cluster), this is a bigger architectural fork — don't build it into v1, but note the seam:

```text
Each node runs its own Spring Boot + agent pair.
A lightweight "control node" concept could aggregate dashboards/
   metrics from multiple NexOS instances via their existing REST
   APIs — this only works cleanly if the API design in doc 3 stays
   consistent and versioned from day one.
```

## 7. CI/CD for the project itself

```text
frontend/ : lint (eslint) → typecheck (tsc) → unit tests (vitest) →
            build → (optional) Lighthouse/bundle-size check
backend/  : unit tests → integration tests (Testcontainers, doc 3 §8)
            → dependency vulnerability scan (OWASP Dependency-Check
            or Snyk) → build jar
Combined  : build a multi-arch (amd64 + arm64) Docker image or a
            self-contained systemd-installable package as the release
            artifact, since the Raspberry Pi is a first-class target.
Run this on every PR; block merges on failing security scans, not
   just failing tests.
```

## 8. The AI ops assistant (mentioned in the original design, worth formalizing)

Since this was in your original notes as a planned phase, it's worth a short formal architecture rather than leaving it vague:

```text
The AI assistant NEVER gets raw shell or filesystem access. It gets
   a fixed set of tool functions that map 1:1 onto existing, already-
   authorized service methods:

   getSystemStats()          → SystemMetricsService
   listContainers()           → DockerService
   restartContainer(id)       → DockerService (same RBAC check as the
                                  REST endpoint — the AI acts AS the
                                  logged-in user, not as a superuser)
   getDiskUsage(path)         → FileService (still PathSandboxed)
   listInstalledApps()        → AppInstallerService

Every AI-invoked action passes through the exact same
   controller→service→sandbox/RBAC path as a normal API call —
   the AI is just another authenticated client, never a bypass.
Destructive actions (uninstall, delete, reboot) proposed by the AI
   always require explicit user confirmation in the chat UI before
   execution — the AI can *suggest* "restart Jellyfin?" but the
   click that executes it is the user's, logged as such in the
   audit trail.
```

## 9. Documentation & onboarding (small but real)

```text
First-run wizard: create Admin account → set data root (/DATA) →
   optional: connect Tailscale, set hostname, choose theme.
In-app help: link each screen to a short doc explaining what it
   does (especially Storage Pools and Terminal, where a wrong click
   is costly).
```
