# Phase 5 Stage 4 — Read-Only Mount Worker Test Report

> This report preserves the physical Stage 4B receipt. The current acceptance
> matrix is authoritative for the later continuation: the physical lifecycle,
> audit durability policy, and controlled runtime rollback gate are now PASS
> for the implemented current scope.

## Test Environment

- **Host:** Dell G15 / Ubuntu development host
- **Repository branch:** `phase-5-stage-4-mount-worker`
- **Current verification:** integrated Spring Boot → `nexos-agent` → proxy → worker physical USB test

## Automated Tests

- `go test ./...`: PASS
- `go vet ./...`: PASS
- `go build ./...`: PASS
- `systemd-analyze verify` for the installed Stage 4 services/socket units: PASS

## Worker Validation

- Persistent USB path resolution: PASS.
- Resolved device must be a block device: PASS.
- USB sysfs ancestry validation, including partitions: PASS.
- Filesystem allow-list (`ext4`, `vfat`, `exfat`, `ntfs3`): PASS.
- Mount-name validation and fixed target namespace: PASS.
- Read-only mount enforcement: PASS.
- No shell execution and no user-supplied mount options: PASS.

## IPC and Security Boundary

The verified architecture is:

```
Spring Boot (nexos-backend)
    |
    | AF_UNIX /run/nexos-agent.sock
    v
nexos-agent (root)
    |
    | AF_UNIX /run/nexos-mount-proxy.sock
    v
nexos-mount-proxy (nexos-agent)
    |
    | AF_UNIX /run/nexos-mount-worker.sock
    v
nexos-mount-worker (root + CAP_SYS_ADMIN)
```

Security checks:

- trusted OS peer identity enforcement: PASS
- AF_UNIX-only communication: PASS
- bounded request/response handling: PASS
- request ID/version response validation: PASS
- no TCP listener: PASS
- worker host-visible mount namespace: PASS
- no `nsenter` or `setns`: PASS

## Integrated Negative E2E

A nonexistent USB persistent path was submitted through the integrated agent path.

Request ID:

```
stage4b-negative-e2e-4
```

Result:

```
NOT_FOUND
```

Audit:

- `phase=before`, `outcome=accepted`
- `phase=after`, `outcome=failed`, `errorCode=NOT_FOUND`

This verifies that the integrated privilege boundary reaches the worker and maps worker failure back into the agent protocol.

## Integrated Physical USB REST API E2E

### Device

Persistent path:

```
/dev/disk/by-id/usb-SRT_USB_AA45A2CAYOQ8QVKM-0:0-part1
```

Resolved partition:

```
/dev/sda1
```

Filesystem:

```
vfat
```

### REST request

Authenticated request:

```
POST /api/storage/mount
```

Mount name:

```
stage4b-api-e2e
```

Mount target:

```
/DATA/nexos-mounts/stage4b-api-e2e
```

HTTP result:

```
200
```

### Host-visible mount verification

`findmnt` reported:

- source: `/dev/sda1`
- filesystem: `vfat`
- options include: `ro`
- target: `/DATA/nexos-mounts/stage4b-api-e2e`

Therefore the physical USB was mounted through the integrated REST path and was host-visible as read-only.

### Audit verification

Request ID:

```
b06fc3a2-c47d-4e71-987f-6411eb8f1759
```

Audit records:

- `2026-09-25T17:22:30.931145184Z`: `phase=before`, `outcome=accepted`
- `2026-09-25T17:22:30.945852281Z`: `phase=after`, `outcome=success`
- `userId=admin`
- `role=Admin`
- `peerUid=994` (`nexos-backend`)
- target: `/DATA/nexos-mounts/stage4b-api-e2e`

### Cleanup

Cleanup verification passed:

- `sudo umount /DATA/nexos-mounts/stage4b-api-e2e`: PASS
- `sudo rmdir /DATA/nexos-mounts/stage4b-api-e2e`: PASS
- `findmnt /DATA/nexos-mounts/stage4b-api-e2e`: no mount
- `lsblk -o NAME,FSTYPE,LABEL,MOUNTPOINTS /dev/sda`: `/dev/sda1` is `vfat`, label `SRILOKH`, with no mountpoint

## Historical Standalone Physical Test

Earlier standalone worker testing used a root peer and is retained only as historical evidence. It is **not** used as proof of the current integrated Stage 4B gate.

## Findings

### PASS

- Automated tests and static/build verification pass.
- Dedicated peer identity boundaries are enforced.
- Negative integrated E2E reaches the worker and returns `NOT_FOUND`.
- Authenticated REST API integration succeeds.
- Real physical USB mount succeeds through the complete integrated path.
- Host observes the mount and confirms `ro`.
- Audit before/after records identify the authenticated user and backend OS peer.
- Cleanup succeeds and the USB is left unmounted.
- No unintended TCP listener is introduced.

## Stage 4B Completion Assessment

**Stage 4B is VERIFIED.**

The current authoritative hardware gate is the integrated REST API test:

```
Spring Boot
  -> nexos-agent
  -> nexos-mount-proxy
  -> nexos-mount-worker
  -> /dev/sda1
```

The mount was read-only, audited, observed by the host, and successfully cleaned up.
