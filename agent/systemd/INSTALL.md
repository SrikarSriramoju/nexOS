# NexOS Agent systemd Installation

This document describes the host installation boundary for `nexos-agent`,
the Stage 4 mount-worker peer identity, and the Stage 4C network worker
boundary.

## Security boundary

Production topology:

```text
Spring Boot (nexos-backend, unprivileged)
        |
        | AF_UNIX /run/nexos-agent.sock
        v
nexos-agent.service (root)
        |
        +-----------------------------+
        |                             |
        | AF_UNIX                     | AF_UNIX
        v                             v
nexos-mount-proxy.service      nexos-network-proxy.service
(nexos-agent)                  (nexos-agent, PrivateNetwork=yes)
        |                             |
        | AF_UNIX                     | AF_UNIX
        v                             v
nexos-mount-worker.service     nexos-network-worker.service
(root + CAP_SYS_ADMIN)         (root + CAP_NET_ADMIN)
        |                             |
        v                             v
Linux host                   Linux host network namespace
```

The agent and workers must never expose a TCP listener or become an
unrestricted root shell.

## Prerequisites

Create the socket client group when it does not already exist:

```bash
sudo groupadd --system nexos-agent-clients
```

The supplied `nexos-agent.sysusers` file creates the dedicated non-root
`nexos-agent` identity used by the mount-worker and network-worker
peer-authentication gates. Install/apply it before enabling the worker units:

```bash
sudo install -o root -g root -m 0644 agent/systemd/nexos-agent.sysusers /usr/lib/sysusers.d/nexos-agent.conf
sudo systemd-sysusers /usr/lib/sysusers.d/nexos-agent.conf
```

If the host does not use systemd-sysusers, create the equivalent identity:

```bash
sudo useradd --system --no-create-home --shell /usr/sbin/nologin nexos-agent
```

These commands are idempotent in intent: skip them when the account/group
already exists.

Create the restricted shell identity used by terminal PTYs. It must not be
added to `nexos-agent-clients`, must not have a password, and must not have
sudo access:

```bash
sudo useradd --system --create-home --home-dir /var/lib/nexos-shell \
  --shell /bin/bash --comment 'NexOS restricted terminal' nexos-shell
sudo passwd --lock nexos-shell
```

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
go build -o nexos-network-worker ./cmd/nexos-network-worker
go build -o nexos-network-proxy ./cmd/nexos-network-proxy
```

Install:

```bash
sudo install -o root -g root -m 0755 nexos-agent /usr/local/bin/nexos-agent
sudo install -o root -g root -m 0755 nexos-mount-worker /usr/local/bin/nexos-mount-worker
sudo install -o root -g root -m 0755 nexos-mount-proxy /usr/local/bin/nexos-mount-proxy
sudo install -o root -g root -m 0755 nexos-network-worker /usr/local/bin/nexos-network-worker
sudo install -o root -g root -m 0755 nexos-network-proxy /usr/local/bin/nexos-network-proxy
```

The Stage 4C network worker invokes only the fixed `/usr/sbin/ip` and
`/sbin/dhclient` paths. Install the DHCP client before enabling DHCP
configuration if the host does not already provide `/sbin/dhclient`.

## Install systemd units

From the repository root:

```bash
sudo install -o root -g root -m 0644 agent/systemd/nexos-agent.service /etc/systemd/system/nexos-agent.service
sudo install -o root -g root -m 0644 agent/systemd/nexos-mount-proxy.service /etc/systemd/system/nexos-mount-proxy.service
sudo install -o root -g root -m 0644 agent/systemd/nexos-mount-proxy.socket /etc/systemd/system/nexos-mount-proxy.socket
sudo install -o root -g root -m 0644 agent/systemd/nexos-mount-worker.service /etc/systemd/system/nexos-mount-worker.service
sudo install -o root -g root -m 0644 agent/systemd/nexos-mount-worker.socket /etc/systemd/system/nexos-mount-worker.socket
sudo install -o root -g root -m 0644 agent/systemd/nexos-network-proxy.service /etc/systemd/system/nexos-network-proxy.service
sudo install -o root -g root -m 0644 agent/systemd/nexos-network-proxy.socket /etc/systemd/system/nexos-network-proxy.socket
sudo install -o root -g root -m 0644 agent/systemd/nexos-network-worker.service /etc/systemd/system/nexos-network-worker.service
sudo install -o root -g root -m 0644 agent/systemd/nexos-network-worker.socket /etc/systemd/system/nexos-network-worker.socket
sudo systemctl daemon-reload
```

Validate the units before starting them:

```bash
sudo systemd-analyze verify /etc/systemd/system/nexos-agent.service
sudo systemd-analyze verify /etc/systemd/system/nexos-mount-proxy.service
sudo systemd-analyze verify /etc/systemd/system/nexos-mount-proxy.socket
sudo systemd-analyze verify /etc/systemd/system/nexos-mount-worker.service
sudo systemd-analyze verify /etc/systemd/system/nexos-mount-worker.socket
sudo systemd-analyze verify /etc/systemd/system/nexos-network-proxy.service
sudo systemd-analyze verify /etc/systemd/system/nexos-network-proxy.socket
sudo systemd-analyze verify /etc/systemd/system/nexos-network-worker.service
sudo systemd-analyze verify /etc/systemd/system/nexos-network-worker.socket
```

## Agent runtime

The agent service is root because it owns the privileged boundary and validates
the calling `nexos-backend` OS identity with `SO_PEERCRED`:

The agent itself does not perform mount or network syscalls. Its capability
bounding set is limited to `CAP_CHOWN`, `CAP_KILL`, `CAP_SETUID`, and
`CAP_SETGID`:
`CAP_CHOWN` assigns socket ownership and the setuid/setgid pair is needed to
spawn the PTY shell as `nexos-shell`. These three capabilities are explicitly
ambient so the root agent can perform the controlled credential drop for the
PTY child. `CAP_KILL` is required to terminate that non-root child during
client disconnect, idle timeout, or agent shutdown; no other capability is
ambient or bounded.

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

Verify the capability boundary:

```bash
sudo systemctl show nexos-agent.service \
  -p CapabilityBoundingSet -p AmbientCapabilities -p NoNewPrivileges
pid=$(sudo systemctl show -p MainPID --value nexos-agent.service)
sudo grep '^Cap' /proc/"$pid"/status
```

Expected effective, permitted, and bounding capability sets contain only
`CAP_CHOWN`, `CAP_KILL`, `CAP_SETUID`, and `CAP_SETGID`; `CapAmb` must contain
only those four capabilities.
`CAP_SYS_ADMIN` and `CAP_NET_ADMIN` belong only to their respective workers.

The agent also creates this local-only terminal socket:

```text
srw-rw---- root:nexos-agent-clients /run/nexos-terminal.sock
```

It carries the same trusted `nexos-backend` peer boundary as the main agent
socket. It is a framed PTY stream, not a TCP listener.

## Mount-worker runtime

The worker has only `CAP_SYS_ADMIN`; it intentionally does not receive DAC
override or ownership-changing capabilities. Create the managed mount root as
a root-owned directory before starting the worker:

```bash
sudo install -d -o root -g root -m 0755 /DATA/nexos-mounts
```

The backend may read mounted content through the resulting `0755` mount
directories, but it must not own or create entries directly under the managed
mount root.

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
sudo systemctl show nexos-mount-proxy.service \
  -p User -p Group -p CapabilityBoundingSet -p AmbientCapabilities
sudo systemctl show nexos-mount-worker.service -p User -p Group -p CapabilityBoundingSet
sudo stat -c '%A %U:%G %n' /run/nexos-mount-worker.sock
```

The mount proxy is unprivileged and has empty capability bounding and ambient
sets. The mount worker is the only process in this path with `CAP_SYS_ADMIN`.

## Network-worker runtime

Stage 4C uses a two-hop network boundary:

```text
nexos-agent (root, network-isolated)
        |
        | AF_UNIX /run/nexos-network-proxy.sock
        v
nexos-network-proxy.service (nexos-agent)
        |
        | AF_UNIX /run/nexos-network-worker.sock
        v
nexos-network-worker.service (root + CAP_NET_ADMIN)
        |
        v
/usr/sbin/ip or /sbin/dhclient
```

The network proxy is intentionally unprivileged and isolated:

```text
User=nexos-agent
Group=nexos-agent
PrivateNetwork=yes
RestrictAddressFamilies=AF_UNIX
NoNewPrivileges=yes
```

Its public socket is root-owned and mode 0600 so only the root
`nexos-agent` can invoke the proxy:

```text
owner: root
group: root
mode: 0600
path: /run/nexos-network-proxy.sock
```

The network worker remains in the host network namespace because successful
network configuration must affect the host. It is constrained to
`CAP_NET_ADMIN` and the address families required by the operation:

```text
User=root
Group=root
PrivateNetwork=no
CapabilityBoundingSet=CAP_NET_ADMIN
AmbientCapabilities=CAP_NET_ADMIN
RestrictAddressFamilies=AF_UNIX AF_NETLINK AF_INET AF_INET6
NoNewPrivileges=yes
```

The worker socket is owned by the dedicated proxy identity and mode 0600:

```text
owner: nexos-agent
group: nexos-agent
mode: 0600
path: /run/nexos-network-worker.sock
```

Enable the sockets and proxy:

```bash
sudo systemctl enable --now nexos-network-worker.socket
sudo systemctl enable --now nexos-network-proxy.socket
sudo systemctl enable --now nexos-network-proxy.service
```

The network worker is socket-activated. It may therefore show
`inactive` until the proxy receives a connection; this is expected.

Confirm:

```bash
sudo systemctl status nexos-network-proxy.service --no-pager
sudo systemctl status nexos-network-proxy.socket --no-pager
sudo systemctl status nexos-network-worker.socket --no-pager
sudo systemctl status nexos-network-worker.service --no-pager

sudo stat -c '%A %U:%G %n' /run/nexos-network-proxy.sock
sudo stat -c '%A %U:%G %n' /run/nexos-network-worker.sock
```

Expected socket permissions:

```text
srw------- root:root /run/nexos-network-proxy.sock
srw------- nexos-agent:nexos-agent /run/nexos-network-worker.sock
```

Expected runtime hardening can be inspected with:

```bash
sudo systemctl show nexos-network-proxy.service \
  -p User -p Group -p PrivateNetwork \
  -p RestrictAddressFamilies -p NoNewPrivileges

sudo systemctl show nexos-network-worker.service \
  -p User -p Group -p PrivateNetwork \
  -p RestrictAddressFamilies -p CapabilityBoundingSet \
  -p AmbientCapabilities -p NoNewPrivileges
```

The worker authenticates the connecting Unix peer as the dedicated
`nexos-agent` account using `SO_PEERCRED`. The proxy separately requires
its caller to be root. The worker therefore cannot be invoked directly by an
arbitrary application user.

## Network configuration safety

Stage 4C deliberately exposes only:

- `manual`: bring one validated interface up or down.
- `static`: add/replace one IPv4 CIDR address and optionally replace the
  default IPv4 route.
- `dhcp`: bring the interface up, release the existing DHCP lease, and
  request a new lease.

The endpoint must not be used to configure `lo`, arbitrary routes, DNS,
bridges, VLANs, Wi-Fi credentials, firewall rules, or arbitrary `ip`/`nmcli` commands.

Network configuration can disconnect the host. For any operation that changes
the default route or otherwise risks losing the management connection, use a
local console, a secondary interface, or another recovery path.

Do not claim automatic rollback of externally managed network state.

## Namespace requirement

The mount worker must stay in the host mount namespace so that successful
mounts are visible to the host.

Do not add `PrivateMounts=yes` or namespace/isolation directives that cause the
worker to receive a separate mount namespace. Do not use `nsenter` or
`setns` as a workaround.

The network worker must stay in the host network namespace
(`PrivateNetwork=no`) because its `ip` and DHCP operations intentionally
change host networking.

## Verification boundary

Before declaring Stage 4B verified, prove all of the following on the host:

1. `nexos-agent.service` runs with the intended application peer boundary.
2. `nexos-mount-worker.service` runs as root with only `CAP_SYS_ADMIN` in its
   capability bounding set.
3. The mount worker socket is AF_UNIX-only and has the expected
   `nexos-agent:nexos-agent` 0600 boundary.
4. The root `nexos-agent` can reach only the root-owned mount proxy socket.
5. The mount proxy runs as the dedicated `nexos-agent` identity and is the
   only mount-worker peer.
6. A non-trusted caller is rejected by `SO_PEERCRED`.
7. A physical USB filesystem is mounted read-only and is visible in the host
   mount namespace.
8. A host write attempt fails with a read-only filesystem error.
9. The mount is cleanly removed and the target directory is cleaned up.

For Stage 4C, additionally prove:

1. The network proxy runs as `nexos-agent`, with `PrivateNetwork=yes` and
   `RestrictAddressFamilies=AF_UNIX`.
2. The network worker runs as root with `CAP_NET_ADMIN` and
   `PrivateNetwork=no`.
3. The proxy socket is root-owned and mode 0600, and the worker socket is
   `nexos-agent:nexos-agent` mode 0600.
4. Socket activation starts the network worker when a valid proxy connection
   reaches the worker.
5. Invalid or unknown request fields are rejected before a network operation.
6. A validated `manual` request changes a disposable interface link state.
7. A validated `static` request applies an IPv4 CIDR address to a disposable
   interface.
8. Gateway/default-route changes are tested only with an appropriate recovery
   path because they can disconnect the host.
9. DHCP is tested only on a disposable or otherwise recoverable network and
   requires `/sbin/dhclient` to be installed.

The standalone worker implementation was previously verified with a temporary
root peer configuration. That is historical evidence only; it is not the final
Stage 4B integration gate.
