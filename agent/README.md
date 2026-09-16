# nexOS Agent

The `agent/` directory is the privileged-agent boundary defined by the NexOS Linux bridge architecture.

## Phase 0 status

Phase 0 intentionally contains **layout and language bootstrap only**:

- Go is the implementation language for the agent.
- This directory is a standalone Go module.
- Runtime behavior, Unix-socket serving, request validation, privileged operations, PTY handling, systemd packaging, and the Spring Boot `AgentClient` are later phases.

## Planned boundary

```text
React
  -> Spring Boot (unprivileged)
      -> nexos-agent (root, Unix socket only)
          -> Linux kernel / host operations
```

The agent must never expose a TCP listener or provide an arbitrary command-execution API. Future handlers will be explicit, versioned, validated operations matching `architectures/04-linux-bridge-architecture.md`.

## Local prerequisites

Install a current Go toolchain compatible with `go.mod`, then verify:

```bash
go version
go env GOMOD
```

At this phase there is no executable to run yet.
