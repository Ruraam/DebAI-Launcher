# Runtime licences — redistribution obligations

Audit snapshot 2026-12-16. This is an engineering inventory, not legal
advice; re-check at release time. Rule for every engine: **no artifact
ships without its licence texts in the app** (pattern: wlinux ships
`assets/licenses.txt` concatenated from components and shows it in
Settings › About › Licences [V]; our app already has a Licences screen).

## Inventory

| Component | Licence [V] | Obligation when we redistribute |
|---|---|---|
| Linux kernel (any engine: UML branch, Unkernel `arch/wasm`, LKL) | GPL-2.0-only (some files dual-licensed; tree default GPLv2) | Ship the exact corresponding source for the kernel binaries we distribute (or a written offer + repository), include licence + copyright notices, keep `COPYING`/NOTICE. Kernel modules we ship separately are separate works under their own terms — the usual `EXPORT_SYMBOL` picture; pin and document what we load |
| `linux-um-arm64` series (38 commits on 7.2-rc4) | GPL-2.0 (same as kernel) [V] | Same as kernel; keep per-commit DCO/authorship when vendoring/rebuilding |
| Unkernel SDK (TypeScript/JS host) | MIT [V] | Notice retention. (We likely write our own host layer and may not redistribute the SDK at all.) |
| Unkernel kernel module + kwemu | GPL-2.0 [V] | As kernel: corresponding source for the exact `.wasm` we ship (build from the pinned tag; publish our build patches) |
| Wasmtime (runtime + Cranelift) | Apache-2.0 WITH LLVM-exception [V] | Apache notice + licence text; the LLVM exception means linking Wasmtime into our (closed-source-tolerant) binary does not extend copyleft to our code. The *guest kernel module* remains a separate GPL program interacting at arm's length |
| wlinux (reference app only; we do not import its UI) | MIT for app code; kernel separately GPL-2.0 [V] | If any wlinux code is adapted: MIT notices. Its pattern for licence bundling is the model |
| passt (UML networking backend; Generic-Net probe builds upstream `7380393df27ec3ae4aacb40b6f9f25f75a11acf5` with `patches/passt/passt-bionic.patch`, from Raymer8639's fork at `a047b53f92007c87426135625df9f90fb13ec650`) | GPL-2.0-or-later [V] | As GPL program: ship the built binary only with the corresponding source offer — upstream snapshot URL/checkout commit, our patch file and the CI build recipe (`.github/workflows/uml-probe-apk.yml`) together are that offer for the probe APK; record the same in the release provenance. The prepatched Android mode weakens passt's namespace isolation (seccomp and capability clamp remain); that trade is documented in `UML-INTEGRATION.md`, it is not a licence change |
| umnet framing bridge (zalexdev `tools/um-arm64/harness/umnet.c`, dual-stack evolution from Raymer8639's fork, pinned by commit + SHA-256 in the probe workflow and fetched at build time, never vendored as an opaque binary) | GPL-2.0 [V] | Corresponding source is the pinned file itself (hash-verified download in CI); keep its header when the permanent launcher grows from it |
| Debian 13 packages inside any guest | Per-package (mostly GPL/LGPL/Apache/BSD mix) | Handled by Debian's own `/usr/share/doc/*/copyright` inside the guest; our Licences screen already lists guest-relevant components for PRoot — extend per engine if/when shipped |
| BusyBox (reference shells) | GPL-2.0-only | n/a unless shipped |

## Practical consequences for the project shape

1. **Optional-download engines fit licensing better than bundling**:
   a hash-pinned engine artifact fetched on opt-in (Phase 6) still
   counts as redistribution — source offer must accompany the download
   (link/repository per artifact version), recorded in the app's
   Licences screen.
2. **Build, don't blob**: for UML we build from the pinned branch with
   the NDK; for Unkernel we should rebuild `unkernel.wasm` from the
   pinned tag with our patches (if any) rather than redistributing
   upstream's binary opaquely — that also satisfies "corresponding
   source" mechanically (our CI publishes the tree).
3. **Keep components separable**: engine host code (our licence choice)
   talks to the GPL kernel module through files/sockets/Wasm imports —
   the same arm's-length interaction wlinux uses. Document the boundary
   in each engine's directory README when built.
4. Debup itself remains Bash under its existing licence terms; no engine
   work changes that.

## TODO before any experimental artifact is downloadable

- [ ] Machine-readable component inventory (name, version, licence,
      source URL, artifact SHA-256) generated at build time.
- [ ] Licences screen entries for kernel/wasmtime/passt-if-used.
- [ ] Published source repositories (or written offers) for every
      GPL binary we distribute, keyed by artifact hash.
- [ ] NOTICE file in the engine artifact itself.
- [ ] Signed manifest + `provenance.json` (source tag/commit per
      artifact) shipped and checked at activation time
      (`RUNTIME-PACKAGING.md`).
