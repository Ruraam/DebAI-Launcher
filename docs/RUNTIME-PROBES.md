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

## Debian 13 probe handoff (2026-12-16)

The maintainer subsequently confirmed a native Debian 13 ARM64 boot
and persistence across boots on the S24+. This is a hardware report.
The raw Debian logs, precise APK hash and individual marker results
were not supplied with the confirmation. The checklist below remains
the regression procedure. See [the integration audit](UML-INTEGRATION.md)
for the independent PTY, TCP and package gates. The probe keeps the Bionic kernel, stub, command
line, open stdin and separate Android-private disks. Select Debian
explicitly. There is no fallback to BusyBox and no download on APK update.

### Inputs checked

- The disk inside the CI artifact `uml-debian-rootfs` from run 49775143807
  matches both `/sdcard/Download/debian13-uml-arm64.ext4` and the copy in
  `/root/work/debian13-image`. SHA-256
  `a04ef1664c67264bf07c57c1153ca874a2c0ea18ab76d17c94af4dfe335226fd`.
  This minimal disk lacks ps and the full Perl thread modules.
- The other 768 MiB disk in `/tmp/opencode/release-assets` hashes to
  `31d09a845b108488e7d46e051cf4ecf6d68b52004df3076dde66a7d2f513c80d`.
  Both pass read-only e2fsck. The stable rootfs-v1.0.0 release contained
  the latter checksum file alone for ext4. It was left untouched.
- The experimental v1 disk uses the pinned rootfs-v1.0.0 tarball
  `ecf853df42d6bea4bd7ee727b942d56729a76c8e6dcc7a67cf291f897f26ebd9`.
  The staging extraction omits device nodes (devtmpfs), SSH host keys,
  policy-rc.d and both APT root overrides. Two Perl hardlink inodes
  inherited an Android owner during extraction under PRoot. Their UID
  and GID were restored to the archive's 0:0 on a separate copy before
  checking all allocated owners and running e2fsck -fn.
- v1 gzip, 249887740 bytes, SHA-256
  `4225de8d2351bb69a1f1dc51c007bee0d19a3b4bf6b41a7244cdbe185ee39c4b`.
  Raw ext4, 1073741824 bytes, SHA-256
  `3fc867da06fad98a50c7ff9d9a4cb10f6d1a591488b63e65e55c1a88350c23ed`.
  Decompression reproduced the raw digest. OpenSSL verified the signature.

### Device acceptance

1. Open Settings → UML probe → Debian 13 ARM64. Use Download on a fresh
   probe. Cancel partway and press Download again. Check the logged
   installed SHA-256 against the raw digest above. Manual import is a
   separate trust decision for known local ext4 images. It checks the
   superblock and logs the digest. Existing probe disks block both paths.
2. Start Debian. Check actual output lines, ignoring echoed shell input.
   Require `UML_BOOT_OK_MARKER`, the UML uname, uid 0, Debian 13, Bash,
   glibc, ps output including PID 1, `UML_SIGNAL_OK`, `UML_FORK_EXEC_OK`,
   `UML_THREADS_OK`, `UML_RW_OK`, `UML_READ_ONLY` and `EXIT=0`.
   Debian lacks poweroff. The probe syncs, remounts / read-only and
   requests poweroff through the guest ARM64 reboot syscall via Perl.
   Timeout or forced termination fails the test.
3. Start the same disk again without importing. Require the previous
   results plus `UML_PERSIST_OK` before the new write. Share the log
   file for both boots. Inspect kernel warnings and BUG lines.
4. Only after this gate proceed to networking and APT. The disk is the
   bootstrap stage. Launcher-managed Debup, agents and integration steps
   still need guest validation. Never copy credentials from PRoot.

## Not attempted from the guest (and why)

- **Building UML**: no C compiler exists in the guest userland, and a
  kernel build is a cross-compile job for CI/dev machines (upstream:
  x86_64 host + clang → aarch64 UML [V]), not a guest task. Deferred to
  the Phase-3 isolated prototype with its own CI-built binary.
- **Running Wasmtime/Unkernel in the guest**: that would test a glibc
  guest context, not the Android app domain (Bionic, W^X, isolated
  process). Deferred to the Phase-2 isolated prototype app; upstream
  and wlinux evidence stands until then.
- **Boot labelling**: BusyBox has a detailed native boot record. The maintainer later confirmed Debian boot and persistence. Claims in `BENCHMARKS.md` remain `NOT MEASURED` for both
  candidates.

## Phase 1 status (same branch)

`LinuxEngine` interface introduced (`linux/LinuxEngine.kt`):
`prepare`, `process`, `ptyCommand`, `guestFile`, `guestPath`,
`hostFile`, `stop`, `killAll`, plus `id`, `capabilities` and
`rootfsDir`. PRoot implements it unchanged in behaviour (capabilities:
native guest code, no guest kernel, no init system, Wayland via socket
fd, no engine memory cap, pty resize supported, no module loading);
`Runtime.engine` exposes it. The [integration audit](UML-INTEGRATION.md) tracks which consumers now take LinuxEngine and which still require Proot.

## Distribution checks, 2026-12-16

GitHub Actions run 49797072962 passed on ARM64. Artifact 16998713313
had ZIP SHA-256 `d9cb63605d1251ccb4f563d5f50cec10577bd8c0623542e7c75317a5759a37f0`.
Its package manifest matched the pinned archive's 315 packages byte for
byte. Its raw disk digest was
`c844937a3d703701c71635de5ce6cc41d01d9b56b6a92a3cbafe0e90411b3b37`,
distinct from the distributed v1. Both disks passed e2fsck -fn.
The public uml-rootfs-v1 release returned HTTP 206 for bytes 0–1048575
and 1048576–249887739. Curl resume reproduced both v1 digests above and
the downloaded manifest verified with the pinned public key. These
checks cover the release endpoint. The separate hardware report above covers Debian boot and persistence.

## S24+ installation failure on cefc8217

After manifest verification the maintainer observed AccessDeniedException
with `debian13.ext4 -> debian13.install`. This was the argument order of
`Files.createLink(newLink, existingFile)`. The verified disk output was
already synced and closed. No rename had been attempted. The trace alone
does not identify the specific Android policy or ownership. The old
failure path could leave a version file and a complete compressed .part
while deleting the temporary raw file.

On update open the probe and share its log before any manual cleanup.
Check the recorded UID/GID, mode, device, inode, link count, size, open
descriptors and guest state. If there is no installed disk, repeat the
download action. A complete v1 cache reports 249887740/249887740 archive
bytes. Verify the raw digest, the directory ATOMIC_MOVE and the installed
state. Repeat the two-boot test above. A subsequent APK update must
preserve the same installed disk, including the guest persistence marker.

## Shared installer and guest checks after 6fbedfd7

The focused JVM run exercised the shared transfer with the signed v1
release. It cancelled after 4,207,869 bytes, resumed the partial gzip,
verified the expected raw disk hash, passed read-only e2fsck and skipped
manifest lookup on reopen. A local shell check used a test media file in
place of ubdb and confirmed the dpkg-deb extraction and Debup help path.
The local APT simulation saw an already installed Debup 5.0.0. These
are harness checks. Only the S24+ probe can validate the actual block
device, devpts, loopback and package state in the UML guest.

For the next device run, first verify an ordinary Debian boot on the
existing disk with the new hostfs root and minimal host environment.
Then select the PTY, network, APT and Debup diagnostic. Save the complete
log through EXIT. Check anchored output lines against the
[diagnostic table](UML-INTEGRATION.md). Keep a PRoot smoke run separate
and include terminal exit, widget shell, drawer launch, package search,
Wayland clipboard and app restart. No system upgrade is required.

## Hardware validation at 6ddbe837 — full Debian diagnostic boot (2026-12-16)

Maintainer-reported from the complete `uml-probe (1).log` on the Galaxy
S24+ (Exynos 2400), APK built from commit
`6ddbe8374af8438fab990d7ac342cc12260118ce` (`feat/linux-runtime-experimental`):
`DebAI-Launcher-1.22.0-UML-Debian-exp-6ddbe837.apk` in Downloads,
SHA-256 `570848ae8eca4e5fd0cc3fff66dc304d05465eea5b639f27d349f42dc7ea3b5f`,
signer certificate SHA-256
`3a5ebf4cbaea6348b949fa317b4ff3fc91bdc05210d48f14e3af2f49d56b02f2`
(persistent debug key, verified with apksigner).

Confirmed on device, in one diagnostic boot of the downloaded disk:

- Debian 13.8 ARM64 boots directly in DebAI-Launcher with the static
  Bionic UML kernel `7.2.0-rc4-g32e5e10b81d8` — no PRoot, no KVM, no
  Android root. The boot uses the existing probe disk
  (`files/uml-probe/debian13/debian13.ext4`), recipe identical to the
  PRoot rootfs recipe.
- First-install path exercised on this build: 238 MiB-class compressed
  image downloaded from Android, ECDSA-signed manifest verified, both
  SHA-256 digests checked, interrupted download resumed, atomic
  directory-rename publication (the `Files.createLink()` refusal on
  `cefc8217` is fixed by the rename in `6fbedfd7` and did not recur),
  and the installed disk persisted across boots and APK updates.
- Anchored markers present in the log: `UML_BOOT_OK_MARKER`,
  `UML_SIGNAL_OK`, `UML_FORK_EXEC_OK`, `UML_THREADS_OK`,
  `UML_PERSIST_OK`, `UML_PTY_RESIZE_OK`, `UML_TCP_LOOPBACK_OK`,
  `UML_DPKG_AUDIT_OK`, `UML_APT_CHECK_OK`, `UML_DEBUP_5_HELP_OK`,
  `UML_DEBUP_APT_SIMULATION_OK`, `UML_DIAGNOSTICS_END`,
  `UML_READ_ONLY`, `EXIT=0`.
- `UML_NO_IPV4_DEFAULT_ROUTE` present, as expected: loopback TCP works
  in the guest, external networking does not exist yet. Debup 5.0 is
  validated in this scope only — offline tests and APT simulations on
  read-only guest media, no package transaction.
- Measured at boot: `mem=256M` configured, `HOST_RSS 67292 kB` (kernel
  process only, `/proc/<pid>/status` VmRSS), guest `MemTotal: 253440 kB`,
  `MemAvailable: 233936 kB`, one online guest CPU
  (`getconf _NPROCESSORS_ONLN` = 1). Kernel RSS is not the runtime
  total; a summed PSS reading across kernel and helper processes is
  added by the Generic-Net build and remains to be measured on device.
- Kernel configuration of this build is the Generic reference:
  `uml-build.config` SHA-256
  `a1a458e840651d837a5147b1bc534f97b3468f8d560d022cdce7197775e8540e`
  (umnet vector, virtio-uml, vsock, IPv6, SMP, modules, PID/user
  namespaces off; TUN/SLIP/SSL, INET, Unix98 PTYs and cgroups on and
  built in).
- Known defect carried forward: some early `printk` lines are missing
  from shared probe logs. The probe reader moves to raw chunked reads
  preserving partial lines and draining to EOF with the Generic-Net
  build; re-check on device that the first boot lines survive.

This closes the storage/boot/persistence gate for the Generic
reference. TCP loopback must not be read as Internet access: the next
gates are the Generic-Net network diagnostic (address, default route,
DNS, verified HTTPS, real `apt-get update`, one real package install,
Debup online search and install) under
[UML-INTEGRATION](UML-INTEGRATION.md).

## Generic-Net first hardware boot at e8381004 (2026-12-16)

Maintainer-reported from `uml-probe (2).log` (1592 lines) on the S24+,
APK from `e8381004`. Generic-Net boots on device, persistence works,
umnet/passt start, `vec0` exists and frames flow. Partial results:

- **IPv6 configured**: `UML_IPV6_ADDR_OK`, `UML_IPV6_ROUTE_OK`, NDP
  traffic (`received RS, sending RA`) on `vec0`. `UML_HTTPS6_FAILED`
  and `UML_DNS6_NO_SERVER` (the active Android network offered no IPv6
  DNS). Whether the RA route reaches the Internet is unproven — direct
  TCP probes now measure it separately from DNS.
- **IPv4 configuration failed in the guest script**:
  `usage: (port,iaddr) = sockaddr_in(sin_sv)` — Perl `sockaddr_in`
  called in list context through a subroutine argument list. Fixed
  with explicit `Socket::pack_sockaddr_in`; `ifreq` buffers raised to
  48 bytes and `rtentry` offsets (8/24/40/56, size 120 on ARM64)
  verified against the pinned headers. The standard path is now
  `iproute2` (`ip` commands), added to the shared recipe
  (`scripts/build-debian-rootfs.sh`, ≈6.4 MiB installed); the corrected
  Perl ioctl remains only as a transitional bootstrap for pre-iproute2
  disks so APT can install the package. Kernel and Generic-Net config
  unchanged by this fix.
- **False positive closed**: `UML_APT_UPDATE_OK` printed while every
  repository failed DNS. Reproduced locally: plain `apt-get update`
  exits 0 on repository failure, `-o APT::Update::Error-Mode=any`
  exits 100. Online checks are now gated on route+DNS+HTTPS readiness
  and report `*_SKIPPED` instead of running or claiming success.
- **DNS announced by Android was `198.18.53.53`** (benchmark range
  `198.18.0.0/15`, commonly a VPN/fake-IP resolver). No public resolver
  is substituted. Raw DNS probes (via passt forwarder and direct) plus
  a VPN-off A/B run will separate guest→passt→resolver reachability
  from TLS/APT state. Passt warnings about
  `/proc/sys/net/ipv4/ip_local_port_range` are benign (RFC 6335
  defaults kept; inbound forwarding is disabled) — see
  [UML-INTEGRATION](UML-INTEGRATION.md) for the isolation audit.
- **Debup 5.0 really installed in the UML guest**:
  `UML_DEBUP_INSTALL_OK` from the read-only media, with
  `dbp --json stats` reporting `apt_packages: 316`,
  `github_tracked: [debup]`, `catalog: 591`, `network_ok: false`
  (online search failed for the same DNS reason). Persistence of that
  install at the next boot is now asserted by `UML_DEBUP_PERSISTED_OK`
  (`dpkg-query -W debup` at online-script start).
- **Memory**: `HOST_RSS 67340 kB` (kernel only), `HOST_PSS umnet=500
  kernel=63946 total=64446 kB`, guest `MemTotal: 252832 kB`,
  `MemAvailable: 231632 kB`. The total omitted passt: passt's `argv[0]`
  is the literal `passt`, which the process classifier missed. It now
  classifies by first token (`passt`, `libumnet`, `libumlstub`,
  `libuml.so`) and sums stubs as well.
- **Logs**: `243 printk messages dropped` still present and console
  echo mixed commands into results. `initcall_debug` is removed from
  the probe kernel command line (boot no longer needs the trace), the
  reader now batches file appends per read chunk instead of opening
  the log per line, and the guest script disables console echo
  (`stty -echo`, empty prompt) so output lines stay anchored.

## Generic-Net network validation at 744ac779 (2026-12-16)

Maintainer-reported from the cumulative `uml-probe (4).log` (4056 lines,
several boots appended) on the S24+ with VPN and NextDNS re-enabled.
The last session confirms end-to-end Internet from Debian UML with no
PRoot, KVM or Android root: `UML_NET_V4_CONFIG_IP_OK` (iproute2 path,
not the Perl fallback — the previous boot's APT install converged the
disk), `UML_NET_V4_CONFIG_OK`, `UML_DNS_DIRECT_OK`,
`UML_IPV4_DIRECT_TCP_OK`, `UML_DNS_OK`, `UML_HTTPS_OK`,
`UML_NET_READY_OK`, `UML_APT_UPDATE_OK`,
`UML_APT_INSTALL_HELLO_OK`, `UML_IPROUTE2_OK`,
`UML_DEBUP_PERSISTED_OK`, `UML_DEBUP_INSTALL_OK`,
`UML_DEBUP_NETWORK_OK`, `UML_DEBUP_ONLINE_SEARCH_OK`,
`UML_PERSIST_OK`, `UML_READ_ONLY`, `EXIT=0`. Debup 5.0 stats:
`apt_packages: 324`, `github_tracked: [debup]`, `catalog: 591`,
quota `56/60`, `network_ok: true`, `complete: true`. Android DNS in
this configuration: `198.18.53.53`; the direct resolver path works, the
passt forwarder path is refused (`UML_DNS_VIA_PASST_FAILED` family) —
the static guest config queries the Android resolver directly, so
this is a known secondary issue, not a blocker. No public DNS is ever
substituted; only this VPN+NextDNS configuration is hardware-validated
so far, plain networks remain to be validated before PRoot retirement.

Measured: `HOST_RSS 57140 kB`, `HOST_PSS kernel=49462 umnet=500
total=49962 kB`, guest `MemAvailable: 231440 kB` at `mem=256M`. The
PSS total still omits passt and stubs: both run non-dumpable (passt
sets `PR_SET_DUMPABLE 0` in its postfork isolation; UML stubs exec
under ptrace), which makes their `smaps_rollup`/`status` unreadable to
the app even though the app is their parent. The probe now reports
such labels explicitly (`passt=unreadable`, `total-readable=…`)
instead of silently omitting them; a fully summed PSS is not
obtainable from another process in this configuration and is not
claimed. Remaining secondary items: IPv6 end-to-end (route marker was
a loose `/proc` grep — now requires the default route on `vec0`),
a Perl error inside one IPv6 diagnostic of an earlier appended
session, and cumulative-log readability (rotation added above
4 MiB; early `initcall_debug` sessions remain in old shared logs).

## Backend v0 failure at c67ceef3 and the staged/dedicated fix (2026-12-16)

Maintainer-reported from `uml-probe (5).log`: ordinary boot and network
diagnostics still pass on `c67ceef3` (same markers as `744ac779`,
Debup `network_ok: true`, quota 59/60), but the backend boot times out
with no `UML_BACKEND_HELLO_OK`: the supervisor heredoc is written to
the console before the guest shell is ready, the script body mixes
with kernel messages, `/bin/sh` starts with job control off, and the
probe dies on `TimeoutException` (`EXIT=1`). The exact byte-loss point
was not proven from that log alone, so the fix instruments every
stage instead of raising timeouts:

- The supervisor is no longer injected as a 6.5 KB heredoc. It ships
  as the Debian package `debai-uml-supervisor` (`scripts/build-uml-supervisor-deb.sh`,
  `guest/uml/supervisor.pl`, Depends: perl-base/bash/coreutils/util-linux),
  built into the shared recipe image via `dpkg --root` in
  `build-debian-rootfs.sh` for new installs, and delivered to existing
  disks on the validated secondary-media path (`ubd2r`, same pattern as
  the Debup media). Updates after that ride APT/Debup; no image rebuild
  for a supervisor update.
- Boot is staged and acknowledged per step:
  `UML_BACKEND_STAGE_SHELL_OK` (shell proven responsive by repeated
  ready probes), `_TTY_OK` (echo off, prompt empty, console printk
  level 0), `_NET_OK` (existing net script to `UML_NET_END`),
  `_SUPERVISOR_OK` (dpkg result explicit, failure prints the install
  log), then exec with no further console input.
- The protocol channel is now the dedicated serial line: the launcher
  derived from pinned `umnet.c` (`patches/uml/umnet-supervisor.patch`,
  thread-relayed) gives the guest `ssl0=fd:N` (`/dev/ttyS64`, minor
  start 64 verified in the pinned ssl driver) and exposes a Unix socket
  in the probe dir; Android connects with `LocalSocket`. Kernel
  messages stay on the console, frames never mix with them. The relay
  was smoke-tested locally with fake kernel/passt (bidirectional,
  including guest bytes sent before the client connects — those stay
  buffered in the socketpair instead of being read and dropped).
- `pack_sockaddr_in6` now receives `Socket::inet_pton` output (packed
  16-byte address), fixing the remaining Perl error in the IPv6 direct
  probe. Termination on failure is SIGTERM first (umnet reaps the
  kernel group), then SIGKILL. PSS sampling logs raw first cmdline
  tokens (`HOST_PSS_DEBUG`) and a late sample after the backend test;
  totals still must not be read as certain while passt/stubs are
  non-dumpable (see above).

## Backend v0.1 hardware result at 2513387b (2026-12-16)

Maintainer-reported from `uml-probe (6).log` (6104 cumulative lines):
ordinary boot, persistence, IPv4/DNS-direct/HTTPS, APT, Debup online
and clean `EXIT=0` in NET mode all still pass. The backend transport
and first stages now work on device (`UML_BACKEND_TRANSPORT_OK`,
`_STAGE_SHELL_OK`, `_STAGE_TTY_OK`, `_STAGE_NET_OK`) and fail at
`UML_BACKEND_STAGE_SUPERVISOR_FAILED` with `EXIT=143` (SIGTERM from
the old destroy-first path; graceful guest shutdown now runs first).

Root causes established for this round:

- **No `/proc` in BACKEND mode**: the staged bootstrap never mounted
  it (NET mode mounts it in `probeCommands`), so the TTY stage's
  `/proc/sys/kernel/printk` write failed — yet `STAGE_TTY_OK` was
  emitted because the stage line used `;` sequencing. Guest init is
  now one shared script (`umlGuestInitScript`: PATH, `/proc` gated by
  its marker, best-effort `/sys`, `/dev/pts`, `/run/user/0`, mounts
  dump) used by NET diagnostics and the backend INIT stage alike; the
  TTY stage is `&&`-gated and can fail honestly.
- **Supervisor deb install**: failure output was redirected to a file
  and only catted briefly, so the exact dpkg error is not in the
  report. The stage now lists `/dev/ubdc`, copies the exact deb size
  to a regular file, prints its SHA-256 (compared with the host-side
  `SUPERVISOR_DEB bytes=… sha256=…` line), and runs `dpkg -i`
  unredirected. Installing straight from the padded block device and
  the missing `/proc` were both plausible contributors; neither is
  claimed as the sole cause without the new log.
- **passt DNS relay**: resolved from upstream source. Modern passt
  rewrites flows only when the destination equals `dns_match` (a
  loopback shadow, `fwd.c`); queries to the gateway `10.0.2.2:53`
  have no listener and draw ICMP refused — by design there is no gw
  DNS proxy. The supported path is the advertised resolver itself
  (our DIRECT probe, which works), so the via-passt probe is removed
  and the static config stays direct. No resolver is hardcoded; the
  Android resolver at boot remains the source (changes still need a
  guest restart in the probe).
- **IPv6**: `Bad arg length … length is 3` reproduced locally —
  `pack_sockaddr_in6` takes (port, packed-address); the old call
  passed the address first, so `"443"` was read as the address.
  Fixed with an `inet_pton` scalar and port-first order (verified:
  clean connect attempt, no argument error). Default route is now
  also installed statically (`ip -6 route add default via fe80::1
  dev vec0`, with `accept_ra=2`), since RA alone did not produce a
  `vec0` default route; AAAA resolution is attempted whenever any
  resolver is configured (a v4 nameserver can answer AAAA), and
  every IPv6 marker can fail separately from IPv4, which is
  unaffected.

## Backend v0.2 hardware result at e944cc09 (2026-12-16)

Maintainer-reported from `uml-probe (7).log` (6658 cumulative lines):
NET mode and Debup remain green; the backend now reaches
`STAGE_INIT` but reports `UML_BACKEND_STAGE_INIT_FAILED` while the
log shows `# UML_STAGE_INIT_OK` with `/proc`, `/sys`, `/dev/pts` and
`/run/user/0` all mounted. Cause: the dash prompt prefixes genuine
output lines with `# `, and the Kotlin side matched whole lines in a
set, so the emitted marker never equalled the expected string. The
graceful-shutdown path is confirmed working (`UML_READ_ONLY`,
`reboot: Power down`, `EXIT=0` — a clean kernel stop, while the
backend test itself still failed; the two are now reported
separately).

Fix: markers are matched by a dedicated predicate — a line counts
only if it *equals* the marker or ends with it within a two-character
prompt allowance. Echoed input lines (full commands that merely
contain `…_OK` or `…_FAILED` as substrings, the false-trigger risk
pointed out in the report) are long and never match, while genuine
prompt-prefixed emissions do. Regression tests reproduce the exact
journal lines (`# UML_STAGE_INIT_OK`, the echoed mount command, the
genuine FAILED line). The init marker is also emitted only at the
end of the init sequence, after all mounts and the `/proc/mounts`
dump, so `STAGE_INIT_OK` means init finished.

IPv6 progresses on hardware (address assigned, static route works,
AAAA resolves, `pack_sockaddr_in6` error gone) but TCP/HTTPS still
fail with `Cannot assign requested address`, and `/proc/net/if_inet6`
shows flag `40` on `fd00::2` — `IFA_F_TENTATIVE` during DAD. The
diagnostic now waits for DAD to complete before any TCP/HTTPS test
(up to ~10 s, polling the tentative bit), with distinct
`UML_IPV6_DAD_OK` / `_FAILED` (address vanished) / `_TIMEOUT`
markers, prints `ip -6 route get` source selection, and dumps recent
`ndisc|dad|addrconf` kernel messages — so a tentative-address race,
a DAD failure, an RA rejection, and plain host-network IPv6 absence
are distinguishable in one log. IPv6 remains informational only:
nothing gates boot, APT or Debup on it. The supervisor deb install
was not reached in this run; with INIT fixed it is the next stage,
now fully instrumented as described above.

## Backend v0.2 hardware result at 0316b845 (2026-12-17)

Maintainer-reported from `uml-probe (8).log` (7254 cumulative lines):
INIT is confirmed fixed on hardware (transport, shell, init, tty and
network stages all pass), NET/APT/Debup remain green, and IPv6 shows
address + static route + AAAA resolution with TCP/HTTPS still failing.
The supervisor stage now fails earlier and more precisely:
`UML_BACKEND_STAGE_PING_FAILED` immediately after `STAGE_NET_OK` —
no guest output at all for the ping, media, checksum or dpkg, before
any package work. The final `reader:IOException` is consistent with
teardown after the forced stop, not established as the initial cause.
Ending regressed to `EXIT=143` without read-only remount/powerdown:
with the shell not answering console input, the graceful lines queue
behind whatever wedged it (the unbounded `head` is one candidate,
now timeout-bounded) and SIGTERM is what remains.

Response in this build, without raising timeouts as a fix:

- **Backend decoupled from network diagnostics**: order is now
  shell → init → tty → ping → supervisor deb steps → exec →
  HELLO → EXEC/PARALLEL/PTY/CANCEL → network configuration *via the
  backend* (the net script runs as a backend exec job, its markers
  checked in job output) → quit. The backend therefore no longer
  depends on DNS/TCP/HTTPS/IPv6 quality at all; with no Android DNS
  it still boots through the launcher with `--dns none` (passt stays
  an inert process in the launcher — a true no-passt direct boot
  remains possible via the supervisor's console mode and is not
  wired in the probe). Every console line sent is logged
  (`BACKEND_STDIN …`), and a stage failure logs
  `UML_BACKEND_DEBUG` (process alive, seen-line count and tail,
  kernel child cmdlines) so the next log separates shell-dead,
  reader-dead and wedged-command cases.
- **IPv6 DAD**: flags `c0` are PERMANENT|TENTATIVE; the previous
  FAILED verdict came from the address disappearing during the
  poll window (DAD failure removes it), after the tentative
  snapshot in the same log. The loop now also exits on the dadfailed
  bit `0x08`. On genuine DAD failure the diagnostic falls back to
  re-adding the address with `nodad` (marker
  `UML_IPV6_ADDR_NODAD_OK`) — the guest address is the one passt is
  configured with, so passt answering its own ND solicitation is
  the leading hypothesis, to be confirmed by the `ndisc|dad`
  kernel dump and neighbour table now printed. IPv6 still gates
  nothing.

## Backend v0.3 hardware result at 0316b845→16fa94c2 (2026-12-17)

Maintainer-reported from `uml-probe (10).log` (8476 cumulative lines)
for Backend6 commit `16fa94c2`: the supervisor deb install now
succeeds on device through every decomposed step
(`MEDIA/COPY/SHA/INSPECT/SUPERVISOR/VERIFY_OK`, SHA-256 verified,
`debai-uml-supervisor 0.1.0` really installed), but starting it
fails: `open /dev/ttyS64: No such file or directory`, then the
kernel aborts because the supervisor had `exec`ed over PID 1
(`EXIT=134`). The serial device name was assumed from the ssl
driver's `minor_start=64` without checking what node the guest
actually exposes; devtmpfs naming and first-open registration make
that assumption unsafe.

Fixes in this build:

- **Device discovery, not assumption**: a DEVICES stage dumps
  `/sys/class/tty`, `/dev/ttyS*`, `/proc/tty/drivers` and the console
  symlink target; a guest shell loop then picks the first non-console
  `ttyS*` (preferring a minor-64 node when present), creates the
  node from `/sys/class/tty/<name>/dev` with `mknod` when devtmpfs
  has not, and echoes `UML_SUPERVISOR_DEVICE=<path>` for Android to
  parse (pure, unit-tested; echoed command text cannot match).
  Init also tries mounting devtmpfs on `/dev` best-effort.
- **Init survives supervisor failure**: the supervisor is launched
  as a background child of the PID 1 shell (`&`, pidfile, STARTED
  marker) instead of `exec` replacing it. An open failure now kills
  only the supervisor; the shell stays PID 1, reports to the console,
  and the existing graceful shutdown path remains available. The
  Perl exec warning is fixed with the `exec … or do {}` idiom.
- **Install skipped when current**: a QUERY stage reads the installed
  version; `0.1.0` present skips media/copy/install entirely (still
  VERIFY + exec every boot), so persistence across boots is used
  instead of reinstalling each time. Older/absent versions install
  from the `ubd2r` media as before.
- **IPv6**: `nodad` recovery works on hardware (source selection
  succeeds, `src fd00::2` in route get) but TCP still gets
  `Connection refused` while AAAA resolves. The probe now also tests
  IPv6/IPv4 TCP from the Android host process itself
  (`HOST_IPV6_TCP_*` / `HOST_IPV4_TCP_*` before boot), separating
  host-network IPv6 absence from guest/passt transport in one log.
  DAD remains enabled first; `nodad` stays an experimental fallback
  until the ND exchange evidence (neighbour table + kernel dump,
  now printed) proves the passt conflict.

## Backend v0.2 hardware result at 0316b845 (2026-12-17)

Maintainer-reported from `uml-probe (8).log` (7254 cumulative lines):
INIT false negative is fixed on hardware —
`UML_BACKEND_TRANSPORT_OK`, `_STAGE_SHELL_OK`, `_STAGE_INIT_OK`,
`_STAGE_TTY_OK`, `_STAGE_NET_OK` all pass, and NET/APT/Debup remain
green. The supervisor stage fails with **no guest output at all**
for `/dev/ubdc`, the checksum or dpkg, and the ending regressed to
`EXIT=143` with no `UML_READ_ONLY`/powerdown. The exact point where
console input stops being consumed is still not proven; consistent
with the evidence, a wedged shell (e.g. blocked in an unbounded
`head` on the media device) would queue both the install line and
the shutdown lines behind it and end in SIGTERM. The install is
therefore decomposed into separately acknowledged steps — PING
(shell liveness after NET), MEDIA (`ls` of `/dev/ubdc`), COPY
(`timeout 10 head` exact-size), SHA, INSPECT (`dpkg-deb -I` bounded),
INSTALL (`timeout 60 dpkg -i`, unredirected), VERIFY (`dpkg-query` +
executable test) — so the next log names the exact step that stops
answering, and no single command can wedge the shell unbounded.
The console reader also no longer dies on `InterruptedIOException`.

IPv6 in the same run: address assigned, static route OK, AAAA
resolves (`UML_DNS6_OK`), TCP/HTTPS still fail. The flags observed
in `/proc/net/if_inet6` are `c0`, i.e. `IFA_F_PERMANENT(0x80) |
IFA_F_TENTATIVE(0x40)` — not `IFA_F_DADFAILED(0x08)`. The previous
loop declared FAILED only on address disappearance, losing the
distinction. It now classifies by bit: dadfailed bit → FAILED
immediately, tentative bit clear → OK, address gone → FAILED,
otherwise TIMEOUT — simulated locally against flag sequences
40→80, c0→80, 08 and c8 with the expected verdicts. `ip -6 addr
show` and recent `ndisc|dad|addrconf` kernel messages are printed
so NS/NA behaviour and the persistent RA-route message can be read
from the next log; DAD itself stays enabled and IPv6 still gates
nothing.

## Backend v0.4 hardware result at 934d50a9 (2026-12-17)

Maintainer-reported from `uml-probe (10) (2).log` (9955 lines): the
full backend cycle now works on the S24+ — supervisor 0.1.0→0.1.1
install/update verified by SHA-256, device `/dev/ttyS0` (major 4,
minor 64: node named by line index, dev_t by `minor_start`), PID 1
protected, and `HELLO_OK`, `EXEC_OK`, `PARALLEL_OK`, `PTY_OK`
(31×91 interactive), `CANCEL_OK`, network-via-backend and
`STOP_OK` all confirmed. The one remaining defect is the final
ending: after `UML_BACKEND_STOP_OK` the guest does not power off,
the probe times out destroying (`reader:IOException`, `EXIT=143`)
— STOP acknowledgement and real kernel shutdown are different
events and are now reported separately.

Fixes in this build: the supervisor quit path logs each step to its
stderr file and exits (instead of sleeping forever) when the reboot
syscall returns and it is not PID 1; the host waits 10 s for natural
power-off (`UML_BACKEND_POWERDOWN_OK`), then falls back to reading
the supervisor error log via the backend and the console
sync/remount-ro/poweroff sequence (`UML_BACKEND_SHUTDOWN_FALLBACK_OK`),
and only then SIGTERM→SIGKILL (`_TIMEOUT` marker, honest `EXIT=143`).
PTY sessions move from `script(1)` to direct ptmx allocation in the
supervisor (TIOCGPTN/TIOCSPTLCK/TIOCSWINSZ/TIOCSCTTY via core Perl
ioctls, validated locally): `pwin` now really resizes (with
SIGWINCH to the session group) and `ptclose` closes the master
(SIGHUP semantics) — the probe PTY test now runs interactive bash
and checks `stty size` before and after a resize. The supervisor
package is bumped to 0.1.2 (PTY v2 + quit hardening), so existing
disks reinstall once from media and skip thereafter. A
`BackendTerminalSession` adapter mirroring `TerminalSession`'s API
over the backend PTY is implemented and unit-tested, ready to wire
into the terminal windows once Runtime owns the backend; PRoot
remains the default engine throughout.

## Backend v0.3 hardware result at 934d50a9 (2026-12-17)

Maintainer-reported from `uml-probe (10) (1).log` (9154 lines):
supervisor 0.1.0 installed and persistent, unnecessary reinstall
correctly skipped, serial device identified on hardware as
`/dev/ttyS0` major 4 minor 64 (node named by line index, dev_t by
`minor_start`), PID 1 protection works, and the failure ending is
graceful (`UML_READ_ONLY`, `EXIT=0`). The launch itself never ran
the supervisor: the staged line sent was literally
`/dev/ttyS0 & echo $! > /tmp/sup.pid; …` — the executable path was
missing from the Kotlin string, so the shell tried to execute the
device node and got `Permission denied` before any open. That is a
host-side construction bug, now covered by a regression test on the
exact launch line. The STARTED marker also no longer means merely
"backgrounded": the line now sleeps 1 s and requires
`kill -0 <pid>` before emitting it, printing the supervisor's
captured stderr on failure.

Versioning: the installed 0.1.0 predates the Perl `exec` warning fix
that shipped in the same version number, so the package is bumped to
0.1.1 everywhere it is built (build script default, recipe, CI asset)
and the skip-if-present check compares against `SUPERVISOR_VERSION`.
The existing disk therefore reinstalls once from media to 0.1.1 and
skips thereafter; APT/Debup maintenance is unchanged.

IPv6 host evidence: the new host-side probe reports
`HOST_IPV6_TCP_FAILED NoRouteToHostException` with
`HOST_IPV4_TCP_OK`, i.e. this Android network offers no IPv6 route
to the test destination either. That classifies the remaining guest
IPv6 TCP failure as host-network absence for this test, not a proven
passt defect; guest DAD/NDP diagnostics stay in place for a future
IPv6-capable network and IPv6 still gates nothing.

## Backend10

Implémenté sur la branche expérimentale. La recette matérielle reste à faire.
L’essai ne modifie ni les données PRoot ni le choix du moteur au prochain démarrage.

1. Tester un terminal PRoot avant l’essai. Dans la sonde Debian 13, lancer
   le test du backend. Conserver le journal complet. Contrôler les étapes
   HELLO, EXEC, PARALLEL, PTY et CANCEL indépendamment de l’arrêt.
2. Choisir **Terminal · UML**. Après `UML_TERMINAL_READY`, ouvrir deux
   terminaux ordinaires sans commande. Vérifier le même boot_id et des
   PID, tty, cwd et variables indépendants. Vérifier l’historique Bash,
   les couleurs, Unicode, btop, redimensionnement, Ctrl+C, Ctrl+Z, fg,
   Ctrl+D et le collage. Fermer puis rouvrir sans changer de boot_id.
   Comparer le débit et les pauses d’interface sous sortie volumineuse.
   Le PTY fusionne stdout/stderr. Les requêtes non interactives les séparent.
3. Vérifier APT et Debup sur IPv4. Refaire le démarrage sans VPN puis hors
   ligne. La configuration du terminal saute les tests Internet. La sonde
   réseau conserve les diagnostics hôte, DAD et NDP. L’échec IPv6 simultané
   sur l’hôte et dans UML ne permet pas de l’attribuer à passt.
4. Écrire un fichier témoin avec somme de contrôle. Attendre la fin de toute
   transaction dpkg. Arrêter dans la sonde, y compris avec un PTY ouvert.
   Rechercher UML_BACKEND_STOP_OK (bye), UML_TASKS_DRAINED, UML_READ_ONLY,
   UML_EXT4_AFTER avec valid=true et needsRecovery=false, puis
   UML_BACKEND_POWERDOWN_OK et EXIT=0. Inspecter UML_STOP_TASK et UML_STOP_FD
   pour les processus restants. Vérifier disparition des processus et du
   socket ainsi que la reprise du verrou au démarrage suivant.
5. Répéter trois cycles. Comparer UML_EXT4_BEFORE, contrôler UML_PERSIST_OK,
   le fichier témoin et l’absence de récupération ou erreur EXT4/JBD2 au boot.
   Le premier démarrage après Backend9 peut déjà trouver un journal sale.
   Les indicateurs du superbloc ne remplacent pas un contrôle hors ligne
   sur copie du disque arrêté. Tester à nouveau PRoot après arrêt.

Le superviseur Backend9 demandait le reboot depuis un enfant du shell init
et accusait réception avant récolte. L’hôte annonçait STOP dès l’envoi.
Les redirections sur /tmp et les descendants sont des suspects, à confirmer
par les traces. Le PID 1 prend désormais la main après la sortie du service.
