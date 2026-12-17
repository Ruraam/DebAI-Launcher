# Runtime packaging and maintenance — engines as independent .deb payloads

Phase 0 design (added as a Phase-0 architectural requirement). Goal: the
embedded Linux engine can be installed, updated, repaired and rolled back
**without rebuilding the APK** and **even when the guest Debian does not
boot**, driven from Debup and the Debup Centre. No implementation in this
phase; this document fixes the constraints the Phase 2/3 prototypes must
probe before any packaging promise is made.

## The hard constraint first: Android will not exec what a .deb installs

A `.deb` installed by APT lands in the guest rootfs — i.e. in the app's
*writable* private storage. AOSP SELinux neverallows `untrusted_app_29+`
(targetSdk ≥ 29) `execute_no_trans` on `app_data_file` [V], and the
linker only dlopens from the PackageManager-owned `nativeLibraryDir`.
Therefore:

- **No host-side executable may be `execve`d or `dlopen`ed directly from
  files extracted by a .deb.** This kills the naive design ("dpkg installs
  a new UML kernel binary, Android runs it") and must shape the split
  below. (Downgrading targetSdk to ≤28 to regain `execute_no_trans` is
  rejected: Play/Android-version support and security posture.)
- The two sanctioned materialisation paths for host executables are:
  1. **Sealed memfd**: the Android-side maintainer copies verified bytes
     into a `memfd`, seals them write-free (`F_SEAL_WRITE`), and either
     `execveat`s it (UML kernel/stub are PIE processes) or `dlopen`s it
     by fd (`android_dlopen_ext` + `ANDROID_DLEXT_USE_LIBRARY_FD`,
     API 29+). Caveat: `MFD_EXEC` (kernel ≥6.3, needed for memfd exec on
     newer Android) **does not exist on our host kernel 6.1.157 [M]**,
     and field reports conflict on whether sealed-memfd exec is denied
     to `untrusted_app` on some builds [V]. → **Phase-3 probe, gate G-P1.**
  2. **Split APK channel** (fallback): the engine is delivered as a
     separate same-signature split APK; PackageManager extracts its
     `lib-*.so` into `nativeLibraryDir`, the sanctioned exec location.
     Works without Play if the user installs the split manually. This is
     "update without rebuilding the *main* APK", though not without
     installing *something* signed.

## Payload classes (the decoupling that makes .deb distribution honest)

| Class | Contents | Exec needs | .deb-updatable? |
|---|---|---|---|
| **D — data payloads** | Unkernel `unkernel.wasm` kernel module, distro erofs/ext4 images, guest rootfs files, UML guest disk template | None: read as files by host code already in the APK | **Yes, fully.** This covers the chosen engine's kernel and OS image whenever the host runtime in the APK can interpret them |
| **X — executable payloads** | UML `linux` kernel binary + `libstub.so`; a future Wasmtime host `.so`; a custom kernel binary | Sealed-memfd materialisation (probe G-P1) or split-APK channel | **Conditionally** (G-P1 result decides); until probed, updates to X-class components go through the split-APK channel |

Recommended split per engine:

- **Unkernel**: X = thin Wasmtime host library statically linked into a
  small APK-side `libenginehost.so` (stable JNI ABI, updated only with
  the APK); D = `debai-unkernel-engine.deb` (kernel .wasm + manifest) and
  the Debian image `.deb`. Kernel updates are then pure .deb updates —
  the strongest packaging story of the candidates.
- **UML**: X = kernel binary + stub (memfd-sealed per boot, or split-APK);
  D = guest disk/rootfs `.deb`s. If G-P1 fails, UML kernel updates ride
  the split-APK channel while rootfs/Debian updates stay .deb.
- **Future custom kernel**: same rule by construction — the kernel
  artifact's class is decided by how the host loads it, recorded in its
  manifest.

## Package layout (guest-visible, inert by design)

One `.deb` per engine, installed into the guest **as data only**:

```
/usr/lib/debai/<engine>/            versioned payloads live here as files
/usr/lib/debai/<engine>/versions/<engine-version>/   (manifest.json inside)
```

- `debai-unkernel-engine` — kernel module + `manifest.json`
  `{engine, engine_version, kernel_version, host_abi_min, host_abi_max, sha256…}`
- `debai-uml-engine` — kernel binary + stub + manifest (same schema)
- `debai-debian13-image` — shared guest Debian image/disk template,
  engine-neutral where the format allows (ext4), per-engine where not

Guest maintainer scripts **never** execute host binaries, flip host
pointers, or phone home to Android: a .deb is inert until the
Android-side maintainer activates it. This is both the anti-circularity
rule (below) and a security rule (guest dpkg scripts are untrusted input
to the host — `RUNTIME-SECURITY.md`).

## Anti-circularity: maintenance lives on Android, guest is optional

```
Debup Centre (Android UI)
        │
LinuxEngineMaintainer (Android service, Kotlin — the ONLY activator)
  ├─ reads payloads from the guest rootfs mapping (hostFile) — no boot needed
  ├─ or downloads the .deb itself over HTTPS (repair path when guest is dead;
  │    Android-side ar+tar .deb extractor, commons-compress already present)
  ├─ verifies hashes/signatures independently of guest apt
  ├─ trial-boots the staged version headless (gate = marker in console log)
  └─ flips the active-version pointer atomically; rolls back on failure
        │
filesDir/engines/<engine>/
  versions/<v>/…        immutable staged/active payloads (copied out of guest)
  current.json          {active_version, previous_version, state}  ← Android-owned
  staging/              verified-but-not-yet-active payload
```

- The guest never writes `current.json`; the maintainer never needs the
  guest alive to *repair* (extract/verify/rollback are pure Android file
  operations). Booting is only needed for the trial gate and real use.
- If Debian is so broken it cannot boot, the Centre still shows: staged
  version, active version, previous version, and actions **Activate**,
  **Restore previous**, **Reinstall engine** (fresh download path).
- Debup (guest bash) is a *reporter*, never an activator: `dbp` may read
  the staged manifest inside the guest and report "engine update staged:
  X (activate in the Centre)". Activating from CLI inside the guest is
  deliberately not offered — it would recreate the circular dependency.

## Atomic deployment and automatic rollback

1. **Stage**: copy payload into `staging/<v>/`, verify SHA-256 against
   the signed manifest, verify manifest signature (below). Any mismatch
   → discard staging, keep current. Version dirs are immutable once staged.
2. **Trial boot**: boot the staged engine headless with a timeout; the
   verdict is a marker string in the guest console log (the UML harness
   pattern [V]: never trust exit status alone) plus a zero-`BUG:` scan.
3. **Flip**: write `current.json.tmp` → fsync → `rename()` over
   `current.json` (atomic on the same filesystem). This single rename is
   the commit point; a crash anywhere leaves either old or new active.
4. **First-real-boot health check**: guest must reach its ready signal
   (host-command channel answers a ping) within N seconds of first boot
   on the new version; otherwise the maintainer flips back to
   `previous_version` automatically and surfaces the failure in the
   Centre. Previous version dir is retained until the new version has
   passed one full boot + user session exit cleanly.

Retention: keep active + previous (2 versions) by default; user-triggered
cleanup of older ones. Disk quotas per engine dir with a hard cap surfaced
in the Centre.

## Cryptographic verification (trust nothing the guest says)

- **APT channel** (normal updates): engine .debs come from our APT
  repository (signed `Release`/`InRelease`), so guest apt verifies before
  install — necessary, not sufficient.
- **Android channel** (activation): the maintainer re-verifies
  independently — payload SHA-256 from a **detached-signed manifest**
  (Ed25519/minisign-style) whose public key is embedded in the APK, plus
  the manifest fields (host ABI range, kernel version, source commit).
  APT repo signing key and manifest signing key are separate; public
  parts live in the APK (rotation rides APK updates, acceptable because
  keys rotate rarely and the APK is the trust anchor anyway).
- **Provenance record**: each staged version dir keeps
  `provenance.json` {artifact URL, sha256, signer fingerprint, fetched
  via guest-apt|android-direct, timestamp} — shown in the Centre's engine
  section for auditability.
- GitHub Releases hosts the same artifacts + `SHA256SUMS` + signatures
  (the pattern Debup 4.2.3 already uses); the APT repo and the release
  must carry identical hashes for a given version — the maintainer
  checks the manifest hash, so a mismatch between channels is detected,
  not silently trusted.

## Version compatibility

| Layer | Versioned as | Checked by |
|---|---|---|
| Launcher engine-host ABI | integer `host_abi` in the APK (`libenginehost` JNI) | payload manifest `host_abi_min/max` at activation; incompatible → refuse to stage, Centre explains |
| Engine payload | `engine_version` (independent semver per engine) | maintainer; Debup centre Mises à jour lists it like any APT package |
| Kernel inside payload | `kernel_version` (e.g. Linux 7.2-rc4+um-arm64 patchset N, or unkernel tag) | recorded in manifest + provenance; displayed in Centre |
| Guest Debian image | `debai-debian13-image` version | independent of engine version; engine manifest declares compatible image range |

Rule: compatibility is **enforced Android-side at activation**, never by
guest package `Depends:` (the guest cannot know the APK's ABI). Guest
`.deb`s declare no dependency on host components; the manifest is the
contract. Mismatch outcomes: refuse activation (keep old active), never
half-activate.

## Distribution

- **GitHub Releases**: per-engine artifacts (`.deb`, payload tar,
  `SHA256SUMS`, detached signatures, source tag). Same release hygiene
  as Debup.
- **APT repository** (guest-visible): engine `.deb`s published alongside
  Debup's stable line but versioned independently and **only promoted
  after the Phase-8-style gates for that artifact**; the experimental
  engines' repo pocket stays out of the default guest sources until the
  user opts in from the Centre.
- **Split-APK fallback channel** (X-class if G-P1 fails): same-signature
  engine split APKs published with the release; installer action from
  the Centre opens the system installer. No Play dependency.

## Debup / Centre integration surface (design, Phase 6)

- **Centre Mises à jour**: engine `.deb`s appear as ordinary APT updates
  (staged ≠ active is shown distinctly: "staged — activate?" after the
  .deb lands in the guest).
- **New Centre section "Moteur Linux"** (back-arrow section like the
  others): active engine + versions (kernel, host ABI, provenance),
  staged version with **Activate** (trial-boots first), **Restore
  previous engine**, **Repair/Reinstall engine** (Android-side download),
  storage used. All actions run in the Android maintainer; none require
  a booting guest.
- **Debup CLI**: read-only reporting only (`dbp` shows staged manifest if
  present). No guest-side activation command, by design.

## Probes that gate the packaging promises (run in Phase 2/3)

- **G-P1 (memfd exec)**: sealed-memfd `execveat` of a trivial PIE and
  `dlopen`-by-fd of a trivial `.so` from our app domain on this device.
  Pass → X-class .deb updates viable. Fail → split-APK channel for X.
- **G-P2 (Android .deb extraction)**: ar+tar.xz extraction in Kotlin
  (commons-compress) of a real engine `.deb`, hash-verified, no guest.
- **G-P3 (atomic flip + rollback drill)**: stage a dummy payload, flip,
  force trial-boot failure, confirm automatic rollback and intact
  previous boot — exercised in the prototype before any real engine.

## Licence note

Per-artifact source offers follow `RUNTIME-LICENSES.md`: every GPL
payload ships with its source repository/tag recorded in
`provenance.json` and linked from the release and the Licences screen.

## Backend10 guest update contract

The APK carries the Android executables, native bridges and a bootstrap copy
of debai-uml-supervisor 0.1.4 for offline upgrades of existing images.
The same Debian recipe installs it on new images. The supervisor and PID 1
shutdown helper evolve together. Debian version comparison preserves newer
installations. Protocol v1 requires hello v1, a dedicated serial channel and
bye after child cleanup. Reject unknown versions. A newer package must keep
the v1 interface and both executable paths while these APKs are supported.
This is a compatibility check. Capability negotiation remains future work.

Publish from a tagged GitHub Actions build after guest tests, archive the
.deb and SHA-256 by version, then promote the tested bytes to the owner's
signed APT repository with protected signing credentials. Verify InRelease,
install and upgrade through APT and Debup, and test interrupted configuration
on a disposable copy before promotion. This publication path is planned.
Keep the previous signed package available for explicit recovery. Inspect
dpkg --audit and finish pending configuration before retrying. Never replace
the disk or silently downgrade to recover a protocol mismatch.

Prefer Debian dependencies. Introduce debai-runtime as a metapackage once
there are independent release cycles. Split init and networking only when
necessary. Keep guest adapters for Wayland, audio, clipboard and storage
separate from Android-specific bridges. Future sensors follow the Omalauncher
1.22.0 integration. AI tooling packages may supply dependencies while keeping
agent and mise implementations intact. Keep runtime ownership independent
of the launcher UI for future consumers. Remove bootstrap payloads only
after first install and offline recovery are covered.
