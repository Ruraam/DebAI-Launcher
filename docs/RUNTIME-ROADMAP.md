# Runtime roadmap — embedded kernel without PRoot

## Final target and Backend17

UML will fully replace PRoot. Each user-facing PRoot feature must work
with an equivalent experience under UML. Keep PRoot as the temporary
default and explicit recovery choice through parity and verified data
migration. Remove PRoot permanently, including its binaries and build
steps, only after those gates pass. Never switch guests implicitly after
a failed request.

[Backend16 at 37d70e9b](BACKEND16.md) is the device reference for the
owner’s reported tests. [Backend17](BACKEND17.md) extends the common
runtime, Linux settings and package center. [Backend17-fix](BACKEND17-FIX.md)
addresses stalled reads and backend-specific updates. Validate the installed UI and
transaction recovery before expanding scope. Future work covers signed
guest distribution, mise and agent compatibility, services, files and
Time Machine, clipboard, Wayland, audio, GPU and final migration. Track
each gate in the [parity matrix](PARITY-MATRIX.md).

## Backend18 and future performance work

[Backend18](BACKEND18.md) connects the existing agent catalogue to UML.
Keep authentication, terminal operation and successful requests as separate
acceptance gates. A later ARM64 SMP audit should compare guest topology
with Android scheduling, per-process affinity, PSS without double counting,
throughput, interactive latency and thermal behaviour on identical workloads.
The observed single logical guest CPU does not establish host CPU pinning.
No kernel changes in Backend18.

## Backend19 inputs

The UML kernel this runtime boots is built without `CONFIG_USER_NS`,
`CONFIG_PID_NS`, `CONFIG_FUSE_FS`, `CONFIG_OVERLAY_FS` and
`CONFIG_SQUASHFS`. Backend18 only records the observation: enabling any of
them is a kernel change for a later milestone, decided separately.

The owner reports EINVAL for user and PID unshare on the S24+. Mount,
network, IPC, UTS and cgroup namespace probes succeeded individually.
A real Bubblewrap launch with `--unshare-all` failed despite a positive
ULPM doctor result. Track the false positive in ULPM and require an
actual sandbox launch for acceptance.

Backend19 planning only

- Audit the effective ARM64 UML config and upstream support for user and
  PID namespaces, FUSE, OverlayFS and SquashFS. Check gzip, XZ, LZ4, LZO
  and Zstandard against real images. Verify mounts, copy-up and cleanup.
- Compare SMP support with the observed one logical guest CPU and ten
  visible under PRoot on Exynos 2400. Measure CPU time, wall time,
  guest memory, Android PSS and thermal limits under identical workloads.
- Retest Bubblewrap and ULPM with isolation checks. Record requirements
  for future graphical sessions, including display sockets, input,
  shared memory and compositor latency.

## Earlier milestones and outstanding work

1. Audit numeric UIDs and GIDs, modes, special bits, symlinks, hard links,
   ACLs, extended attributes and capabilities across image creation, import,
   growth and reboot. Trace the `/var/cache/man` ownership issue. Record the
   witness file and its checksum before checking persistence.
2. Keep the official `e2fsprogs` package in the Debian recipe. Backend14
   already lists it in `scripts/build-debian-rootfs.sh`. Verify its presence
   in fresh images and automate prerequisite installation through APT on
   existing guests before offline growth. Leave the disk intact if unavailable.
3. Start one shared UML runtime on demand and coordinate concurrent requests.
4. Integrate progressively with Omalauncher’s existing Linux manager,
   installation, session, command, storage and lifecycle interfaces.
5. Maintain independent guest packages through signed APT distribution and
   Debup, with compatibility checks, downgrade protection and rollback.
6. Prepare backend compatibility with mise and the existing AI agents.
   Preserve their implementations, configurations and authentication.

**Implementation update, 2026-12-16.** [UML integration audit](UML-INTEGRATION.md)
records the shipped storage readers, current engine call sites and migration
gates. The initial plans below describe earlier proposals. PRoot serves
normal sessions while the experimental UML probe remains independent.
The S24+ maintainer confirmed native Debian boot and persistence.


Branch: `feat/linux-runtime-experimental` (documentation only at Phase 0;
branched from the Debup 5.0 integration head while its final hardware
validation is still the user's). PRoot is the default engine throughout;
nothing here ships until its phase gate passes **on the reference
device (Galaxy S24+, Exynos 2400)**.

## Phases and exit gates

### Phase 0 — Audit (this document set)
Exit: candidate comparison, Android-constraint analysis, licence
inventory, benchmark protocol, PRoot baseline measured. **Done at audit
time; revalidate facts tagged [?] each phase.**

### Phase 1 — Common engine interface (after Debup 5.0 hardware validation)
Introduce `LinuxEngine` (see `RUNTIME-ARCHITECTURE.md`) with PRoot as the
sole implementation, behaviour unchanged; per-engine storage dirs;
capability struct. Gate: full existing test suite + CI green, PRoot
rootfs byte-identical operation (no migration), on-device smoke of
terminal/Apt/Debup/agents/Wayland unchanged.

### Phase 2 — Unkernel prototype (isolated)
Scratch host (new debug-only activity/process or a standalone test app —
**not** merged into the launcher UI): boot reference shell under
Wasmtime, then Debian 13 erofs. Checklist in `UNKERNEL-AUDIT.md`.
Gate: Debian + `dpkg` + Debup smoke with persistence + raw logs; boot
time and W1–W14 numbers recorded. Explicit non-goal: wlinux's UI/apps.

### Phase 3 — UML ARM64 prototype (isolated, independent of Phase 2)
NDK-bionic build; boot upstream gates from inside an app process
(SELinux domain = ours); probe `PTRACE_SYSEMU`, seccomp mode under the
zygote filter, stub exec path (`nativeLibraryDir` vs sealed memfd);
Debian 13 userland; passt-or-own networking; persistence; long-run
stability watch (vDSO clock, rss-counter BUG scan). Gate: same smoke
suite as Phase 2, plus zero unexplained `BUG:`/`WARNING:` in boot logs.

### Phase 4 — Comparative benchmarks
`BENCHMARKS.md` protocol, interleaved, in-app. Gate: published raw TSV +
manifests; a written recommendation naming the winning engine **per
workload class** (interactive shell, package ops, compilation, agents),
including where PRoot still wins. No engine advances on upstream numbers.

### Phase 5 — Kernel/runtime optimisation
Apply `KERNEL-CONFIG.md` backlog one change at a time, re-running the
affected workloads. Mine BKernel experience only where it maps to a
measured bottleneck (config fragments, build flags); a PC config is
never imported wholesale. Custom runtime code only if a specific
measured limit of the chosen base justifies it.

### Phase 6 — Progressive integration and packaging
Conserve everything (compositor, OWL, Android Time, widgets, terminal,
Debup centre, TimeMachine). Experimental engine = opt-in download
(hash-pinned, licence-complete per `RUNTIME-LICENSES.md`), off by
default, own storage/lifecycle, PRoot fallback on any boot-gate failure.
Debup remains the common manager across engines.
Packaging track (`RUNTIME-PACKAGING.md`, gates G-P1..G-P3 probed in
Phases 2/3): engines ship as independent `.deb` payloads via GitHub
Releases + the APT repository, split into data-class (fully
.deb-updatable) and executable-class (sealed-memfd or split-APK)
components; an Android-side maintainer stages, verifies (signed
manifests), trial-boots and atomically flips versions with automatic
rollback — **repairable with a dead guest, no APK rebuild**. The Centre
gains a "Moteur Linux" section (active/staged/previous, activate,
restore, reinstall); Debup (guest bash) only reports staged payloads,
never activates host components. Compatibility host-ABI × engine ×
kernel × image is enforced at activation from the signed manifest.

### Phase 7 — Graphics transport
In order: (1) Wayland socket forwarding into the guest (UML: same trick
as PRoot, socket in a shared dir; Unkernel: wland-style relay to our
compositor) — audit fd passing/shm/input/audio per transport;
(2) only then GPU questions: virgl/Vulkan paths upstream are
browser-WebGL/WebGPU-shaped and do not transfer to Android EGL/Vulkan
by assumption; Ruraam-Xclipse reuse is evaluated against measured
transport costs, with DMA-BUF treated as **[?]** until a descriptor
crosses the boundary in a prototype.

### Phase 8 — Eventual PRoot replacement (only gate that can retire PRoot)
All must pass on the reference device with the shipping user flows:
Debian 13, APT/dpkg, Debup (search/install/upgrade/undo via the centre),
AI agents (OpenCode/Codex smoke), Wayland apps on our compositor,
isolation review (`RUNTIME-SECURITY.md` rules implemented), performance
≥ PRoot on the Phase-4 weighted workloads (or a documented, accepted
trade), persistence across reboots/kills, **tested reversible migration**
(export PRoot rootfs → import into new engine → rollback path exercised),
compatibility Android 10+ preserved (engine is additive; older devices
simply stay on PRoot). PRoot removal is a separate, later decision with
its own release notes; until then PRoot remains installed and default.

## Decision tree

```
Phase 2/3 probes on Exynos 2400
├─ UML interception+stub works in-app ──► native-speed favourite;
│    focus Phase 4/5 there; Unkernel = isolation fallback research
├─ UML blocked, Unkernel boots Debian ──► Wasmtime path; invest in
│    kwemu-JIT/cache tuning and accept CPU ceiling where measured OK
├─ Both work ──► Phase 4 decides per workload; possibly hybrid
└─ Both blocked ──► stop, keep PRoot, publish findings; revisit on
     Android/OS updates (AVF watch item)
```

## Risks register

| Risk | Phase | Mitigation |
|---|---|---|
| Samsung SELinux/seccomp blocks stub exec or memfd-exec | 3 | two upstream paths + nativeLibraryDir; probe first, cheap |
| `PTRACE_SYSEMU` absent for our domain | 3 | cancellation+substitution fallbacks exist upstream; force-test both |
| kwemu CPU ceiling makes agents unusable | 2/4 | measure W12/W13 early; JIT tier + SIMD caps check |
| Young upstream (Unkernel) / single-author branch (UML) stalls | all | pin versions; GPL allows vendoring the tree; keep patches minimal & `format-patch`-ready |
| Guest clock wrap (UML vDSO) | 3/5 | long-run soak in gate; config check |
| Thermal throttling skews comparisons | 4 | interleaving + validator + manifests |
| Engine size bloats distribution | 6 | opt-in download, hash-pinned; never in default APK |
| Secret leakage into experimental guests | 2–6 | fresh storage, no token copying (hard rule, `RUNTIME-SECURITY.md`) |
