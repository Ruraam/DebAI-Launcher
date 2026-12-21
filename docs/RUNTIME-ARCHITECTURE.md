# Runtime architecture — a common engine interface around PRoot

**Implementation update, 2026-12-16.** [UML integration audit](UML-INTEGRATION.md)
records the shipped storage readers, current engine call sites and migration
gates. The initial plans below describe earlier proposals. PRoot serves
normal sessions while the experimental UML probe remains independent.
The S24+ maintainer confirmed native Debian boot and persistence.


Phase 0/1 design document. **No code changes in this phase**; PRoot stays
the default engine and its behaviour is not modified. This document fixes
the shape a future refactor must take, derived from the actual current
touchpoints in `app/src/main/kotlin/dev/omalauncher/linux/`.

## Current PRoot touchpoints (what an engine abstraction must cover)

| Surface | Today (PRoot-specific) | Engine-neutral need |
|---|---|---|
| One-shot commands | `Proot.process(script, keepChildren): ProcessBuilder` (`libproot.so`, `--kill-on-exit`, binds, env whitelist) | `exec(script, opts): RunningJob` with merged stdout/stderr, exit code, kill |
| PTY sessions | `Proot.ptyCommand(script)` → command + env for the built-in terminal | `openPty(script, cols, rows)` |
| Shell runner | `GuestShell.run(...)` (timeouts, streaming lines) used by `Apt`, `Agents`, `Bootstrap`, `Gpu` | unchanged consumer API over `exec` |
| Job tracking | `Proot.runJob/trackedJob` + `JobState` states map (install/remove/update GUI) | unchanged; engine reports into it |
| Filesystem mapping | `Proot.hostFile/guestFile/guestPath/guestVisible`, `GuestFs`, bind list (data dirs, `/tmp`, `/dev/shm`, storage, CJK font, `/proc` shim, `/sys` shim) | per-engine *mount plan*: which host dirs appear in the guest, read-only vs rw |
| Lifecycle | `prepare()` (tmp discard, dpkg lock release, stand-in dirs), `stop()`/`killAll()` (scan `/proc` for loader) | `prepare()`, `stop(reason)`, `killAll()` per engine |
| Rootfs provisioning | `Bootstrap` steps (download, unpack, configure, copy managed files incl. fastpath `.so`) | per-engine rootfs dir + provisioner; steps are versioned existing-install migrations — never share a rootfs between engines |
| Graphics | `WAYLAND_DISPLAY=wayland-0`, socket at `filesDir/xdg` bound to guest `/run/user/0`; `Gpu.kt` env/driver setup | engine capability `waylandSocketForwarding` + transport kind (Phase 7) |
| Audio/input bridges | `AudioBridge`, `SessionBus` (`DBUS_SESSION_BUS_ADDRESS` env), `OpenBridge`/`PhoneBridge` host-command channels into the guest | host-command channel is engine-specific (vsock / socket / exec shim) |
| CPU pinning | `cpuPinning` pref → `PROOT_HOME_CPU`/`PROOT_FASTPATH` env | engine tuning knob, optional capability |

Hard rule from existing architecture: each engine has its **own storage,
process and lifecycle**. No shared rootfs between PRoot and any
experimental engine, ever; migration (Phase 8) is a copy/export operation,
not a bind.

## Proposed interface (sketch for Phase 1, not compiled here)

```kotlin
enum class LinuxEngineId { PROOT, WASM_KERNEL, UML }

data class EngineCapabilities(
    val nativeGuestCode: Boolean,        // UML/AVF true, Unkernel false
    val realGuestKernel: Boolean,        // Unkernel/UML true, PRoot false
    val initSystem: Boolean,             // systemd/PID1 fidelity
    val waylandTransport: WaylandTransport, // SOCKET_FD | VSOCK | RELAY
    val maxGuestMemoryMiB: Int,
    val supportsPtyResize: Boolean,
    val supportsModuleLoading: Boolean,
)

interface LinuxEngine {
    val id: LinuxEngineId
    val capabilities: EngineCapabilities
    val rootfs: File                      // filesDir/engines/<id>/rootfs
    fun prepare()                         // idempotent, before first run
    fun exec(script: String, keepChildren: Boolean = false): ProcessBuilder-like Job
    fun openPty(script: String, cols: Int, rows: Int): PtySession
    fun guestFile(guestPath: String): File?
    fun guestPath(host: File): String?
    fun stop()
    fun killAll()
}
```

Deliberately *not* abstracted: `GuestShell` timeout/streaming semantics,
`JobState` UI states, `Bootstrap`'s versioned steps, and every bridge
(SessionBus, Audio, Phone) — these consume the engine; only the five
operations above change per engine. `Proot` becomes the first
implementation unchanged in behaviour; its constructor grows an
`id`-derived rootfs path instead of the fixed `filesDir/debian`.

## Storage layout

```
filesDir/
  debian/                     ← PRoot rootfs (unchanged)
  engines/
    wasm-kernel/              ← experimental only, absent on normal installs
      rootfs/  disk.img  cache/  (wasmtime .cwasm cache)
    uml/
      rootfs/  disk.ext4 stub/  (libstub.so copy or memfd source)
  xdg/ tmp/ proc/ sys/        ← PRoot runtime dirs (unchanged)
```

Experimental engines are **opt-in downloads**, never bundled into the
main APK by default (Phase 6): engine binary + kernel module are fetched
as a versioned, hash-pinned artifact into the engine dir, with the same
"corresponding source" offer the licence requires (`RUNTIME-LICENSES.md`).

## Process model per engine

- **PRoot**: one `libproot.so` process per command (current).
- **UML**: one kernel process per guest; guest processes are its threads/
  children under ptrace/seccomp supervision. `exec` = submit a command to
  the guest console/init channel, not spawn a host process.
- **Unkernel**: one Wasmtime engine in a dedicated (isolated) process;
  `exec` = guest exec via the host-command channel.

This is why `exec` returns a job abstraction rather than `ProcessBuilder`
in the sketch: only PRoot literally is one. `ptyCommand` consumers (the
built-in terminal) keep their byte-stream contract.

## Maintenance and payload classes (packaging — see RUNTIME-PACKAGING.md)

Engines are updated **without rebuilding the APK**: the Android-side
`LinuxEngineMaintainer` (the only activator) stages payloads from
`.deb`s installed in the guest — or downloads them itself over HTTPS so
repair works with a dead guest — verifies them cryptographically,
trial-boots, then flips an atomic `current.json` pointer with automatic
rollback to the previous version. Payloads split into class **D**
(data: kernel Wasm, disk images — freely .deb-updatable) and class
**X** (host executables: UML binary/stub, host `.so` — only via
sealed-memfd materialisation if the Phase-3 probe passes on this
device, else the same-signature split-APK channel). Compatibility
(host ABI × engine × kernel × image) is enforced Android-side at
activation from each payload's signed manifest; guest `.deb`s are inert
data and their maintainer scripts never touch host state.

## Selection and fallback

- Setting (hidden/experimental during R&D): engine id, default `PROOT`.
- If an experimental engine fails its boot self-test, the launcher falls
  back to PRoot for that session and surfaces the gate failure — never
  silently reuses the experimental rootfs.
- Debup's JSON API is engine-agnostic by design: `dbp` runs identically
  inside any guest that provides bash + dpkg. Debup stays the common
  manager across engines (Phase 6 requirement).
