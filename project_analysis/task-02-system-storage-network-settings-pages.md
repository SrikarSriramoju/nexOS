# Task 02: Enable System / Storage / Network / Settings Pages

**Priority:** 🟠 Medium  
**Difficulty:** Intermediate  
**Estimated time:** 8–16 hours  
**Dependencies:** Task 01 (file service hardening recommended), backend SystemController + SystemMetricsService exist, FileService.storageStats() exists  
**Blocked on:** Terminal (Task 03) has no dependency here.

---

## 🎯 Goal
Fully implement the four disabled sidebar pages: **System**, **Storage**, **Network**, and **Settings**, so that:
- Sidebar nav items for these are clickable (not `disabled: true`).
- Frontend routes exist under `App.tsx` for `/system`, `/storage`, `/network`, `/settings`.
- Each route renders a page consuming backend endpoints (with minimal backend augmentation where gaps exist).
- Settings page allows updating user profile/password.

**Success criteria:**
- Clicking System in sidebar → page shows hostname, kernel, OS, arch, uptime.
- Clicking Storage → usage pie/bar + ability to browse `/DATA` (reuse FilesPage logic).
- Clicking Network → interface list, RX/TX bytes, link status (basic).
- Clicking Settings → user profile, password change form.
- All nav items in Sidebar have `disabled: false` and `href` pointing to real routes.

---

## 🔍 Root cause
1. **Sidebar.tsx** hard-codes `disabled: true` for System/Storage/Network/Settings (lines 23–26).
2. **App.tsx** has no `<Route>` entries for `/system`, `/storage`, `/network`, `/settings` — navigating manually falls through to `*` → redirect to `/`, so even enabling the sidebar links would show the dashboard.
3. **Frontend pages** for these routes do not exist (`src/features/system/`, `/storage/`, `/network/`, `/settings/` directories missing).
4. **Backend endpoints** partially exist but are incomplete.

---

## ⚙️ Implemented scope

### Backend
- `GET /api/system/info` — hostname, kernel, OS, architecture, uptime.
- `GET /api/system/stats` — CPU, memory, storage and aggregate network metrics.
- `GET /api/system/storage` — storage totals for `/DATA`.
- `GET /api/system/network/interfaces` — per-interface addresses, link state and RX/TX bytes.
- `GET /api/system/hardware` — GPU and system-power telemetry.
- `GET /api/settings/user` and `PUT /api/settings/user` — authenticated profile/password management.
- Read endpoints are protected with Admin/Operator/Viewer RBAC; settings mutation is role-restricted.
- Privileged system/network writes remain outside Spring Boot and are reserved for `nexos-agent`.

### Frontend
- `/system`, `/storage`, `/network`, and `/settings` are implemented and routed.
- Sidebar navigation and role-aware Settings visibility are enabled.
- System page polls live CPU/memory/storage/network metrics.
- Dashboard includes live hardware telemetry.

### Hardware telemetry extension
The Phase 4 hardware extension adds:

- integrated GPU detection/status
- dedicated GPU detection/status
- GPU utilization where Linux exposes it
- GPU VRAM used/total where exposed
- GPU temperature where exposed
- GPU power draw where exposed
- NVIDIA `nvidia-smi` telemetry for supported NVIDIA drivers
- CPU thermal readings from Linux thermal zones with `coretemp`, `k10temp`, and `zenpower` hwmon fallback
- system battery-side power consumption when Linux exposes it
- explicit distinction that battery-side power is not wall power
- graceful `Unavailable` values when a Linux driver does not expose a metric

No telemetry value is fabricated when the host does not expose a reliable sensor.

---

## 🔒 Security
- **RBAC must be enforced server-side** — `@PreAuthorize` annotations, not only frontend role checks.
- **Path traversal** — system metrics use fixed Linux pseudo-filesystem paths; no user-supplied filesystem path is accepted.
- **Privileged boundary** — Phase 4 adds read-only hardware/system telemetry only. Root-capable system configuration remains behind `nexos-agent`.
- **Password changes** validate the current password and invalidate existing sessions according to the auth/session implementation.
- **Error leakage** is avoided for protected settings operations.

---

## ✅ Phase 4 completion checklist

- [x] Sidebar navigation enabled for System, Storage, Network and Settings.
- [x] App routes implemented for `/system`, `/storage`, `/network`, `/settings`.
- [x] System information endpoint and UI implemented.
- [x] Storage endpoint and UI implemented.
- [x] Per-interface network endpoint and UI implemented.
- [x] Settings profile/password endpoint and UI implemented.
- [x] Server-side RBAC applied to Phase 4 read endpoints.
- [x] System live CPU/memory/storage/network telemetry implemented.
- [x] Integrated GPU telemetry implemented where exposed by Linux.
- [x] Dedicated GPU telemetry implemented, including NVIDIA `nvidia-smi` integration.
- [x] GPU utilization implemented where exposed.
- [x] GPU VRAM usage implemented where exposed.
- [x] GPU power consumption implemented where exposed.
- [x] GPU status implemented.
- [x] GPU thermal monitoring implemented where exposed.
- [x] CPU thermal monitoring implemented with thermal-zone/hwmon fallback.
- [x] System battery-side power telemetry implemented with explicit wall-power limitation.
- [x] Dashboard hardware telemetry section implemented.
- [x] Graceful unavailable-state handling implemented.
- [x] Manual hardware verification performed on the development laptop.
- [x] Final automated backend/frontend verification is recorded in the current Phase 0–6 acceptance matrix; hardware values remain host/driver-specific.

## 🧭 Routing reference

| Route | Page Component | Auth required | Roles allowed |
|-------|----------------|---------------|---------------|
| `/system` | `SystemPage` | yes | Admin / Operator / Viewer (read) |
| `/storage` | `StoragePage` | yes | Admin / Operator / Viewer (read) |
| `/network` | `NetworkPage` | yes | Admin / Operator (write if any) / Viewer (read) |
| `/settings` | `SettingsPage` | yes | Admin / Operator (user profile edit) |

## ⚠️ Known telemetry limitation

Linux does not guarantee that every GPU exposes utilization, VRAM, power and temperature through a common interface. NexOS therefore reports `Unavailable` instead of guessing when a driver does not provide a metric. In particular, integrated Intel graphics may expose less telemetry than an NVIDIA GPU.

For laptops, the software-visible battery `power_now` value is battery-side charge/discharge power and is not an electrical-wall measurement. An external power meter is required for true wall-power measurement.

**Phase 4 implementation scope is complete. Final phase status becomes `VERIFIED` only after the latest backend tests, frontend lint/build, and manual hardware verification are recorded.**
