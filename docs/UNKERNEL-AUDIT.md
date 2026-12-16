# Unkernel + Wasmtime audit

Sources: upstream README/docs (pithings/unkernel), wlinux architecture docs
(shreya-d2604/wlinux), release assets of unkernel v0.3.0-261211 (checked
2026-12-16). Tags as in `LINUX-RUNTIME-AUDIT.md`.

## What it is

- A real Linux 7.x kernel (`arch/wasm`, Sv48 page tables, real MMU)
  compiled to a single Wasm module (~13.3 MB `unkernel.wasm`, ~12.3 MB SMP
  variant in the v0.3.0 release) [V]. Boot to `/init` ≈70 ms and Alpine
  prompt ≈0.3 s after launch **under Node on a desktop** [V] — not an
  Android number.
- User programs are **unmodified aarch64 ELFs** executed by **kwemu**, an
  AArch64 CPU emulator written in Zig and linked into the kernel module
  [V]. kwemu walks the kernel's own page tables; when a guest program
  issues a syscall, control returns to the real kernel (native Wasm), so
  syscalls/fork/page-faults run at Wasm speed rather than emulation speed.
- Three execution tiers for guest code [V]:
  1. reference interpreter (correctness oracle),
  2. decoded-op tier (blocks decoded once into compact ops; integer code
     ≈250–300 M guest-insn/s under Node),
  3. Wasm JIT tier: hot blocks compiled to Wasm modules at runtime via
     host imports (`kw_host_jit_*`), 1.6–2.3× over the interpreter on real
     workloads; AES-GCM ≈100 MB/s, SHA-256 ≈160 MB/s in-guest [V].
- Task switching in browsers uses JSPI (`WebAssembly.Suspending`) so the
  kernel keeps real stacks it can suspend/resume [V]. **Open question for
  Android [?]:** the JSPI mechanism is a browser/Node feature. Running
  under Wasmtime (native) needs an equivalent stackful suspension
  (Wasmtime coroutines/fibers or async stacks). wlinux runs the same
  kernel under Wasmtime 51 on phones [V], so a working host layer exists
  in their codebase — but it is a Rust codebase coupled to their own
  `wlx-core` runtime, not an embeddable SDK for us. Phase 2 must identify
  exactly how wlinux suspends/resumes kernel tasks under Wasmtime before
  estimating our own host layer.

## Devices and host (guest) services

Paravirtual drivers talk to the host: block (ext4 rootfs, overlay over a
read-only distro erofs image), network (own TCP/IP stack; host provides
sockets directly, or a Wisp proxy in browsers), vsock, shared memory,
serial, framebuffer/input/sound, virtio-gpu (virgl). cgroups, namespaces,
overlayfs, FUSE, TUN, userfaultfd are claimed present; "systemd boots
Ubuntu to multi-user.target" is an upstream claim [V, not reproduced].

wlinux's Android integration (the reference for Phase 2) [V]:

- `crates/machine`: the Alpine-on-unkernel machine runs in an **isolated
  Android process with no permissions, no files, no network of its own** —
  only a console socket, an Ethernet-frame socket, the disk file and
  read-only APK assets. The main process holds the window and the network
  gateway, refusing LAN access unless the user enables it and always
  refusing the phone itself.
- Wasmtime config: one `Engine` (Cranelift on arm64), `signals_based_traps(false)`,
  64 MiB memory reservation + growth, epoch interruption with a ticker
  thread, `.cwasm` compiled-module cache keyed by module hash.
- Hard guest limits: ≤512 MiB memory per guest, ≤512 processes, kill =
  epoch interrupt + wake blocking host calls.

## Debian 13 specifically

- Upstream ships `debian.erofs` (77,791,232 bytes in v0.3.0) and documents
  `npx unkernel --distro debian` booting Debian 13 with apt [V]. That is a
  Node/browser image; under Wasmtime-on-Android the same erofs should load
  through the block device **[H]**.
- APT/dpkg workload shape (many small processes, file churn) matches
  unkernel's strength (syscalls/fork near native [V]); CPU-bound phases
  (dpkg decompression, compilation, agent runtimes) hit the kwemu ceiling
  [V]. `apk search` ≈0.8 s, `apk add python3` ≈3.4 s (Node, Alpine) [V]
  are the only upstream anchors; Debian numbers on Exynos are **[?]**.

## Known limits (upstream)

- Wasm trap in the kernel ends the session [V].
- SMP snapshot/restore constraints; one CPU by default in SDK/CLI [V].
- No IPv6/ICMP; UDP and inbound connections restricted (browser/Wisp);
  irrelevant under a direct-socket Android backend but the backend must be
  written [V].
- FP/AdvSIMD runs through the interpreter even in JIT-compiled blocks;
  without host Wasm SIMD, OpenSSL crypto paths fall back too [V]. On
  Wasmtime/ARM64, Wasm SIMD is available — whether unkernel's JIT tier
  enables fixed-width SIMD compilation there is **[?]** (capability bit 5
  exists in the host-import contract [V]).
- No hardware breakpoints/watchpoints in guest gdb [V].

## Licensing [V]

Kernel + kwemu: GPL-2.0. JS/TS SDK: MIT. Wasmtime: Apache-2.0 WITH LLVM
exception (runtime library exception — embedding Wasmtime does not
infect our code; the *kernel module* remains a separate GPL-2.0 program
that we would redistribute, requiring corresponding source availability
for the kernel binaries we ship — see `RUNTIME-LICENSES.md`).

## What Phase 2 must prove (isolated, no wlinux UI)

1. Boot the **reference distro** (unkernel base shell) under Wasmtime on
   this device from a scratch app/process.
2. Boot Debian 13 erofs; shell, `dpkg --audit`, `apt-get update` (network
   via an Android-socket backend we write), install a small .deb,
   run `dbp --json stats` from a guest rootfs containing Debup.
3. Measure: boot-to-prompt, `fork`+exec loop, syscall microbench,
   `dpkg-query` over ~400 packages, `apt-get -s install` simulation,
   compile a C hello-world with gcc, RSS of the host process.
4. Signals, pty resize (SIGWINCH), shared memory (`/dev/shm` file passed
   to host), persistence across kill/restart, clean poweroff.
5. systemd: attempt `systemd` as PID 1; record exact failure point if any.
   Not a gate for proceeding — DebAI currently runs no init — but a
   data point for the roadmap.

Packaging note: the kernel module and distro image are pure **data**
payloads (loaded by Wasmtime host code), so they are fully
.deb-updatable via GitHub Releases + APT with signed manifests and
atomic activation from the Android-side maintainer — only the thin
Wasmtime host library is an APK-resident executable. See
`RUNTIME-PACKAGING.md`.

Gate to Phase 4 benchmarking: Debian 13 + dpkg + Debup working in the
prototype with persistence, with raw logs kept.
