# Phase 5 Stage 4 — Read-Only Mount Worker Test Report

## Test Environment
- **Host OS:** Ubuntu 22.04 LTS (Local testing)
- **Container image:** `jrei/systemd-ubuntu:22.04` (Disposable systemd environment)
- **Repository State at audit:** Branch `phase-5-stage-4-mount-worker`, audit commit `649c638f931a9379662d0bbf7d95fcd9005bc507`.
- **Current verification commit:** `fe0665b3215b2c370506ca7696aa36c9bd9420f6` (documentation update after native-host verification).

## Automated Tests
- **go test result:** PASS. All tests in `agent/worker/...` and `agent/...` pass correctly.
- **go vet result:** PASS.
- **build result:** PASS. The mount worker and agent compile successfully without errors.
- **Generated binary check:** PASS. No generated binaries remain in the repository tree after the audit.

## Worker Validation (Unit & Logic)
- **Persistent path resolution:** PASS. Validated safely using `filepath.EvalSymlinks`.
- **Block-device check:** PASS. Safely verifies `ModeDevice` and rejects character devices/regular files.
- **USB sysfs check:** PASS. Extracts `major:minor` via `syscall.Stat_t` `Rdev` and checks ancestry for `/usb`, including block-device partitions.
- **Filesystem allowlist:** PASS. Restricted to `ext4`, `vfat`, `exfat`, and `ntfs3`.
- **MountName policy:** PASS. Allowed characters are `[A-Za-z0-9._-]`, length is 1–64 characters, and the exact names `.` and `..` are rejected. Target is synthesized strictly under `/DATA/nexos-mounts`.

## Systemd Security (Configured in nexos-mount-worker.service)
- **User:** `root` (Required for `/usr/bin/mount`)
- **NoNewPrivileges:** `yes`
- **RestrictNamespaces:** `yes`
- **PrivateNetwork:** `no` (required to avoid implicit mount namespace isolation)
- **PrivateMounts:** `no` (required for host-visible propagation)
- **RestrictAddressFamilies:** `AF_UNIX`
- **CapabilityBoundingSet:** `CAP_SYS_ADMIN`
- **ProtectSystem:** disabled for the standalone mount worker
- **ProtectHome:** disabled for the standalone mount worker
- **ProtectKernelModules/Tunables/ControlGroups:** disabled for the standalone mount worker
- **No shell, TCP listener, `nsenter`, or `setns` is used by the worker.

## Disposable Systemd Test (jrei/systemd-ubuntu:22.04)
- **worker socket active:** PASS.
- **worker activates on connection:** PASS.
- **trusted caller accepted:** PASS. A valid request against a nonexistent persistent USB device reaches mount validation and returns `NOT_FOUND`, demonstrating authorization succeeds and mount logic executes.
- **unauthorized caller rejected:** PASS. Running `socat` as `nobody` yields `UNAUTHORIZED`.
- **fake/nonexistent USB path rejected:** PASS. Yields `NOT_FOUND`.
- **non-USB block device rejected:** PASS. A simulated `vfat` loop device is rejected with `FORBIDDEN` because it lacks USB ancestry.
- **no TCP listener:** PASS.
- **service remains alive:** PASS.
- **CAP_SYS_ADMIN sufficient:** PASS.
- **no private mount namespace:** PASS. Verified `PrivateMounts=no` in unit properties.
- **no nsenter/setns:** PASS.

## Physical USB Test
- **Exact device:** `/dev/disk/by-id/usb-SRT_USB_AA45A2CAYOQ8QVKM-0:0-part1`
- **Filesystem:** `vfat`
- **Native host:** Development Dell G15 Ubuntu host
- **Mount namespace:** PASS. Host and worker both reported `mnt:[4026531832]`.
- **Mount result:** PASS. Worker returned `SUCCESS`, resolving the persistent path to `/dev/sda1` and reporting `readOnly:true`.
- **Host-visible mount:** PASS. `findmnt /DATA/nexos-mounts/physical-usb-host-test` showed `/dev/sda1` with `vfat` and `ro` options.
- **Read-only verification:** PASS. Host write attempt returned `Read-only file system`.
- **Write-failure verification:** PASS. Test file did not exist after the failed write.
- **Cleanup:** PASS. Host unmount and mount-directory removal succeeded; `/dev/sda1` was confirmed unmounted.

## Findings

### PASS
- The standalone mount worker implements a constrained protocol and fixed read-only mount path.
- `SO_PEERCRED` blocks unauthorized caller UIDs.
- USB sysfs ancestry checking handles block-device partitions.
- Unit and disposable systemd tests verify validation rejection and IPC behavior.
- Native host verification proves the worker and host share the mount namespace.
- The physical USB mount is visible from the host and is read-only.
- Host writes are rejected and no test file is created.
- Cleanup succeeds.
- Forbidden patterns (TCP, shell execution, `nsenter`, and `setns`) are absent from the implementation.

### Known limitation
- The current standalone physical deployment uses `--allowed-peer-user=root` and a `root:root` socket for the hardware gate. Before Spring Boot integration, the worker must be wired to the dedicated `nexos-agent` peer identity and corresponding socket access boundary.

## Stage 4 Completion Assessment
**Stage 4 is VERIFIED for the standalone read-only mount-worker implementation.**

The native-host physical USB gate passed, including host visibility, read-only enforcement, write-failure behavior, and cleanup. The next work is integration with `nexos-agent` using the dedicated peer identity without reintroducing mount-namespace isolation.
