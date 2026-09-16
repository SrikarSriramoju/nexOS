# Task 01: Fix File Manager (Upload/Download/Contract)

**Priority:** 🔴 High  
**Difficulty:** Beginner  
**Estimated time:** 2–4 hours  
**Dependencies:** None  

---

## 🎯 Goal
Make file upload, download, folder creation, rename, and delete work reliably via the UI and API, eliminating the frontend-backend contract mismatch that currently breaks these features.

**Success criteria:**
- Upload a file → appears in file list with correct size/type.
- Download a file → browser saves it with original name and content.
- Create folder → appears immediately; can navigate into it.
- Rename/move → reflects new name/path without error.
- Delete → removed from list; recursive delete works for non-empty folders.
- No console/network errors; proper loading/error states in UI.

---

## 🔍 Root cause
The FilesPage.tsx bypasses the generated `filesApi.ts` hook and uses raw `fetch()` calls with **different payload shapes** than the Spring Boot controller expects.

Specifically:
1. **Upload** – FilesPage sends `multipart/form-data` with only a `file` part (no `relativePath` form field).  
   Controller expects `@RequestPart("file") MultipartFile file` **plus** `@RequestParam("relativePath") String relativePath`.
2. **Create folder** – FilesPage JSON bodies `{ path: "<absolute>" }`.  
   Controller (`CreateFolderRequest`) expects `{ path: "<relative>" }` (no `name` field).
3. **Delete** – FilesPage sends JSON body `{ path, recursive }` via DELETE.  
   Controller expects the same shape — **this one actually matches**, but FilesPage never calls `filesApi.delete`; it uses raw fetch.
4. **Rename** – FilesPage JSON body `{ from, to }` matches controller (`RenameRequest`) — again, FilesPage uses raw fetch.

Because FilesPage uses raw fetch, it also **duplicates logic** (path construction, error handling) that should live in `filesApi.ts`, leading to drift.

FileService.java and FileController.java are correct and complete; the bug is purely in the frontend consumption layer.

**Files involved:**
- `frontend/src/features/files/FilesPage.tsx` (lines 58-81 upload, 85-101 folder, 105-119 delete, 128-147 rename, 151-153 download)
- `frontend/src/shared/api/files.ts` (the intended hook, currently unused)
- `backend/src/main/java/com/nexos/files/FileController.java` (reference implementation)
- `backend/src/main/java/com/nexos/files/FileService.java` (reference implementation)

---

## 🐛 Bugs (with file:line)

| ID | Location | Issue |
|----|----------|-------|
| B1 | FilesPage.tsx:66-69 | Upload missing `relativePath` form field; controller will receive empty string (root) regardless of current directory. |
| B2 | FilesPage.tsx:90-93 | Folder create sends `{ path: folderPath }`; controller expects `{ path: string }` (ok) but folderPath includes leading slash when cwd is root? Actually, FilesPage builds `folderPath` as `target + '/' + folderName` where target may be empty string; leading to possible `//` or `/foo/bar`. Controller trims via `PathSandbox`. |
| B3 | FilesPage.tsx:108-111 | Delete uses raw fetch; bypasses `filesApi.delete` (which builds query string). Controller expects JSON body — raw fetch matches, but duplication risk. |
| B4 | FilesPage.tsx:135-138 | Rename uses raw fetch; same duplication risk as delete. |
| B5 | FilesPage.tsx:152 | Download uses `window.location.href` — works, but no error handling; should use `filesApi.download` to get proper error propagation. |
| B6 | FilesPage.tsx:36 | `filesApi` imported but **never used**; all calls are raw fetch. |
| B7 | FilesApi.ts:31-32 | `createFolder` expects `{ path: string; name: string }` — **does not match** controller (`CreateFolderRequest(path)`). |
| B8 | FilesApi.ts:35-36 | `upload` expects `{ relativePath: string; filename: string }` — controller expects `MultipartFile` + `relativePath` query param. |
| B9 | FilesApi.ts:46-47 | `delete` builds query string (`?path=...&recursive=...`) — controller expects JSON body. |
| B10 | FilesApi.ts:42 | `download` returns URL string — OK for direct navigation, but prevents error handling. |

---

## ⚙️ Efficient workflow

### Step 1: Align frontend API hook (`filesApi.ts`) with controller
1. Update `filesApi.ts` method signatures to match FileController exactly:
   - `list`: already OK (query param `path`).
   - `createFolder`: change param to `{ path: string }`; POST JSON to `/api/files/folder`.
   - `upload`: change to accept `(file: File, relativePath?: string)`; use `FormData` internally (append `file` and `relativePath`).
   - `download`: keep returning URL string (simple) OR change to return `Promise<Blob>` for programmatic handling — we'll keep URL for simplicity and let FilesPage handle errors via try/catch on navigation? Better: keep URL and add a separate `downloadBlob` if needed; but for now, we can accept that download errors will show as generic browser errors — acceptable for v1.
   - `move`: already OK (JSON `{ from, to }`).
   - `delete`: change to send JSON body (matches controller); DELETE with body is non-standard but allowed; Spring handles it.
   - `stats`: already OK.

2. Implement the bodies using `apiClient` (already imported) for JSON endpoints and `FormData` for upload.

### Step 2: Refactor FilesPage.tsx to use `filesApi` hooks via React Query
Replace raw `fetch()` calls with calls to `filesApi` wrapped in React Query mutations for automatic caching, loading states, and error handling.

- Use `useMutation` for upload, createFolder, rename, delete.
- Use `useQuery` for list (already there) and stats (new).
- On successful mutation, invalidate and refetch the file list query.

### Step 3: Add missing error & loading UI
- Show upload error message returned from API (already has `uploadError` state — keep).
- Show generic error for mutation failures via `mutation.error`.
- Add loading spinners for mutating actions (reuse existing `uploading` state or create per-action states).

### Step 4: Verify PathSandbox edge cases
- Ensure filenames with leading/trailing spaces or `.`/`..` are sanitized (FileService already does this via `sanitizeFilename`).
- Test upload of a file with same name as existing → should replace (FileService uses `StandardCopyOption.REPLACE_EXISTING`).
- Test upload outside /DATA → should be blocked by PathSandbox (controller returns 400).

### Step 5: Manual & automated verification
- Manual: upload various file types (txt, png, zip), download, rename, create nested folders, delete.
- Automated: run existing `FileServiceTest` (should pass) and add a few integration tests if desired (out of scope for this task).

---

## ✅ Checklist

- [ ] `filesApi.ts` method signatures and implementations match FileController.
- [ ] FilesPage.tsx uses `filesApi` mutations for upload, folder create, rename, delete.
- [ ] Download uses `filesApi.download` (or keeps URL but adds error handling via try/catch around navigation? We'll keep URL and rely on backend error responses; if download fails, controller returns non-200 and browser shows error — acceptable).
- [ ] Upload shows error message from backend on failure.
- [ ] All mutating actions invalidate file list query to keep UI in sync.
- [ ] Loading states present for upload/folder create/rename/delete.
- [ ] No raw `fetch()` calls remain in FilesPage.tsx.
- [ ] Unit tests: `./mvnw test -Dtest=FileServiceTest` passes.
- [ ] Manual verification: upload/download/rename/delete works across nested folders.

---

## 🧭 Routings checklist

| Frontend call | Method | Endpoint | Shape | Controller method |
|---------------|--------|----------|-------|-------------------|
| `filesApi.list({path})` | GET | `/api/files?path=…` | query param | `FileController.list(String path)` |
| `filesApi.createFolder({path})` | POST | `/api/files/folder` | JSON `{path}` | `createFolder(CreateFolderRequest)` |
| `filesApi.upload(file, relativePath)` | POST | `/api/files/upload` | multipart/form-data (`file` + `relativePath` form field) | `upload(@RequestPart file, @RequestParam relativePath)` |
| `filesApi.download(path)` | GET | `/api/files/download?path=…` | query param → returns URL string | `download(@RequestParam path)` |
| `filesApi.move({from, to})` | POST | `/api/files/move` | JSON `{from, to}` | `move(RenameRequest)` |
| `filesApi.delete({path, recursive})` | DELETE | `/api/files` | JSON body `{path, recursive}` | `delete(DeleteRequest)` |
| `filesApi.stats()` | GET | `/api/files/stats` | — | `stats()` |

---

## 🔒 Security
- All paths go through `PathSandbox.resolve()` in FileService before any filesystem operation — **no path traversal**.
- Upload filename sanitized via `sanitizeFilename()` (strips path tricks, replaces separators with `_`).
- Download sets `Content-Disposition: attachment; filename*=UTF-8''<encoded>` to prevent header injection.
- No new authentication endpoints touched; reuse existing JWT flow.
- Rate limiting: currently only on `/api/auth/login`; upload endpoint could be abused for disk-fill — out of scope for this task (see task 06).

---

## ⚠️ Errors
| Scenario | Expected backend response | Frontend handling |
|----------|---------------------------|-------------------|
| Upload missing file | 400 Bad Request (MissingServletRequestPartException) | mutation.error → show UI |
| Upload outside /DATA | 400 Bad Request (PathTraversalException) | mutation.error → show UI |
| Filename with path traversal | sanitized to basename before reaching disk | no error shown; safe |
| Create folder existing | 409 Conflict? Actually FileService creates dirs idempotently → 200 OK (no error) | UI may show success even if existed — acceptable |
| Rename to existing | FileService throws → 500 Internal Server Error (IOException) | mutation.error → show UI |
| Delete non-empty dir without recursive | 400 Bad Request (IllegalArgumentException) | mutation.error → show UI |
| Download missing file | 404 Not Found (FileNotFoundException) | browser shows download error (or we could intercept and show toast) |
| Download is directory | 400 Bad Request (IllegalArgumentException) | browser shows error |

---

**Next step:** If this task is complete, move to Task 02 (System/Storage/Network/Settings pages) or Task 04 (nexos-agent) depending on your wave.