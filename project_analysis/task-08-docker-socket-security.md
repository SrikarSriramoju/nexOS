# Task 08: Docker Socket / Rootless Hardening (Deployment)

**Priority:** 🟢 Low  
**Difficulty:** Intermediate  
**Estimated time:** 2–4 hours  
**Dependencies:** None.  
**Related architecture:** doc 04 §2.3, doc 05 §2, doc 07 §8.

---

## 🎯 Goal
Reduce the privilege of the `nexos` user's Docker socket access to the minimum required, document the risks, and provide deployment instructions for rootless Docker as the recommended production posture.

**Success criteria:**
- Deployment documentation covers rootless Docker setup.
- Dockerfile / entrypoint script uses the minimum group membership for Docker.
- A "Docker socket security" section is added to `README.md` or `DEPLOYMENT.md` explaining the threat model and mitigations.
- Optional: a CI check that warns if `nexos` user is in the `docker` group (a runtime warning in the backend logs).
- No regression in the existing `DockerServiceTest`.

---

## 🔍 Root cause
From the Dockerfile and docker-compose:
- The `nexos` user (running Spring Boot) is added to the `docker` group during entrypoint.
- Being in the `docker` group is **equivalent to root** on the host: anyone who can talk to the Docker socket can mount `/` into a container and chroot into it.
- There is no documented escape hatch (rootless Docker mode) or explicit warning.

Per security architecture doc 07 §1, this is the **single biggest privilege-escalation path** in the system.

---

## 🐛 Bugs

| ID | Location | Issue |
|----|----------|-------|
| B1 | Dockerfile / `scripts/docker-entrypoint.sh` | Adds `nexos` user to `docker` group; equivalent to root. |
| B2 | No rootless Docker documentation | Users following the default install get full Docker access. |
| B3 | No runtime warning in Spring Boot | If a user inspects the running container, no banner indicates the elevated risk. |
| B4 | Docker socket proxy missing | A common mitigation is a socket proxy that whitelists commands; not implemented. |
| B5 | No CI check on Dockerfile | `docker build` doesn't lint for group membership issues. |

---

## ⚙️ Efficient workflow

### Phase 1: Document the threat model
1. Create or update `DEPLOYMENT.md` (or `docs/security.md`):
   - Explain that `nexos` in the `docker` group = host root.
   - Reference doc 04 §2.3 and doc 07 §8.
   - List mitigations:
     1. **Rootless Docker** (recommended).
     2. **Socket proxy** (e.g., `tecnativa/docker-socket-proxy`).
     3. **Least-privilege user + explicit ops** (e.g., sudo allow-list).
2. Provide concrete step-by-step instructions for enabling rootless Docker:
   - Install rootless Docker on host.
   - Configure the system to expose the socket at `~/.local/share/docker/run/docker.sock`.
   - Bind-mount this socket into the NexOS container instead of `/var/run/docker.sock`.
3. Provide concrete step-by-step for socket proxy:
   - Run `tecnativa/docker-socket-proxy` as a sidecar.
   - Restrict it to the operations NexOS actually needs (create/start/stop/remove containers, list, pull images).

### Phase 2: Optional Dockerfile hardening
4. In `scripts/docker-entrypoint.sh`:
   - Add a comment block explaining the group-addition risk.
   - Optionally: if `NEXOS_DOCKER_GROUP` env var is set, use that group instead of `docker` (allows users to point to a custom, restricted group).
5. Add a startup log warning:
   ```bash
   echo "WARNING: nexos user added to '${TARGET_GROUP}' group. Members of this group have full Docker API access. For better isolation, use rootless Docker or a socket proxy."
   ```

### Phase 3: Optional Spring Boot runtime warning
6. In `BackendApplication.java` (or a new startup runner), check if the current process can read the Docker socket directly (e.g., `/var/run/docker.sock`):
   - If yes, log a warning at startup:
     > "Spring Boot can read /var/run/docker.sock directly. This effectively grants root-equivalent access. Consider using rootless Docker or a socket proxy."
7. This is informational only; no behavioral change.

### Phase 4: Tests / CI
8. Add a Spring Boot test that verifies the warning is logged (if Docker socket is accessible).
9. Update `DockerServiceTest` to ensure no regression.

---

## ✅ Checklist

- [ ] `DEPLOYMENT.md` or `docs/security.md` includes Docker socket security section.
- [ ] Rootless Docker setup instructions documented (with commands).
- [ ] Socket proxy setup instructions documented.
- [ ] Dockerfile entrypoint logs warning about group privilege.
- [ ] Spring Boot logs warning at startup if `/var/run/docker.sock` is accessible.
- [ ] `DockerServiceTest` still passes.
- [ ] Documentation reviewed for accuracy (commands tested on a fresh VM if possible).

---

## 🧭 Routings checklist

This task is primarily documentation/deployment. No new HTTP routes. Touched files:

| File | Change |
|------|--------|
| `DEPLOYMENT.md` (new or existing) | Add Docker socket security section. |
| `docs/security.md` (new) | Optional dedicated security doc. |
| `scripts/docker-entrypoint.sh` | Add warning log; add `NEXOS_DOCKER_GROUP` env var. |
| `Dockerfile` | Pass through `NEXOS_DOCKER_GROUP` env var. |
| `backend/src/main/java/com/nexos/BackendApplication.java` | Add startup warning. |
| `backend/src/test/java/com/nexos/docker/DockerServiceTest.java` | Verify no regression. |

No new endpoints; this is an ops hardening task.

---

## 🔒 Security
- **Threat model** (doc 07 §1): Docker socket access is the most direct privilege escalation in NexOS.
- **Mitigation hierarchy** (from doc 07 §8):
  1. **Rootless Docker** (best): isolates Docker to the user's namespace; no host root possible.
  2. **Socket proxy**: restricts allowed Docker API calls to a whitelist (e.g., no `exec`, no bind-mount of `/`).
  3. **User-level restrictions**: sudoers allow-list, AppArmor/SELinux profiles, seccomp.
- **Defense in depth** (doc 07 §2): never rely on a single mitigation; the documentation should mention that these are layers.
- **Audit logging** (doc 07 §9): when Spring Boot calls the Docker API (create container, etc.), those actions are already logged via existing audit mechanism. No change here.
- **No new attack surface**: this task is about reducing surface, not adding it.

---

## ⚠️ Errors

| Scenario | Behavior |
|----------|----------|
| User keeps default `docker` group | Default behavior; warning logged at startup. |
| User uses rootless Docker socket | Spring Boot talks to `~/.local/share/docker/run/docker.sock`; no root equivalent. |
| User uses socket proxy | Spring Boot talks to proxy; proxy enforces allow-list. |
| Docker socket not mounted | Spring Boot cannot talk to Docker; `DockerService` throws `DockerException`; frontend shows "Docker unavailable" empty state (already implemented). |
| Warning logs disabled at deploy | No warning shown (acceptable; documented as informational). |

---

**Next step:** After deployment hardening is documented, the Phase 4 work is functionally complete. The remaining work is regression testing, security review, and deciding on multi-user/2FA features (out of scope for the current project-analysis).

---

**Related references:**
- [Docker Rootless docs](https://docs.docker.com/engine/security/rootless/)
- [tecnativa/docker-socket-proxy](https://github.com/Tecnativa/docker-socket-proxy)
- [Architecture doc 04 §2.3 and doc 07 §8]