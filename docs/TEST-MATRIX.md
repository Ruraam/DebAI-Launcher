# Test matrix — what is verified, where

Legend: **CI** = GitHub Actions on the PR/push (unit tests, C sanitizers,
lint, APK assemble + signature/versionCode check). **Local** = run from
the maintainer's guest against the reference install (read-only unless
noted). **Device** = on the S24+ itself. **PLANNED** = not yet run;
never presented as done.

| Area | CI | Local (reference install) | Device (S24+) | Status |
|---|---|---|---|---|
| OWL language + bundled widgets compile | `LangTest`, `ExamplesTest` (incl. `todayReadsOpenMeteo`, `bundledWidgetsCompile`) | `owl-check` on every shipped widget | — | CI |
| Fetch (tile + panel, official swirl, apt counters) | LangTest slot reads | `owl-check` previews viewed | In-place update 1.20.1 confirmed by maintainer | CI + device |
| Météo Open-Meteo (city unset in shipped default) | `todayReadsOpenMeteo` | Preview after `owl-send` prefs (Lambesc/open-meteo) | — | CI + local |
| Android Time layout/style seeding | `StyleTest.initialStyle`-style coverage (`seededStyleAppliesOnlyToAFreshInstall`) | Reference install hashes unchanged across the 1.20.1 update | Update preserved config (maintainer-confirmed) | CI + device |
| Theme `android-time` + wallpaper resolution | ThemeDirs/ThemeStore tests | Background file placed via pick; resolution path verified in code (`backgrounds()`) | Home rendering confirmed by maintainer on 1.20.1 | CI + device |
| btop narrow terminal (no `-c`) | `GuestThemeConfigTest` (fake stty/btop at 50 cols) | Live wrapper run at 50 cols: no error, narrow config written | — | CI + local |
| Essential-package protection | `AptTest` (protected set, removal-set parser), `CliAppsTest` (dpkg owners, essential owner stays) | `apt-get -s` simulation read-only | — | CI |
| Packages listing dedupe (dpkg multiarch) | `AptTest.duplicateStatusStanzasListOnceWithTheLastVersion` | — | — | CI |
| TimeMachine (bash/jq port) | Widget compile (LangTest bundled) | Fresh-HOME smoke: status/snapshot/profiles/export/dpkg summary | Live widget on reference install | Local + device |
| Debup installs (`bottom`, `termscp`) | — | `dbp -d` dry runs, `dbp inspect`, real installs, `--version` checks | Drawer listing after install: maintainer to confirm visually | Local |
| Unified APT+Debup updates (packages screen, settings section, drawer shortcut) | `AptTest` parsers (real `dbp -d -u` output), `SystemUpdatesTest` (guest script: current / updates / incomplete cases) | `debup-updates` run in guest: TSV + drawer modes match terminal `apt list`/`dbp -d -u` (0+0, exit 0); drawer `owl-check` | Settings/panel visuals after 1.21.2 update: maintainer to confirm | CI + local |
| Debup search/install/remove + tracked installed list | `AptTest` (`parseDebupSearch`, `parseDebupList`), `CliAppsTest` (dpkg owners) | `dbp -s` captures; `dbp -d -r` dry-run shows untrack + purge | Search/install/uninstall from UI: maintainer to confirm | CI + local |
| UI frame fluidity (idle fps gating) | Widget compile tests | `owl-check` timings + idle previews unchanged (see PERFORMANCE.md) | Perfetto frame traces: **PLANNED** (needs host tooling/emulator) | Local + PLANNED |
| Drawer Android/Linux/Outils + centre de contrôle | AppActions/AppDrawer tests | `owl-check` previews (drawer, controls) | Confirmed on 1.20.1 | CI + device |
| Animated wallpapers (opt-in, upstream 1.21) | WallpaperPick/LangTest coverage from upstream | Not enabled on the reference install (image wallpaper stays default) | — | CI only |
| First launch with **no Debian installed** | — | — | — | **PLANNED** — independent emulator only; never on the reference install; none wired into CI yet |
| Clean-environment first launch (fresh install) | Seeding unit tests | — | — | **PLANNED** — same emulator rule |
| APK update preserving user data (in-place) | Signature/versionCode check in CI | — | 1.20.1 installed in place and confirmed working | Device |
| Rootfs composition changes for future installs | Bootstrap step tests | Read-only audit (368 packages measured) | — | CI + local |

Rules (from the 1.20.1 migration): the reference install is never
uninstalled or wiped for tests; fresh-environment validation belongs
to CI or an independent emulator; anything not actually run stays
labelled PLANNED above.
