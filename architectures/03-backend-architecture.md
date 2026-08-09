# 03 — Backend Architecture (Spring Boot)

## 1. Module layout

```text
backend/
├── src/main/java/com/nexos/
│   ├── NexosApplication.java
│   │
│   ├── auth/
│   │   ├── AuthController.java        # /api/auth/*
│   │   ├── JwtService.java
│   │   ├── UserService.java
│   │   └── SecurityConfig.java        # Spring Security filter chain
│   │
│   ├── system/
│   │   ├── SystemController.java      # /api/system/*  (info, stats)
│   │   ├── SystemMetricsService.java  # reads /proc, /sys
│   │   └── MetricsWebSocketHandler.java
│   │
│   ├── docker/
│   │   ├── DockerController.java      # /api/docker/*  (raw container ops)
│   │   ├── DockerService.java         # wraps docker-java client
│   │   └── ContainerLogsWebSocketHandler.java
│   │
│   ├── apps/
│   │   ├── AppStoreController.java    # /api/apps/*
│   │   ├── AppCatalogService.java     # fetches/caches remote app registry
│   │   ├── AppInstallerService.java   # orchestrates install/uninstall/update
│   │   └── model/AppDefinition.java
│   │
│   ├── files/
│   │   ├── FileController.java        # /api/files/*
│   │   ├── FileService.java           # java.nio.file, sandboxed to /DATA
│   │   └── PathSandbox.java           # path traversal guard (shared utility)
│   │
│   ├── storage/
│   │   ├── StorageController.java     # /api/storage/*
│   │   └── StorageService.java        # delegates privileged ops to agent client
│   │
│   ├── network/
│   │   ├── NetworkController.java
│   │   └── NetworkService.java
│   │
│   ├── terminal/
│   │   ├── TerminalWebSocketHandler.java
│   │   └── TerminalSessionService.java  # talks to agent's PTY endpoint
│   │
│   ├── agent/
│   │   └── AgentClient.java           # HTTP/gRPC client over Unix socket to nexos-agent
│   │
│   ├── audit/
│   │   ├── AuditLogService.java
│   │   └── AuditLogEntry.java
│   │
│   └── common/
│       ├── ApiError.java / GlobalExceptionHandler.java
│       └── RateLimitFilter.java
│
└── src/main/resources/
    ├── application.yml
    └── static/            # built React app, if single-binary deploy
```

## 2. Layering rule

Every feature module follows: **Controller → Service → (Docker client / NIO / AgentClient)**. Controllers never touch the filesystem, Docker socket, or agent directly — always through a service. This keeps the security-sensitive logic (path sandboxing, privilege checks) centralized and testable, and it's what makes doc 7's guarantees actually enforceable in one place instead of scattered across endpoints.

## 3. REST API surface (representative)

```text
POST   /api/auth/login
POST   /api/auth/refresh
POST   /api/auth/logout
POST   /api/auth/2fa/verify

GET    /api/system/info
GET    /api/system/stats            # snapshot; live stream is via WS

GET    /api/docker/containers
POST   /api/docker/containers/{id}/start
POST   /api/docker/containers/{id}/stop
POST   /api/docker/containers/{id}/restart
DELETE /api/docker/containers/{id}
GET    /api/docker/containers/{id}/logs   # short-poll; live tail is via WS

GET    /api/apps                    # catalog (from registry)
GET    /api/apps/installed
POST   /api/apps/install             # body: { appId, overrides }
POST   /api/apps/{id}/uninstall

GET    /api/files?path=/Movies
POST   /api/files/folder
POST   /api/files/upload
DELETE /api/files
POST   /api/files/move

GET    /api/storage/disks
GET    /api/storage/pools
POST   /api/storage/pools
POST   /api/storage/mount

GET    /api/network/interfaces
GET    /api/network/proxy-rules
POST   /api/network/proxy-rules

GET    /api/users
POST   /api/users
PATCH  /api/users/{id}/role
```

WebSocket endpoints:

```text
/ws/metrics                 # system stats, ~1/sec
/ws/docker/{id}/logs        # live log tail
/ws/terminal                # PTY session (see doc 6)
```

## 4. Database

Use **SQLite** for a single-node deployment (zero external dependency, fits the Raspberry Pi target) via Spring Data JPA with the `org.xerial:sqlite-jdbc` driver, or **PostgreSQL** if you anticipate multi-node/clustered NexOS later. Entities:

```text
User(id, username, passwordHash, role, totpSecret?, createdAt)
Session(id, userId, refreshTokenHash, createdAt, expiresAt, revokedAt?)
InstalledApp(id, appDefinitionId, containerId, installedAt, config json)
AuditLogEntry(id, userId, action, target, result, timestamp, ip)
ProxyRule(id, domain, targetContainer, targetPort, tls)
```

Keep app *catalog* data (the App Store listing) out of the DB — fetch/cache it from the registry (doc 5) as read-through cache with a TTL, so adding a new app never requires a schema migration.

## 5. Configuration

`application.yml` externalizes everything environment-specific:

```yaml
nexos:
  data-root: /DATA                 # sandbox root for FileService
  agent:
    socket-path: /run/nexos-agent.sock
  docker:
    socket-path: /var/run/docker.sock
  jwt:
    access-ttl: 15m
    refresh-ttl: 30d
  registry:
    url: https://raw.githubusercontent.com/yourorg/nexos-apps/main/index.json
    cache-ttl: 1h
```

Secrets (JWT signing key, DB credentials if using Postgres) come from environment variables or a mounted secrets file — never committed, never in `application.yml` directly.

## 6. Error handling

A single `GlobalExceptionHandler` maps exceptions to a consistent `ApiError { code, message, traceId }` shape. Specific exception types:

```text
PathTraversalException      → 400, generic "invalid path" (no internal detail leaked)
UnauthorizedException       → 401
ForbiddenException          → 403 (role/permission)
ResourceNotFoundException   → 404
AgentUnavailableException   → 502 (privileged agent unreachable)
DockerException             → 502 with sanitized message
```

Never return raw stack traces, file-system paths outside `/DATA`, or internal exception messages to the client — log the full detail server-side with a `traceId`, return only the `traceId` to the client for support/debugging.

## 7. Background jobs

Use Spring's `@Scheduled` (or a lightweight queue if this grows) for:

```text
- Metrics collection/aggregation (rollup raw 1s samples into 1min/1h buckets for the Monitoring screen's historical charts)
- App catalog refresh (respecting cache-ttl)
- Session/refresh-token cleanup (purge expired)
- Docker image update checks
- Backup job runner (see doc 8)
```

## 8. Testing strategy

```text
Unit tests:        service layer, especially PathSandbox and AgentClient contract
Integration tests: Testcontainers spinning up a throwaway Docker-in-Docker
                    environment to test AppInstallerService end-to-end
Contract tests:     between Spring Boot and nexos-agent (doc 4) — the agent's
                    API is a security boundary, so pin it with a versioned
                    schema (OpenAPI or protobuf) and test both sides against it
```
