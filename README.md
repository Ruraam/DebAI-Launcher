<p align="center">
  <img src="art/debai-logo.svg" width="120" alt="DebAI-Launcher logo">
</p>

<h1 align="center">DebAI-Launcher</h1>

<p align="center">
  An Android home screen with a real Debian 13 system next to your phone apps —
  no root, no app-store account, no tracking.
</p>

<p align="center">
  <a href="https://github.com/Ruraam/DebAI-Launcher/actions/workflows/ci.yml"><img src="https://github.com/Ruraam/DebAI-Launcher/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
</p>

<!-- Banner and screenshots: maintainer captures of Android Time on DebAI-Launcher
     go here (art/screenshots/). The upstream Omalauncher screenshots that used to
     sit in this README showed another build's themes, so they were removed. -->

DebAI-Launcher is a launcher for arm64 phones (Android 10+) that runs
**Debian 13 (arm64) under PRoot** — without root — and is its own Wayland
compositor: every Linux window opens as its own Android task, with its own
card in Recents. Without Linux installed the launcher is already complete:
themes, wallpapers, Android apps, widgets and games all work; Debian adds
a terminal, agents and real Linux apps when you want them.

It started as a fork of [Omalauncher](https://github.com/SimonSchubert/omalauncher)
by Simon Schubert, and keeps its MIT-licensed code, credits and widget
language. Everything Debian-specific — the rootfs, APT package management,
Debup-tracked GitHub packages, the Android Time default experience — is
DebAI-Launcher's own work on top.

## Highlights

- **Android Time by default**: a complete visual identity ships with the app —
  its palette, wallpaper, frosted-glass tiles, rounded corners, three home
  pages (widgets, terminal + TimeMachine, games), a custom drawer
  (Android / Linux / Outils), a custom control centre on swipe-down, a fixed
  dock strip and a custom terminal key bar. Changing the theme in
  Settings › Style still works as before, and existing configurations are
  never overwritten by an update.
- **Debian 13 under PRoot**: a signed Debian archive (trixie + security)
  installed on first setup, maintained with **APT** for Debian packages and
  **[Debup 5.0](https://github.com/Ruraam/debup)** (`dbp`) for verified
  GitHub `.deb` releases. Settings › Packages opens the Debup centre — a
  status menu (system state, dpkg and tracked counters, GitHub quota) with
  Search, Catalog, Installed, Updates, History, Diagnostic and
  Configuration sections over Debup's JSON API. Every install, removal and
  update is planned, simulated and previewed before it applies, Essential/
  Protected packages are refused, and abandoned plans can be cancelled.
  No Arch, no pacman, no AUR.
- **Widgets in OWL**: a small declarative language you can edit on the phone
  (or ask an agent to), with a widget store, faces that fill a page, panels
  on gestures, animated wallpapers (opt-in), widgets that read Android
  (battery, location, notifications, media…), Linux command output and the
  web — including a personalized Fastfetch with the official Debian swirl,
  a weather panel (Open-Meteo by default, wttr.in optional) and games.
- **TimeMachine**: versioned Git snapshots of your launcher configuration
  (style, layout, widgets) with restore, profiles and export/import —
  starting from a clean history for every new install.
- **Coding agents**: the prompt bar at the bottom opens apps, searches, and
  sends prompts to installed agents (Claude Code, Codex, Copilot, OpenCode
  and others), which open in a terminal. Voice input stays on the device.
- **Your data stays yours**: no account, no ads, no tracking. Updates are
  in-place APK installs with a persistent signature
  (`dev.debailauncher`); a fresh install is never required.

## Using it

The bar: the one input at the bottom of the home screen opens apps and asks
coding agents. Focusing it opens the list of Linux and Android apps; typing
narrows the list, and Enter opens the highlighted app or sends the text to the
agent. Short queries that name an app open it, sentences go to the agent; Tab
and the arrow keys move the highlight. Tap the agent's name to pick another
installed one; the choice is saved in `~/.config/omalauncher/agent`. Hold the mic to talk and release to send, or tap it to dictate
into the field. Speech is recognized by Android (on the device when the phone
supports it), so only text reaches Linux.

The app drawer is a widget too, `drawer.owl` in the widgets folder, so an
agent can rewrite it — Android Time's drawer adds Linux tools (Debup, Git,
Fastfetch), recent apps, and an Outils tab (store, Linux commands, agents,
themes, TimeMachine, updates, diagnostics, storage, widgets, settings).
Swipe down opens the control centre (`controls.owl`).

### The `omalauncher` command

Scripts and agents in Linux reach the phone through `omalauncher`:

```sh
omalauncher location          # approximate {lat, lon, accuracy, time}
omalauncher calendar [days]   # upcoming events
omalauncher airpods           # connected AirPods: batteries, mode, settings
omalauncher battery           # battery level, charging, health…
omalauncher notify <title> [text]
omalauncher share <file>...   # Android's share sheet
omalauncher folders           # phone folders Linux may reach
omalauncher ls|get|put        # list/copy files in and out of them
omalauncher pick [dir]        # Android's file picker
omalauncher devices           # connected phones/computers and what syncs
omalauncher version
```

### Linux updates (APT + Debup)

Settings › Packages › **Linux updates** checks Debian (trixie) updates and
every Debup-tracked GitHub package in one pass (`dbp -d -u` underneath:
`apt dist-upgrade` plus the tracked releases), shows installed →
available versions, simulates before applying, and refuses to remove
Essential or Protected packages. The Debup centre's Updates section adds
per-source counts, the GitHub quota and the last-check time, and every
transaction lands in a History section you can audit; search is
multisource (APT + GitHub) with a 591-entry catalog, compact filters and
architecture compatibility based on the guest's `dpkg` architecture. In a
terminal, `dbp upgrade` does the same without the launcher. APK updates
stay separate (Settings › About / the release you installed from) and
never touch the rootfs.

## Building

```sh
./scripts/fetch-proot.sh      # once per checkout, and again when the build asks; needs bsdtar and python3
./scripts/fetch-ghostty-vt.sh # the built-in terminal's engine, the same way; without it its tests skip
./scripts/fetch-sherpa.sh     # voice's sherpa-onnx; the app doesn't compile without it. JAVA_HOME at JDK 17
./gradlew :owl:test :app:testFossDebugUnitTest :owl:owlJar
./gradlew :app:assembleFossDebug :app:lintFossDebug :app:lintPlayDebug
```

These are what CI runs (`.github/workflows/ci.yml`), apart from
`fetch-proot.sh`: CI builds without proot. The manual validation-APK
workflow (`.github/workflows/build-apk.yml`) builds the full signed APK
with proot; `guest-deb.yml` builds the `debai-guest` package. See
`docs/ARCHITECTURE.md` for where to change what, and `AGENTS.md` for the
rules of the road in this codebase.

## Roadmap (not yet shipped)

- Xclipse GPU acceleration ported to Debian (`docs/XCLIPSE-DEBIAN-PORT.md`)
- Nested Wayland desktop mode (`docs/DESKTOP-MODE.md`)
- `debai-guest` published as a Debup-tracked release `.deb`
  (`docs/ROADMAP.md`)
- Experimental embedded-kernel runtimes (UML ARM64, Unkernel/Wasm)
  evaluated as a possible PRoot replacement — research branch only,
  PRoot remains the default engine
- Emulator-based clean-install validation in CI (planned; the
  maintainer's device is only ever updated in place)

## Credits

DebAI-Launcher is based on [Omalauncher](https://github.com/SimonSchubert/omalauncher)
by Simon Schubert (MIT) — its compositor, OWL widget engine and much of the
launcher UI. DebAI-Launcher's Debian rootfs, APT/Debup packaging, Android
Time default experience and guest components are its own work. The Debian
swirl in Fetch is the official Debian open-use logo (SPI, Inc.; LGPL-3.0-or-later
or CC-BY-SA-3.0 — see Settings › Licenses). Full attributions:
`docs/LICENSE-MATRIX.md` and Settings › Licenses in the app.
