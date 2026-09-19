# Phase 5 Stage 4 — Mount Privileged Operation

Status: IN PROGRESS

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
- disposable VM verification before physical hardware testing
- optional physical USB verification as the final stage gate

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
- unmount action
- backend HTTP integration

## Request payload

```json
{
  "device": "/dev/disk/by-id/usb-...",
  "mountName": "usb-test",
  "filesystem": "ext4"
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

The resolved path must identify a Linux block device.

This is deliberately a USB-only Stage 4 testing boundary. A later storage stage may define a broader production device-selection model.

## Filesystem policy

Initial allow-list:

- `ext4`
- `vfat`
- `exfat`
- `ntfs3`

The requested filesystem must exactly match one of these values.

## Mount policy

The agent invokes only:

```
/usr/bin/mount -r -t <filesystem> <device> <target>
```

No user-supplied mount options are accepted.

Read-only mode is mandatory for this first implementation so the first physical-device test cannot write to the USB filesystem through NexOS.

The mount command is invoked directly with an argument array; no shell is used.

## Authorization

- valid authenticated identity required
- `Admin` required
- `Operator` and `Viewer` rejected
- trusted OS peer UID must match `--allowed-peer-user`
- unknown or malformed action context fails closed

## Path security

`mountName`:

- 1–64 characters
- ASCII letters, digits, `.`, `_`, `-`
- must not be `.` or `..`
- cannot contain `/`

The agent derives the complete target path.

The mount root is fixed at `/DATA/nexos-mounts`.

The agent rejects an existing mount target and rejects symlinked mount directories.

## Audit

The agent records before/after events for the privileged mutation.

The audit event records:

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

The fixed `mount` subprocess receives a bounded execution context.

Timeout returns `TIMEOUT`.

Other command failures return `OPERATION_FAILED`.

## Verification sequence

1. Go unit tests.
2. Build the agent.
3. Disposable systemd VM with a harmless test block device/filesystem.
4. Verify authorization failures.
5. Verify malformed/path/device/filesystem rejection.
6. Verify successful read-only mount.
7. Verify audit events.
8. Verify no TCP listener.
9. Verify cleanup/unmount.
10. Only after VM success, test with a real physical USB drive.

## Physical USB safety gate

The USB drive must be considered disposable test media.

Before testing:

- confirm the device path and partition manually
- confirm the filesystem type manually
- confirm the device is not the system disk
- ensure no important data is stored on it
- do not format it as part of this stage
- stop any desktop automount for the test device or explicitly unmount it first
- use a dedicated mount name such as `usb-stage4-test`

The initial NexOS operation is read-only, so the intended test should not modify filesystem contents.

After verification, unmount the filesystem and remove the test mount directory.

## Known systemd consideration

The existing agent unit uses systemd filesystem hardening. Mount operations can interact with service filesystem/mount namespaces, so the VM gate must verify not only that the mount command succeeds, but that the mount is visible at the intended host path after the agent request.

Do not weaken systemd hardening merely to make the operation pass. If the current sandbox prevents the required host-visible mount, document the exact conflict and design the smallest safe adjustment.

## Completion gate

Stage 4 cannot become VERIFIED until:

- automated tests pass
- agent build passes
- disposable VM mount succeeds and is observable
- unauthorized callers are rejected
- malformed and unsafe inputs are rejected
- audit before/after events are present
- cleanup succeeds
- physical USB test succeeds without writing to the device
- no unintended network exposure is introduced
- documentation contains the actual evidence
