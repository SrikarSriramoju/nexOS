# NexOS Agent systemd Installation

This document describes the host installation boundary for `nexos-agent`,
the Stage 4 mount-worker peer identity, the Stage 4C network worker
boundary, and the Stage 5 restricted terminal shell identity.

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

Stage 5 terminal:

Spring Boot / WebSocket
        |
        | AF_UNIX /run/nexos-terminal.sock
        v
nexos-agent.service (root)
        |
        | PTY / setuid
        v
nexos-shell (non-root, /bin/bash --login)
```

The agent and workers must never expose a TCP listener or become an
unrestricted root shell. The Stage 5 terminal shell is a dedicated non-root
system identity; it is not the `nexos-backend` service account and is not root.

## Prerequisites

Create the socket client group when it does not already exist:

```bash
sudo groupadd --system nexos-agent-clients
```

Create the dedicated non-root `nexos-agent` identity used by the
mount-worker and network-worker peer-authentication gates:

```bash
sudo useradd --system --no-create-home --shell /usr/sbin/nologin nexos-agent
```

Create the restricted terminal identity using the repository sysusers
configuration:

```bash
sudo install -o root -g root -m 0644 agent/systemd/nexos-agent.sysusers /etc/sysusers.d/nexos-agent.conf
sudo systemd-sysusers /etc/sysusers.d/nexos-agent.conf
```

This creates `nexos-shell` as a non-login system user with home directory
`/var/lib/nexos-shell`. The terminal implementation resolves the account's
actual home directory at runtime; it does not rely on an interactive `/home`
account.

These commands are idempotent in intent: skip the account/group creation
commands when the identities already exist. If `nexos-agent-clients` was
already created, do not recreate it.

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

The Stage 5 terminal socket is created by the agent at runtime:

```text
/run/nexos-terminal.sock
```

It is AF_UNIX-only and is restricted to the trusted backend peer by socket
permissions and `SO_PEERCRED`. The terminal shell itself runs as `nexos-shell`,
never as root.

Confirm the terminal identity and service sandbox before a live terminal test:

```bash
getent passwd nexos-shell
sudo stat -c '%A %U:%G %n' /var/lib/nexos-shell
sudo systemctl show nexos-agent.service \
  -p User -p Group -p ProtectHome -p ProtectSystem -p ReadWritePaths
```

Expected identity properties:

```text
nexos-shell: non-root system account
home: /var/lib/nexos-shell
login shell: /usr/sbin/nologin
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

For Stage 5, additionally prove:

1. `nexos-shell` exists as a non-root system identity with
   `/var/lib/nexos-shell` as its home and `/usr/sbin/nologin` as its login
   shell.
2. `nexos-agent.service` permits the restricted shell home while retaining
   `ProtectHome=yes`.
3. The terminal socket is AF_UNIX-only and accessible only to the trusted
   backend peer.
4. PTY allocation creates `/bin/bash --login` under `nexos-shell`, never root.
5. Terminal dimensions are validated and resize requests affect the PTY.
6. Terminal input/output is framed separately from the agent's JSON RPC
   protocol.
7. Terminal session open/close events are audited with user, role, source IP,
   request/session identity, phase, and outcome.
8. Session limits, the 15-minute idle timeout, and the 30-second reconnect
   grace period are enforced.
9. A live disposable-VM test proves shell execution and PTY behavior without
   modifying the host's persistent data.

The standalone worker implementation was previously verified with a temporary
root peer configuration. That is historical evidence only; it is not the final
Stage 4B integration gate.
