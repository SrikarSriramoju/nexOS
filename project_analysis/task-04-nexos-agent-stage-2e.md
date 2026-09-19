# NexOS Agent — Stage 2E: Spring Boot AgentClient

**Status:** VERIFIED  
**Parent:** `task-04-nexos-agent.md`  
**Branch:** `phase-5-stage-2e-b-backend-integration`

## Goal

Connect the unprivileged Spring Boot backend to the already-verified host `nexos-agent` through the local Unix socket. This stage establishes transport correctness only; it does not expose new privileged UI operations.

## Implemented

- `com.nexos.agent.AgentClient`
- `AgentException`
- `AgentUnavailableException`
- Unix domain socket transport using Java NIO
- No TCP fallback or network endpoint
- Versioned `v1` request envelope
- Bounded request size: 64 KiB
- Bounded response size: 64 KiB
- Configurable socket path, default `/run/nexos-agent.sock`
- Configurable timeout, default 5 seconds and bounded to 100–30000 ms
- Strict validation of client-side action/user/role/payload inputs
- Response validation for protocol version, request ID, and boolean status
- Structured agent errors surfaced as `AgentException`
- Agent unavailability/timeouts surfaced as `AgentUnavailableException`
- Convenience `ping()` and `restartService(...)` methods

## Security decisions

1. Spring Boot does not execute privileged commands itself.
2. The client can connect only to an absolute Unix socket path.
3. There is no TCP fallback.
4. Agent response reads are bounded by both byte count and timeout.
5. The backend-generated request ID must match the agent response ID.
6. Agent errors fail closed rather than being converted into success.
7. This stage does **not** trust a role supplied by the browser; the eventual controller/service integration must derive identity and role from the authenticated Spring Security context.
8. The temporary agent-side `NEXOS_AGENT_ALLOWED_PEER_UID` development gate remains outside the Java client and must not become the production identity mechanism.

## Tests required before marking VERIFIED

From `backend/`:

```bash
./mvnw -q test
```

The dedicated `AgentClientTest` suite must cover:

- successful Unix-socket ping
- response request-ID mismatch
- structured agent error
- response timeout
- invalid socket path
- invalid timeout configuration

A later integration test will run the Java backend against the real systemd-managed agent in an isolated VM. That is required before Phase 5 is fully verified.

## Next stage

After this client is verified, integrate one narrow backend service/controller operation (`service.restart`) using the authenticated `User` from `SecurityContextHolder`, then remove the temporary trusted-UID development path from production deployment before broader privileged actions are enabled.
