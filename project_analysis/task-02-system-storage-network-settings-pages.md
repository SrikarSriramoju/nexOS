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
4. **Backend endpoints** partially exist but are incomplete:
   - ✅ `SystemController` — `/api/system/info` (hostname, kernel, os, arch, uptime), `/api/system/stats` (CPU, mem, disk, net).
   - ❌ No `/api/storage` endpoint (but `FileService.storageStats()` exists, returning `{totalBytes, usedBytes}` — it just isn't exposed on a route).
   - ❌ No `/api/network` endpoint (only aggregate RX/TX bytes returned in `/api/system/stats`; no per-interface detail).
   - ❌ No `/api/settings` endpoint (user profile/password change missing — `UserService` may have a `save()`?).

File-level references:
- `frontend/src/app/layout/Sidebar.tsx:23-26` — `disabled: true`.
- `frontend/src/App.tsx:52-63` — routes only `/`, `/apps/*`, `/docker`, `/files/*`, `/terminal`.
- `backend/src/main/java/com/nexos/system/SystemController.java` — endpoints exist but limited.
- `backend/src/main/java/com/nexos/files/FileService.java:249-261` — `storageStats()` exists, method internal (not exposed as its own controller).
- `backend/src/main/java/com/nexos/system/SystemMetricsService.java:143-160` — network only gives aggregate RX/TX.

---

## 🐛 Bugs

| ID | Location | Issue |
|----|----------|-------|
| B1 | Sidebar.tsx:23-26 | `disabled: true` on System/Storage/Network/Settings — nav buttons visually grayed out and non-routable. |
| B2 | Sidebar.tsx:81 | Tooltip says "(coming in a later phase)" — misleading; these are Phase 4. |
| B3 | App.tsx:52-63 | Missing `<Route>` entries for the four pages; manual nav to `/system` redirects to `/`. |
| B4 | frontend/src/shared/api/index.ts:1 | `api.ts` (systemApi) exists but is **not re-exported** from `index.ts` — consumers get `Module not found`. |
| B5 | systemApi.ts | `stats()` returns aggregate CPU/memory/storage/network; no per-interface network data, no swap, no load average. |
| B6 | SystemController.java | No RBAC — `/api/system/stats` exposed to any authenticated user regardless of role. Should be Admin/Viewer (read-only) but not write. |
| B7 | SystemController.java | No `GET /api/system/network/interfaces` endpoint (only aggregate in stats). |
| B8 | backend/users table | `UserService` has no `updatePassword`/`changePassword` method — Settings page cannot implement password change. |
| B9 | frontend/stores/authStore.ts | No role-based gating helper (isAdmin/isOperator/isViewer) — pages will need to do role checks locally, but actual auth checks must be server-side. |

---

## ⚙️ Efficient workflow

### Phase A: Backend (minimal endpoints)
1. **Expose `/api/system/storage`** — add a lightweight endpoint to SystemController that calls `FileService.storageStats()` (or `SystemMetricsService.getStorageMetrics()`). Returns `{totalBytes, usedBytes, freeBytes?}`.
   - Requires injecting `FileService` into `SystemController` (currently only injects `SystemMetricsService`).
2. **Expose `/api/system/network/interfaces`** (or return richer data in `/api/system/stats`) — parse `/proc/net/if_inet6` + `/sys/class/net/*/operstate`, `/sys/class/net/*/statistics/{rx,tx}_bytes`. Add `getNetworkInterfaces()` method to `SystemMetricsService`.
3. **Expose `/api/settings/user`** — `GET` returns current user's profile (id, username, role), `PUT` updates username/password.
   - Add `UserService.changePassword(User, current, new)` and `UserService.findByUsername`.
   - Add validation: current password must match; new password strength rules.
4. **Add RBAC annotations** — `@PreAuthorize` on new/updated system endpoints:
   - `/api/system/info`, `/api/system/stats`, `/api/system/storage`, `/api/system/network/**` → `hasRole('ADMIN') or hasRole('OPERATOR') or hasRole('VIEWER')` (read-only monitoring).
   - `/api/settings/user` → `hasRole('ADMIN') or hasRole('OPERATOR')` (user can edit themselves).

### Phase B: Frontend routes + pages
5. **Update App.tsx** — add lazy or direct `<Route path="system" ...` / `"storage"` / `"network"` / `"settings"` under the protected `/`.
6. **Sidebar.tsx** — set `disabled: false` for all four; optionally change tooltip text to match route names.
7. **Create feature dirs** under `frontend/src/features/<system|storage|network|settings>/`.
   - **`SystemPage.tsx`** — fetch `/api/system/info` + `/api/system/stats` with polling (`useQuery` + `refetchInterval: 2000`); render CPU %, memory bar, uptime, storage bar, network rate (delta).
   - **`StoragePage.tsx`** — fetch `/api/files/stats` (already exists), render a pie/bar of used vs total; also embed a `<FilesPage />`-like browser scoped to `/DATA`.
   - **`NetworkPage.tsx`** — fetch `/api/system/network/interfaces`; table of interface name, IP, status, RX/TX bytes; live refresh.
   - **`SettingsPage.tsx`** — fetch `/api/settings/user`; form with current username, password change fields; save via `PUT`.
8. **Add API methods** to `systemApi.ts` and a new `settingsApi.ts`.
   - Fix: re-export `systemApi` from `shared/api/index.ts`.
9. **Add React Query hooks** (`useSystemInfo`, `useSystemStats`, `useNetworkInterfaces`, `useUserProfile`).

### Phase C: Wire & polish
10. Update `Sidebar.tsx` footer label: "Phase 4 — System Management" (currently says "Phase 3 — App Store").
11. Lazy-loading for the new routes (React `lazy()` + `Suspense`) to avoid bloating the bundle.
12. Ensure RBAC roles render correctly — e.g., Viewer role should NOT see Settings.

### Phase D: Verify
13. `./mvnw test` (backend)
14. `pnpm dev` → navigate each page, verify data loads.
15. Test roles: log in as Admin → all pages visible; as Viewer → Settings hidden/greyed.

---

## ✅ Checklist

- [ ] Sidebar.tsx: `disabled: false` for System, Storage, Network, Settings.
- [ ] App.tsx: routes for `/system`, `/storage`, `/network`, `/settings` under protected shell.
- [ ] `systemApi.ts` re-exported from `shared/api/index.ts`.
- [ ] Backend: `/api/system/storage` returns `{totalBytes, usedBytes, freeBytes}`.
- [ ] Backend: `/api/system/network/interfaces` returns per-interface data.
- [ ] Backend: `/api/settings/user` GET + PUT with password validation.
- [ ] Backend: `@PreAuthorize` annotations on new/updated endpoints (docs 07 §6).
- [ ] Frontend: `SystemPage`, `StoragePage`, `NetworkPage`, `SettingsPage` exist and render.
- [ ] Frontend: React Query hooks added.
- [ ] RBAC: Viewer role hidden from Settings; Admin/Operator can edit.
- [ ] Footer in Sidebar updates to reflect Phase 4.

---

## 🧭 Routings checklist

Frontend routes (new, to add in `App.tsx`):

| Route | Page Component | Auth required | Roles allowed |
|-------|----------------|---------------|---------------|
| `/system` | `SystemPage` | yes | Admin / Operator / Viewer (read) |
| `/storage` | `StoragePage` | yes | Admin / Operator / Viewer (read) |
| `/network` | `NetworkPage` | yes | Admin / Operator (write if any) / Viewer (read) |
| `/settings` | `SettingsPage` | yes | Admin / Operator (user profile edit) |

API endpoints (backend):

| Method | Path | Auth | Role | Backend method |
|--------|------|------|------|----------------|
| GET | `/api/system/info` | JWT | any authenticated | `SystemController.info()` (exists) |
| GET | `/api/system/stats` | JWT | any authenticated (add RBAC) | `SystemController.stats()` (exists) |
| GET | `/api/system/storage` | JWT | Admin / Operator / Viewer | `SystemController.storage()` (new) |
| GET | `/api/system/network/interfaces` | JWT | Admin / Operator / Viewer | `SystemController.networkInterfaces()` (new) |
| GET | `/api/settings/user` | JWT | Admin / Operator | `SettingsController.me()` (new) |
| PUT | `/api/settings/user` | JWT | Admin / Operator | `SettingsController.updateUser()` (new) |

---

## 🔒 Security
- **RBAC must be enforced server-side** (doc 07 §6) — `@PreAuthorize` annotations, NOT just frontend role checks.
- **Path traversal** (doc 07 §7) — any backend endpoint reading `/proc` uses hardcoded paths; no user input. `storage()` calls `FileService.storageStats()` which is sandboxed.
- **Input validation** (doc 07 §7) — password change: validate `currentPassword` matches; `newPassword` strength (min 12 chars, mixed).
- **Session invalidation** — when password changes, invalidate all user sessions (call `SessionService.revokeAllUserSessions(user)`); out of scope but documented.
- **Rate limiting** (doc 07 §10) — Settings PUT could be brute-forced; protect with rate limiter (task 06).
- **Error message leakage** (doc 07 §10) — return generic "Current password incorrect" (not revealing if current matches new, etc.).

---

## ⚠️ Errors

| Scenario | Expected backend response | Frontend handling |
|----------|---------------------------|-------------------|
| Viewer tries GET /api/settings/user | 403 Forbidden (RBAC) | Show "Not authorized" banner or 403 page |
| Old password wrong on save | 400 Bad Request with `{ error: "Current password is incorrect" }` | Form shows inline error |
| New password too weak | 400 Bad Request `{ error: "Password too weak..." }` | Form shows validation hint |
| SystemController endpoints can't read /proc | 200 OK with zeros (fallback) | Show zeros/stale data gracefully |
| Network interfaces empty on non-Linux | 200 OK with `[]` | Empty table with friendly message |
| `/api/system/storage` when FileService not ready | 200 `{totalBytes: 0, usedBytes: 0, freeBytes: 0}` | Render zero-state storage panel |

---

**Next step:** After storage & system pages, proceed to Task 03 (Web Terminal) which depends on Task 04 (nexos-agent). Settings page password change may tie into Task 07 (refresh token rotation).