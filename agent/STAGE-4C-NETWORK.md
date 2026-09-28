# Phase 5 Stage 4 — Constrained Network Configuration

## Scope
This stage adds a narrow privileged network configuration operation behind `nexos-agent`.

Supported methods:
- manual: explicitly bring one interface up or down.
- static: add/replace one IPv4 CIDR address, optionally replace the default IPv4 route, then set link state.
- dhcp: bring the interface up, release the existing DHCP lease, and request a new DHCP lease.

## Security boundary
Browser → React → Spring Boot (unprivileged) → AF_UNIX → `nexos-agent` (root, network-isolated) → AF_UNIX → network proxy → AF_UNIX → `nexos-network-worker` (root, host network namespace, constrained capabilities) → fixed argv → `/usr/sbin/ip` or `/sbin/dhclient`.

`nexos-agent` keeps `PrivateNetwork=yes` and `RestrictAddressFamilies=AF_UNIX`. It does not execute network-changing commands itself.

The proxy accepts connections only from the root agent. The network worker accepts connections only from the `nexos-agent` Unix user. This two-hop boundary prevents arbitrary root processes from directly invoking the worker through its socket.

The network worker remains in the host network namespace because `ip` and DHCP operations must affect the host. Its capability bounding set is limited to the network capability required by this operation.

The REST endpoint is POST `/api/system/network/configure` and requires the ADMIN role. Identity and role are derived from the authenticated Spring Security principal.

The agent additionally requires the trusted `nexos-backend` Unix peer for privileged actions. Every accepted privileged operation is audited before and after execution.

## Validation
- Interface name: 1–15 ASCII characters, Linux-style `[A-Za-z0-9._-]`.
- `lo` is rejected.
- Method is strictly `manual`, `static`, or `dhcp`.
- Static addresses are IPv4 CIDR values.
- Static gateways are IPv4 addresses.
- Address/gateway are forbidden for DHCP/manual.
- Manual mode requires `up`.
- Unknown JSON fields are rejected.
- No shell strings or arbitrary command paths are used.
- The worker independently repeats request validation and interface existence checks.

## Deliberate exclusions
This stage does not expose arbitrary routing, DNS configuration, bridges, VLANs, Wi-Fi credentials, firewall rules, or arbitrary `ip`/`nmcli` command execution.

Network changes can disconnect the host. Automatic rollback of externally managed network state is not claimed by this stage; deployment should use a local console or secondary interface for recovery.