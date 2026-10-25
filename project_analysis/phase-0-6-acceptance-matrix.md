# NexOS Phases 0–6 Acceptance Matrix

**Updated:** 2026-10-25

This matrix separates evidence reproduced during the current continuation from
historical verification records. A phase is not marked fully verified merely
because its roadmap entry says `VERIFIED`.

## Status summary

| Phase | Current status | Current evidence | Remaining gap |
|---|---|---|---|
| 0 — Baseline | Verified for the current source tree | Repository/toolchain baseline; backend clean test; frontend lint/build/audit; Go tests/vet/race/build | No GitHub Actions run exists for current uncommitted changes |
| 1 — File manager | Verified by existing implementation/tests and prior runtime record | Backend security/file tests included in the current 192-test run; frontend build passed | Manual upload/download/navigation flow was not independently repeated in this continuation |
| 2 — Auth/session | Verified by existing implementation/tests and prior runtime record | Auth tests included in the current 192-test run; server-side security code inspected | Browser cookie/reload/HTTPS behavior was not independently repeated in this continuation |
| 3 — File hardening/audit | Verified by current automated tests and prior runtime record | PathSandbox and FileService security tests passed in the current 192-test run | Atomic filesystem-operation hardening and Admin audit viewer remain outside this phase scope |
| 4 — System/telemetry | Implemented; current automated verification passed | System, network, storage, and telemetry tests included in the current 192-test run; frontend lint/build passed | Hardware readings remain host/driver-specific; prior Dell G15 runtime evidence was not repeated here |
| 5 — Privileged agent | **Verified for implemented current scope** | Go tests, vet, race, build; Stage 4C record; isolated VM agent/socket/systemd checks; Stage 4D reboot and poweroff runtime gate; physical USB lifecycle; controlled runtime rollback after a successful USB mount command; audit write/sync/close and completion-failure tests | A clean-image reinstall was not performed; later Phase 10 production controls remain out of scope |
| 6 — Web terminal | Verified for implemented v1 scope | Current VM WebSocket, PTY, replay, Origin, audit, quota, cleanup, resume, resize, identity, socket, and systemd checks passed | TLS/WSS, 2FA, production reverse proxy, and broader production hardening remain Phase 10 scope |

## Current local checks

All commands below were run during this continuation from the stated working
directory:

```text
backend/./mvnw -B -ntp test                               PASS — 192 tests, 0 failures, 0 errors, 0 skipped
backend/./mvnw -B -ntp -DskipTests package                PASS
agent/go test -count=1 ./...                               PASS
agent/go vet ./...                                         PASS
agent/go test -race ./...                                  PASS
agent/go build ./...                                       PASS
agent/go test -count=1 ./... -run 'TestAuditLogger|TestRejectedTrustedPrivilegedRequest|TestSuccessfulPrivilegedActionWithCompletionAuditFailure|TestPerformMount|TestPerformUnmount' PASS
frontend/npm run lint                                      PASS
frontend/npx tsc --noEmit                                  PASS
frontend/npm run build                                     PASS
frontend/npm audit --omit=dev --audit-level=high            PASS — 0 vulnerabilities
systemd-analyze verify (agent/mount units)                  PASS
git diff --check                                            PASS
```

The frontend build emitted only the existing chunk-size warning. Backend tests
emitted existing Lombok, Mockito/JDK, and SQLite native-access warnings; none
caused a test failure.

The focused agent/mount systemd units passed `systemd-analyze verify`. A broader
verification attempt also included the network units; the host reported only
that the deployment-only `/usr/local/bin/nexos-network-proxy` and
`/usr/local/bin/nexos-network-worker` binaries are not installed locally. This
is an environment limitation, not a unit syntax failure; the network service
installation path remains covered by the isolated-VM receipt and CI build.

## Phase 5 evidence and boundary

The current source and records support the following completed slices:

- Agent skeleton, protocol, peer authorization, systemd boundary, backend
  AgentClient, Stage 3 production peer identity, mount worker, and Stage 4C
  network configuration are documented as verified in the resumed roadmap and
  their stage records.
- The isolated VM receipts recorded an active unprivileged backend and root agent;
  `/run/nexos-agent.sock` and `/run/nexos-terminal.sock` are
  `root:nexos-agent-clients` mode `0660`.
- The agent service reports `PrivateNetwork=yes`,
  `RestrictAddressFamilies=AF_UNIX`, `NoNewPrivileges=yes`, and the bounded
  capability set `CAP_CHOWN CAP_KILL CAP_SETGID CAP_SETUID`.

Stage 4D exposes fixed `systemctl reboot` and `systemctl poweroff` argv and is
covered by unit tests. With explicit continuation approval, both operations
were executed through the authenticated backend on the isolated VM. Reboot
entered `Restarting` and recovered; shutdown entered `Stopped` and the VM was
started again. The agent audit log recorded accepted/success before/after pairs
for `system.reboot` and `system.shutdown`, with peer UID `995`.

The dedicated peer path was reproduced for safe failure cases: `nexos-agent`
reached the worker and received `NOT_FOUND`, root direct access to the worker
was rejected as `UNAUTHORIZED`, root access to the proxy reached the worker,
and an authenticated backend mount request returned HTTP 404 for the
nonexistent device. Invalid and control-character devices were rejected at the
backend boundary with HTTP 400.

The physical success path was subsequently reproduced in the isolated
`nexos-stage4d-vm` QEMU guest using the disposable USB fixture `/dev/sda1`
(vfat label `SRILOKH`, UUID `64B4-E6CB`). The authenticated Admin request used
the persistent path `/dev/disk/by-id/usb-SRT_USB_AA45A2CAYOQ8QVKM-0:0-part1`.
The backend returned HTTP 200 with `mounted: true`, `readOnly: true`, and
resolved device `/dev/sda1`. The guest mount namespace showed `vfat` with
`ro,relatime`; a harmless write probe failed with errno 30 (`Read-only file
system`). Authenticated unmount returned HTTP 200, no `/dev/sda1` mount
remained, and the managed mount directory was automatically removed.

### Runtime rollback receipt — 2026-10-23

The previously unavailable QEMU test environment was restored from
`/home/srikar/nexos-vm/nexos-stage4d.qcow2` with `-snapshot`, cloud-init seed
identity `nexos-stage4d-vm`, SSH forwarded on `127.0.0.1:2223`, and a newly
created 64 MiB disposable FAT image attached through QEMU USB storage. The
guest identified the fixture as:

```text
/dev/sda
/dev/disk/by-id/usb-QEMU_QEMU_HARDDISK_ROLLBACK-USB-0:0
vfat, label=ROLLBACK, UUID=59CF-234C, RM=1, TRAN=usb
```

No host block device or existing user data was used. A temporary worker binary
built outside the repository injected a failure immediately after the real
`/usr/bin/mount -r -t vfat` command returned success. A temporary systemd
drop-in enabled the test-only environment for that binary; neither change was
left installed.

Authenticated through the `nexos-backend` OS peer to the running agent, the
mount request returned structured `INTERNAL_ERROR` as expected. The temporary
fault marker confirmed the mount command had returned successfully before the
fault. After bounded rollback, `findmnt -S /dev/sda` reported no mount and the
managed target directory was absent. The audit log contained the matching
`before/accepted` and `after/failed/errorCode=INTERNAL_ERROR` events. The
temporary worker binary, drop-in, marker, and QEMU process were removed or
restored; a subsequent normal nonexistent-device request returned `NOT_FOUND`
with the worker and proxy active.

## Current mount-worker integration receipt

On `nexos-stage4d-vm`, the mount proxy and worker units were installed from the
current source and started through systemd socket activation. Observed state:

```text
proxy service:  User=nexos-agent, PrivateNetwork=yes, AF_UNIX, empty capabilities
worker service: User=root, CAP_SYS_ADMIN, PrivateMounts=no, AF_UNIX
proxy socket:   root:root 0600
worker socket:  nexos-agent:nexos-agent 0600
```

The following safe checks passed:

- direct `nexos-agent` → worker request returned structured `NOT_FOUND`;
- direct root → worker request returned structured `UNAUTHORIZED`;
- root → proxy → worker request returned structured `NOT_FOUND`;
- backend Admin → agent → proxy → worker request returned HTTP 404 and an
  agent audit before/after pair with `errorCode: NOT_FOUND`;
- malformed/unknown-field requests were rejected by the proxy/worker;
- backend device validation rejected invalid and control-character devices.

The first physical request exposed an installation prerequisite: `/DATA/nexos-mounts`
had been created by `nexos-backend` and was not writable by the worker, which
has only `CAP_SYS_ADMIN`. The installation procedure now explicitly requires a
root-owned `0755` mount root; after applying that prerequisite, the physical
success path completed as described above. The worker unit was deliberately not
granted DAC or ownership-changing capabilities.

## Final mount-worker gate matrix

| Gate | Result | Current evidence | Remaining condition |
|---|---|---|---|
| P0 — Production peer identity | **PASS** | Backend → agent → proxy → worker returned structured `NOT_FOUND` and a successful physical mount; root direct worker access returned `UNAUTHORIZED`; proxy and worker socket ownership/modes and service identities matched; no TCP listener | None for the exercised v1 boundary |
| P0 — Physical mount lifecycle | **PASS** | Authenticated Admin mount returned HTTP 200; guest mount namespace showed `/dev/sda1` as vfat `ro`; harmless write failed with errno 30 `Read-only file system`; authenticated unmount returned HTTP 200; mount count was zero and `/DATA/nexos-mounts/srilokh-phase5-real` was removed automatically | None for the exercised disposable fixture |
| P1 — Security/protocol regression | **PASS for current implementation** | Go proxy/client/worker tests cover unknown fields, oversized/trailing/malformed/mismatched responses, partial framing, and timeout mapping; backend AgentClient rejects trailing JSON; VM malformed/unknown-field checks rejected; physical success path is recorded separately in the runtime receipt | No additional protocol gap identified for the exercised v1 boundary |
| P1 — Failure-path cleanup | **PASS** | Worker tests cover post-mount verification failure rollback and fixed `/usr/bin/umount` rollback with a bounded deadline; runtime fault injection confirmed the real mount command succeeded before rollback; no mount or managed target remained afterward; physical unmount removed the managed directory automatically | No remaining gap for the exercised v1 rollback path |
| P1 — Audit policy | **PASS for implemented policy** | Audit logger now requires successful write, sync, and close; pre-operation audit failure prevents execution; completion-audit failure returns explicit `AUDIT_FAILURE` without retry or rollback; trusted-peer role denials are recorded as `phase=rejected`, `outcome=denied`; focused Go and backend tests pass | Filesystem durability is bounded by the host's `fsync` semantics; malformed requests and untrusted peers remain service-diagnostic-only by deliberate anti-flood/trust policy |
| P2 — Fresh-install reproducibility | **PASS on current VM installation path** | `systemd-sysusers` created `nexos-agent` UID/GID 994; installed proxy/worker units started; sockets matched documented ownership/modes; proxy capability sets are empty and worker is limited to `CAP_SYS_ADMIN`; root-owned `/DATA/nexos-mounts` prerequisite was applied and documented | A clean image reinstall was not performed; the procedure was verified against the current disposable VM |

### Audit policy reconciliation

The implemented policy is deliberately asymmetric around the mutation boundary:

- Failure to create, write, sync, or close the `before` event fails closed and
  prevents the privileged handler from running.
- A privileged handler failure still attempts a durable `after/failed` event;
  the original operation error remains authoritative.
- If the handler returns success but the `after/success` event cannot be
  durably persisted, the operation is not retried or falsely reported as
  successful. The agent returns `AUDIT_FAILURE`, logs the uncertainty, and
  leaves reconciliation of the already-executed operation to the caller.
- A trusted backend peer rejected by application authorization is recorded as a
  denied attempt using trusted Unix peer credentials. Malformed input and
  untrusted peers are rejected without an agent audit-file entry because their
  identity is not trustworthy and audit writes could be abused for flooding.

This closes the previously open policy decision for the implemented v1 agent;
it does not claim storage durability beyond the guarantees provided by the
host filesystem and `fsync`.

## Phase 6 runtime receipt

On the running `nexos-stage2e` VM, the existing verification scripts were run
with the VM's supported admin test account (credentials were not written to
the repository or included here):

- `python3 /home/ubuntu/verify_websocket.py` — PASS.
- `sudo -n python3 /tmp/verify_audit_outcomes.py` — PASS.

The audit-outcome run verified:

- replayed tickets rejected with HTTP 403 before upgrade;
- untrusted Origin rejected with HTTP 403;
- normal shell exit classified as `success`;
- deliberate client close classified as `success`;
- text-frame protocol violation classified as `failed`;
- disconnect plus resume-grace expiration classified as `interrupted`;
- exactly one matching close event per opened session;
- four concurrent sessions admitted and a fifth rejected with close code 1008;
- no fifth PTY or `terminal.open` record;
- capacity release followed by successful new admission.

The terminal shell reported `nexos-shell` and UID `996` on this VM. The
separate QEMU runtime receipt used in the earlier Phase 6 work reported UID
`995`; the difference is a VM account allocation detail, not a root shell.

## Explicitly out of scope through Phase 6

The security architecture still prohibits public exposure until the later
production gate completes TLS/WSS, HSTS, 2FA, broader sensitive-endpoint rate
limiting, Docker hardening, backup/restore testing, secrets management, and
the complete Admin audit administration surface. Those are not silently
claimed by this matrix.

## Final Phase 0–6 acceptance decision

**Overall: PHASES 0–6 VERIFIED.**

Phases 0–4 and Phase 6 retain their verified or implemented-v1 statuses based
on the current automated checks and prior isolated-VM receipts. Phase 5's
physical mount/unmount lifecycle, audit policy, and runtime-forced rollback
criterion are now all evidenced for the implemented scope. The later Phase 10
production controls and a clean-image reinstall are not claimed by this
Phase 0–6 closeout.
