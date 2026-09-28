# NexOS Agent systemd Installation

This document describes the host installation boundary for `nexos-agent` and
the Stage 4 mount-worker peer identity.

## Security boundary

Production topology:

```text
Spring Boot (nexos-backend, unprivileged)
        |
        | AF_UNIX /run/nexos-agent.sock
        v
nexos-agent.service (root)
        |
        | AF_UNIX /run/nexos-mount-proxy.sock
        v
nexos-mount-proxy.service (nexos-agent)
        |
        | AF_UNIX /run/nexos-mount-worker.sock
        v
nexos-mount-worker.service (root + CAP_SYS_ADMIN)
        |
        v
Linux host
```

The agent and mount worker must never expose a TCP listener or become an
unrestricted root shell.

## Prerequisites

Create the socket client group when it does not already exist:

```bash
sudo groupadd --system nexos-agent-clients
```

Create the dedicated non-root `nexos-agent` identity used by the mount-worker
peer-authentication gate:

```bash
sudo useradd --system --no-create-home --shell /usr/sbin/nologin nexos-agent
```

These commands are idempotent in intent: skip them when the account/group
already exists.

The Spring Boot service account must be a separate identity, such as
`nexos-backend`, and must be the only application identity granted access to
the agent socket:

```bash
sudo usermod -aG nexos-agent-clients nexos-backend
```

Do not add interactive users to `nexos-agent-clients`.

## Install binaries

From `agent/`:

```bash
go build -o nexos-agent .
go build -o nexos-mount-worker ./cmd/nexos-mount-worker
go build -o nexos-mount-proxy ./cmd/nexos-mount-proxy
```

Install:

```bash
sudo install -o root -g root -m 0755 nexos-agent /usr/local/bin/nexos-agent
sudo install -o root -g root -m 0755 nexos-mount-worker /usr/local/bin/nexos-mount-worker
sudo install -o root -g root -m 0755 nexos-mount-proxy /usr/local/bin/nexos-mount-proxy
```

## Install systemd units

From the repository root:

```bash
sudo install -o root -g root -m 0644 agent/systemd/nexos-agent.service /etc/systemd/system/nexos-agent.service
sudo install -o root -g root -m 0644 agent/systemd/nexos-mount-proxy.service /etc/systemd/system/nexos-mount-proxy.service
sudo install -o root -g root -m 0644 agent/systemd/nexos-mount-proxy.socket /etc/systemd/system/nexos-mount-proxy.socket
sudo install -o root -g root -m 0644 agent/systemd/nexos-mount-worker.service /etc/systemd/system/nexos-mount-worker.service
sudo install -o root -g root -m 0644 agent/systemd/nexos-mount-worker.socket /etc/systemd/system/nexos-mount-worker.socket
sudo systemctl daemon-reload
sudo systemctl enable --now nexos-mount-worker.socket
sudo systemctl enable --now nexos-mount-proxy.socket
sudo systemctl enable --now nexos-mount-proxy.service
```

Validate the units before starting them:

```bash
sudo systemd-analyze verify /etc/systemd/system/nexos-agent.service
sudo systemd-analyze verify /etc/systemd/system/nexos-mount-proxy.service
sudo systemd-analyze verify /etc/systemd/system/nexos-mount-proxy.socket
sudo systemd-analyze verify /etc/systemd/system/nexos-mount-worker.service
sudo systemd-analyze verify /etc/systemd/system/nexos-mount-worker.socket
```

## Agent runtime

The agent service is root because it owns the privileged boundary and validates
the calling `nexos-backend` OS identity with `SO_PEERCRED`:

```bash
sudo systemctl enable --now nexos-agent.service
sudo systemctl status nexos-agent.service --no-pager
```

Expected agent socket:

```bash
sudo stat -c '%A %U:%G %n' /run/nexos-agent.sock
```

Expected:

```text
root:nexos-agent-clients
0660
```

## Mount-worker runtime

The mount worker intentionally remains root because mounting a host filesystem
requires `CAP_SYS_ADMIN`. Its trusted peer is **not root**. The worker checks
the connecting process UID against the dedicated `nexos-agent` account using
Linux `SO_PEERCRED`.

The service unit therefore uses:

```text
User=root
Group=root
CapabilityBoundingSet=CAP_SYS_ADMIN
PrivateMounts=no
RestrictAddressFamilies=AF_UNIX
--allowed-peer-user=nexos-agent
```

The agent-to-proxy socket is root-owned and mode 0600:

```text
owner: root
group: root
mode: 0600
path: /run/nexos-mount-proxy.sock
```

The worker socket is owned by the dedicated proxy identity and mode 0600:

```text
owner: nexos-agent
group: nexos-agent
mode: 0600
path: /run/nexos-mount-worker.sock
```

Start it only after the `nexos-agent` identity exists:

```bash
sudo systemctl enable --now nexos-mount-worker.socket
sudo systemctl enable --now nexos-mount-proxy.socket
sudo systemctl enable --now nexos-mount-proxy.service
sudo systemctl status nexos-mount-proxy.service --no-pager
sudo systemctl status nexos-mount-proxy.socket --no-pager
sudo systemctl status nexos-mount-worker.socket --no-pager
sudo systemctl status nexos-mount-worker.service --no-pager
```

Confirm:

```bash
id nexos-agent
sudo systemctl show nexos-agent.service -p User -p Group
sudo systemctl show nexos-mount-worker.service -p User -p Group -p CapabilityBoundingSet
sudo stat -c '%A %U:%G %n' /run/nexos-mount-worker.sock
```

## Namespace requirement

The mount worker must stay in the host mount namespace so that successful
mounts are visible to the host.

Do not add `PrivateMounts=yes` or namespace/isolation directives that cause the
worker to receive a separate mount namespace. Do not use `nsenter` or
`setns` as a workaround.

## Verification boundary

Before declaring Stage 4B verified, prove all of the following on the host:

1. `nexos-agent.service` runs with the intended application peer boundary.
2. `nexos-mount-worker.service` runs as root with only `CAP_SYS_ADMIN` in its
   capability bounding set.
3. The worker socket is AF_UNIX-only and has the expected
   `nexos-agent:nexos-agent` 0600 boundary.
4. The root `nexos-agent` can reach only the root-owned proxy socket.
5. The proxy runs as the dedicated `nexos-agent` identity and is the only worker peer.
6. A non-trusted caller is rejected by `SO_PEERCRED`.
7. A physical USB filesystem is mounted read-only and is visible in the host
   mount namespace.
8. A host write attempt fails with a read-only filesystem error.
9. The mount is cleanly removed and the target directory is cleaned up.

The standalone worker implementation was previously verified with a temporary
root peer configuration. That is historical evidence only; it is not the final
Stage 4B integration gate.

## Network worker

The network worker must be enabled before the network proxy:

```bash
sudo install -m 0755 agent/cmd/nexos-network-worker/nexos-network-worker /usr/local/bin/nexos-network-worker
sudo install -m 0755 agent/cmd/nexos-network-proxy/nexos-network-proxy /usr/local/bin/nexos-network-proxy
sudo install -m 0644 agent/systemd/nexos-network-worker.service /etc/systemd/system/
sudo install -m 0644 agent/systemd/nexos-network-worker.socket /etc/systemd/system/
sudo install -m 0644 agent/systemd/nexos-network-proxy.service /etc/systemd/system/
sudo install -m 0644 agent/systemd/nexos-network-proxy.socket /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now nexos-network-worker.socket
sudo systemctl enable --now nexos-network-proxy.socket
sudo systemctl enable --now nexos-network-proxy.service
```

The worker intentionally remains in the host network namespace. Do not add PrivateNetwork=yes, PrivateDevices=yes, or filesystem namespace isolation that would change the worker's view of host networking.