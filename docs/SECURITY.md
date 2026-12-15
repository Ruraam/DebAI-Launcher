# Security — package protection, update integrity, secrets

## Essential packages cannot be removed

Two layers, neither of which bypasses APT/dpkg's own protections:

1. **UI**: the packages screen shows Essential/Protected/core packages
   as required (no remove action), and the drawer offers uninstall only
   for apps whose owning package is removable (`AppRemovals`).
2. **Backend**: `Apt.remove` refuses when the target is protected, and
   refuses when a simulated `apt-get -s purge` shows the removal would
   also take a protected package with it. Protection is computed from
   dpkg's own flags (`Essential: yes`, `Protected: yes` in
   `/var/lib/dpkg/status`) plus a small critical set (`apt`, `dpkg`,
   `bash`, `dash`, `libc6`, `base-files`, `base-passwd`, `debup`,
   `libapt-pkg6.0`, `tar`, `gzip`) plus the bootstrap core set minus
   explicitly optional packages (`btop`). No `--force` flags anywhere.

Drawer uninstall of a *program file* (`AppRemoval.Program`, e.g. a
leftover cliamp binary) only deletes files DebAI itself placed outside
dpkg's ownership; package-owned removals always go through APT above.

## Update integrity

- APK: persistent debug signing key for validation builds
  (`vars.DEBUG_CERT_SHA256` checked in CI on every build), same
  `applicationId` (`dev.debailauncher`), versionCode strictly
  increasing. Release signing stays with the maintainer's upload key.
- Rootfs: pinned by checksum (CI-built tarball, verified on device at
  setup), Debian archive signed by the Debian keyring
  (`Signed-By:` in the sources list written by Bootstrap).
- Debup packages: `debup` itself is checksum-pinned in Bootstrap;
  Debup verifies GitHub release checksums and can inspect maintainer
  scripts before installing (`dbp inspect`). Nothing is fetched over
  plain HTTP; no Sid/Testing/Ubuntu repositories are added.
- Downloaded components in the APK (proot patches, libghostty-vt,
  sherpa-onnx) are pinned by version and hash in their fetch scripts.

## Secrets and personal data

- No tokens, keys or credentials ship in the APK or the guest seed
  files; the TimeMachine script refuses trees containing secret-shaped
  material (`scan_secrets`).
- Widget `persist` values and `secret` states live in launcher-private
  storage, never in guest files a backup would carry away silently.
- The maintainer's reference install is never used as a test
  environment for destructive operations (see ANDROID-TIME.md,
  "Maintainer-device rule").

## Known residual risks

- The guest runs as root under proot by design (single-user device
  launcher); Android sandboxing is the boundary, not guest users.
- Debup installs maintainer scripts from GitHub releases: `dbp inspect`
  exists for that reason, and essential-package protection does not
  extend to a malicious-but-valid package the user chose to install.
- The wallpaper and store-widget licenses listed as CONFIRM in
  LICENSE-MATRIX.md are the only redistribution unknowns.
