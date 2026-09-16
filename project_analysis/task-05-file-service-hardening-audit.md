# Task 05: FileService Security Hardening + Audit Logging

**Priority:** 🟠 Medium  
**Difficulty:** Intermediate  
**Estimated time:** 4–8 hours  
**Dependencies:** Task 01 (Files contract fix) recommended.  
**Related architecture:** doc 04 §2.1, doc 07 §7, §9.

---

## 🎯 Goal
Harden `FileService` against edge cases that bypass the path sandbox, add consistent hidden-file handling, prevent symlink TOCTOU races, log every filesystem mutation to the audit trail, and block risky file types (executables) by default.

**Success criteria:**
- Symlink attacks (where a symlink is created after the existence check but before the operation) are blocked.
- Hidden files (dotfiles) are consistently filtered at both backend and frontend.
- Executable file types (`.exe`, `.sh`, `.py`, `.bat`) are rejected by default with a configurable allow-list.
- File upload, download, delete, rename operations are logged to the audit trail with user, action, target, timestamp.
- Large file uploads (e.g., >100 MB) are rejected with 413 Payload Too Large unless overridden.
- Existing unit tests still pass; new tests cover the hardening.

---

## 🔍 Root cause

| Concern | Code | Issue |
|---------|------|-------|
| TOCTOU race on symlinks | `PathSandbox.isWithinRoot()` line 64–87 | Calls `Files.exists(path)` then `path.toRealPath()`. Between the two calls, an attacker could replace the path with a symlink. Java NIO doesn't offer a single atomic check, but we can mitigate by resolving real path at the start of each operation and re-validating after symlink resolution at operation time. |
| Hidden file inconsistency | `FileService.list()` line 76–82 filters dotfiles, but `FileService.delete()` line 215–244 does **not** check; `FileService.rename()` line 182–204 does **not** check; `FileService.download()` line 156–171 does **not** check. Inconsistent behavior could expose hidden files. |
| No file type validation | `FileService.upload()` line 126–145 only sanitizes filename; no extension or content type filter. |
| No virus scanning hook | (none) | Future hook for ClamAV or similar (out of scope for v1, but document). |
| No large file limit | (no enforcement) | `MultipartFile` has no max size; DoS via large upload possible. Spring Boot defaults to 1 MB per file and 10 MB per request, but we should make this explicit. |
| No audit logging for file ops | `FileService` methods log to SLF4J but do **not** write to the audit trail (doc 07 §9 requires logging for: file delete, storage pool operations, etc.). |

---

## 🐛 Bugs

| ID | Location | Issue |
|----|----------|-------|
| B1 | `PathSandbox.isWithinRoot()` | TOCTOU race: `Files.exists` then `toRealPath` is not atomic. |
| B2 | `FileService.list()` line 76–82 | Filters dotfiles; inconsistent with `delete()`, `rename()`, `download()`. |
| B3 | `FileService.delete()` | Does not check for hidden file; could delete `.env`, `.ssh/`. |
| B4 | `FileService.rename()` | Same as above. |
| B5 | `FileService.download()` | Same as above. |
| B6 | `FileService.upload()` line 126–145 | No file type validation; `.exe`, `.sh` etc. accepted. |
| B7 | `FileService.upload()` | No max file size enforcement beyond Spring Boot defaults. |
| B8 | `FileService` (all mutating methods) | No audit log entry. Doc 07 §9 requires logging for file delete at minimum. |

---

## ⚙️ Efficient workflow

### Phase 1: Symlink hardening
1. Modify `PathSandbox.resolve()` to **always** call `path.toRealPath()` if the path exists, before `isWithinRoot` check. This collapses the race to a single `toRealPath` call.
2. In `FileService` methods, after `sandbox.resolve()` returns the path, do **not** rely on subsequent symlink changes; trust the path as already validated.
3. If `path.toRealPath()` throws `NoSuchFileException` (i.e., the file doesn't exist yet, e.g., for upload), that's fine — proceed.
4. Add a unit test: create a symlink in `/DATA/link` pointing to `/etc/passwd`, then try to read `/DATA/link` — should be rejected.

### Phase 2: Hidden file handling
5. Add a `HIDDEN_FILE_FILTER` constant (or method) in `FileService` that excludes paths starting with `.`.
6. Apply it in `list()`, `delete()`, `rename()`, `download()` for consistency.
7. Allow an Admin role to override (optional — keep simple for v1: hardcode filter).

### Phase 3: File type validation
8. Add a `BLOCKED_EXTENSIONS` set in `FileService` (or load from `application.yml`):
   ```java
   private static final Set<String> DEFAULT_BLOCKED = Set.of(
       "exe", "dll", "bat", "cmd", "sh", "bash", "py", "pl", "rb",
       "msi", "scr", "pif", "com", "vbs", "ps1", "so", "dylib", "app"
   );
   ```
9. In `upload()`, check extension; throw `IllegalArgumentException` if blocked.
10. Make this configurable: `@Value("${nexos.filesystem.allowed-extensions:}")` — if non-empty, switch to allow-list mode (only listed extensions allowed).

### Phase 4: File size limit
11. Add `@Value("${nexos.filesystem.max-upload-size-mb:100}")` config.
12. In `upload()`: check `file.getSize() > maxBytes`; throw `MaxUploadSizeExceededException` or custom 413.
13. Also set `spring.servlet.multipart.max-file-size` and `max-request-size` in `application.yml`.

### Phase 5: Audit logging
14. Add an `AuditService` (if not already present) or use existing logging infrastructure.
    - Determine: is there a `AuditEvent` JPA entity? If not, write to a JSON file at `/DATA/logs/audit.log` (append-only).
15. In each mutating FileService method, after success, log:
    ```json
    {
      "timestamp": "...",
      "userId": <id>,
      "action": "FILE_UPLOAD" | "FILE_DELETE" | "FILE_RENAME" | "FILE_CREATE_DIR" | "FILE_DOWNLOAD",
      "target": "<relative path>",
      "result": "success",
      "metadata": { "size": <bytes> } (optional)
    }
    ```
16. To capture `userId` in FileService (which is currently not auth-aware), pass it through the controller layer (controller extracts from `SecurityContextHolder.getContext().getAuthentication()` and passes to service).
17. Update controller methods to call `fileService.upload(..., userId)` etc.

### Phase 6: Tests
18. Add unit tests:
    - Symlink escape blocked.
    - Hidden file operations rejected.
    - Blocked extension rejected.
    - Audit log written for each operation.
    - Max file size enforcement.
19. All existing `FileServiceTest` cases still pass.

---

## ✅ Checklist

- [ ] `PathSandbox.resolve()` uses `toRealPath` atomically.
- [ ] Hidden file filter applied in `list`, `delete`, `rename`, `download`.
- [ ] Blocked extensions list in `FileService.upload`; configurable.
- [ ] Max upload size configurable via property; default 100 MB.
- [ ] `AuditService` exists; called from `FileService` mutating methods.
- [ ] Audit log entries include userId, action, target, timestamp, result.
- [ ] User context propagated from controller to service.
- [ ] New unit tests pass: symlink, hidden, blocked ext, audit, size.
- [ ] No regression in existing tests (`FileServiceTest`).
- [ ] Doc/security architecture compliance: file operations audit-logged (doc 07 §9).

---

## 🧭 Routings checklist

This task is mostly internal to backend, so no new HTTP routes. Affected:

| Endpoint | New behavior |
|----------|--------------|
| `POST /api/files/upload` | Reject blocked extensions; enforce size limit; audit log. |
| `GET /api/files/download` | Audit log; hidden file filter. |
| `POST /api/files/folder` | Audit log; hidden file filter on name. |
| `POST /api/files/move` | Audit log; hidden file filter. |
| `DELETE /api/files` | Audit log; hidden file filter. |
| `GET /api/files` | Hidden file filter (already present; verify). |

Configuration properties (new):
- `nexos.filesystem.allowed-extensions` (empty = use blocked-list; non-empty = allow-list mode).
- `nexos.filesystem.max-upload-size-mb` (default 100).
- `spring.servlet.multipart.max-file-size` (set to match above).
- `spring.servlet.multipart.max-request-size`.

---

## 🔒 Security
- **Path traversal** (doc 07 §7): no new surface, but `toRealPath` first approach strengthens against symlink-based escapes.
- **Input validation** (doc 07 §7): blocked extensions prevent easy script execution; allow-list mode available for stricter environments.
- **Resource limits** (doc 07 §10): max upload size prevents disk-fill DoS.
- **Audit logging** (doc 07 §9): file delete, upload, rename, create all logged.
- **Append-only audit log** (doc 07 §9): write to a file with `chmod 0600` owned by the backend user; consider immutable log rotation.
- **No command injection** (doc 07 §7): FileService never shells out; all operations are pure `java.nio.file`.
- **Error message leakage** (doc 07 §10): avoid revealing internal paths in errors; use relative paths in `IllegalArgumentException` messages.
- **Hidden file**: documents like `.env`, `.ssh/` should not be exposed via the file manager UI; consistent filter.

---

## ⚠️ Errors

| Scenario | Backend response | Frontend handling |
|----------|------------------|-------------------|
| Symlink escape attempt | 400 Bad Request `{error: "Path traversal attempt detected"}` | Show error; user cannot bypass |
| Hidden file `delete`/download | 404 Not Found or 403 Forbidden (depending on policy) | Show "File not found" |
| Blocked extension upload | 400 `{error: "File type not allowed: <ext>"}` | Show "This file type is not allowed" |
| File too large | 413 Payload Too Large `{error: "File exceeds maximum size"}` | Show "File too large" |
| User not authenticated (shouldn't happen if SecurityConfig works) | 401 Unauthorized | Redirect to login |
| Audit log write fails | log to SLF4J as fallback; do NOT fail the user-facing operation | log to console, continue |

---

**Next step:** After hardening, consider Task 06 (rate limiting on file endpoints) to further protect against abuse.