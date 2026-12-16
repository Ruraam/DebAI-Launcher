# Linux Kernel Library (LKL) audit

Sources: lkl/linux README (oscommunity/linux_lkl is a mirror/fork of that
tree, 1 star, no independent development visible), checked 2026-12-16.

## What it is

LKL compiles the Linux kernel as a library (`arch/lkl`) that an
application links directly; the application (or its host library in
`tools/lkl`) provides host operations (memory, interrupts, I/O). There is
deliberately **no user/kernel separation**: the "kernel" runs in the
host process's own address space, which is the point for embedding
filesystems/network stacks into standalone apps [V].

Two usage styles exist [V]:

1. **Library API** — the app calls LKL filesystem/network operations
   directly (fs2tar, lklfuse, boot test in `tools/lkl`).
2. **Hijack library** — an `LD_PRELOAD` shim replaces the host libc's
   syscalls with LKL's, so an unmodified program runs on the LKL kernel
   (per-process, no guest processes of its own beyond threads).

## Why it does not fit DebAI's goal

- Our requirement is a **full guest OS**: init, process tree with real
  fork/exec semantics, `/proc`, signals, pty, systemd-adjacent behaviour,
  Debian userland unmodified. LKL hijack gives one process on a library
  kernel; multi-process system behaviour (dpkg spawning maintainer
  scripts, agents spawning compilers) is outside its model [V].
- The hijack path depends on `LD_PRELOAD` surviving into child processes.
  Android's linker **clears/ignores `LD_PRELOAD` for system-domain
  transitions** and our guest children are launched through our own
  env-clean `ProcessBuilder` — technically reachable for our own
  children, but every glibc-ism of Debian binaries would flow through a
  2010s-era compatibility layer that upstream's own FAQ positions below
  UML for "full OS environment" use [V].
- The alternative syscall-interception path (zpoline) is **x86_64-only**
  upstream and needs `vm.mmap_min_addr=0` (root) otherwise [V].
- Maintenance: the referenced tree is a snapshot of lkl/linux (last
  visible activity is old; the oscommunity fork adds nothing). Building
  a 2026 Debian-13-targeted system on it means carrying the port
  ourselves — the opposite of the leverage we get from UML/Unkernel.

## Where LKL could still be useful

- As a **library for ext4 image inspection/migration**: reading/writing
  the guest disk image on the Android side without mounting (Phase 8
  migration tooling), or the `lklfuse` pattern for exposing a disk image
  to host tools. Optional, not on the critical path.
- As a reference for host-operations abstraction when designing our own
  engine interface (`RUNTIME-ARCHITECTURE.md`): LKL's host-ops table is a
  clean example of the minimal surface a kernel library needs.

## Verdict

Excluded as the guest-OS engine. Keep in the audit trail; revisit only
for image-tooling niches. GPL-2.0 [V].
