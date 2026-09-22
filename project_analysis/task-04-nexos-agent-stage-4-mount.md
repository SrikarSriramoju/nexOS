# Phase 5 Stage 4 — Mount Privileged Operation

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

The initial worker deployment exposed a systemd mount-namespace boundary: the worker could mount successfully inside its own namespace, but the host could not observe the mount. Investigation showed that filesystem/network namespace isolation can be implied by systemd hardening directives.

The verified worker service therefore explicitly uses:

- `PrivateMounts=no`
- `PrivateNetwork=no`
- no `ProtectSystem`
- no `ProtectHome`
- no `ProtectKernel*`
- no `ProtectControlGroups`

while retaining:

- `User=root`
- `NoNewPrivileges=yes`
- `RestrictNamespaces=yes`
- `RestrictRealtime=yes`
- `RestrictSUIDSGID=yes`
- `LockPersonality=yes`
- `RestrictAddressFamilies=AF_UNIX`
- `CapabilityBoundingSet=CAP_SYS_ADMIN`

This is required for the worker to operate in the host mount namespace. The worker does not use `nsenter` or `setns`.

The current standalone physical verification uses `--allowed-peer-user=root). Before Spring Boot integration, the worker deployment must use the dedicated `nexos-agent` peer identity rather than generic root, consistent with the privileged-worker architecture.

## Verification evidence

### Automated

- `go test ./...`: PASS
- `go vet ./...`: PASS
- `go build ./...`: PASS

### Native host physical verification

- Development host: Dell G15 / Ubuntu host
- Test device: `/dev/disk/by-id/usb-SRT_USB_AA45A2CAYOQ8QVKM-0:0-part1`
- Filesystem: `vfat`
- Worker socket activated successfully.
- Host and worker mount namespace IDs matched: `mnt:[4026531832]`.
- Worker mount request returned `SUCCESS`.
- Host `findmnt` observed `/DATA/nexos-mounts/physical-usb-host-test` backed by `/dev/sda1`.
- Host mount options included `ro`.
- Host write attempt failed with `Read-only file system`.
- Test file was not created.
- Host unmount and mount-directory cleanup succeeded.
- `/dev/sda1` was unmounted after cleanup.

### Security/isolation evidence

- Disposable systemd verification previously passed for unauthorized caller rejection, malformed/nonexistent device rejection, non-USB block-device rejection, no TCP listener, service survival, and absence of `nsenter`/`setns`.
- Native host verification confirmed the worker does not require an isolated mount namespace to perform the operation.
- No network listener was introduced; the worker socket remains AF_UNIX only.

## Completion gate

The Stage 4 completion gate has passed for the standalone mount-worker scope:

- automated tests pass
- agent/worker build passes
- disposable VM validation passes
- unauthorized callers are rejected
- malformed and unsafe inputs are rejected
- audit/security behavior is covered by the worker/agent test suite and prior isolated verification
- cleanup succeeds
- physical USB mount succeeds without writing to the device
- no unintended network exposure is introduced
- documentation contains the actual evidence

## Outcome

**Stage 4 is VERIFIED for the standalone read-only mount-worker implementation.**

The next required integration step is to connect the worker to `nexos-agent) using the dedicated agent peer identity, without reintroducing host mount-namespace isolation.

## Stage 4B — nexos-agent integration

**Status:** IN PROGRESS

The standalone mount worker remains VERIFIED. The next integration layer now routes the existing `mount` agent action through the fixed Unix socket `/run/nexos-mount-worker.sock` instead of executing `mount` inside `nexos-agent`.

Integration boundary:

```text
Spring Boot → nexos-agent → nexos-mount-worker → /usr/bin/mount
```

Current implementation on this branch:
- `nexos-agent` retains Admin-only authorization and high-level mount payload validation.
- `nexos-agent` sends a bounded, fixed-schema mount request to the worker over AF_UNIX only.
- `nexos-agent` does not execute `/usr/bin/mount` for this action anymore.
- Worker response identity is checked against protocol version and request ID.
- Worker failures are mapped to the agent's structured error codes.
- Agent privileged audit remains around the complete mount operation.
- Worker socket ownership is `root:nexos-agent-clients` with mode `0660`; worker-side SO_PEERCRED still requires the currently configured root peer identity.

**Not yet verified:** local Go tests, VM end-to-end Spring Boot → agent → worker flow, and negative integration cases. Do not mark Stage 4B VERIFIED until those checks pass.
