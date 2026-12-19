# Kernel configuration — minimal embedded kernel for DebAI-Launcher

Phase 0 design notes for Phase 5. No config is committed yet; the two
candidate bases are upstream's own configurations (UML defconfig +
author's fragments; Unkernel's `arch/wasm` config). BKernel-derived
optimisations may be mined later, but a PC-oriented config is never
imported wholesale: it carries drivers, firmware paths and subsystems
that are dead weight in a user-process kernel.

## Principles

1. **Start from the engine's tested defconfig, subtract.** The UML branch
   already boots Debian with `defconfig` + fragments (`docker.config`,
   `usb-wifi.config` upstream examples [V]). Every `=y` we add must name
   the Debian workload that needs it.
2. **Guest page size: 4 KiB first.** Matches the host [M] and Debian
   arm64 userland alignment. 16 KiB guests are an upstream-tested option
   [V] but buy nothing on this device and interact with the author's
   unresolved 4K rss-counter caveat [V] — revisit only with data.
3. **No loadable-module requirement at first boot.** Modules complicate
   the stub/loader story on Android; `CONFIG_MODULES` stays available
   (upstream tests `modprobe` [V]) but the shipped guest filesystem
   should not depend on host-loaded modules for boot.
4. **Size budget**: kernel binary + stub should stay in the low tens of
   MB; the *rootfs* (Debian) dominates size regardless. Unkernel's whole
   kernel is one ~13 MB Wasm module [V] — the size reference point.

## Required subsystems (Debian 13 + APT/dpkg/Debup/agents/Wayland)

| Area | Options (names indicative, verify against pinned tree) | Why |
|---|---|---|
| Core | `CONFIG_64BIT`, futex, epoll, signalfd, timerfd, eventfd, io_uring | everything |
| Filesystems | ext4 (guest disk), tmpfs, overlayfs (rootfs overlay), proc/sysfs/devpts, FUSE (`CONFIG_FUSE_FS`) | rootfs, containers-ish tools, glycin-style portals |
| Namespaces/cgroups | namespaces (mount/uts/ipc/net/pid/user), cgroup v2, cpu/memory/io controllers | systemd/apport fidelity, docker claim upstream |
| Process | `CONFIG_BINFMT_ELF`, `CONFIG_BINFMT_SCRIPT`, ptrace core | ELF ARM64 + glibc binaries unmodified |
| Networking | inet, unix sockets, TUN (`CONFIG_TUN`), vsock (`CONFIG_VSOCK`, host channel), packet socket | apt net, engine host channel, passt backend |
| Devices | serial (hvc/console), virtio-blk/virtio-console *or* UML ubd, framebuffer/evdev for the relay path, memfd/shm | console, disk, Phase-7 surfaces |
| Graphics path | DRM virtio/virtual (`CONFIG_DRM_VIRTIO_GPU` class) only if Phase 7 chooses the virtio route; otherwise the Wayland-socket route needs no DRM | avoid presuming DMA-BUF/Vulkan (Phase 7) |
| Security | `CONFIG_SECCOMP`, hardening defaults of the base tree; **no** SELinux guest policy requirement (guest is single-tenant) | interception (UML), defence in depth |
| Time | RTC-less boot is fine; watch the guest-vDSO caveat (upstream not merged [V]) — prefer a config where `clock_gettime` does not wrap: check for `GENERIC_VDSO_OVERFLOW_PROTECT` availability in Phase 3 | long agent sessions |

## Explicitly out

- PC/SOC drivers, ACPI/PCI enumeration of real hardware, GPU kernel
  drivers for Exynos/Mali (the host Android owns the GPU; guest graphics
  go through an explicit transport, Phase 7).
- 32-bit compat (`CONFIG_COMPAT` off upstream for UML [V]) — Debian arm64
  guests don't need it; it also removes a class of interception bugs.
- Kernel debug info in shipped artifacts (size), `CONFIG_DEBUG_INFO`
  off for release builds.
- Any config requiring host root, `mmap_min_addr` changes, or sysctl
  writes on Android (hard constraint).

## Optimisation backlog (Phase 5, measure each)

- Boot: initramfs-less direct root= on the guest disk; skip udev-style
  device enumeration (devtmpfs + static nodes for our device set).
- Fault-around window (UML: author's 512K `prefault=` finding [V]) and
  seccomp-vs-ptrace mode selection per workload.
- JIT/AOT (Unkernel): `.cwasm` cache reuse across boots (wlinux pattern
  [V]); consider caching kwemu decoded-op blocks persistently — upstream
  keeps them in-memory only [V].
- Copy reduction: disk image over a sparse file with discard (wlinux
  `disk.rs` pattern [V]); shared-memory channel for terminal I/O instead
  of socket copies where the engine allows (Unkernel `kwshm` [V]).
- Scheduler: guest `CONFIG_` tuning is secondary to host CPU placement;
  on Android the app cannot pin cores reliably — measure instead of
  assuming (see `BENCHMARKS.md` validator method).

## Generic-Net variant (experimental, 2026-12-16)

`Generic` above remains the hardware-validated reference and is not
edited. `Generic-Net` is Generic plus exactly two symbols, for the
userspace-networking probe in [UML-INTEGRATION.md](UML-INTEGRATION.md):

```
CONFIG_UML_NET_VECTOR=y   # fd transport towards umnet/passt; needs no host privilege
CONFIG_IPV6=y             # guest IPv6 stack; second, IPv6-only passt helper
```

Everything else stays as Generic (static Bionic link, UP, no modules,
no namespaces beyond Generic, no vsock, no virtio-uml). The pinned tree
already dropped `UML_NET_VECTOR`'s `select MAY_HAVE_RUNTIME_DEPS`, so
vector networking and `STATIC_LINK` coexist; the `fd` transport never
resolves hostnames. The exact resulting `.config` is published with
the CI artifact as `uml-build-net.config` (its SHA-256 is recorded in
the hardware-validation notes when measured on device). Guest IPv6 is
configured passively (static `fd00::2/64` plus passt router
advertisements) until the permanent backend owns interface
configuration.

Explicitly still out of Generic-Net: SMP (measured on Generic first,
per the optimisation backlog), `CONFIG_VSOCKETS` (the supervisor
channel question is settled on the serial-line design first), and the
app-domain kernel patches used by other launchers (stub exec fallback,
personality skip, vector NAPI budget) — Generic boots in-app without
them; they enter only if a measured stall or exec failure on the
reference device demands one, one patch at a time.

## Version pinning

- UML: pin the `um-arm64` branch HEAD used for the prototype (base
  7.2-rc4 at audit time [V]); rebase only deliberately, one gate-matrix
  run per rebase.
- Unkernel: pin a release tag (v0.3.0 series at audit time [V]) and its
  matching `debian.erofs` SHA-256 from `distros.json`; never track
  `main` silently.
- Both: record `git rev-parse HEAD`, config fragment hash and compiler
  version in the benchmark manifest (`BENCHMARKS.md`).
