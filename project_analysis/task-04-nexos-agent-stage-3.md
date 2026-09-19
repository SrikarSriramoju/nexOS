
# NexOS Stage 3: Production Peer Identity Boundary

## 1. Objective
Establish a defensible production OS-identity boundary for the NexOS Privileged Linux Bridge Agent, moving away from development overrides.

## 2. Why Stage 3 exists
The previous Stage 2E verification relied on `NEXOS_AGENT_ALLOWED_PEER_UID` as an environment variable to override the expected root identity, which is a development/testing mechanism and not suited for production deployments where service UIDs might drift.

## 3. Current identity model
Application identity is verified by Spring Security.
OS transport identity is verified via `SO_PEERCRED` on the `AF_UNIX` domain socket.

## 4. Previous development-only identity mechanism
`NEXOS_AGENT_ALLOWED_PEER_UID` bypassed dynamic OS checks and rigidly pinned a hardcoded UID.

## 5. Threat model
- **Threat A**: A normal local user connects directly to the agent socket.
  - **Proposed control**: Filesystem permissions (`0660 root:nexos-agent-clients`) block the connection entirely at the VFS layer.
- **Threat B**: A user who knows the JSON protocol forges `role=Admin`.
  - **Proposed control**: If an attacker isn't the backend process, `SO_PEERCRED` rejects the caller. If the attacker *is* the backend, they already possess this privilege. Thus, Spring Security is the true enforcement layer for role-based access.
- **Threat C**: A user sends `userId=<administrator>`.
  - **Proposed control**: Same as above; application identity spoofing requires compromising the JVM/Spring Security boundary.
- **Threat D**: A user has permission to read/write the socket (e.g. `rogue-backend` in `nexos-agent-clients`) but is not Spring Boot.
  - **Proposed control**: The agent resolves `--allowed-peer-user=nexos-backend` to a UID and checks it against `SO_PEERCRED`. The `rogue-backend` is rejected.
- **Threat E**: Spring Boot is compromised.
  - **Proposed control**: The agent enforces a strict allow-list of operations. A compromised backend cannot gain arbitrary root execution.
- **Threat F**: Stale/incorrect systemd config allows another process to access the socket.
  - **Proposed control**: `SO_PEERCRED` acts as defense-in-depth, strictly enforcing the exact UID.
- **Threat G**: An attacker tries to use TCP.
  - **Proposed control**: The agent solely binds an `AF_UNIX` socket.
- **Threat H**: An attacker attempts to execute arbitrary commands through `service.restart`.
  - **Proposed control**: Target service validation is strictly restricted (allow-list).
- **Threat I**: The backend service account changes UID between deployments.
  - **Proposed control**: The agent resolves the `--allowed-peer-user` flag to a UID dynamically via `os/user.Lookup` at startup.
- **Threat J**: A root process attempts to impersonate a legitimate backend identity.
  - **Proposed control**: Root processes already possess full system privileges.

## 6. Production identity design
- `nexos-agent.service` starts with `--allowed-peer-user nexos-backend`.
- Agent resolves `nexos-backend` to its OS-assigned UID at startup.
- `SO_PEERCRED` asserts `peer.UID == resolvedUID` for privileged operations.

## 7. Socket boundary
The socket remains `/run/nexos-agent.sock` created by the agent, `chmod 0660`, `chown root:nexos-agent-clients`.

## 8. systemd configuration
Added `--allowed-peer-user nexos-backend` to `ExecStart`.

## 9. Agent authorization flow
JSON RPC Decode -> Action Validation -> `SO_PEERCRED` UID verification -> Logical Role Verification -> Allow-list Execution -> Audit Logging.

## 10. Backend authorization flow
HTTP Request -> Spring Security (JWT) -> `AgentOperationsService` maps Spring Security Principal -> `AgentClient` builds JSON payload.

## 11. Failure behavior
- Socket unauthorized user: `Permission Denied` on open().
- Socket unauthorized peer UID: JSON response `403 Forbidden` (`operating-system caller is not trusted`).
- Agent dead: Backend throws `AgentUnavailableException` (502 Bad Gateway).

## 12. Testing strategy
- Integration tests in Go.
- End-to-end VM testing with multiple users (testuser, rogue-backend, nexos-backend).

## 13. VM verification procedure
1. Deploy `jrei/systemd-ubuntu:22.04` and install tools.
2. Create users `nexos-backend`, `testuser`, `rogue-backend` (in `nexos-agent-clients`).
3. Build agent with `--allowed-peer-user nexos-backend`.
4. Connect from `testuser` -> expect VFS access denied.
5. Connect from `rogue-backend` -> expect `403 Forbidden`.
6. Connect from `nexos-backend` -> expect `200 OK`.

## 14. Exact commands
```bash
sudo -u testuser python3 /tmp/test_agent.py
sudo -u rogue-backend python3 /tmp/test_agent.py
sudo -u nexos-backend python3 /tmp/test_agent.py
```

## 15. Expected results
`testuser` cannot connect.
`rogue-backend` receives `{"error": {"code": "FORBIDDEN", "message": "operating-system caller is not trusted"}}`.
`nexos-backend` receives `{"ok": true}`.

## 16. Security limitations
The agent explicitly does NOT protect against a compromised backend JVM taking over legitimate privileged operations.

## 17. Outcome
VERIFIED

## 18. Next stage
Proceed to additional privileged operations (Phase 5).
