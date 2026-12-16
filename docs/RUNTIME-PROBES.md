# Hardware probes — Phase 2/3 feasibility evidence (S24+, Exynos 2400)

Status: first probes run 2026-12-16 from the guest shell (Python/ctypes,
syscall-level). Read the context caveat before quoting any result.

## Context and caveat (load-bearing)

The probe processes are descendants of the launcher's terminal process:
same app UID, inherited zygote seccomp filter (`Seccomp: 2` confirmed
below), but their syscalls are **mediated by PRoot**, which translates
path-bearing syscalls and does not implement every syscall (notably
`execveat` empty-path and memfd seals). Therefore:

- Results about the *host kernel and filters* (page size, HWCAP,
  seccomp inheritance, `MFD_EXEC` availability, clone3 not being
  SIGSYS-trapped) are meaningful.
- Results about PRoot-unimplemented operations (`execveat` → ENOSYS,
  `F_ADD_SEALS` → EPERM, guest-requested `PTRACE_SYSEMU` → EOPNOTSUPP)
  are **PRoot artifacts, not host verdicts**. In particular gate G-P1
  (sealed-memfd exec of a UML stub from the Android side) is **not
  settled** by these probes: an in-app native probe (no PRoot in the
  path) is required — planned as the first diagnostic of the isolated
  Phase-3 prototype app, using the `LinuxEngine` surface from Phase 1.

## Measured [M]

| Probe | Result |
|---|---|
| `AT_PAGESZ` | 4096 |
| `AT_HWCAP` | `0xefffffff` — SVE present, **PACA and PACB present** (Armv9 pointer authentication exposed to this process) |
| `AT_HWCAP2` | `0x801af3ff` |
| `/proc/self/status` | `Seccomp: 2` (filter active, inherited), `NoNewPrivs: 1`, `CapEff: 0` |
| `memfd_create` plain | OK |
| `memfd_create(MFD_EXEC=0x10)` | `EINVAL` — **host kernel 6.1 has no `MFD_EXEC`** (added in 6.3) [M] |
| `mmap(PROT_EXEC)` on plain memfd | OK in this (PRoot-mediated) context |
| `F_ADD_SEALS` (WRITE / WRITE+SHRINK+GROW) | `EPERM` under PRoot — inconclusive natively |
| `execveat(fd, "", AT_EMPTY_PATH)` on memfd copy of `/bin/true` | `ENOSYS` under PRoot — inconclusive natively |
| `clone3` (zeroed args, 88 bytes) | Not SIGSYS-trapped: returned a pid / `EINVAL` in the two children — the inherited filter does not kill on clone3 entry in this context |
| `ptrace(PTRACE_ATTACH)` to own child | OK |
| `ptrace(PTRACE_SYSEMU)` on own child | `EOPNOTSUPP` under PRoot — inconclusive natively (host 6.1 ≥ 5.3 has the feature; SELinux permission for our domain remains to probe in-app) |

## What this decides today

1. **Guest page size 4K** for the first UML build (host is 4K; userland alignment matches) — confirmed, no change.
2. **PAC is live on this device** → the upstream Armv9 PAC-in-stub bug
   class is relevant here; the UML branch contains the fix [V], and the
   Phase-3 gate images must run on-device (not assumed from x86 CI).
3. **SVE is exposed** — guest HWCAP will show it; no action needed, but
   recorded for the config phase.
4. **`MFD_EXEC` cannot be used on this host kernel** → if sealed-memfd
   exec works at all natively it will be the pre-6.3 flavour (seals
   without the exec flag) or not at all; the split-APK channel remains
   the fallback in `RUNTIME-PACKAGING.md`. G-P1 stays open until the
   in-app probe.
5. **Seccomp inheritance is real but not clone3-hostile** in this
   context — encouraging for both UML (needs clone/fork heavily) and
   Wasmtime threading, still to be re-probed natively in-app.

## Unkernel concrete boots on this device (2026-12-16, Node 26 host in guest)

Context: the unkernel CLI (npm, Node 26.15 inside the PRoot guest —
guest CPU time is kwemu-emulated, host process inherits our app domain
but adds PRoot mediation). This proves the kernel + Debian + Debup
stack runs on this hardware; it does **not** prove the Wasmtime/
Android-app context, which remains the Phase-2 prototype gate.

- Base shell: kernel reached `/init` at guest-time 0.047 s, prompt
  `base ~ #`, `uname -a` → `Linux unkernel 7.3.8+ … aarch64`,
  clean `poweroff` (host exit code 0).
- Debian 13 image (78 MB erofs, first boot incl. download 33 s wall):
  `Welcome to Debian GNU/Linux 13 (trixie)`, shell as user `user`,
  `cat /etc/debian_version` → `13.7`, `dpkg --print-architecture` →
  `arm64`, clean halt code 0.
- Debup install inside that guest: `debup_5.0.0~exp5_all.deb` mounted
  over 9p from `/sdcard/Download`, `dpkg -i` unpacked but left
  unconfigured (image lacks `jq`); `apt-get update` took 63 s
  wall under emulation; `apt-get -f install -y` then fetched
  libonig5/libjq1/jq (411 kB in 31 s ≈13 kB/s through the Node-side
  direct network backend inside PRoot — a Node/PRoot-path number,
  not a Wasmtime-on-Android number) and configured debup
  (`FIX_RC=0`).
- `dbp --json stats` in the Unkernel guest →
  `apt_packages:155, github_tracked:{count:1,names:["debup"]},
  catalog:{entries:591}, network_ok:true, complete:true`
  (anonymous quota 60/60 — the guest has no token, by design).
- Persistence: the data disk (ext4 labelled `kwdata`) mounts r/w on
  the next boot with the overlay changes (apt lists, installed jq,
  configured debup) intact; shutdown re-mounts it cleanly read-only.

## UML ARM64 concrete attempt (2026-12-16)

- **Build: success in CI.** Pinned `zalexdev/linux-um-arm64` commit
  `32e5e10b81d8882bdaf77b71e4106a941840c750` built via
  `.github/workflows/uml-prototype.yml` (`ARCH=um SUBARCH=arm64 LLVM=1`,
  glibc variant): `linux` ELF aarch64, 74 MB with debug info,
  SHA-256 `c7e786f0fba9b272de8f4f3d5fbd5916b55ff251ebd95a65406f9a24eaa0e8c9`.
  Two CI dependency fixes were needed on the way (arm64 cross glibc
  headers, `llvm-ar`). The author's bionic `harness/build-bionic.sh`
  is not present in the pushed tree, so the bionic variant still needs
  its build recipe reconstructed in the Phase-3 prototype.
- **Boot in the guest: kernel reaches userspace launch, then
  `ENOMEM`.** `./linux mem=256M rootfstype=hostfs rootflags=/ rw
  init=/bin/sh` (and variants `seccomp=off`, `mem=64M`,
  `init=/bin/true`) boots the 7.2.0-rc4 UML kernel on this device —
  HWCAP masking logged, consoles up, `VFS: Mounted root (hostfs)` —
  then panics: `Requested init /bin/sh failed (error -12)` in every
  variant tried. Under PRoot mediation the stub/guest-process creation
  cannot complete; this is a **nested-context artifact until proven
  otherwise**, not a host verdict: the same binary in-app (no PRoot
  above it) is the Phase-3 gate, exactly like G-P1. No guest userspace
  command has run under UML on this device yet; benchmark columns stay
  `NOT MEASURED`.
- **ENOMEM root cause identified in the boot log**: `start_userspace :
  could not exec the stub. The host refuses to execute it from a
  memfd; pass stub_exe=<path>…`. The CI artifact initially uploaded
  only `linux`, not the separate `stub_exe` binary the kernel re-execs
  per guest mm; with no file stub available UML fell back to executing
  the embedded stub from a memfd, which PRoot refuses (its `execveat`
  returns ENOSYS — cf. the memfd probe above) and the failure surfaces
  as the guest's `-ENOMEM` init panic (the upstream `skas/Makefile`
  comment describes exactly this surfacing). Fix in progress: the
  workflow now uploads `stub_exe` beside `linux` for a `stub_exe=`
  boot, and adds a bionic/NDK job (`CONFIG_LD_SCRIPT_STATIC`, NDK
  clang target — bionic detection and symbol renaming are automatic
  via `arch/arm64/Makefile.um`/`bionic-syms.redef`).
- Next concrete step: isolated prototype app (own storage, no PRoot
  rootfs reuse) running the bionic build natively; gate images from
  upstream's harness adapted to marker-verdict boots.

## Bionic build succeeded; in-app probe APK ready (2026-12-16)

- **Bionic kernel verified genuine**: CI artifact `linux` is
  `EXEC` (non-PIE, fixed 0x60000000 link), interpreter
  `/system/bin/linker64`, `for Android 30, built by NDK r27`,
  `NEEDED libc.so/libdl.so`, SHA-256
  `22fc81a92058df54c371cbb1be2adea65e745f2f8a5cd9de536d02b19dfa4f78`.
  Recipe fixes vs the glibc-masquerading first attempts: explicit
  `CLANG_TARGET_FLAGS_arm64=aarch64-linux-android30` (the build
  system otherwise forces the glibc triple over the NDK compiler and
  disables its own `__ANDROID__` detection), API 30 for
  `memfd_create`/`statx`, a clang wrapper that adds `-no-pie` only
  when linking, and `-z norelro`.
- **Probe APK** (`.github/workflows/uml-probe-apk.yml`): debug DebAI
  build with the bionic kernel + stub in `nativeLibraryDir`
  (`libuml.so`/`libumlstub.so` — the sanctioned exec location) and a
  minimal independent busybox ext4 rootfs in assets; Settings gains a
  debug-only **UML probe** page that boots it and shows the guest
  console. First device boot result pending (maintainer installs and
  runs it; guest-context results above do not substitute).
- Guest-boot expectation in-app: stub execveat from `nativeLibraryDir`
  file (not memfd), UML-chosen ptrace/seccomp mode under the app's
  inherited zygote seccomp filter, `TMPDIR`/`HOME` pointed at the
  probe storage by the launcher page.

## Hardware validation — UML Bionic boots on Galaxy S24+ (2026-12-16)

First full in-app boot, from DebAI-Launcher's debug probe page
(no PRoot anywhere in the path), maintainer-reported and screenshot-
corroborated:

- Static bionic kernel + file stub from `nativeLibraryDir`,
  `mem=256M`, independent busybox ext4 rootfs (16,777,216 bytes
  extracted to probe storage), `init=/bin/sh`, ptrace userspace mode.
- Kernel 7.2.0-rc4-g32e5e10b81d8 (pinned commit `32e5e10b…`),
  NDK r27 `aarch64-linux-android30` static build (recipe in
  `RUNTIME-PACKAGING.md` history: `STATIC_LINK` + `LD_SCRIPT_STATIC`,
  wrapper `-no-pie` at link only, `-z norelro`, explicit Android
  target triple overriding the build system's glibc default).
- Guest reached: ext4 mount on `/dev/ubda` read-write, devtmpfs,
  pivot to the new root, `/bin/sh` as init, BusyBox 1.37.0 shell,
  `UML_BOOT_OK_MARKER` echoed, `uname` → `Linux 7.2.0-rc4-g32e5e10b81d8
  aarch64`, `id` → uid=0/gid=0 in guest, `poweroff -f`, clean halt,
  probe `EXIT=0`.
- The hang seen with probe v1 (log stopping after the serial/mconsole
  consoles) is fixed in v2 by holding guest stdin open (no early EOF
  on the console fd) plus a real timeout/stop path; with
  `initcall_debug` the same boot completes, so the early-EOF console
  input path is the identified root cause of that hang.

This is the stable UML reference configuration. Debian 13 guest,
networking, APT/Debup-in-guest, persistence across boots, PTY
terminal, benchmarks vs PRoot, SMP study and host RSS measurement
follow from here; Zen/BKernel variants only after this reference
stays green. PRoot remains the default engine throughout.

## Probe rootfs selection and image import (2026-12-16)

The probe page gains two explicit rootfs choices, plus import of an
ext4 image through the Android file picker (the launcher's picker,
which reaches the phone's storage):

- `BusyBox minimal`: uses the embedded busybox ext4 rootfs asset.
- `Debian 13 ARM64`: uses the Debian 13 arm64 ext4 rootfs asset when
  the build ships it; otherwise the picker import offers the image
  (e.g. `/sdcard/Download/debian13-uml-arm64.ext4`, sha256
  `a04ef1664c67264bf07c57c1153ca874a2c0ea18ab76d17c94af4dfe335226fd`)
  and stores it as `debian13.ext4` in probe storage.
- No choice: auto (Debian 13 asset if present, else busybox).

The bionic static kernel and stub are unchanged; the guest console
commands already ask for `uname -a`, `id`, `cat /etc/os-release`
and `poweroff -f`, so a Debian 13 boot is confirmed by its
`/etc/os-release` and the UML kernel version in `uname -a`.

The same page also gains download and update controls for the
Debian 13 arm64 rootfs, fetched from the `rootfs-v1.0.0` GitHub
release (asset `debian-trixie-arm64.ext4`, sha256 in
`debian-trixie-arm64.ext4.sha256`):

- `Download Debian 13 ARM64` downloads the image into probe
  storage as `debian13.ext4`, after checking free space and
  verifying the SHA-256; the log reports each progress step.
- `Start Debian` appears once the image is installed and boots
  the guest with the Debian 13 rootfs.
- `Check for rootfs update` compares the installed image's
  SHA-256 with the release's.
- An existing image is never overwritten by a download.

## Not attempted from the guest (and why)

- **Building UML**: no C compiler exists in the guest userland, and a
  kernel build is a cross-compile job for CI/dev machines (upstream:
  x86_64 host + clang → aarch64 UML [V]), not a guest task. Deferred to
  the Phase-3 isolated prototype with its own CI-built binary.
- **Running Wasmtime/Unkernel in the guest**: that would test a glibc
  guest context, not the Android app domain (Bionic, W^X, isolated
  process). Deferred to the Phase-2 isolated prototype app; upstream
  and wlinux evidence stands until then.
- **Boot labelling**: no engine binary has been booted on this device
  yet. Claims in `BENCHMARKS.md` remain `NOT MEASURED` for both
  candidates.

## Phase 1 status (same branch)

`LinuxEngine` interface introduced (`linux/LinuxEngine.kt`):
`prepare`, `process`, `ptyCommand`, `guestFile`, `guestPath`,
`hostFile`, `stop`, `killAll`, plus `id`, `capabilities` and
`rootfsDir`. PRoot implements it unchanged in behaviour (capabilities:
native guest code, no guest kernel, no init system, Wayland via socket
fd, no engine memory cap, pty resize supported, no module loading);
`Runtime.engine` exposes it. Existing consumers still take the concrete
`Proot` type — migration per consumer happens with each prototype, not
in a flag-day refactor.
