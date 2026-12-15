# Rootfs design — Debian 13 arm64, maintained by APT and Debup

Target architecture (see also `ARCHITECTURE.md` and
`XCLIPSE-DEBIAN-PORT.md` for the GPU work):

- **System**: Debian 13 (trixie) arm64 from `deb.debian.org` +
  `deb.debian.org/debian-security` only (signed by the Debian archive
  keyring). No Sid, Testing or Ubuntu repositories, ever.
- **Packages**: APT is the source of truth (`dpkg` owns everything in
  the guest except the launcher-generated glue listed in
  DEPENDENCY-MATRIX.md). Debup is the second source, for verified
  GitHub `.deb` releases only.
- **Android integration**: the launcher APK (proot, compositor, bridges,
  OWL engine, terminal engine, voice) — the only place frozen binaries
  belong, because they execute on the Android side.
- **GPU**: Xclipse port rebuilt for glibc ≤ 2.41 when it lands
  (XCLIPSE-DEBIAN-PORT X1–X6); until then the bundled Mesa Zink tarball
  stages Mali/Adreno support from APK assets, hash-checked.

## Package source priority

1. Official Debian 13 arm64 packages via APT.
2. Compatible `.deb` packages on GitHub Releases, installed and tracked
   by Debup (`dbp`), with checksum/provenance verification and maintainer
   script inspection (`dbp inspect`) before install.
3. Trusted third-party APT repositories — only when a component has no
   Debian or Debup option, and recorded in DEPENDENCY-MATRIX.md.
4. Source builds packaged as a maintainable `.deb` (built in CI from
   pinned sources, SHA-256 published, installed via Debup/APT).
5. Keeping an Omalauncher-specific component — only when nothing above
   works, with the reason recorded in the matrix.

Never mix Arch libraries into the guest, never replace Debian's glibc,
never install an unverified binary by hand when a tracked option exists.

## Guest components: from launcher-seeded files to a Debup `.deb`

Today the launcher seeds guest glue (`omalauncher`, `owl-check`,
`owl-send`, `omarchy-*`, the btop wrapper, `timemachine`, the Debian
swirl) with `ManagedFiles`. That means a guest-component fix today
needs a new APK. The migration path, in order:

1. **Freeze the contracts** (done: COMPATIBILITY-MATRIX.md — CLI JSON
   shapes, file protocols, `tm` command/JSON surface, wrapper env vars).
2. **Package `debai-guest`** (new, in this repo under `guest/`):
   `/usr/local/bin` glue + `timemachine` + swirl + guest docs, built as
   an `all` architecture `.deb` with a version (e.g. `1.21.0-1`),
   installed by `dbp` from Ruraam's GitHub releases. The APK seeds it
   only as a bootstrap fallback (first install, before Debup exists),
   at the version it was built against.
3. **Version handshake**: the guest `omalauncher version` answer gains
   a `guest` map (`debai-guest` version); the launcher requires a
   minimum and degrades (feature-off, install sheet) below it instead
   of breaking. `ManagedFiles` `Owned` seeding of those paths is then
   retired step by step (rootfs step id bump, existing installs migrate
   by installing the `.deb` over the seeded files — same paths, dpkg
   takes ownership).
4. **`dbp upgrade` then maintains the guest glue** with APT packages,
   no APK reinstall and no rootfs reset. Verified on the reference
   device (dry-run, 2026-12-15): one `dbp upgrade` runs
   `apt dist-upgrade` for the trixie packages and checks every
   Debup-tracked GitHub package (debup, uraam, bottom, termscp) — Debup
   is the unified update frontend, APT/dpkg the transaction backend
   underneath it. The launcher's update flow will surface exactly that
   command (see ROADMAP.md); essential-package protection applies to
   launcher-driven removals, and APT's own protections apply inside the
   dist-upgrade Debup drives.

The Mesa Zink bundle follows the same path later (`debai-mesa-bundle`
`.deb`, staged by the launcher only until the package exists).

Not in this phase: building that `.deb` pipeline for real. The design
above is the contract the packaging must satisfy; the APK-side seeding
stays as the fallback until the `.deb` is published and tested.

## Rootfs composition (future installs)

Measured on the reference install (368 packages, ~785 MB): the base is
Debian-native throughout. Fresh-install changes from this sync:
cliamp is no longer downloaded (−36 MB). Recorded candidates for a
future rootfs release (not applied retroactively to existing installs):

- `gum` (21 MB) and other prompt/eye-candy tools in CORE_PACKAGES are
  Debian-native but optional for launcher function — candidates to move
  from the base set to on-demand (drawer/Settings) if setup size matters.
- `inxi`, `whois`, `tealdeer` are small conveniences; keep or drop per
  the same rule.
- No other installed package was found to be an Arch leftover: there is
  no pacman database, no AUR helper and no `/usr/local` binary of size
  besides cliamp (deprecated) and the glue listed in the matrix.

Existing installs only ever receive safe, non-destructive migrations:
new bootstrap step ids, `ManagedFiles` policy changes, layout/style
migrations. Nothing is removed from a running rootfs by an APK update.
