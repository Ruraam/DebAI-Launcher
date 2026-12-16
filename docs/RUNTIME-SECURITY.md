# Runtime security — threat model per engine

Constraints inherited (non-negotiable): no Android root, no ROM/kernel
changes, no weakening of Android protections, no secret copying into
experimental guests, `dev.debailauncher` + persistent signature,
Android 10+.

## Assets and adversaries

Assets: the phone's files/photos/messages (mediated by Android
permissions today), the launcher's stored tokens (GitHub PAT for Debup,
device-link material), other apps' data, network reachability (home LAN).
Adversary: a compromised or malicious guest program/package (supply-chain
. deb, malicious agent skill), and a buggy/malicious guest kernel.

## Per-engine exposure

| Engine | Guest→host surface | Worst case on guest compromise |
|---|---|---|
| PRoot (current) | Guest runs with the app's UID under ptrace; path bindings are conventions PRoot enforces in user space | Guest code ≈ app code privileges (it already has ~everything the app has, by design) |
| Unkernel/Wasmtime | Wasm linear memory + explicit host imports (console socket, disk file, ethernet frames, clock/rng) in an isolated permission-less process (wlinux model [V]) | Host process memory-safe boundary; escapes require a Wasmtime/kernel-module bug. Kernel Wasm trap = DoS only |
| UML arm64 | Guest kernel runs in our process; interception via ptrace/seccomp signals; stub process per guest mm | A guest-kernel exploit = code exec with app UID. The guest kernel is the TCB and it is huge — treat the engine process as disposable and permission-minimal |
| AVF/pKVM | Hypervisor boundary | Strongest; unavailable to us (see audit) |

## Mandatory design rules for any experimental engine

1. **Isolated process, minimal permissions** (wlinux pattern): the engine
   process gets no `INTERNET` permission of its own unless the net
   backend requires sockets in-process; all file access goes through
   explicitly shared paths (its own disk file, the Wayland socket).
2. **Fresh storage, no secrets**: experimental rootfs/disk is separate
   (see `RUNTIME-ARCHITECTURE.md`); the Debup GitHub token, device-link
   keys and agent credentials are **never copied in**. Debup inside an
   experimental guest starts anonymous; token entry is a deliberate
   user action inside that guest.
3. **Network policy stays ours**: guest egress goes through a backend we
   control (socket proxy / passt in the engine process), honouring the
   existing home-LAN stance; inbound listeners only exist if the user
   enables them (cf. wlinux `remote` off-by-default pattern [V]).
4. **Resource caps**: guest memory, process count, CPU-time watchdog and
   disk quota enforced host-side; kill path must work even if the guest
   kernel wedges (epoch interrupt + process kill, wlinux pattern [V];
   UML: kill kernel process + stub children by exe scan, like today's
   `killAll()`).
5. **W^X compliance is a security feature, not an obstacle**: engine
   binaries ship read-only in `nativeLibraryDir` or sealed memfd;
   guest-writable code never becomes host-executable. No `PROT_EXEC`
   on writable mappings, no `mmap_min_addr`/sysctl changes, no SELinux
   policy requests.
6. **Host-boundary fuzzing**: everything crossing from guest to host
   (console output, disk errors, vsock frames, Wayland messages) is
   hostile input — wlinux's stated invariant [V]. Parsers on that
   boundary get length caps and tests.
7. **Update integrity**: engine artifacts (kernel module / UML binary /
   distro image) are hash-pinned (SHA-256 checked before first use,
   wlinux `remote`/distro pattern [V]); a failed check refuses to boot
   that engine and falls back to PRoot.

## SELinux/seccomp specifics to verify on-device (Phase 2/3 probes)

- `untrusted_app_30` domain (targetSdk-driven): `execute_no_trans` on
  `app_data_file` neverallow [V]; `nativeLibraryDir` files are the
  sanctioned exec path.
- memfd-exec: `memfd_create(MFD_EXEC)` + seals works for some domains/
  builds and is denied for others in reports [V, conflicting] — probe,
  don't assume.
- Zygote seccomp: blocked syscalls trap with SIGSYS; UML seccomp mode
  and Wasmtime threading must be exercised *under* the filter [V].
- ptrace: child ptrace is available today (PRoot depends on it);
  `PTRACE_SYSEMU` availability to our domain: **[?]** probe in Phase 3.

## Verdict

Unkernel/Wasmtime has the best security shape of the two candidates
(sandboxed by construction, no ptrace, isolated process); UML trades
isolation for native speed and must be contained by process isolation
and caps. Both are strictly better-contained than PRoot's "guest ≈ app"
model *if* rule 1–2 are implemented — which is also why neither
prototype may touch the shipping rootfs or its secrets.
