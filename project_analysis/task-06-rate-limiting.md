# Task 06: Expand Rate Limiting to Sensitive Endpoints

**Priority:** 🟢 Low  
**Difficulty:** Beginner  
**Estimated time:** 4–6 hours  
**Dependencies:** None (existing `RateLimitFilter` provides pattern).  
**Related architecture:** doc 07 §5 (login), §10 (rate limiting).

---

## 🎯 Goal
Extend the existing `RateLimitFilter` (which only protects `/api/auth/login`) to cover additional sensitive endpoints, preventing abuse/DoS via:
- File upload endpoints (disk fill)
- System metrics endpoints (excessive polling)
- App install endpoints (triggering excessive Docker pulls)
- Terminal endpoints (when implemented — PTY allocation)

**Success criteria:**
- Each endpoint has a configurable per-IP rate limit.
- Exceeding the limit returns 429 with `Retry-After` header.
- Limits are tiered: strict for auth/write, lenient for read.
- Configuration via `application.yml` (not hardcoded).
- Unit tests verify limit enforcement per endpoint.

---

## 🔍 Root cause
- **Single endpoint protected:** `RateLimitFilter` (lines 45-53) only triggers for `POST /api/auth/login`.
- **All other endpoints** have no rate limiting — an authenticated user (or an attacker with a stolen cookie) could:
    - Upload unlimited files (`POST /api/files/upload`) → fill `/DATA`.
    - Poll `/api/system/stats` every 10ms → CPU/IO load.
    - Install/uninstall apps rapidly (`POST /api/apps/install`, `POST /api/apps/{id}/uninstall`) → Docker pull storms.
    - Spam terminal sessions (when implemented) → PTY exhaustion.

---

## 🐛 Bugs

| ID | Location | Issue |
|----|----------|-------|
| B1 | `RateLimitFilter.java:45-53` | Only checks `/api/auth/login`; all other endpoints bypass. |
| B2 | `application.yml` (not shown, but inferred) | Only `nexos.rate-limit.login.*` properties exist; no config for other endpoints. |
| B3 | No per-role limits | Admin and Viewer have same limits; could differentiate (e.g., Viewer more restricted). |
| B4 | In-memory only | `ConcurrentHashMap` state is per-instance; acceptable for single-node but would need Redis if scaled. |

---

## ⚙️ Efficient workflow

### Phase 1: Generalize the filter
1. Refactor `RateLimitFilter` to accept a list of `RateLimitRule` objects (endpoint pattern → limit config).
2. Define config structure in `application.yml`:
```yaml
nexos:
  rate-limit:
    rules:
      - path: "/api/auth/login"
        method: "POST"
        max-attempts: 5
        window-minutes: 15
        lockout-minutes: 15
      - path: "/api/files/upload"
        method: "POST"
        max-attempts: 10
        window-minutes: 60
        lockout-minutes: 30
      - path: "/api/files/**"
        method: "DELETE"
        max-attempts: 20
        window-minutes: 60
        lockout-minutes: 15
      - path: "/api/system/stats"
        method: "GET"
        max-attempts: 60
        window-minutes: 1
        lockout-minutes: 5
      - path: "/api/apps/install"
        method: "POST"
        max-attempts: 5
        window-minutes: 60
        lockout-minutes: 30
      - path: "/api/apps/**/uninstall"
        method: "POST"
        max-attempts: 10
        window-minutes: 60
        lockout-minutes: 15
```
3. On startup, parse rules into a `List<RateLimitRule>` and pass to filter.

### Phase 2: Matching logic
4. In `doFilterInternal`:
   - For each rule, check if `request.getMethod().equals(rule.method)` AND `pathMatches(request.getRequestURI(), rule.pathPattern)`.
   - Path matching: simple Ant-style (`/**` matches any subpath) or Spring's `AntPathMatcher`.
   - First matching rule applies (rules ordered by specificity: exact paths before wildcards).
5. If no rule matches, `filterChain.doFilter` immediately (no rate limiting).

### Phase 3: State tracking
6. State key = `IP + ruleId` (not just IP), so limits are per-endpoint per-IP.
7. State object: `failedCount`, `windowStart`, `lockedUntil`.
8. On request: if within lockout → 429.
9. On response: if 401 (or other "failure" status per rule config), increment; if 2xx, reset count.

### Phase 4: Configuration & tests
10. Add `@ConfigurationProperties("nexos.rate-limit")` to bind rules.
11. Update `RateLimitFilter` constructor to accept the list.
12. Write unit tests (`RateLimitTest.java` already exists):
    - Test `/api/auth/login` still rate-limits.
    - Test `/api/files/upload` returns 429 after N attempts.
    - Test wildcards work (e.g., `/api/files/folder` matches `/api/files/**`).
    - Test lockout duration respected.
    - Test successful request resets counter.

---

## ✅ Checklist

- [ ] `RateLimitFilter` accepts list of rules from config.
- [ ] `application.yml` contains rules for login, file upload, file delete, system stats, app install/uninstall.
- [ ] Ant-style path matching works (`/**` wildcard).
- [ ] Per-endpoint, per-IP limits enforced.
- [ ] 429 response includes `Retry-After` header with seconds.
- [ ] Successful requests reset the counter for that rule.
- [ ] Unit tests pass for all new rules.
- [ ] No breaking change to existing login rate limiting.

---

## 🧭 Routings checklist

Endpoints to protect (method + path pattern):

| Method | Path pattern | Max attempts | Window | Lockout | Rationale |
|--------|--------------|--------------|--------|---------|-----------|
| POST | `/api/auth/login` | 5 | 15m | 15m | Existing |
| POST | `/api/files/upload` | 10 | 60m | 30m | Disk fill |
| DELETE | `/api/files/**` | 20 | 60m | 15m | Mass deletion |
| POST | `/api/files/move` | 20 | 60m | 15m | Rename spam |
| POST | `/api/files/folder` | 20 | 60m | 15m | Dir creation |
| GET | `/api/system/stats` | 60 | 1m | 5m | Polling |
| GET | `/api/system/info` | 60 | 1m | 5m | Polling |
| POST | `/api/apps/install` | 5 | 60m | 30m | Docker pulls |
| POST | `/api/apps/**/uninstall` | 10 | 60m | 15m | Cleanup |
| GET | `/api/apps/*` | 60 | 1m | 5m | Catalog polling |
| (Future) | `/api/terminal/ticket` | 5 | 15m | 15m | PTY sessions |

Config keys (new):
```yaml
nexos.rate-limit.rules[0].path
nexos.rate-limit.rules[0].method
nexos.rate-limit.rules[0].max-attempts
nexos.rate-limit.rules[0].window-minutes
nexos.rate-limit.rules[0].lockout-minutes
```

---

## 🔒 Security
- **Defense in depth** (doc 07 §10): rate limiting is layer 10.
- **DoS mitigation**: prevents single IP from exhausting resources (disk, PTY, Docker bandwidth).
- **Brute-force on non-auth endpoints**: e.g., guessing file paths via delete — limits reduce enumeration speed.
- **Configurable**: no hardcoded values; ops can tune per environment.
- **Fail-open vs fail-closed**: if filter crashes (unlikely), it should fail open (allow request) to avoid DoS via filter — current implementation returns 429 only on lockout, otherwise continues; keep this behavior.
- **No user enumeration**: error messages are generic ("Too many requests") — don't reveal limits or internal logic.
- **In-memory state**: acceptable for single-node home server; document that multi-node requires Redis-backed filter.

---

## ⚠️ Errors

| Scenario | Response | Notes |
|----------|----------|-------|
| Exceed max attempts within window | 429 `Too Many Requests` + `Retry-After: <seconds>` | Client should back off |
| Request during lockout | 429 with remaining seconds | Same |
| Filter misconfigured (no rules) | Filter no-ops (allows all) | Log warning at startup |
| Rule path pattern invalid | Startup error (fail fast) | Better than silent failure |
| IP extraction fails (no X-Forwarded-For) | Falls back to `request.getRemoteAddr()` | Same as login filter |

---

**Next step:** After rate limiting, consider Task 07 (auth/session/cookie fixes) which addresses the dev-environment login breakage.