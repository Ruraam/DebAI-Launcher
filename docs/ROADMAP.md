# Roadmap — brief

[Backend14 (`3df86bf2`)](BACKEND14.md) is the experimental reference for
the tested Galaxy S24+ scenarios. See the [ordered Backend15 priorities](RUNTIME-ROADMAP.md).

History and phase reports live in `docs/phase0/` and `PHASE1-REPORT.md`.
This page is the current forward view (Dec 2026, after 1.21.0).

## Done

- Debian 13 rootfs (APT-only base), Debup-tracked GitHub `.deb`s,
  Android Time as the first-launch experience (1.20.1).
- Upstream 1.21.0 selective sync: animated wallpapers, locales
  (zht/Thai/Czech/Hungarian strings + Voice), drawer uninstall with
  Essential/Protected-package protection, terminal-app drawer entries,
  shader/voice freeze fixes, ghostty-vt 1.1.0 (see
  `UPSTREAM-1.21.0-AUDIT.md`).
- Official Debian swirl in Fetch and guest; btop narrow-terminal fix.

## Next

1. **Debup as the update frontend.** `dbp upgrade` already covers both
   sources in one run (verified by dry-run on the reference device:
   `apt dist-upgrade` for trixie packages, then every Debup-tracked
   GitHub package — debup, uraam, bottom, termscp). APT/dpkg stays the
   transaction backend underneath; Debup is the unified update
   interface the launcher surfaces: check and apply through the
   launcher's update flow (dry-run first, maintainer-script inspection
   on request), report failures without touching APK/rootfs state. No
   rootfs reset, no APK reinstall involved.
2. **Guest glue as a Debup `.deb`** (`debai-guest`): the
   launcher-seeded `/usr/local/bin` glue, TimeMachine and the swirl,
   versioned and installed via Debup; the APK seeds an equivalent
   bootstrap copy only until the package is present, and requires a
   minimum bridge version instead of force-rewriting (see
   ROOTFS-DESIGN.md and COMPATIBILITY-MATRIX.md).
3. **Emulator job (PLANNED)**: an independent Android emulator in CI
   for clean first-launch/no-Linux checks. Until it exists those
   validations stay PLANNED and never run on the reference device.
4. **Rootfs slimming for future installs only**: optionalise the
   recorded candidates in ROOTFS-DESIGN.md (measured, one at a time,
   with the widget/interface impact checked first).

## Later / separate chantiers

- **Xclipse GPU port to Debian** — `XCLIPSE-DEBIAN-PORT.md` steps X1–X6
  (rebuild against glibc ≤ 2.41, same pins/patches, hardware probes).
  Explicitly not in the 1.21.0 sync.
- **Desktop mode** (nested Wayland compositors) — `DESKTOP-MODE.md`.
- **Firefox** — paused by maintainer decision; not part of any phase
  above.
- **Final APK optimisation** — after feature stabilisation, per the
  maintainer's sequencing.
- **License confirmations before public release**: wallpaper rights and
  the store widget license (LICENSE-MATRIX.md).

Device rule for everything above: in-place APK updates only, persistent
signature, `dev.debailauncher`, never an uninstall of the reference
install (see ANDROID-TIME.md).
