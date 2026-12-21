# UML ARM64 audit (`zalexdev/linux-um-arm64`)

Sources: upstream README (branch `um-arm64`, base Linux 7.2-rc4, 38 commits
on top), checked 2026-12-16. Tags as in `LINUX-RUNTIME-AUDIT.md`.

## What it is

`ARCH=um SUBARCH=arm64`: a complete Linux kernel running as an ordinary
aarch64 user process — the guest's user code executes as **real
instructions on the real CPU** [V]. No CPU emulation, no hypervisor, no
root. The kernel intercepts guest syscalls and emulates guest MMU
operations using host mechanisms:

- **Fast path (default): seccomp mode** — a seccomp filter + signal
  trampolines; ≈5× faster per syscall than ptrace mode [V].
- **ptrace mode** with `PTRACE_SYSEMU` where the host kernel has it
  (arm64 ≥5.3), plus two fallbacks the author had to build for a 4.19
  phone: **syscall cancellation** (restart-block trick) and **syscall
  substitution** (when seccomp rejects the cancelled call). Both can be
  forced anywhere with `nosysemu`/`nocancel` for testing [V].

This is mainline-shaped User Mode Linux (same architecture as x86 UML
upstream), not a forked toy kernel: one change per commit, DCO-signed,
`checkpatch`-clean per upstream [V]. GPL-2.0 like the rest of the kernel.

## Tested upstream [V] — and why it does not transfer automatically

| Device | SoC | Android | Host kernel | Pages | Gives confidence in |
|---|---|---|---|---|---|
| Poco F3 (`alioth`) | Snapdragon 870 | 15 | 4.19.246 (no `PTRACE_SYSEMU`, no PAC, no SVE) | 4K | Fallback interception paths, exercised daily |
| Galaxy S26 Ultra (`m3q`) | Snapdragon 8 Elite-class | 16 | 6.12.30 (`PTRACE_SYSEMU`, PAC, SVE) | 4K | Modern host path, Armv9 features |

Reference device differs from both: **Exynos 2400, host 6.1.157-android14,
4K pages [M]**. Unknowns specific to us **[?]**: whether Samsung's build
exposes `PTRACE_SYSEMU` to `untrusted_app`; zygote seccomp interaction
(upstream numbers are `adb shell`, whose filter differs from an app's);
PAC/BTI defaults under our process (the author hit a fatal PAC bug on
Armv9 that was invisible on Armv8.2 [V] — the fix is in, but Exynos
defaults are our own to verify); SVE presence in the guest's HWCAP view.

## Upstream performance (Poco F3, interleaved medians, µs/op) [V]

| Op | Native | PRoot | UML seccomp (512K fault window) |
|---|---|---|---|
| syscall (`getppid`) | 0.079 | 0.166 | 1.999 |
| openat | 2.503 | 28.005 | **4.466** |
| page fault | 1.652 | 1.496 | 10.884 (per 16K page; ≈1.77× native per byte) |
| fork+exec | 3196 | 516 | 1177 |

Read carefully: UML is ~25× slower than native on the cheapest syscall,
but **~6× faster than PRoot on `openat`** (path translation is PRoot's
weakest point and our daily Debup/APT cost), slower than PRoot on
fork+exec, and unrivalled on pure compute (native by construction).
The author's methodology (interleaved conditions, medians, a
compute-validator that invalidates the table if the machine drifted
>5%, pinned cores + busy keeper) is the model for our Phase 4 — see
`BENCHMARKS.md`. In-app (unpinned) figures were ~1.9 µs/syscall with
compute ~18% slower [V]: same conclusion class, different constants.

## Android app integration constraints [V]

- The kernel binary must be **bionic/NDK-built and statically linked**
  (Android has no `/lib/ld-linux-aarch64.so.1`), shipped in the APK.
- UML clones a small **stub executable per guest mm** to own guest
  address spaces. Under SELinux W^X an app cannot exec files in its
  writable data dir, so the stub must be either (a) the read-only
  `libstub.so` extracted to `nativeLibraryDir`, or (b) a sealed
  `memfd` (`MFD_EXEC` + `F_SEAL_WRITE`). Both paths are implemented
  upstream (`stub_exe=`) [V]; which one Samsung's policy build accepts
  for our app domain is a Phase-3 probe.
- Guest page size is independent: 16K guests on 4K hosts are tested
  upstream [V]. We recommend a **4K guest** first (matches Debian arm64
  userland alignment).
- Networking upstream: userspace TCP/IP via **passt** over a vector-fd
  transport (DHCP/DNS/TCP) [V]. For us that means bundling passt (GPL-2.0+)
  or an equivalent slirp-style backend in the engine process; the launcher
  already owns network policy (home-LAN blocking etc.) that this must honour.

## Feature status upstream [V]

Works: Alpine + Debian 12 boot (4K/16K guest pages), loadable modules,
USB/IP passthrough of a real Wi-Fi dongle from an Android app, `dockerd`
with overlay2 on cgroup v2 running a container, glibc and bionic builds.

Not finished / limits: **no 32-bit compat** (`CONFIG_COMPAT` off — fine
for Debian arm64-only guests); **uniprocessor** kernel (`CONFIG_CPUSETS`
needs SMP; `docker info` warns); guest vDSO time not merged (guest
`clock_gettime` wraps after tens of minutes without
`GENERIC_VDSO_OVERFLOW_PROTECT` — relevant to long agent sessions,
must check whether the branch we pin includes a fix); a `Bad rss-counter`
BUG was fixed at 16K pages leaving 4K cleanliness "untested" by the
author's own words [V] — our gates (below) must scan boot logs for
`BUG:`/`WARNING:` independently of the success marker, exactly like
upstream's harness does.

## Why this is the favourite (and what could kill it)

Favourite because guest CPU work — gcc, dpkg decompression, Node/agent
runtimes, `dbp` search fan-out — runs at native speed, which is the
workload profile of this launcher. Kill criteria, all testable in an
isolated prototype on this device: (1) stub cannot be exec'd under our
SELinux domain by either path; (2) zygote seccomp kills the seccomp
interception mode and ptrace mode is unusably slow or blocked;
(3) fork+exec-heavy APT/dpkg workloads measure worse than PRoot overall
despite openat wins; (4) long-run instability (vDSO time, rss-counter).

## Phase 3 checklist

Build bionic variant with the NDK; boot the harness gate images
(upstream `harness/`, gates g2–g5) from inside our app process (not
`adb shell`); **probe G-P1 (sealed-memfd exec of the stub on this
device — decides whether UML payloads are .deb-updatable or need the
split-APK channel, see `RUNTIME-PACKAGING.md`)**; then Debian rootfs with `init=/bin/sh`, then Debian 13
userland packages; signals/ptty/resize; `/dev/shm` + Wayland socket
forwarding test (Phase 7 input); passt networking; persistence across
process kill; `dbp` smoke test. Record every kernel `BUG:`/`WARNING:`.
