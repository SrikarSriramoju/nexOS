# 01 — Frontend UI Design Architecture

Defines the visual language, screen inventory, and component system for NexOS. This is the design contract the frontend architecture (doc 2) implements against.

## 1. Design principles

- **Information-dense but calm.** This is an ops tool used daily — optimize for scanning, not marketing polish. Avoid large empty hero sections.
- **Status is always visible.** Every entity (container, disk, service) shows a color-coded state at a glance: 🟢 running / 🟡 warning / 🔴 stopped-or-error / ⚪ unknown.
- **Never lie about state.** If a metric is stale (WebSocket disconnected), show "last updated Xs ago," don't silently freeze the UI.
- **Progressive disclosure.** Dashboard shows summaries; clicking a card drills into detail (logs, config, resource history).
- **No destructive action without confirmation.** Delete, uninstall, reboot, unmount, format — all require a typed or double-click confirmation.

## 2. Layout shell

```text
┌──────────────────────────────────────────────────────────┐
│ Topbar: logo · hostname · search · CPU/RAM mini · avatar │
├───────────┬────────────────────────────────────────────┤
│           │                                            │
│ Sidebar   │              Main content area              │
│ (icons +  │                                            │
│  labels,  │                                            │
│ collapsible)│                                            │
│           │                                            │
└───────────┴────────────────────────────────────────────┘
```

Sidebar sections, top to bottom:

```text
Dashboard
Apps            (App Store + Installed)
Files
Storage
Network
Containers      (raw Docker view, power users)
Terminal
Monitoring      (historical charts)
Settings
  ├── Users & Access
  ├── Backups
  └── System (updates, reboot, shutdown)
```

## 3. Screen inventory

### 3.1 Dashboard
- Top row: 4 stat cards — CPU, Memory, Storage, Network — each a radial or bar gauge with live value + sparkline of last 60s.
- Second row: "Running Apps" grid (cards with icon, name, status pill, quick actions: open / stop / restart).
- Third row: system info panel (hostname, uptime, OS, kernel, architecture) + recent activity/log feed.

### 3.2 App Store
- Search bar + category filter chips (Media, Networking, Productivity, Dev Tools, Databases…).
- Grid of app cards: icon, name, one-line description, "Install" button.
- Clicking a card opens a detail drawer: screenshots, full description, resource requirements, version, required ports/volumes, **Install** CTA.
- Install flow is a modal wizard: (1) review defaults (ports, storage paths, env vars) → (2) confirm → (3) live progress (pulling image → creating volumes → starting container) → (4) success with "Open App" button.

### 3.3 Installed Apps
- List/table view: name, status, CPU, RAM, uptime, actions (Open, Stop/Start, Restart, Logs, Uninstall).
- Row expands to show container details, port mappings, mounted volumes, and an inline log tail.

### 3.4 File Manager
- Breadcrumb path bar rooted at `/DATA` (never shows the real filesystem root).
- Toolbar: New Folder, Upload, sort/view toggle.
- Table or grid of files/folders with icon-by-type, size, modified date.
- Right-click / long-press context menu: rename, move, copy, delete, download, share link.
- Drag-and-drop upload with progress toasts.

### 3.5 Storage
- Card per physical/logical disk: usage bar, filesystem type, mount point.
- "Storage Pools" section showing mergerfs/RAID pool composition as a simple diagram (member disks → pool → mount point).
- "Create Pool" wizard: select disks → choose pooling strategy → name → confirm (clearly warns about data loss risk if reformatting).

### 3.6 Network
- Interface cards (eth0, wlan0, tailscale0…) with IP, speed, live throughput sparkline.
- Integrations panel: Tailscale status/connect, Pi-hole status, reverse proxy rules table (domain → container:port).

### 3.7 Terminal
- Full-bleed xterm.js panel with tab bar (support multiple sessions).
- Small toolbar: new tab, font size, clear, disconnect indicator.

### 3.8 Monitoring (historical)
- Time-range selector (1h/24h/7d/30d).
- Line charts: CPU, memory, disk I/O, network, per-container resource usage.

### 3.9 Settings → Users & Access
- User table with roles (Admin/Operator/Viewer — see doc 7).
- Invite/add user, reset password, revoke sessions, 2FA enrollment status.

### 3.10 Settings → System
- Update check/apply, reboot/shutdown buttons (double confirmation), diagnostics/log export.

## 4. Component inventory (design-system level)

Build these as a shared component library before building screens:

```text
StatCard          — gauge + label + sparkline
StatusPill         — colored dot + text (running/stopped/warning/error)
AppCard            — icon, name, description, CTA
DataTable          — sortable, paginated, row actions
Modal / Drawer
ConfirmDialog       — typed-confirmation variant for destructive actions
Toast/Notification stack
ProgressStepper     — used in install wizard
Terminal (xterm.js wrapper)
Chart (Recharts wrapper: line/bar/radial)
Breadcrumb
Sidebar / Topbar shell
EmptyState
```

## 5. Visual tokens

Don't hardcode colors/spacing inline — define tokens once and reuse. Suggested starting palette (dark-first, since this is a server dashboard used at odd hours):

```text
Background:      #0f1115 (base), #161923 (surface), #1e2230 (elevated)
Text:            #e8eaf0 (primary), #9098ac (secondary)
Accent:          #4f7cff (primary action)
Success:         #34d399
Warning:         #fbbf24
Danger:          #f87171
Border:          #2a2f3d
Font:            Inter / system-ui for UI, JetBrains Mono for terminal & code
Radius:          8px cards, 6px inputs/buttons
Spacing scale:   4/8/12/16/24/32/48
```

Ship a light theme too, but dark is the default — treat this like Grafana/Portainer, not a consumer app.

## 6. Responsiveness

- Desktop-first (this is primarily accessed from a laptop on the LAN or via Tailscale), but the sidebar must collapse to icons-only under 1024px and to a bottom nav / hamburger under 640px so it's usable from a phone in an emergency (e.g., restarting a container from your phone).
- Terminal and file manager are the two screens most likely to be awkward on mobile — deprioritize polishing these for small screens first.

## 7. Accessibility baseline

- All status information conveyed by color must also have a text label or icon shape (colorblind-safe).
- Keyboard navigable sidebar and tables; focus rings visible.
- Destructive buttons require confirmation, never a single accidental click/tap.
