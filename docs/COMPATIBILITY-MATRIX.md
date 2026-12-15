# Compatibility contracts — launcher ↔ guest

DebAI-Launcher talks to its Debian guest through the surfaces below.
A package or APK update must not silently break them: each contract has
a version or a tolerant reader, and the APK side degrades gracefully
when Linux (or a component) is absent.

| Surface | Producer → consumer | Versioning | Skew rule |
|---|---|---|---|
| `omalauncher` CLI (`/usr/local/bin/omalauncher`) | Guest scripts/widgets → launcher via the phone bridge | Launcher answers JSON; `omalauncher version` reports `{version, versionCode, commands}` | New guest requiring a newer launcher gets a plain error; old guest scripts keep working because the bridge answers in the old shape |
| `owl-check` / `owl-send` | Guest agents → launcher inbox files | File-hash requests in the widget `.check`/inbox dirs | Old scripts talk to new launchers unchanged (file protocol) |
| Managed guest files (`ManagedFiles` manifest) | APK → guest `/usr/local/bin`, configs | Manifest hashes per file; `Owned` always refreshed, `Seeded` never overwrites edits | An old APK never deletes a newer seeded file it doesn't know; a new APK refreshes only its own `Owned` files |
| `style.toml` / `defaults.toml` | User/launcher → `StyleStore` | `version = 1` with `StyleFile.migrate` per-version steps; unknown keys kept | Older launcher reads newer file's known keys; newer migrates older files without dropping unknown keys |
| `home/layout.toml` | User/launcher → `HomeStore` | `version = 1`, unknown tiles written back as-is | Same tolerant reader as style |
| Widget files (`.owl`) | Assets/agents → OWL compiler | `meta { owl: N }`, `Compiler.LEVEL` (DebAI: 33; upstream features ≤ 32) | A widget declaring a higher level than the launcher supports is refused with "update the launcher", never miscompiled |
| Widget `persist` state | Launcher store ↔ widget | Per-file state names, launcher-private storage | Not part of any file sync (by design); defaults live in the `.owl` initialisers |
| TimeMachine `tm` | Widget 98/drawer → guest script | Command names + JSON shapes (`status`, `list`, `profiles`, `dpkg`, `dpkg-summary`); widget sources are `optional` | Script and widget ship together (seeded `Policy.Seeded`); a newer script keeps the old command names as aliases (`pacman`→`dpkg`) |
| btop wrapper | Terminal → `/usr/local/bin/btop` | Behavioural: no-arg narrow handling, args pass through | Works with btop 1.3 (Debian) and 1.4 (Arch) because it never passes `-c` |
| Theme files for guest apps | ThemeStore → guest configs (foot, btop, fastfetch, starship…) | `colors.toml` keys; `footIniDebian` conversion at write time | A guest app update that renames config keys degrades to defaults, not breakage, on re-render |
| Foot theme conversion | Omarchy `foot.ini` templates → Debian foot.ini | `[colors-dark]`→`[colors]`, cursor pair moved, blur dropped (`490`/`4911f0c` lineage) | Pinned by `FootIniTest` |
| Debian swirl SVG | APK asset → guest file → Fetch `Image` | Static file, no protocol | Missing file shows nothing in the logo's place (Android-head branch only when Linux is absent); seeded `Owned` on Linux setup |
| Wallpaper/background files | Themes/backgrounds dirs → ThemeStore | File presence + name sorting; `background =` unset means first | Unknown formats are skipped (`IMAGE_EXTENSIONS`); HEIC/GIF guest-side limits documented in code |
| Debup `.deb` installs | Debup → dpkg | dpkg ownership + Debup's own tracking (`dbp list`) | `dbp upgrade` only moves Debup-tracked packages; APT packages move with APT; the launcher never force-reinstalls either |
| Rootfs bootstrap steps | `Bootstrap` step ids in the step journal | Dated step ids (`deb-packages-1`, `deb-debup-2`, …) | Removing a step (cliamp) leaves existing installs untouched; adding one is a new id, never a changed old one |

Rule for future guest `.deb` components (see ROOTFS-DESIGN.md): the
launcher must require only a **minimum bridge version**, reported by the
guest component itself (e.g. `omalauncher version` gaining a
`guestComponents` map), and must keep working — degraded, not broken —
when the component is older or absent. No contract may depend on a
specific micro-version of a Debian package beyond what `apt` resolves.
