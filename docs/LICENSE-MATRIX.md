# License matrix — shipped resources

Checked 2026-12-15 against the files in the APK and the guest. Anything
marked **confirm** must be cleared before a public release that
contains it; nothing flagged was silently replaced.

| Resource | License / terms | Redistribution in the APK | Status |
|---|---|---|---|
| DebAI-Launcher code (this repo) | Repository license (see `LICENSE`) | — | OK |
| Upstream Omalauncher code sync (1.21.0) | MIT (upstream) | Yes, with notices preserved | OK |
| Android Time widgets (personalized) | Maintainer's work derived from upstream MIT widgets (`meta` headers kept) | Yes | OK |
| TimeMachine widget + `tm` script | MIT (stated in `98-timemachine.owl` meta) | Yes, notice kept | OK |
| `market-app-simonschubert-linux-commands.owl` | Widget store (Simon Schubert) | **Confirm the store license allows bundling in the APK before public release** | CONFIRM |
| Wallpaper `assets/backgrounds/android-time/time.jpg` | Personal image, source undocumented (palette derived from it) | **Confirm rights before public release**, or drop the asset (theme falls back to its colors) | CONFIRM |
| Debian open logo (swirl, `openlogo-nd.svg`) | Copyright (C) 1999 SPI, Inc.; swirl by Raul Silva; LGPL-3.0-or-later **or** CC-BY-SA-3.0 | Yes with attribution (Settings → Licenses lists it; source kept at `assets/licenses/debian-openlogo-nd.svg`) | OK |
| Omarchy bundled themes (`assets/themes/*.toml`) and guest configs | MIT (Omarchy) | Yes | OK |
| Fonts in guest (DejaVu, JetBrains Mono) | DejaVu free license; OFL-1.1 | Debian packages, not bundled in the APK | OK |
| Mesa (guest stack + bundled Zink tarball) | MIT (per-file notices in Mesa's licenses/) | Yes | OK |
| libghostty-vt, sherpa-onnx, proot/talloc, wlbridge | Each under its upstream license (MIT/GPL per component; see Settings → Licenses) | Yes, pinned by fetch scripts | OK |
| AndroidSVG, Compose, Kotlin, and other APK libraries | Apache-2.0 / permissive (Settings → Licenses) | Yes | OK |
| Nerd Font glyphs / weather icons in widgets | MIT (Nerd Fonts) | Yes | OK |
| Icon pack `com.italiano.simplyadaptive` | Third-party Android app, looked up at runtime | No assets ship; the style only names its package | OK (nothing redistributed) |
| Debian packages in the rootfs | Each under its Debian copyright (mostly GPL/LGPL/Apache/BSD/MIT, DFSG-free) | Distributed by Debian, not by the APK; the rootfs tarball is a Debian install image | OK |

Anti-secret scans run on the final assets and on the built APK
(0 hits beyond the detector patterns defined by the TimeMachine script
itself). Personal snapshots, profiles, tokens and caches are not in the
APK (see ANDROID-TIME.md).
