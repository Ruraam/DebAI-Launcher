# Android Time — default experience (2026-12-15)

DebAI-Launcher ships Android Time as its first-launch experience: the
bundled widget set, the three-page layout, the `android-time` theme
(palette and wallpaper) and the style that goes with them. Nothing here
needs Linux installed: the launcher seeds style, layout, widgets and
theme on first launch, and Linux-only actions open the install sheet
until the Debian setup has run.

## How it seeds, and what updates never touch

Everything goes through the existing update mechanisms
(`docs/ARCHITECTURE.md`, "Updates"):

- Widgets (`assets/widgets/*.owl`): `Policy.Seeded`. A fresh install gets
  the Android Time set; an edited widget is never overwritten, and a
  deleted one stays deleted.
- `home/layout.toml`: `Policy.Seeded` (written while missing and never
  recorded). An existing layout is left exactly as it is.
- `themes/android-time.toml` (bundled palette for the theme choices) and
  a seeded user theme (`user-themes/android-time/colors.toml` →
  `~/.config/omarchy/themes/android-time`, `Policy.Seeded`), so the theme
  also exists as a user theme the guest can render configs from.
- `backgrounds/android-time/time.jpg` → `~/.config/omarchy/backgrounds/android-time/time.jpg`,
  `Policy.Seeded`. With no `background =` in the seeded style (as on the
  reference install), the launcher shows the theme's first background.
- `style/style.toml`: seeded only in `StyleStore`'s first-launch branch,
  and only when there were no legacy preferences to import
  (`initialStyle`). An existing `style.toml` is never rewritten by this.
- `DEFAULT_THEME` is now `android-time`, so a theme unset in `style.toml`
  falls back to Android Time instead of Tokyo Night.
- TimeMachine: `assets/timemachine` (the Debian bash+`jq` adaptation) is
  seeded `Policy.Seeded` to `~/.local/share/omalauncher-timemachine/tm`
  in the guest. No repository, snapshots or profiles ship; `tm init`
  (run by its `status` source) creates a fresh history per user.

Existing installs upgrading keep their style, layout and edited widgets;
untouched seeded widgets take the Android Time versions, and the new
widget files appear (the launcher places them by `page:`/`order:`), which
the user can move or remove like any widget.

Weather defaults in the shipped `10-today.owl`: city unset (auto, then no
location until the user allows it or types a city), provider
`open-meteo`, unit auto. Runtime `persist` values are the launcher's,
never shipped.

## The Debian swirl

`assets/debian-swirl.svg` is the official Debian open-use logo without the
label (`openlogo-nd.svg` from <https://www.debian.org/logos/>), kept
verbatim at `assets/licenses/debian-openlogo-nd.svg` (SHA-256
`89a3ca1a1bc91610edcc637457e7275a159309f4621829b2a0170e28970cac20`);
`scripts/debian-logo.mjs` regenerates the cleaned file (paths only, tool
markup stripped) and `DebianLogoTest` pins both to the same path data.

Copyright (C) 1999 Software in the Public Interest, Inc.; the swirl was
created by Raul Silva. The open-use logos are under the LGPL-3.0-or-later
or CC-BY-SA-3.0 (see the logos page); the attribution is listed in
Settings → Licenses. The widget tints the swirl with the theme accent
(the `tint` of an `Image`), which is a color variant of the logo; the
geometry and proportions are the official ones (viewBox
`0 0 87.041 108.445`). It is seeded into the guest at
`~/.local/share/omalauncher/debian-swirl.svg` (`Policy.Owned`) for the
Fetch widget to draw.

## Licenses and redistribution checks

- Widgets derived from the upstream MIT widgets keep their upstream
  attribution in `meta`/file headers where present (drawer, keybar,
  strip, today, fetch and the TimeMachine widget `98-timemachine.owl`,
  MIT). The Android Time widgets are the maintainer's own work on top of
  those, under the repository license.
- `market-app-simonschubert-linux-commands.owl` comes from the widget
  store (Simon Schubert). Its store license was not re-verified for this
  integration: **confirm before a public release** that redistribution
  inside the APK is allowed; until then it is the one asset to re-check.
- The wallpaper `backgrounds/android-time/time.jpg` (SHA-256
  `2a37e6eeaede2cde41afa410aa7ea4fd5d2ea620cc570a25d35b902723455397`) is
  the maintainer's personal "Time" image, from which the palette was
  derived. Its source and rights are **not documented** (see the original
  export's `LICENSES.md`): confirm the rights before publishing a release
  that contains it, or drop `assets/backgrounds/android-time/time.jpg`
  and the seeded file with it — the theme then falls back to its colors.
- The icon pack named in the seeded style
  (`com.italiano.simplyadaptive`) is an Android app looked up on the
  device at runtime; no assets of it ship.
- Fonts are the guest's DejaVu/JetBrains Mono packages (already in the
  rootfs release), not bundled here.

## Validation

- `owl-check` on the running install (the reference configuration):
  every widget compiles; Fetch (tile and panel) and météo previews match
  the reference, including the official swirl and `317 (apt)`.
- Unit tests added: btop wrapper (no `-c`, narrow config home), Debian
  logo provenance, first-launch style seeding.
- CI on the integration PR was green (unit tests, C sanitizers, lint,
  persistent signature and versionCode 57 check), and `build-apk.yml`
  built the full foss debug APK with proot on `main` (signature and
  badging verified by the workflow). The maintainer installed 1.20.1 as
  an in-place update on the reference device and confirms it runs
  correctly; style, layout and TimeMachine history survived the update
  unchanged.

Maintainer-device rule, from the 1.20.1 migration: the reference
install is never uninstalled, wiped or re-signed for testing — updates
are in-place APK installs with the persistent signature and the same
applicationId only, and default-initialisation is covered by automated
tests and CI. A clean-environment first launch (no Debian installed
yet) is **PLANNED**: it may only run in an independent emulator (none
is wired into CI yet), never on the reference install, and its absence
does not block development.
