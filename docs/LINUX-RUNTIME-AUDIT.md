# Linux runtime audit — replacing PRoot with an embedded kernel (Phase 0)

Status: audit only. PRoot remains the default and only shipping engine.
No code, rootfs, signature or storage change is proposed by this document set.
Evidence tags: **[V]** verified in upstream documentation/source, **[M]** measured
on the reference device (Galaxy S24+, Exynos 2400) during this audit,
**[H]** hypothesis to test in a prototype, **[?]** unknown on this device.

## Reference device facts (first-hand)

| Fact | Value | Source |
|---|---|---|
| Host kernel (seen from the guest) | `6.1.157-android14-11` SMP PREEMPT | [M] `uname -a` in guest |
| Page size | 4096 | [M] `getconf PAGE_SIZE` in guest |
| Visible CPUs | 10 | [M] `nproc` in guest |
| RAM | ~11 GiB visible | [M] `free -m` in guest |
| SoC | Exynos 2400 (Armv9-class big cores) | [V] device listings (SM-S926B) |

Do not transfer Snapdragon results (Poco F3, Galaxy S26 Ultra) to this device
without re-measuring: different host kernel (6.1 vs 4.19 / 6.12), different
page-size behaviour, different PAC/SVE/BTI exposure, different Samsung
seccomp/SELinux policy builds.

## Candidates compared

| Criterion | PRoot (current) | Unkernel + Wasmtime | UML arm64 (`linux-um-arm64`) | LKL | AVF / KVM (crosvm) |
|---|---|---|---|---|---|
| Real guest kernel | No (host kernel, path/ptrace tricks) | Yes, Linux 7.x compiled to Wasm [V] | Yes, Linux as a user process [V] | Library-linked kernel [V] | Yes, full VM [V] |
| Guest code execution | Native ARM64 | Emulated by kwemu (in-kernel) [V] | **Native ARM64** [V] | Native (same process) | Native ARM64 |
| MMU for guest | Host MMU | Real Sv48 page tables in kernel [V] | Host MMU via ptrace/seccomp stubs [V] | Limited/none for full OS | Real (stage-2) |
| fork/clone fidelity | Host semantics | Real kernel fork (fast upstream) [V] | Real guest kernel fork [V] | Hijack-dependent | Real |
| Needs ptrace | Yes (its core mechanism) | No | Yes (or seccomp mode) [V] | No (LD_PRELOAD hijack) | No (needs /dev/kvm or AVF service) |
| Needs executable memory for guest code | No (guest bins run via host loader tricks) | Wasmtime JIT needs W^X-compliant alloc (memfd) | Stub binary must be exec-able (see below) | No | No |
| Unprivileged Android app viability | Proven (shipping) | Proven by wlinux on phones [V] | Proven by author's `umapp`/harness on phones [V] | Not viable as full OS (see LKL audit) | **No for third-party apps**: AVF APIs are `@SystemApi` behind `MANAGE_VIRTUAL_MACHINE` [V]; `/dev/kvm` inaccessible to `untrusted_app` [V] |
| Debian 13 | Proven (shipping) | Boots per upstream (`--distro debian`, ~78 MB erofs) [V] | Debian 12 tested upstream; 13 = same userland packages, **[H]** | No (not a full-OS product) | Would work, moot without access |
| systemd as PID 1 | No (no real init) | Claimed: Ubuntu boot to `multi-user.target` [V] | **[H]** plausible (real kernel, cgroups v2 claimed) | No | Yes |
| GPU/Wayland | Wayland socket forwarded to our compositor | wland relay + host compositor; virgl→WebGL2 in browser [V] | Socket can be forwarded like PRoot **[H]** | n/a | virtio-gpu possible |
| Isolation | Weakest: guest = app UID, ptrace-visible | Strongest of the user-space options: Wasm sandbox + isolated permission-less process (wlinux) [V] | Middle: guest kernel bugs run with app UID; interception surface | Weak: guest kernel in-process | Strongest overall (pVM), but unavailable |
| Licence of the kernel component | n/a | GPL-2.0 (kernel) + MIT (SDK) [V] | GPL-2.0 [V] | GPL-2.0 [V] | GPL-2.0 (guest) + Apache-2.0 (crosvm) |

## Android restrictions that decide feasibility

1. **W^X / SELinux execute policy [V].** AOSP neverallows `execute_no_trans`
   on `app_data_file` for `untrusted_app_29+` (targetSdk ≥ 29): an app cannot
   `execve` binaries it wrote into its private files dir. Consequences:
   - UML's stub must ship inside the APK and be extracted read-only to
     `nativeLibraryDir` as e.g. `libstub.so` (`extractNativeLibs`), or be
     sealed into a `memfd` — exactly the two paths the UML-ARM64 project
     documents [V]. Which of them SELinux accepts on Samsung's build is
     **[?]** and must be probed on-device in Phase 3.
   - Wasmtime's JIT must allocate executable memory W^X-cleanly
     (`memfd_create` + seals). Reports conflict on whether
     `mmap(PROT_EXEC)` on memfd is denied for `untrusted_app_*` on some
     builds [V, conflicting] — **[?]** on this device; wlinux shipping on
     phones with Wasmtime 51 is strong evidence a compliant path exists [V].
2. **Zygote seccomp [V].** App processes inherit a seccomp filter that
   *traps* (SIGSYS) rather than failing syscalls like `openat2`, `fchmodat2`,
   `clone3` in some builds. Both UML interception modes and Wasmtime's
   threading must be tested under the filter, not in `adb shell` (where the
   filter differs). Upstream UML numbers are `adb shell` numbers; the
   author explicitly warns in-app numbers differ (~1.9 µs/syscall vs
   ~2.0 in-shell, compute ~18% slower) [V].
3. **ptrace [V].** Same-UID ptrace of children is what powers PRoot today,
   so the basic capability exists in our process tree. UML needs strictly
   more of it (`PTRACE_SYSEMU` on newer hosts, or the cancellation +
   substitution fallbacks on the 4.19-class host the author tested) [V].
   Whether Samsung's 6.1 host exposes `PTRACE_SYSEMU` to `untrusted_app`
   is **[?]** — a Phase-3 probe (`nosysemu`/`nocancel` forcing exists
   upstream exactly for this).
4. **Page size [M][V].** This device: 4 KiB host pages. Guest page size is a
   separate choice: UML supports 16 KiB guests on a 4 KiB host [V];
   Unkernel uses its own Sv48 tables (host-independent) [V]. Debian arm64
   userland is built for 4 KiB alignment; a 16 KiB guest kernel on 4 KiB
   userland works in the upstream tests but buys nothing here — start 4 KiB.
5. **Process/memory budgets [V].** Background-service apps live under
   Android LMK and per-app process limits; wlinux caps guests at 512 MiB
   and 512 processes by design [V]. Any embedded kernel must expose hard
   guest memory/CPU caps and a clean kill path (our current equivalent is
   `killAll()` scanning `/proc` for the loader).
6. **AVF is not a fallback for us [V].** `android.software.virtualization_framework`
   exists on some Exynos devices (Z Flip 7 / Exynos 2500 has the Linux
   Terminal app; S24/S25 series do not ship it), and even where the
   hypervisor exists the Java API needs the signature/privileged
   `MANAGE_VIRTUAL_MACHINE` permission. A sideloaded launcher cannot use it
   without root/`adb pm grant` tricks, which the constraints forbid. AVF
   stays a watch item only.

## Other options considered and set aside

- **linux-wasm / tombl/linux / WasmLinux (LKL-to-Wasm):** NOMMU kernels,
  userspace rebuilt for Wasm, no `fork()` semantics, no unmodified Debian
  binaries [V]. Research-grade; cannot run APT/dpkg/Debup unmodified.
- **Whole-machine emulation (QEMU-system, v86):** faithful but the slowest
  option per syscall/page-fault (upstream comparison tables) [V]; also
  needs KVM or full emulation — pointless when unkernel gives a real
  kernel without emulated hardware.
- **Syscall-emulator runtimes (WebVM/CheerpX, qemu-user):** no guest
  kernel, partial Linux semantics — the thing we are trying to escape
  (PRoot already occupies this niche with native speed).
- **Wasmer/WASIX, WebContainers:** POSIX-for-Wasm runtimes; same
  rebuilt-userspace limitation as linux-wasm.

## Preliminary ranking (to be confirmed by Phase 2/3 prototypes)

1. **UML ARM64** — native-speed guest code (the decisive advantage for
   compilation, agents and dpkg workloads), real kernel, Debian-tested,
   phone-proven by its author on two very different hosts. Main risks:
   ptrace/seccomp behaviour under Samsung's zygote filter, stub-exec path,
   uniprocessor kernel (no cpuset).
2. **Unkernel + Wasmtime** — strongest isolation, no ptrace, real kernel
   with real fork/MMUs, Debian 13 image exists, wlinux proves the Android
   packaging. Main risks: guest CPU emulation cost (upstream: integer
   code ~250–300 MIPS interpreter, JIT only 1.6–2.3× better — still well
   behind native [V]), JS-only host SDK (we must write the Wasmtime/Rust
   or C host layer ourselves), Wasm-trap = whole-session death.
3. **PRoot** — remains default until a replacement passes every Phase-8
   gate on this device.

The two prototypes are independent by design: UML fails if Android policy
blocks interception/exec; Unkernel fails if emulated CPU throughput makes
compilation/agents unusable. Neither failure mode predicts the other.

## Packaging constraint (Phase-0 requirement)

Engines must be updatable **without rebuilding the APK**, via `.deb`
payloads managed by Debup/the Centre — but Android forbids executing
host binaries extracted into writable app storage, so payloads split
into data-class (kernel Wasm, disk images: freely .deb-updatable) and
executable-class (UML binary/stub, host libraries: sealed-memfd or
split-APK channel, gated on an on-device probe). Activation, atomic
version flips and rollback live in an Android-side maintainer so a dead
guest never blocks repair. Full design: `RUNTIME-PACKAGING.md`.

## See also

`UNKERNEL-AUDIT.md`, `UML-ARM64-AUDIT.md`, `LKL-AUDIT.md`,
`RUNTIME-ARCHITECTURE.md`, `RUNTIME-PACKAGING.md`, `RUNTIME-SECURITY.md`,
`BENCHMARKS.md`, `RUNTIME-ROADMAP.md`.
