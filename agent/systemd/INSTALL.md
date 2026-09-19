# NexOS Agent systemd Installation

This document describes the Stage 2D host installation boundary for `nexos-agent`.

## Security boundary

Production layout:

```text
Spring Boot (unprivileged)
        |
        | AF_UNIX /run/nexos-agent.sock
        | socket: root:nexos-agent-clients, mode 0660
        v
nexos-agent.service
        |
        | User=root
        v
Linux privileged operations
```

The agent must not expose a TCP listener or become an arbitrary root shell.

## Prerequisites

The service expects a dedicated client group:

```bash
sudo groupadd --system nexos-agent-clients
```

If the group already exists, the command can be skipped.

Add the future Spring Boot service account to this group only after the
Spring Boot AgentClient identity is finalized:

```bash
sudo usermod -aG nexos-agent-clients <spring-boot-user>
```

Do not add broad interactive users to this group merely for convenience.
Membership grants access to the privileged agent socket.

## Install the binary

Build from the repository's `agent/` directory:

```bash
go build -o nexos-agent .
```

Install the fixed production path:

```bash
sudo install -o root -g root -m 0755 nexos-agent /usr/local/bin/nexos-agent
```

## Install the unit

From the repository root:

```bash
sudo install -o root -g root -m 0644 agent/systemd/nexos-agent.service /etc/systemd/system/nexos-agent.service
sudo systemctl daemon-reload
```

Before enabling the service, inspect the unit:

```bash
systemd-analyze verify /etc/systemd/system/nexos-agent.service
```

## Runtime verification

Start the service only in a controlled test environment first:

```bash
sudo systemctl start nexos-agent.service
sudo systemctl status nexos-agent.service --no-pager
```

The agent creates `/run/nexos-agent.sock`, sets mode `0660`, and resolves/chowns the socket to the configured `nexos-agent-clients` group before accepting connections. Socket ownership is performed inside the root agent process rather than through a separate `ExecStartPost`, avoiding a startup race between socket creation and systemd post-start commands.

Check the socket boundary:

```bash
sudo stat -c '%A %U:%G %n' /run/nexos-agent.sock
sudo ss -xl | grep nexos-agent.sock
```

Expected socket permissions are `root:nexos-agent-clients` with mode `0660`.

Verify that the agent has no TCP listener. The service also uses
`PrivateNetwork=yes` and `RestrictAddressFamilies=AF_UNIX`.

## Audit log

The systemd `StateDirectory=nexos-agent` provides `/var/lib/nexos-agent`.
The default audit file is:

```text
/var/lib/nexos-agent/audit.jsonl
```

Expected file mode is `0600`.

## Development note

Stage 2D currently uses `NEXOS_AGENT_ALLOWED_PEER_UID` as a temporary trusted
peer identity gate for privileged requests. Do not treat this environment
variable as the final production authorization mechanism. The production
boundary will be finalized together with the Spring Boot AgentClient and
systemd service identity in a later Stage 2D/2E hardening step.

The current unit does not set this variable automatically.
