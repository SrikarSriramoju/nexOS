# 02 — Frontend Architecture

## 1. Stack

- **React 18** + **Vite** + **TypeScript**
- **Tailwind CSS** for styling (tokens from doc 1)
- **TanStack Query (React Query)** for all REST data fetching/caching
- **Zustand** for local/UI state (sidebar collapsed, active terminal tab, etc.) — keep this small; server state belongs in React Query, not global state
- **React Router** for routing
- **xterm.js** for the terminal
- **Recharts** for charts
- **native WebSocket API** (wrapped in a small hook) for metrics/terminal/logs streams
- **Zod** for runtime validation of API responses and forms
- **react-hook-form** for forms (install wizard, storage pool creation, settings)

## 2. Project structure

```text
frontend/
├── src/
│   ├── app/
│   │   ├── router.tsx              # route table
│   │   ├── layout/                 # Topbar, Sidebar, AppShell
│   │   └── providers.tsx           # QueryClientProvider, AuthProvider, ThemeProvider
│   │
│   ├── features/
│   │   ├── dashboard/
│   │   ├── apps/                   # App Store + Installed Apps
│   │   │   ├── components/
│   │   │   ├── api.ts              # React Query hooks calling /api/apps/*
│   │   │   └── types.ts
│   │   ├── files/
│   │   ├── storage/
│   │   ├── network/
│   │   ├── containers/
│   │   ├── terminal/
│   │   ├── monitoring/
│   │   ├── settings/
│   │   └── auth/
│   │
│   ├── shared/
│   │   ├── components/             # design-system components from doc 1
│   │   ├── hooks/                  # useWebSocket, useAuth, usePolling
│   │   ├── api/
│   │   │   ├── client.ts           # fetch wrapper: base URL, auth header, error normalization
│   │   │   └── ws.ts               # WebSocket client factory with reconnect/backoff
│   │   └── lib/                    # formatters (bytes, uptime), constants
│   │
│   ├── stores/                     # zustand stores (ui.ts, terminalSessions.ts)
│   └── main.tsx
│
├── index.html
├── tailwind.config.ts
└── vite.config.ts
```

Each `features/*` folder is self-contained: its own API hooks, components, and types. Cross-feature imports only go through `shared/`.

## 3. Data flow

```text
Component
   │
   ├── useQuery(['apps'], fetchApps)          ─┐
   ├── useMutation(installApp)                 ├─ REST, via shared/api/client.ts
   │                                           ─┘
   └── useMetricsSocket()                      ── WebSocket, via shared/api/ws.ts
                                                   pushes into a React Query cache
                                                   entry (setQueryData) so charts
                                                   re-render on each tick
```

Rules:
- **All REST calls go through React Query.** No raw `fetch` in components. This gives you caching, retries, loading/error states, and background refetch for free.
- **All WebSocket streams (metrics, terminal, logs) are wrapped in a hook** (`useMetricsSocket`, `useTerminalSocket`, `useContainerLogsSocket`) that owns the socket lifecycle (connect on mount, reconnect with backoff, close on unmount).
- **Mutations that change server state** (install app, delete file, mount disk) always invalidate the relevant query key on success so the UI reflects reality rather than an optimistic guess — except for low-risk, high-frequency actions (e.g., renaming a file) where optimistic updates are fine.

## 4. Auth flow (frontend side)

```text
Login form → POST /api/auth/login → { accessToken, refreshToken }
accessToken stored in memory (Zustand), NOT localStorage
refreshToken stored in an httpOnly, Secure, SameSite=Strict cookie (set by backend)

Every API call → Authorization: Bearer <accessToken>
On 401 → client.ts silently calls /api/auth/refresh once → retries original request
On refresh failure → force logout, redirect to /login
```

Keeping the access token in memory (not localStorage) limits XSS blast radius — see doc 7 for the full rationale.

## 5. WebSocket connection management

```text
useWebSocket(url, { onMessage, reconnect: true })
   │
   ├── connects, attaches auth via short-lived ticket (see doc 6/7 — tokens
   │    are never put in the ws:// URL query string in plaintext logs;
   │    use a one-time ticket issued by a REST call just before connecting)
   ├── exponential backoff reconnect (1s → 2s → 4s → max 30s)
   ├── heartbeats ping/pong every 15s to detect dead connections
   └── exposes connection status (connected/connecting/disconnected) so
        the UI can show "reconnecting…" instead of frozen stale data
```

## 6. Routing table

```text
/login
/                → redirect to /dashboard
/dashboard
/apps                     (App Store)
/apps/installed
/apps/:id
/files/*                  (path segments after /files/ map to the sandboxed path)
/storage
/network
/containers
/containers/:id
/terminal
/monitoring
/settings/users
/settings/backups
/settings/system
```

All routes except `/login` are wrapped in an `<AuthGuard>` that redirects to `/login` if there's no valid session, and a `<RoleGuard>` where role-restricted (e.g., `/settings/system` requires Admin — see doc 7 for RBAC).

## 7. Build/deploy

- `vite build` produces static assets served either by the reverse proxy directly or by Spring Boot from `src/main/resources/static` for a single-binary deployment — recommended for the Raspberry Pi target so there's one process to manage, not two.
- Environment-specific config (API base URL, if not same-origin) injected via `import.meta.env.VITE_*` at build time.

## 8. Performance notes for low-power hardware (Raspberry Pi)

- Code-split by route (`React.lazy`) — Terminal (xterm.js) and Monitoring (Recharts) are the heaviest bundles and shouldn't block initial dashboard load.
- Metrics charts should downsample: keep a rolling 60-point buffer client-side for the sparkline; fetch pre-aggregated historical data from the backend for the 24h/7d/30d views rather than shipping raw per-second data over the wire.
- Debounce file manager directory listings and search inputs (250ms).
