# 05 — Docker Integration & App Store Architecture

## 1. Two separate concerns

1. **Container management** — start/stop/inspect/logs for whatever's already running (raw Docker view, power-user screen).
2. **App Store** — a curated catalog of app *definitions* that the installer turns into running containers with sane, sandboxed defaults (the actual CasaOS-style feature).

## 2. Talking to Docker: use the Engine API, not the CLI

```text
Spring Boot (nexos user, in docker group)
        │
        │  HTTP over Unix socket /var/run/docker.sock
        │  (via docker-java client library, or raw HTTP)
        ▼
   Docker Engine
        │
        ├── Images    (pull, list, remove)
        ├── Containers (create, start, stop, inspect, logs, stats, remove)
        ├── Networks
        └── Volumes
```

Recommended: **`docker-java`** (com.github.docker-java) gives you a typed Java client instead of hand-rolling HTTP calls. Alternative: talk to the Engine API directly with Spring's `RestClient` against the Unix socket (needs a custom `HttpClient` transport, slightly more setup but zero extra dependency).

**Strongly recommended for security:** run **rootless Docker** on the host. It removes the single biggest privilege-escalation path in this whole system — normally, anyone who can talk to the Docker socket can trivially get root (e.g., by mounting `/` into a container). Rootless Docker means even a full compromise of the `nexos` process can't escalate past that user's own privileges via Docker. See doc 7 for the full threat-model writeup.

## 3. App Store data model

Two layers, matching what the earlier design docs converged on:

### 3.1 Catalog entry (what the frontend displays)

```json
{
  "id": "jellyfin",
  "name": "Jellyfin",
  "description": "Free, open-source media server",
  "category": "Media",
  "icon": "https://.../jellyfin.png",
  "version": "10.10.3",
  "author": "Jellyfin Project",
  "website": "https://jellyfin.org"
}
```

### 3.2 Deployment definition (what the backend uses to install it)

```json
{
  "id": "jellyfin",
  "docker": {
    "image": "jellyfin/jellyfin",
    "tag": "10.10.3"
  },
  "ports": [
    { "container": 8096, "protocol": "tcp", "suggestedHost": 8096 }
  ],
  "volumes": [
    { "name": "config", "containerPath": "/config", "suggestedHostPath": "AppData/jellyfin" },
    { "name": "media",  "containerPath": "/media",  "suggestedHostPath": "Media" }
  ],
  "env": [
    { "key": "PUID", "default": "1000", "editable": true }
  ],
  "requirements": {
    "architectures": ["arm64", "amd64"],
    "minRamMb": 512
  }
}
```

Both live in a **Git-hosted registry** (e.g., a `nexos-apps` GitHub repo with `index.json` + one folder per app), fetched and cached by `AppCatalogService` with a TTL. This means adding an app never requires a NexOS release — just a PR to the registry repo.

```text
nexos-apps/
├── index.json            # array of catalog entries
└── apps/
    ├── jellyfin/
    │   ├── app.json       # deployment definition
    │   └── icon.png
    ├── pihole/
    └── nextcloud/
```

## 4. Install flow

```text
User clicks Install (with reviewed/edited defaults from the wizard)
        │
        ▼
POST /api/apps/install { appId, overrides }
        │
        ▼
AppInstallerService
   1. Fetch + validate deployment definition against a strict schema
      (reject anything with fields outside the known schema — this
      definition is effectively untrusted input, treat it like one)
   2. Resolve host paths: overrides.volumes[].hostPath MUST resolve
      inside the sandboxed /DATA root (same PathSandbox as doc 4) —
      an app definition can never mount host paths outside /DATA,
      and never mounts like "/" or "/var/run/docker.sock" into the
      app container unless it's an explicitly trusted, allow-listed
      "privileged app" (see §6)
   3. Create directories (java.nio.file) for volumes if missing
   4. docker.pullImage(image:tag) — stream progress to the frontend
      over the existing WebSocket or Server-Sent Events
   5. docker.createContainer(config) with:
        - resource limits (memory, optionally CPU shares)
        - restart policy: unless-stopped
        - a dedicated NexOS-managed bridge network (not host network,
          unless explicitly required and flagged to the user)
   6. docker.startContainer()
   7. Persist InstalledApp row (appId, containerId, config)
   8. Return final status; frontend shows "Open App" once port is live
        │
        ▼
   On any failure at any step: roll back what was created (remove
   container, optionally leave volumes for user recovery), return a
   structured error, write an audit log entry.
```

## 5. Container lifecycle operations

```text
GET    /api/docker/containers                 → list with status/stats
POST   /api/docker/containers/{id}/start
POST   /api/docker/containers/{id}/stop
POST   /api/docker/containers/{id}/restart
DELETE /api/docker/containers/{id}             → also offers to remove volumes
GET    /api/docker/containers/{id}/logs        → snapshot
WS     /ws/docker/{id}/logs                    → live tail
WS     /ws/metrics (includes per-container CPU/RAM/net/blockIO from
        the Docker stats API, polled ~1/sec and pushed to the frontend)
```

All of these validate that `{id}` belongs to a container **NexOS itself created or that the authenticated user is authorized to manage** — don't let any authenticated user operate on arbitrary containers on the host if you ever add multi-user roles (see doc 7's RBAC section).

## 6. Handling "privileged" apps (VPNs, reverse proxies, etc.)

Some legitimate apps need `NET_ADMIN`, host networking, or a Docker socket mount (e.g., Watchtower, Traefik). Don't ban this — but don't allow it silently either:

```text
Deployment definition can declare: "privileged": true
        │
        ▼
Installer flags this to the frontend, which shows an explicit
warning + requires the user to type the app name to confirm
("This app requests elevated access: host network, Docker socket.
This can affect the security of your whole server. Type 'traefik'
to continue.")
        │
        ▼
Only apps from your own curated registry should be allowed to set
this flag at all — reject "privileged": true from any third-party
or user-added registry unless the admin explicitly enables
"allow untrusted privileged apps" in Settings.
```

## 7. Updates

```text
Scheduled job checks each installed app's current image digest
against the latest tag in the registry (or Docker Hub) → surfaces
"Update available" badge → user-triggered update: pull new image,
recreate container with same volumes/config, keep old image tagged
as :previous for one-click rollback.
```

## 8. Multi-architecture handling

Since the Raspberry Pi is a first-class target, `AppInstallerService` checks `requirements.architectures` against the host's `uname -m` (read once at startup, cached) before allowing install, and the App Store UI grays out / hides apps that don't support the host's architecture rather than letting the user hit a confusing pull failure.
