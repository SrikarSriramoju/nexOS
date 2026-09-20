# Phase 5 Stage 4 — Read-Only Mount Worker Test Report

## Test Environment
- **Host OS:** Ubuntu 22.04 LTS (Local testing)
- **Container image:** `jrei/systemd-ubuntu:22.04` (Disposable systemd environment)
- **Repository State:** Branch `phase-5-stage-4-mount-worker`, HEAD `8f1bdf5`

## Automated Tests
- **go test result:** PASS. All tests in `agent/worker/...` and `agent/...` pass correctly.
- **build result:** PASS. The `nexos-mount-worker` binary compiles successfully without errors.

## Worker Validation (Unit & Logic)
- **Persistent path resolution:** PASS. Validated safely using `filepath.EvalSymlinks`.
- **Block-device check:** PASS. Safely verifies `ModeDevice` and rejects character devices/regular files.
- **USB sysfs check:** PASS. Extracts `major:minor` via `syscall.Stat_t` `Rdev` and checks ancestry for `/usb` reliably, solving the partition issue from previous iterations.
- **Filesystem allowlist:** PASS. Restricted to `ext4`, `vfat`, `exfat`, and `ntfs3`.
- **MountName policy:** PASS. Enforced to matching `^[a-zA-Z0-9_-]{1,64}$` exactly. Target synthesized strictly in `/DATA/nexos-mounts`.

## Systemd Security (Configured in nexos-mount-worker.service)
- **User:** `root` (Required for `/usr/bin/mount`)
- **NoNewPrivileges:** `yes`
- **RestrictNamespaces:** `yes`
- **PrivateNetwork:** `yes`
- **RestrictAddressFamilies:** `AF_UNIX`
- **CapabilityBoundingSet:** `CAP_SYS_ADMIN`
- **ProtectSystem=strict:** Removed (PASS - keeps worker in host mount namespace).
- **PrivateMounts:** Removed (PASS - keeps worker in host mount namespace).

## Disposable Systemd Test (jrei/systemd-ubuntu:22.04)
- **worker socket active:** PASS.
- **worker activates on connection:** PASS.
- **trusted caller accepted:** PASS. (Returns NOT_FOUND when valid request attempts to mount non-existent `/dev/disk/by-id/...`, proving authorization succeeds and mount logic executes).
- **unauthorized caller rejected:** PASS. (Running `socat` as `nobody` yields `UNAUTHORIZED`).
- **fake/nonexistent USB path rejected:** PASS. (Yields `NOT_FOUND`).
- **non-USB block device rejected:** PASS. (A simulated `vfat` loop device was rejected with `FORBIDDEN` because it lacked USB ancestry in `sysfs`).
- **no TCP listener:** PASS.
- **service remains alive:** PASS.
- **CAP_SYS_ADMIN sufficient:** PASS.
- **no private mount namespace:** PASS. Verified `PrivateMounts=no` in unit properties.
- **no nsenter/setns:** PASS.

## Physical USB Test
- **Exact device:** `/dev/disk/by-id/usb-SRT_USB_AA45A2CAYOQ8QVKM-0:0-part1`
- **Filesystem:** `vfat`
- **Mount result:** BLOCKED. The physical test requires `sudo` privileges to install and activate the `nexos-mount-worker` socket/service on the native host. The test environment lacked passwordless `sudo` access.
- **Host-visible mount verification:** BLOCKED. Cannot be validated from within a Docker container since Docker enforces its own isolated mount namespace.
- **Read-only verification:** BLOCKED. 
- **Write-failure verification:** BLOCKED.
- **Cleanup:** BLOCKED.

## Findings

### PASS
- The standalone mount worker implements a highly constrained, strict protocol.
- `SO_PEERCRED` safely blocks unauthorized caller UIDs.
- USB sysfs ancestry checking functions securely and handles block device partitions properly.
- All unit and disposable systemd tests verify the correct validation rejections and IPC behaviors.
- Forbidden patterns (TCP, shell execution, `nsenter`, `PrivateMounts`) are completely absent from the codebase.

### BLOCKED
- The ultimate `findmnt` physical test demonstrating host-visible mounts could not be run locally as setting up the worker on the host OS requires interactive `sudo` password authentication which is unavailable in the automated testing pipeline. 

## Stage 4 Completion Assessment
**Stage 4 is NOT VERIFIED.**

Stage 4 completion gates were unsatisfied due to the following reasons:
1. **Physical USB host-visible read-only mount:** BLOCKED (Requires native host `systemd` deployment which needs `sudo`).
2. **Failed write test on physical USB:** BLOCKED.
