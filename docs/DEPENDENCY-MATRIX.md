# Dependency matrix — what runs the Linux environment, and its future source

Measured on the maintainer's S24+ guest (368 dpkg packages, ~785 MB
installed) and against the Debian 13 (trixie) arm64 archive
(`apt-cache policy`, Dec 2026). Categories: **DEBIAN_NATIVE** (official
Debian arm64 package), **DEBUP_MANAGED** (tracked GitHub `.deb` via
Debup), **CUSTOM_REQUIRED** (DebAI/Omalauncher component with no
satisfactory substitute), **OPTIONAL**, **REPLACEABLE** (a Debian/Debup
alternative exists; migration planned), **DEPRECATED** (on its way out),
**BLOCKED** (no acceptable alternative yet).

## System packages and libraries

| Component | Role | Origin today | Debian 13 arm64 | Category | Decision |
|---|---|---|---|---|---|
| `apt`, `dpkg`, `bash`, `dash`, `libc6`, `base-files`, `base-passwd`, `perl-base`, `tar`, `gzip`, coreutils… | Base system (22 Essential + 3 Protected in the base install) | Debian archive via `deb-packages-1` | Native (trixie main) | DEBIAN_NATIVE | Protected from removal (see SECURITY.md) |
| `foot` 1.21.0 | Terminal windows | Debian archive | Native | DEBIAN_NATIVE | Keep; theme conversion in `GuestThemeConfig` |
| `btop` 1.3.2 | System monitor (widget tap) | Debian archive | Native | DEBIAN_NATIVE | Keep in core; wrapper handles narrow terminals (no `-c`) |
| `fastfetch` 2.40.4 | `fastfetch` command/module data | Debian archive | Native | DEBIAN_NATIVE | Keep |
| `git`, `curl`, `jq`, `tmux`, `neovim`, `micro`, `less`, `man-db`, `eza`, `bat`, `fd-find`, `ripgrep`, `fzf`, `zoxide`, `gum`, `tealdeer`, `starship`, `whois`, `inxi`, `openssh-server`, `pulseaudio`, `sudo`, `hostname`, `dbus-daemon`, `xkb-data`, `libxkbcommon-tools`, `libasound2-plugins`, `bash-completion`, `ca-certificates` | CORE_PACKAGES in `Bootstrap.kt` | Debian archive | Native (all verified in trixie) | DEBIAN_NATIVE | Keep as the setup set; individually removable except when protected |
| `fonts-dejavu-core`, `fonts-jetbrains-mono` | Terminal/widget fonts | Debian archive | Native | DEBIAN_NATIVE | Keep (LICENSE-MATRIX) |
| `mesa-*` (libgl1-mesa-dri, mesa-vulkan-drivers…) 25.0.7 | Guest GL/Vulkan stack | Debian archive (dependencies of foot/apps) | Native | DEBIAN_NATIVE | Keep; Xclipse port builds its own bundle (XCLIPSE-DEBIAN-PORT) |
| `debup` 4.2.2 + `dbp` | GitHub `.deb` installer/tracker | `debup_4.2.2_all.deb` from Ruraam/debup releases, SHA-256 pinned in Bootstrap, installed with `apt-get install` (dpkg-tracked) | n/a (own project) | DEBUP_MANAGED | Keep upstream Debup; fixes go to its repo, not a fork |
| `gh` 2.46 | GitHub CLI (maintainer-installed) | Debian archive | Native (verified) | DEBIAN_NATIVE | OPTIONAL — user choice, not in core |
| `lazygit`, `ncdu`, `htop`, `gomuks`, `rtorrent` | Drawer terminal apps when installed | Debian archive (verified candidates) | Native | DEBIAN_NATIVE | OPTIONAL — appear in the drawer when installed |
| `bottom` (btm) 0.15.0 | Drawer terminal app when installed | Not in trixie; `bottom-musl_0.15.0-1_arm64.deb` from ClementTsang/bottom releases (curated by Debup), installed 2026-12-15 via `dbp -i` after dry-run + inspect; dpkg package `bottom-arm64`, tracked by Debup, binary verified (`btm --version`) | GitHub `.deb` (musl static) | DEBUP_MANAGED | OPTIONAL — installed on the reference device by maintainer request; removable via Debup/APT |
| `termscp` 1.2.3 | Drawer terminal app when installed | Not in trixie; `termscp_1.2.3-1_arm64.deb` from veeso/termscp releases (curated by Debup; no publisher checksum asset), installed 2026-12-15 via `dbp -i` after dry-run; dpkg package `termscp`, tracked by Debup, binary verified (`termscp --version`); 58.7 MB installed | GitHub `.deb` | DEBUP_MANAGED | OPTIONAL — installed on the reference device by maintainer request; removable via Debup/APT |
| `cliamp` | Music player (Omarchy extra) | Manual 35 MB binary in `/usr/local/bin`, not dpkg-owned | Not in Debian | DEPRECATED | No longer downloaded by setup (upstream sync); existing copies stay and are removable from the drawer |

## Launcher-generated guest components (not dpkg-owned today)

These are written into the guest by the launcher (`ManagedFiles`,
`Policy.Owned` unless noted) and refreshed on every APK update. They are
the main remaining "frozen, untracked" surface; ROOTFS-DESIGN.md plans
their migration to a versioned DebAI guest `.deb` distributed via Debup,
with the APK keeping only a compatibility contract (see
COMPATIBILITY-MATRIX.md).

| Component | Role | Size | Category | Decision |
|---|---|---|---|---|
| `/usr/local/bin/omalauncher` (+ `-link`, `-sync`) | Phone bridge CLI used by widgets/agents | ~52 KB scripts | CUSTOM_REQUIRED → REPLACEABLE | Bridge protocol is ours; target: `debai-guest` .deb via Debup |
| `owl-check`, `owl-send` | Widget compile/preview and widget state from the guest | ~5 KB | CUSTOM_REQUIRED → REPLACEABLE | Same `.deb` plan |
| `debup-updates` | Unified APT+Debup update check (TSV for the launcher, `--drawer` protocol for the drawer widget) | ~3 KB | CUSTOM_REQUIRED → REPLACEABLE | Seeded `Owned` from `assets/debup-updates.sh`; included in the `debai-guest` build; contract in COMPATIBILITY-MATRIX |
| `omarchy-files`, `omarchy-edit`, `omarchy-voice`, `xdg-open`, `x-www-browser`, `phone` | Android intents from Linux apps | <2 KB | REPLACEABLE | Thin shims over Android intents; same `.deb` plan |
| `btop` wrapper | Narrow-terminal layout for Debian btop 1.3 | 4 KB | CUSTOM_REQUIRED | Stays generated until the guest `.deb` exists; fixed for `-c` |
| `bwrap` shim | bubblewrap compatibility shim | 4 KB | CUSTOM_REQUIRED | Launcher-specific glue |
| `~/.local/share/omalauncher-timemachine/tm` | TimeMachine (bash+`jq`+git, no python3) | 35 KB | REPLACEABLE | Seeded `Policy.Seeded`; target: guest `.deb` |
| `~/.local/share/omalauncher/debian-swirl.svg` | Official Debian swirl for the Fetch widget | 4.7 KB | CUSTOM_REQUIRED | Seeded `Policy.Owned` from the APK asset (license in LICENSE-MATRIX) |
| `~/.config/btop`, foot/fastfetch guest configs | Theme-rendered app configs | small | CUSTOM_REQUIRED | Rendered by the launcher per theme; user-editable files are seeded, not owned |

## APK-embedded components (stay in the APK: Android/native integration)

| Component | Role | Origin | Category | Decision |
|---|---|---|---|---|
| proot + talloc (`libproot.so`) | Runs the guest without root | Built from `patches/proot` by `scripts/fetch-proot.sh` | CUSTOM_REQUIRED | Inherently Android-side; cannot be a guest `.deb` (it *is* the launcher side) |
| libghostty-vt 1.1.0 | Built-in terminal engine | Built by `scripts/fetch-ghostty-vt.sh` (Zig) | CUSTOM_REQUIRED | Android-side rendering; version pinned by script + hash |
| sherpa-onnx (voice) | Offline speech | Fetched AAR (`scripts/fetch-sherpa.sh`) | CUSTOM_REQUIRED | Android-side; pinned by script |
| wlbridge / Wayland compositor | Linux windows on Android | In-tree Kotlin/C++ | CUSTOM_REQUIRED | Core launcher infrastructure |
| Mesa Zink bundle for Mali/Adreno (`assets/mesa-zink.tar.xz`, 3.7 MB) | Guest GL acceleration staging | Built from patched Mesa 26.2.4 (`scripts/mesa/`) | REPLACEABLE | Candidate for a Debup `.deb` (`debai-mesa-bundle`) once Debian's own Mesa suffices for the target GPUs; staged files are hash-checked |
| AndroidSVG, Compose, Kotlin stdlib, etc. | APK libraries | Maven Central via Gradle (`gradle/libs.versions.toml`) | DEBIAN_NATIVE-equivalent (APK side) | Untouched by the Linux dependency work |

## Rootfs audit notes (maintainer install, read-only measurement)

- 368 packages, ~785 MB installed. Largest: `git` (49 MB), `libicu76`
  (37 MB), `gh` (34 MB, maintainer-installed), `libperl5.40` (31 MB),
  `libgtk-3-common` (31 MB), `neovim-runtime` (25 MB), `libc6` (24 MB),
  `iso-codes` (23 MB), `gum` (21 MB, core), `perl-modules` (20 MB).
- No Arch libraries, no pacman database, no AUR helpers exist in the
  guest; `debup`/`dbp` are dpkg-owned; the only non-dpkg binaries of
  size are `cliamp` (35 MB, deprecated above) and the launcher glue.
- Fresh installs lose the cliamp download (−36 MB) with this sync.
  No other rootfs composition change is made for existing installs;
  optionalisation candidates for future rootfs releases are recorded in
  ROOTFS-DESIGN.md, not applied retroactively.
