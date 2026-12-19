# Benchmarks — protocol and PRoot baseline

No comparative claim is made in this document. It fixes the protocol
(Phase 4) and records the **PRoot baseline measured on the reference
device during Phase 0**, so later engine numbers have a same-device
anchor. Unkernel/UML columns stay `NOT MEASURED` until their prototypes
run this exact protocol.

## Protocol (adopted from the UML author's harness methodology [V])

- **Interleaved conditions, never blocked runs**: alternate engines/
  modes round-robin so thermal drift hits all equally; medians, never
  means (≥7 rounds per condition).
- **Compute validator**: a pure-userspace arithmetic benchmark must agree
  across conditions within 5% (and jitter <8% within a condition),
  otherwise the whole table is discarded — if identical instruction
  streams differ, the machine moved, not the engine. (UML guest compute
  is native by construction, so this also catches frequency-ramp noise;
  under Unkernel the validator instead measures kwemu throughput and
  must be reported separately.)
- **Manifest per run**: engine binary hash + `git HEAD`, kernel config
  hash, device model/SoC, host kernel, page size, cpufreq policies,
  battery level/charging, thermal state if readable, room conditions
  noted. Raw TSV kept; tables derived from TSV only.
- **In-app, not `adb shell`**: numbers must come from inside the launcher
  process (unpinned, unboosted, zygote seccomp applied). `adb shell`
  numbers may be collected as a secondary reference but never compared
  directly with in-app ones.
- **Page-size honesty**: fault benchmarks report per-page *and* per-MB;
  a 16K guest page is 4× a 4K page (the upstream author's own cautionary
  tale [V]).

## Workloads

| # | Workload | Command shape | What it stresses |
|---|---|---|---|
| W1 | Cold start | boot engine → prompt / `dbp --json stats` exit | kernel/init/startup |
| W2 | Warm shell | `bash -c true` | exec path |
| W3 | Fork+exec loop | 20× `/bin/true` from bash | process creation under interception/emulation |
| W4 | Syscall microbench | C bench: getppid, openat, pipe, fault-around (per-MB) | interception cost |
| W5 | Multithread | C bench: 4 threads × compute + futex ping-pong | threading/scheduling |
| W6 | dpkg metadata | `dpkg-query -W` (~400 pkgs on reference rootfs) | file churn, openat |
| W7 | APT simulation | `apt-get -s install <small>` after `apt-get update -qq` (network noted) | solver + file IO |
| W8 | Debup search | `dbp --json search fastfetch` (multisource) | bash+jq fan-out, network |
| W9 | Debup stats | `dbp --json stats >/dev/null` | bash startup (our daily GUI cost) |
| W10 | Disk | `dd` 64 MiB seq write/read on guest disk | block path |
| W11 | Network | `curl -o /dev/null https://deb.debian.org/...` fixed object | net backend (Wisp/direct/passt noted) |
| W12 | Compile | gcc hello-world + a small C project (`make -j4`) | sustained CPU |
| W13 | Agents | `opencode --version`, `codex --version`(if present), then a scripted trivial prompt round-trip where network/secrets allow — **no secrets copied into experimental guests**; use a throwaway config or skip the round-trip and say so | runtime startup |
| W14 | Memory | idle RSS of engine host process; RSS under W12 | footprint |
| W15 | Energy/thermal | battery % delta + `dumpsys thermalservice`… only if readable without privileges; otherwise recorded as unavailable | cost |

## PRoot baseline — measured 2026-12-16, this device, inside the guest

Conditions: Galaxy S24+ (Exynos 2400), host kernel
`6.1.157-android14-11`, 4K pages, guest = the shipping Debian rootfs
under PRoot, hyperfine 2.0.0 in-guest, 15 runs + 3 warmup, unpinned,
single session (not interleaved — protocol above applies from Phase 4).
These numbers include PRoot's own overhead (they are "what the launcher
feels"), which is exactly the baseline that matters.

| Workload | Mean | σ | Max |
|---|---|---|---|
| `true` (W2-class floor) | 1.4 ms | 0.5 ms | 2.7 ms |
| `bash -c true` (W2) | 2.8 ms | 0.1 ms | 3.2 ms |
| `bash -c 'for i in $(seq 20); do /bin/true; done'` (W3) | 33.8 ms | 1.4 ms | 38.2 ms |
| `dbp --json stats >/dev/null` (W9) | 779 ms | 32 ms | 847 ms |

Memory (hyperfine's max-RSS of the child): `true` 1.1 MiB, bash 2.6 MiB,
`dbp stats` 50.2 MiB. W4/W5/W6/W7/W8/W10/W11/W12/W13/W15 under PRoot:
NOT MEASURED yet — to be filled by the same Phase-4 run that measures
the prototypes, interleaved.

## Results table (Phase 4 will fill)

| Workload | PRoot | Unkernel+Wasmtime | UML arm64 (seccomp) | UML arm64 (ptrace) |
|---|---|---|---|---|
| W1 cold start | — | Debian prompt after first download ≈33 s wall incl. 78 MB download; kernel `/init` at guest-time 0.05 s [M] | NOT MEASURED | NOT MEASURED |
| W2 warm shell | 2.8 ms [M] | 15 ms median (same-script method; see below) | NOT MEASURED | NOT MEASURED |
| W3 fork/exec ×20 | 33.8 ms [M] | 15 ms median (same-script) | NOT MEASURED | NOT MEASURED |
| W4 syscall/openat/fault (per-MB) | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| W6 dpkg-query | 8 ms (same-script) [M] | 29 ms median (same-script) | NOT MEASURED | NOT MEASURED |
| W7 apt simulation | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| W8 dbp search | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| W9 dbp stats | 779 ms [M] / 750 ms same-script | 971 ms median (same-script) | NOT MEASURED | NOT MEASURED |
| W12 compile | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| W14 idle RSS | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |

Same-script comparison 2026-12-16 (`bench.sh`, external `date`
deltas, medians of 3, warm): PRoot guest — W2 6 ms, W3 30 ms,
W6 8 ms, W9 750 ms. Unkernel Debian guest (Node 26 host inside the
PRoot guest, kwemu-emulated user code) — W2 15 ms (×2.5 slower),
W3 15 ms (×0.5, **2× faster than PRoot**: real-kernel fork path),
W6 29 ms (×3.6 slower), W9 971 ms (×1.3 slower). Contexts differ
(Unkernel numbers include Node+PRoot mediation of the host process);
treat as directional until the Wasmtime in-app prototype repeats them.

Upstream anchors (different hardware/host, **not** comparable with the
table above): UML on Poco F3 — syscall 2.0 µs vs PRoot 0.166 µs vs
native 0.079 µs; openat 4.5 µs vs PRoot 28 µs; fork+exec 1177 µs vs
PRoot 516 µs [V]. Unkernel under Node — getppid ≈170 ns, fork+exit+wait
≈60 µs, integer throughput ≈250–300 MIPS, JIT 1.6–2.3× over its
interpreter, "CPU-heavy programs well behind native" [V].
