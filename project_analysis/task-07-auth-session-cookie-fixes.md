# Task 07: Auth / Session / Cookie Fixes (Dev Environment Breakage)

**Priority:** 🟠 Medium  
**Difficulty:** Intermediate  
**Estimated time:** 6–10 hours  
**Dependencies:** None (direct fixes; understanding from Task 06 rate-limit context).  
**Related architecture:** doc 07 §5 (session model), §7 (auth), §10 (hardening checklist).

---

## 🎯 Goal
Fix the authentication and session management so that login works over plain HTTP in development, refresh tokens are rotated on use, session invalidation on password change works, and the overall cookie/auth model matches security architecture doc 07.

**Success criteria:**
- Admin can log in over HTTP (localhost:5173 → localhost:8080) without cookie errors.
- Refresh cookie is httpOnly + SameSite=Strict + Secure only when TLS is actually configured.
- Refresh token rotation on use (each refresh invalidates old token, issues new one).
- Password change invalidates all existing sessions.
- `me` endpoint correctly returns user info after login.
- All existing unit tests pass.

---

## 🔍 Root cause
From `AuthController.java` (lines 39-45, 73-81, 75-81):

```java
Cookie refreshCookie = new Cookie("refresh_token", result.refreshToken());
refreshCookie.setHttpOnly(true);
refreshCookie.setSecure(true);           // ← ALWAYS set, even on HTTP
refreshCookie.setPath("/");
refreshCookie.setMaxAge(...);
refreshCookie.setAttribute("SameSite", "Strict");
response.addCookie(refreshCookie);
```

And logout:

```java
Cookie cookie = new Cookie("refresh_token", "");
cookie.setHttpOnly(true);
cookie.setSecure(true);                    // ← Same problem
cookie.setPath("/");
cookie.setMaxAge(0);
cookie.setAttribute("SameSite", "Strict");
response.addCookie(cookie);
```

**Bugs:**

| ID | Location | Issue |
|----|----------|-------|
| B1 | AuthController.java:41 | `setSecure(true)` unconditionally sets the Secure flag. In dev, Vite runs on localhost:5173 over plain HTTP, Spring Boot on localhost:8080 also plain HTTP. Browser drops the cookie entirely because Secure requires TLS. Login appears to succeed (no error) but the cookie is never stored, so the next request is `unauthenticated`. |
| B2 | AuthController.java:44 | `setAttribute("SameSite", "Strict")` uses the deprecated mutator API. The modern Spring Boot / Jakarta way is `cookie.setSameSite("Strict")`. The deprecated form may be ignored by some browsers or cause warnings. |
| B3 | AuthController.java:77-81 | Same `setSecure(true)` on logout cookie; same effect — logout "succeeds" visually but cookie not dropped in browser because Secure blocks it on HTTP. |
| B4 | AuthController.java | No refresh token rotation: each `POST /api/auth/refresh` reuses the same refresh token, never invalidates it. If intercepted, the token can be replayed indefinitely. |
| B5 | SessionService.java | No `revokeAllUserSessions` logic integrated into password change flow (but this task focuses on cookies; session rotation and password change are downstream). |
| B6 | `setSecure(true)` breaks dev login entirely | The practical symptom: user logs in, browser never stores the cookie, app immediately redirects to login. |

**Architecture doc 07 §5 requirement** (paraphrased):
> Refresh token cookie must be httpOnly + Secure + SameSite=Strict. **This must be conditional on TLS availability.** On plain HTTP, Secure should be omitted; browser will still store httpOnly + SameSite.

---

## ⚙️ Efficient workflow

### Phase 1: Fix the Secure flag conditionally
1. In `AuthController.login()`:
   - Determine if the current request is HTTP or HTTPS.
   - Set `refreshCookie.setSecure(true)` only when `request.isSecure()` is true.
   - In dev, `request.isSecure()` returns false → Secure flag omitted → cookie stored correctly.
2. Same fix in `AuthController.logout()`.

### Phase 2: Modernize SameSite handling
3. Replace deprecated `refreshCookie.setAttribute("SameSite", "Strict")` with `refreshCookie.setSameSite("Strict")`.
4. Same for logout cookie.
5. The `setSameSite` method was added in Spring 5.3 / Jakarta; our Spring Boot 4.1.1 likely supports it. If not, the string-attribute form still works in most browsers; we'll use the modern method if available.

### Phase 3: Implement refresh token rotation
6. In `SessionService.refreshAccessToken()`:
   - After verifying the old refresh token, **revoke the old session** (set revokedAt or delete).
   - Issue a new refresh token (already generated via `jwtService.generateRefreshToken(user)`) and associate it with the session.
   - Return the new access token.
7. In `AuthController.refresh()`:
   - After calling `sessionService.refreshAccessToken()`, if successful, also mark the old session as revoked (the service should already do this).
   - The new access token is returned; the old refresh token is effectively consumed.
8. Optionally: add a `replayed` flag or simply delete the old session record; subsequent refresh attempts with the old token will fail because `session.isValid()` will be false (if we set revokedAt) or the session will be deleted.

### Phase 4: Session invalidation on password change
9. `UserService.changePassword(String currentUsername, String currentPassword, String newPassword)`:
   - Verify current password matches.
   - Hash new password with Argon2id.
   - Save new hash to user record.
   - **Invalidate all sessions for this user**: call `SessionService.revokeAllUserSessions(user)` (already exists!).
10. In `AuthController` (optional — for a `/api/auth/change-password` endpoint):
    - Extract current user from JWT.
    - Call `userService.changePassword(...)`.
    - Return success.

### Phase 5: Ensure `me` endpoint works after login
11. The `GET /api/auth/me` already validates JWT and returns user info. Since we're fixing cookie storage (Phase 1), `me` should work once the refresh cookie is stored correctly.

### Phase 6: Tests
12. Write integration tests:
    - Login over HTTP → verify cookie stored and `me` returns user.
    - Login over HTTPS → verify Secure flag present.
    - Refresh token rotation: first refresh succeeds, second with same token returns 401.
    - Logout: cookie cleared.
    - Password change → all old sessions invalidated.

---

## ✅ Checklist

- [ ] `AuthController.login()`: `refreshCookie.setSecure()` gated on `request.isSecure()`.
- [ ] `AuthController.logout()`: `cookie.setSecure()` gated on `request.isSecure()`.
- [ ] `AuthController.login()`: `refreshCookie.setSameSite("Strict")` replaces deprecated `setAttribute("SameSite", "Strict")`.
- [ ] `AuthController.logout()`: same SameSite fix.
- [ ] `SessionService.refreshAccessToken()`: revokes old session after issuing new token (rotation).
- [ ] `UserService.changePassword()`: calls `SessionService.revokeAllUserSessions(user)`.
- [ ] Integration tests: login over HTTP works (cookie stored, me endpoint returns user).
- [ ] Integration tests: refresh token rotation works (old token rejected after new issued).
- [ ] Integration tests: logout clears cookie correctly on both HTTP and HTTPS.
- [ ] All existing unit tests pass (`./mvnw test`).
- [ ] No regressions in `AuthFlowTest`.

---

## 🧭 Routings checklist

| Endpoint | Change needed |
|----------|--------------|
| POST `/api/auth/login` | Conditional Secure flag; SameSite setter; pass userId to session creation. |
| POST `/api/auth/refresh` | Revoke old session on success (rotation). |
| POST `/api/auth/logout` | Conditional Secure flag; SameSite setter. |
| GET `/api/auth/me` | Works once cookie is stored correctly; no code change needed. |
| PUT `/api/settings/user` (future) | Should trigger `revokeAllUserSessions`; depend on task 02. |

Config properties (no new keys needed if we derive from request):
- `nexos.jwt.refresh-token-ttl-days: 30` (existing, unchanged).

---

## 🔒 Security
- **Conditional Secure flag** (doc 07 §5): prevents cookie drops in dev; production with HTTPS keeps the flag for maximum security.
- **SameSite=Strict** (doc 07 §5): prevents CSRF; the modern API avoids deprecated form issues.
- **Refresh token rotation** (doc 07 §5): each use consumes the old token; mitigates replay attacks.
- **Session invalidation on password change** (doc 07 §9): prevents credential theft via session hijack after password reset.
- **No insecure fallback**: we don't lower security in prod; we only omit Secure when TLS is absent (dev).
- **Error message generic**: failed refresh → 401 "Invalid or expired refresh token" (same as before; no info leak).

---

## ⚠️ Errors

| Scenario | Backend response | Frontend handling |
|----------|------------------|-------------------|
| Login over HTTPS | 200, cookie Secure flag present | Cookie stored; user stays logged in. |
| Login over HTTP (dev) | 200, cookie Secure omitted | Cookie stored (HttpOnly + SameSite); user stays logged in. |
| Login over HTTP with old code | 200 but cookie dropped | User forced to re-login (the bug we're fixing). |
| Refresh without rotation | 200, same token reusable | ⚠️ Security risk: token replay possible. |
| Refresh after rotation | 401 "Invalid or expired refresh token" | New token issued; old consumed. |
| Logout over HTTP (old code) | Cookie not cleared in browser | ⚠️ User appears logged out but cookie lingers. |
| Logout over HTTP (fixed) | Cookie cleared | User fully logged out. |
| Change password | 200 OK, all sessions revoked | User must re-login with new password. |

---

**Next step:** After auth/cookie fixes, proceed to Task 08 (Docker socket / rootless hardening) if needed, or wrap up the Phase 4 analysis and prioritize fixes.

---

**Note:** The user credentials provided (`admin` / `1234567890`) are for manual testing only. In a real deployment, the first-run setup flow forces Admin password change on first boot; default credentials should never ship.