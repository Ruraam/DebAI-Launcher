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

## Remaining (PLANNED, not claimed)

- Perfetto frame profiling of drawer open/scroll and menu transitions
  on the S24+ (needs adb/Perfetto from a host or emulator; the guest
  cannot measure its own frame times). Target stated by the maintainer:
  120 Hz where the device allows — to be confirmed by traces, not by
  assertion.
- Clean-environment first-launch validation in an independent
  emulator (same PLANNED bucket as in TEST-MATRIX.md).
