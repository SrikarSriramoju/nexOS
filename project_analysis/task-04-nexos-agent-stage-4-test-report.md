# Phase 5 Stage 4 — Read-Only Mount Worker Test Report

## Test Environment
- **Host OS:** Ubuntu 22.04 LTS (Local testing)
- **Container image:** `jrei/systemd-ubuntu:22.04` (Disposable systemd environment)
- **Repository State at audit:** Branch `phase-5-stage-4-mount-worker`, audit commit `649c638f931a9379662d0bbf7d95fcd9005bc507`.
- **Post-audit GitHub sync:** MountName tests and this report were updated directly on the branch after the audit; the resulting commits require a fresh local test run before merge.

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
- **PrivateNetwork:** `yes`
- **RestrictAddressFamilies:** `AF_UNIX`
- **CapabilityBoundingSet:** `CAP_SYS_ADMIN`
- **ProtectSystem=strict:** Removed to preserve host-visible mount propagation.
- **PrivateMounts:** Removed to preserve host-visible mount propagation.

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
- **Mount result:** BLOCKED. The physical test requires `sudo` privileges to install and activate the `nexos-mount-worker` socket/service on the native host. The test environment lacked passwordless `sudo` access.
- **Host-visible mount verification:** BLOCKED. Cannot be validated from within a Docker container because Docker enforces its own isolated mount namespace.
- **Read-only verification:** BLOCKED.
- **Write-failure verification:** BLOCKED.
- **Cleanup:** BLOCKED.

## Findings

### PASS
- The standalone mount worker implements a constrained protocol and fixed read-only mount path.
- `SO_PEERCRED` blocks unauthorized caller UIDs.
- USB sysfs ancestry checking handles block-device partitions.
- Unit and disposable systemd tests verify validation rejection and IPC behavior.
- Forbidden patterns (TCP, shell execution, `nsenter`, `setns`, and `PrivateMounts`) are absent from the tested implementation.

### BLOCKED
- The physical `findmnt` test demonstrating a host-visible mount could not be run locally because native host systemd deployment requires interactive `sudo` authentication.

## Stage 4 Completion Assessment
**Stage 4 is NOT VERIFIED.**

The completion gate remains unsatisfied because the physical USB host-visible read-only mount and write-failure verification are blocked.
