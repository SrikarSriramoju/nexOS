# Phase 5 Stage 4 — Mount Privileged Operation

> **Evidence status note — 2026-10-18:** This document records the physical-USB
> verification procedure and both historical and current receipts. The current
> continuation reproduced the production peer path on `nexos-stage4d-vm` for
> safe failures and a successful authenticated physical lifecycle using the
> disposable USB fixture. See `project_analysis/phase-0-6-acceptance-matrix.md`
> for the consolidated phase status.

Status: VERIFIED

## Objective

Add the first additional privileged operation to `nexos-agent`: a narrowly constrained read-only mount of a physical USB block-device filesystem.

This stage is intentionally narrower than a generic Linux mount API.

## Scope

Implemented in this stage:

- new `mount` agent action
- Admin-only application authorization
- trusted `SO_PEERCRED` enforcement
- USB persistent device-path restriction
- block-device validation
- filesystem-type allow-list
- fixed mount target namespace under `/DATA/nexos-mounts`
- strict mount-name validation
- read-only mounting only
- fixed `/usr/bin/mount` executable and fixed argument structure
- bounded command timeout
- audit before/after events including target resource
- unit tests
- disposable systemd verification
- integrated physical USB verification through the REST API

## Explicitly out of scope

- arbitrary `/dev/*` devices
- arbitrary mount points
- arbitrary mount options
- read-write mounts
- bind mounts
- loop devices
- network filesystems
- NFS/CIFS
- FUSE
- encrypted-volume setup
- filesystem formatting
- automatic filesystem detection
- arbitrary unmount action (the constrained managed-target unmount path is covered by the current integration receipt)
- generic privileged command execution

## Request payload

The agent mount action uses a nested payload:

```json
{
  "version": "v1",
  "requestId": "...",
  "userId": "stage4b-test",
  "role": "Admin",
  "action": "mount",
  "payload": {
    "device": "/dev/disk/by-id/usb-...",
    "mountName": "usb-test",
    "filesystem": "vfat"
  }
}
```

The target is derived as:

```
/DATA/nexos-mounts/<mountName>
```

The caller cannot supply an arbitrary target path.

## Device policy

Only paths beginning with:

```
/dev/disk/by-id/usb-
```

are accepted.

The resolved path must identify a Linux block device and must have USB sysfs ancestry.

## Filesystem policy

Initial allow-list:

- `ext4`
- `vfat`
- `exfat`
- `ntfs3`

The requested filesystem must exactly match one of these values.

## Mount policy

The worker invokes only:

```
/usr/bin/mount -r -t <filesystem> <resolved-device> <target>
```

No user-supplied mount options are accepted.

Read-only mode is mandatory for this implementation. The mount command is invoked directly with an argument array; no shell is used.

After mounting, the worker verifies that the target is mounted and that the mount is read-only.

## Architecture

The verified Stage 4B path is:

```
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
/usr/bin/mount
```

The worker trusts only the dedicated `nexos-agent` peer identity. The proxy separately authenticates its caller as root. The backend is restricted at the agent boundary by its OS UID.

## Authorization

- valid authenticated application identity required
- `Admin` required for the mount action
- `Operator` and `Viewer` rejected
- trusted OS peer UID must match configured `nexos-backend`
- worker peer UID must match the configured `nexos-agent`
- unknown or malformed action context fails closed

## Path security

`mountName`:

- 1–64 characters
- ASCII letters, digits, `.`, `_`, `-`
- must not be `.` or `..`
- cannot contain `/`

The agent/worker derives the complete target path under the fixed mount root `/DATA/nexos-mounts`.

Existing mount targets and symlinked targets are rejected.

## IPC security

- AF_UNIX only
- systemd socket activation
- bounded request and response sizes
- one JSON request per connection
- trailing JSON objects rejected
- `SO_PEERCRED` validation at each privileged IPC boundary
- request ID and protocol version validated on worker responses
- no TCP listener

## Audit

The agent records before/after events for the privileged mutation.

Each event records:

- request ID
- authenticated user ID
- role
- peer PID/UID/GID
- action
- target resource
- phase
- outcome
- error code when applicable

Raw payloads are not logged.

## Timeout

The mount subprocess and IPC path use bounded execution/read/write timeouts.

Timeouts map to `TIMEOUT`; other mount-command failures map to `OPERATION_FAILED`.

## Verification evidence

### Automated

- `go test ./...`: PASS
- `go vet ./...`: PASS
- `go build ./...`: PASS
- `systemd-analyze verify` for the installed Stage 4 services/socket units: PASS

### Integrated negative E2E

Requesting a nonexistent USB persistent path through `nexos-backend → nexos-agent → nexos-mount-proxy → nexos-mount-worker` returned `NOT_FOUND`.

Audit evidence for request `stage4b-negative-e2e-4` recorded:

- `phase=before`, `outcome=accepted`
- `phase=after`, `outcome=failed`, `errorCode=NOT_FOUND`

This verifies that failure handling crosses the complete integrated privilege boundary.

### Integrated physical USB REST API E2E

Test device:

```
/dev/disk/by-id/usb-SRT_USB_AA45A2CAYOQ8QVKM-0:0-part1
```

Resolved physical partition:

```
/dev/sda1
```

Filesystem:

```
vfat
```

The authenticated Spring Boot REST request:

```
POST /api/storage/mount
```

returned HTTP `200`.

Mount target:

```
/DATA/nexos-mounts/stage4b-api-e2e
```

Host verification with `findmnt` showed:

- source: `/dev/sda1`
- filesystem: `vfat`
- mount option: `ro`
- target: `/DATA/nexos-mounts/stage4b-api-e2e`

Audit evidence for request `b06fc3a2-c47d-4e71-987f-6411eb8f1759` recorded:

- timestamp: `2026-09-25T17:22:30Z`
- `userId=admin`
- `role=Admin`
- `peerUid=994` (`nexos-backend`)
- `phase=before`, `outcome=accepted`
- `phase=after`, `outcome=success`

Cleanup then passed:

- `umount` succeeded
- mount directory removal succeeded
- `findmnt /DATA/nexos-mounts/stage4b-api-e2e` returned no mount
- `lsblk` showed `/dev/sda1` with no mountpoint

This is the current authoritative physical Stage 4B evidence. Earlier standalone physical evidence remains historical and is not used as proof of the integrated path.

### Current continuation physical USB receipt — 2026-10-18

The authenticated Admin request was repeated through the running backend in
the isolated `nexos-stage4d-vm` QEMU guest with the disposable USB fixture
`/dev/sda1` (vfat, label `SRILOKH`, UUID `64B4-E6CB`). The persistent device
path was:

```
/dev/disk/by-id/usb-SRT_USB_AA45A2CAYOQ8QVKM-0:0-part1
```

Using mount name `srilokh-phase5-real`, `POST /api/storage/mount` returned HTTP
`200` with `mounted=true`, `readOnly=true`, and `resolvedDevice=/dev/sda1`.
Guest `findmnt` showed `vfat` and `ro,relatime`. A harmless write probe failed
with errno 30 (`Read-only file system`). `POST /api/storage/unmount` returned
HTTP `200`; no `/dev/sda1` mount remained and the managed target directory was
automatically removed. The current audit log contains accepted/success
before/after pairs for both operations.

The initial attempt also exposed and resolved an installation prerequisite:
`/DATA/nexos-mounts` must be root-owned `0755`, because the worker is limited to
`CAP_SYS_ADMIN` and does not receive DAC override or ownership-changing
capabilities. The prerequisite is documented in `agent/systemd/INSTALL.md`.

The completion-audit policy is now explicit and tested: audit writes require
successful write, sync, and close; a pre-operation audit failure prevents the
mutation; and a completion-audit failure returns `AUDIT_FAILURE` without
retrying or claiming rollback. Trusted-peer authorization denials are recorded
as `phase=rejected`, `outcome=denied`; malformed or untrusted requests remain
diagnostic-only to avoid logging untrusted identity data and audit-flooding.
The controlled runtime rollback criterion was subsequently exercised in the
restored isolated QEMU guest using a newly created disposable USB-storage
fixture. A temporary worker binary failed after the real mount command
returned success; bounded rollback removed the mount and empty managed target,
and the audit log recorded the accepted/failed pair. The temporary binary,
systemd drop-in, marker, and guest process were removed or restored afterward.

## Systemd security boundary

The worker remains:

- `User=root`
- `NoNewPrivileges=yes`
- `CapabilityBoundingSet=CAP_SYS_ADMIN`
- `RestrictNamespaces=yes`
- `RestrictRealtime=yes`
- `RestrictSUIDSGID=yes`
- `LockPersonality=yes`
- `RestrictAddressFamilies=AF_UNIX`
- `PrivateMounts=no`
- `PrivateNetwork=no`

The worker does not use `nsenter` or `setns`.

The proxy runs as the dedicated `nexos-agent` identity and has access to the worker socket. The worker socket is not exposed to arbitrary callers; worker-side `SO_PEERCRED` enforcement requires `nexos-agent`.

## Completion gate

The Stage 4B completion gate has passed:

- automated Go tests pass
- static/build verification passes
- systemd unit verification passes
- authorization is enforced
- unsafe and malformed inputs are rejected
- negative integrated E2E returns the expected structured failure
- authenticated REST API integration succeeds
- physical USB mount succeeds
- host observes the mount
- mount is read-only
- audit before/after records are present
- cleanup succeeds
- no unintended TCP exposure is introduced
- the worker retains the dedicated `nexos-agent` peer boundary
- documentation reflects the current integrated evidence

## Outcome

**Stage 4B is VERIFIED.**

The complete verified path is:

```
Spring Boot REST API
  -> nexos-agent
  -> nexos-mount-proxy
  -> nexos-mount-worker
  -> physical USB
```

No merge is implied by this verification; PR review remains a separate step.
