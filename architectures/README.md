# NexOS — Self-Hosted Server Management Platform

A lightweight, web-based Linux server management platform (CasaOS-style) built with **React** (frontend) and **Spring Boot** (backend), targeting Docker-based app management, storage, networking, live monitoring, a browser terminal, and eventually an AI ops assistant — all on hardware as small as a Raspberry Pi.

This folder is the complete architecture reference. Read documents in this order before writing code:

| # | Document | Covers |
|---|----------|--------|
| 1 | [01-frontend-ui-design.md](./01-frontend-ui-design.md) | Visual design system, screens, layout, component inventory |
| 2 | [02-frontend-architecture.md](./02-frontend-architecture.md) | React/Vite app structure, state, routing, data fetching |
| 3 | [03-backend-architecture.md](./03-backend-architecture.md) | Spring Boot module layout, service boundaries, API design |
| 4 | [04-linux-bridge-architecture.md](./04-linux-bridge-architecture.md) | How the backend talks to the OS: files, /proc, privileged agent |
| 5 | [05-docker-integration-architecture.md](./05-docker-integration-architecture.md) | App Store schema, Docker Engine API usage, app lifecycle |
| 6 | [06-web-terminal-architecture.md](./06-web-terminal-architecture.md) | PTY + WebSocket terminal, xterm.js, session model |
| 7 | [07-security-architecture.md](./07-security-architecture.md) | Threat model, auth, sandboxing, privilege separation, hardening checklist |
| 8 | [08-additional-architectures.md](./08-additional-architectures.md) | Things you didn't ask for but will need: observability, backups, updates, RBAC, reverse proxy, AI assistant, CI/CD |

## System overview

```text
                              ┌───────────────────────────┐
                              │         Browser           │
                              │   React + Vite + Tailwind │
                              │   (Dashboard / Apps /     │
                              │    Files / Terminal / …)  │
                              └─────────────┬─────────────┘
                                            │ HTTPS (REST) + WSS (streams)
                                            ▼
                              ┌───────────────────────────┐
                              │       Reverse Proxy       │
                              │   (Caddy / Nginx, TLS)    │
                              └─────────────┬─────────────┘
                                            ▼
                              ┌───────────────────────────┐
                              │      Spring Boot API      │
                              │  (runs as unprivileged    │
                              │   "nexos" user)           │
                              │                            │
                              │  Auth · Apps · Files ·    │
                              │  Docker · Metrics ·       │
                              │  Terminal · Storage ·     │
                              │  Network                  │
                              └───────┬───────────┬───────┘
                                      │           │
                     Docker socket    │           │  gRPC/HTTP over
                     (scoped group)   │           │  Unix socket, mTLS
                                      ▼           ▼
                          ┌───────────────┐  ┌───────────────────┐
                          │ Docker Engine │  │  nexos-agent       │
                          │  (containers) │  │ (small Go/Rust bin,│
                          └───────────────┘  │  runs as root,     │
                                             │  narrow syscall    │
                                             │  surface: mount,   │
                                             │  reboot, network,  │
                                             │  package ops)      │
                                             └────────┬───────────┘
                                                       ▼
                                                   Linux Kernel
                                             (/proc, /sys, mount, systemd)
```

## Recommended tech stack

- **Frontend:** React 18 + Vite, TypeScript, Tailwind CSS, TanStack Query, Zustand, xterm.js, Recharts.
- **Backend:** Spring Boot 3 (Java 21), Spring Security, Spring WebSocket (STOMP or raw), Spring Data JPA, Docker Java client (`docker-java`) or raw Docker Engine HTTP API.
- **Privileged agent:** small Go or Rust binary, communicates over a Unix domain socket, never exposed to the network.
- **Database:** SQLite for single-node (simplest, zero-ops) or PostgreSQL if you want multi-node later.
- **Reverse proxy / TLS:** Caddy (automatic HTTPS) or Nginx.
- **Auth:** JWT access tokens + refresh tokens, argon2id password hashing, optional TOTP 2FA.

## Build order

Build in this sequence — each phase is independently useful and de-risks the next:

1. **Auth + Dashboard shell** (login, layout, system metrics via `/proc`)
2. **Docker container management** (list/start/stop/logs — no installer yet)
3. **App Store + installer** (the core CasaOS feature)
4. **File manager** (sandboxed to `/DATA`)
5. **Storage management** (disks, mounts, mergerfs pools) — requires the privileged agent
6. **Web terminal** (PTY over WebSocket)
7. **Network management** (interfaces, Tailscale, Pi-hole, reverse proxy config)
8. **Security hardening pass** (see doc 7 — do this *before* exposing to the internet, not after)
9. **AI ops assistant** (tool-calling over the same service layer, no raw shell access)

Every other document assumes this order and cross-references accordingly.
