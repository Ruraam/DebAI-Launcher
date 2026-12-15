# Upstream 1.21.0 audit — selective sync into DebAI-Launcher

Base: upstream v1.20.0 (`1d026c7d`) → v1.21.0 (`b7649a26`), 28 commits,
360 files. Every commit was checked in the source; integration happened
by cherry-pick onto `upstream-1.21-sync`, resolving conflicts in favour
of DebAI's Debian adaptations and the Android Time widget set. Nothing
Arch-specific came back: no pacman/AUR/mirrors/bootstrap code, no stock
widget overwrites (see the per-commit table).

Categories: **INTEGRATED** (as-is), **ADAPTED** (Debian/Android Time
adaptation), **NOT_APPLICABLE** (Arch-only or already superseded),
**DEFERRED** (recorded, not now), **BLOCKED** (needs a decision/blocker).

| Commit | What it does | Verdict |
|---|---|---|
| `092c7b56` hall of fame setups | Curated setups list (content) | DEFERRED — content curated upstream; DebAI keeps its shipped list |
| `f63c5322` Traditional Chinese (owl 32) | `values-b+zh+Hant` strings, zht sets in stock widgets, Voice answers, store listing | ADAPTED — strings/Voice/listing in; zht sets in stock widgets skipped (ours are personalized; zht already present where DebAI had it) |
| `70ca38d8` Thai | `values-th`, th sets, Voice, listing | ADAPTED — same split as zht |
| `fffc7b2d` store on home (owl 32) | `launcher:store` pin from drawer/layout, `StoreIcon.kt` | INTEGRATED — `Schema`/`Compiler` merged at DebAI LEVEL 33; our drawer kept, its store popup grafted in `bbc71555` |
| `59d4acda` terminal launch animation | Splash ends at first content, no minimum/fly-in | INTEGRATED — splash redesigned upstream; DebAI had no own changes to these files vs 1.20.0 |
| `75ec3aae` long Shader freeze (#527) | Shader loop check no longer copies code per word (1.3 s → 35 ms) | INTEGRATED |
| `299582ce` voice settings freeze (#529) | TTS calls queued on one background thread | INTEGRATED |
| `b29b23e8` duplicate pacman entries crash (#528) | `Pacman.installedIn` dedupes localdb by name, newest first | ADAPTED as `ce3e0e8e` — `Pacman.kt` is deleted here; `Apt.parseDpkgStatus` now dedupes by name keeping the last stanza (multiarch duplicates), with test |
| `365fb82d` omaterminal in drawer, 600 ms splash | Terminal window flow, `omaterminal.png`, splash minimum play | INTEGRATED — splash files taken over (no DebAI divergence there) |
| `f2b83e09` uninstall Linux apps from drawer | `CliApps.kt`, `AppRemovals`, `UninstallLinuxDialog`, terminal apps listed when installed, btop optional | ADAPTED — ownership reads dpkg `.list` files instead of the pacman localdb; removal goes through the guarded `Apt.remove` (see `47894292`); our Bootstrap steps kept (no Arch keyring/kernel steps) |
| `b229e133` no cliamp download | Setup stops fetching the 36 MB cliamp binary | ADAPTED — DebAI's `cliamp` step, constants and installer removed; existing installs keep the file and can remove it from the drawer (`AppRemoval.Program`) |
| `5d3c63be` terminal apps in drawer | Command names, ASCII icons, 26 more apps; cava/lazydocker/superfile dropped | ADAPTED — catalog icon invalidation merged with upstream's file-based one; app list is whatever Debian/Debup actually installs (see DEPENDENCY-MATRIX) |
| `72a0b04d` Czech | `values-cs`, cs sets, Voice, listing | ADAPTED — same split as zht |
| `2b90f650` Hungarian | `values-hu`, hu sets, Voice, listing | ADAPTED — same split as zht |
| `5767943d` shader crash guard | Crashing shader stays off (fallback colour) until OS update/code change | INTEGRATED |
| `1f8970cf` Gradle 9.9.4, fastlane, org.json | Build tooling | INTEGRATED |
| `982ac20b` libghostty-vt 1.1.0 | Terminal engine update (fetched at build) | INTEGRATED — `scripts/fetch-ghostty-vt.sh` pin |
| `6a6dd824` settings/stores stutter | Screen outline cached from its bends (60–70 ms → <9 ms) | INTEGRATED |
| `1fe407c6` face cut at page edge | Face clipped to its page | INTEGRATED then undone by `7ebcc7f2` (both taken, net upstream state) |
| `4c50267a` landscape terminal keybar | One-row keybar on wide screens; terminal shrinks above it | ADAPTED — Kotlin in; keybar layout merged into our French keybar (meta stays FR, version 1.8) |
| `bbc71555` long drawer names | `Name` component shrinks long words to 9sp | ADAPTED — grafted into our drawer (preserving the ULPM/Back2OldGames cases) plus the store pin popup |
| `7ebcc7f2` undo face cut | Faces may reach onto the next page again | INTEGRATED |
| `32fa0b2e` animated wallpapers (owl 32) | `wallpaper "…" { }` kind, settings picker, 5 bundled | INTEGRATED — default stays the Android Time image (no animated wallpaper selected in the seeded style); `LEVEL` stays 33 |
| `b0d6febc` three wallpapers redrawn | jellyfish/aurora/horizon, `fps: 0` under battery saver | INTEGRATED |
| `864dd6c1` digital eye wallpaper | daniil43ru's animated wallpaper + credit | INTEGRATED |
| `9711c48a` owl-check animated wallpaper | Preview reads both pictures under battery saver | INTEGRATED |
| `df231b65` Samsung lockscreen wallpaper id | Asks the running wallpaper where it shows | INTEGRATED |
| `b7649a26` Release 1.21.0 (vc 57) | Upstream version bump | NOT_APPLICABLE — DebAI releases its own 1.21.0 as versionCode 58 |

DebAI-side commits on top of the sync (not upstream):

- `ce3e0e8e` — dpkg-status dedupe (the `#528` adaptation above).
- `47894292` — essential/protected package protection (UI + backend +
  simulated-removal check) and dpkg-based app ownership in `CliApps`.
  This replaces upstream's `PROTECTED_PACKAGES` (core minus btop, plus
  `base`/`archlinuxarm-keyring`) with Debian's own Essential/Protected
  flags plus the bootstrap-critical set.

Risks checked during the sync: `Compiler.LEVEL` stays 33 (upstream
features are owl 32), Android Time assets differ from the 1.20.1 base
only by the grafted drawer/keybar improvements and the new opt-in
wallpaper files, and no upstream widget replaced a personalized one
(the `.stock-*.owl` copies now ship the personalized drawer/keybar/strip,
which is the shipped-default mechanism working as designed).
