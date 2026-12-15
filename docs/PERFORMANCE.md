# Performance audit — drawer, menus and widget frames (2026-12-15)

Scope: fluidity of the Android UI (home, drawer, menus) on the S24+.
No visual change was made for speed: same Glass/Frost, same animations,
same widgets. What changed is only *when* idle widgets ask to be drawn
again, and how often Debup is asked the same question.

## What was measured, and what was not

Frame times need Android profiling (Perfetto/`adb shell dumpsys`), which
is not available from inside the guest and not wired into CI. No FPS
figure is claimed anywhere below. Two honest measurements were taken on
the reference device instead:

1. `owl-check <widget>` wall time, 3 runs each, median reported
   (compile + one preview render through the launcher pipeline — a
   compile-cost proxy, noisy, cache-sensitive; used only to check that
   the edits did not make compilation slower).
2. Idle frame demand by construction: widgets declaring `fps: 30`
   evaluate 30 times/second while composed, even when nothing moves.
   Seven Android Time widgets did that at idle.

| Widget | owl-check median before | after | Idle fps before → after |
|---|---|---|---|
| 07-folder-apps | 1293 ms | 1771 ms (noisy) | 30 → 0 (30 while menu/press animates) |
| 03-cyber-system | 1451 ms | 940 ms | 30 → 0 (30 while gauges move or pressed) |
| 20-fetch | 2885 ms | 1797 ms | 30 → 0 (30 during open/close animation) |
| 10-today | 2316 ms | 1809 ms | 30 → 0 (30 during open/close or press) |
| drawer (unchanged) | 1555 ms | 1225 ms (later run) | panel, source-driven |

The owl-check deltas are within run-to-run variance and are **not**
presented as frame gains. The structural gain is the last column:
seven always-visible page-1 widgets no longer re-evaluate at 30 Hz
while idle; their sources (clock 5 min, network 2–10 s, battery, system
5 s) still refresh them on change, and every animation (folder popup,
gauge tweens, screen open/close, press scales) still gets its 30 fps
for exactly its duration. This mirrors patterns already in the set
(koi, snake, 2048 and the animated wallpapers already gate their fps).

## Audit findings (no DebAI-specific regression found)

- **Frost/Glass**: `Frost.kt`, `Render.kt`, `Theme.kt`, `Style.kt` are
  byte-identical to upstream v1.20.0/v1.21.0. On the S24+ (API 36) the
  blur runs on the hardware RenderEffect path. Nothing DebAI-specific
  to fix; left untouched.
- **Drawer**: the personalized drawer keeps the stock drawer's
  structure (filter → sections → rows evaluated per frame in OWL).
  Its extra cost over stock is the hidden-packages predicate list and
  the tool entries — linear in the app count, paid per recomposition.
  No DebAI-only hotspot was isolated from the guest; a real verdict
  needs Perfetto traces on device (PLANNED, see below).
- **Icons/packages**: Linux app icons decode on Dispatchers.IO with
  file-based invalidation (upstream 1.21 code, integrated); package
  screens load on IO through the shared GuestShell mutex. The one
  new long pole is Debup search (GitHub API per query): now cached
  by query in `Apt` and only run for queries of 3+ characters, inside
  the screen's existing cancellable produceState.
- **Guest polling**: TimeMachine `status` every 30 s hashes the widget
  files in the guest — measured trivial (22 small files); left as is
  for freshness. System update checks are 6-hourly and off-thread.
- **Sync-on-main risks found during the Debup work** and fixed as part
  of it: none new on the main thread; all APT/Debup queries run through
  the existing IO paths, and the long guest check (`debup-updates`,
  ~30–90 s with apt-get update + GitHub API) runs only on explicit
  user action or the 6-hourly background check.

## Drawer audit (2026-12-15, 1.21.3 phase)

Reported on the S24+: drawer opening/scrolling and menus still feel
short of the 120 Hz panel's budget. Method: code diff against upstream
v1.21.0 plus `owl-check` wall times (3 runs, median; compile + one live
preview render through the launcher pipeline — a proxy, not frame
times). No FPS figure is claimed.

| Drawer preview (`owl-check`) | Median |
|---|---|
| Upstream v1.21.0 `drawer.owl` (463 lines) | 122 ms |
| Personalized `drawer.owl` before this phase (827 lines) | 2182 ms |
| After consolidating the 9 availability `cmd` sources into 1 | 1011 ms |
| Same file with the `cmd` source removed entirely (isolation) | 1013 ms |
| Same file with hidden-filter `lower()` hoisting + tab-gated tool lists | 1029 ms |

Findings:
- The Kotlin hosting is upstream-identical (no diff in `ui/home`
  against v1.21.0 except TerminalTiles): the drawer is pre-composed
  ahead of first use, slides via a graphicsLayer transform, the home
  FrameClock already pauses while the drawer covers home, lists are
  LazyColumn/LazyVerticalGrid virtualized, Frost blur is computed once
  at 1/8 scale off-thread (native fast path) and only blitted per draw,
  Linux/Android app catalogs load on IO with incremental sampled icon
  caches. None of these personalized-regression candidates survived
  inspection; Frost/Glass and the render engine were left untouched.
- The personalized drawer's own cost is its larger OWL tree evaluated
  on each state change (hidden-app predicate over every app, several
  section filters, recent dedup, tool entry construction). The
  isolation experiments above show the preview time is *not* source
  fetching (removing the source changes nothing) and *not* the
  predicate's repeated `lower()` calls (hoisting changed nothing
  within noise), so those two rewrites were not shipped. The one
  measured change kept is the source consolidation: it does not move
  the preview, but it cuts steady-state guest shell spawns from nine
  per minute to one per minute for as long as the drawer stays
  composed in the background, which is pure CPU contention removed
  from scroll time. Package search likewise stopped re-running
  `dbp -l` on every query (tracked map cached per revision).
- Remaining preview delta versus upstream is therefore attributed to
  the larger personalized tree being evaluated and drawn for the
  preview; attributing it to specific frames (open, tab switch,
  scroll) needs real frame traces. (The Android tab measures the same
  ~1005 ms, so tab content is not the driver either.)

Profiling availability, checked 2026-12-15: `adb` exists in the guest
and its server starts, but no device is reachable — USB is absent
under proot and `adb connect 127.0.0.1:5555` is refused (wireless
debugging pairing would need the maintainer to pair from the phone).
Perfetto/`dumpsys gfxinfo` frame data therefore remains unavailable
from inside the guest; see Remaining.

## Remaining (PLANNED, not claimed)

- Perfetto frame profiling of drawer open/scroll and menu transitions
  on the S24+ (needs adb/Perfetto from a host or emulator, or wireless
  debugging paired by the maintainer; the guest cannot measure its own
  frame times — verified unavailable 2026-12-15, see above). Target
  stated by the maintainer: 120 Hz (8.33 ms/frame) where the device
  allows — to be confirmed by traces, not by assertion.
- Clean-environment first-launch validation in an independent
  emulator (same PLANNED bucket as in TEST-MATRIX.md).
