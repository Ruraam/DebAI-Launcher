package dev.omalauncher.direct

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.omalauncher.R
import dev.omalauncher.linux.BackendJob
import dev.omalauncher.linux.GIB
import dev.omalauncher.linux.UML_STORAGE_CHOICES
import dev.omalauncher.linux.UmlBackend
import dev.omalauncher.linux.UmlDisk
import dev.omalauncher.linux.UmlRuntime
import dev.omalauncher.linux.ext4Usage
import dev.omalauncher.linux.validateUmlDisk
import dev.omalauncher.terminal.BackendTerminalSession
import dev.omalauncher.terminal.InteractiveSession
import dev.omalauncher.terminal.TerminalLibrary
import dev.omalauncher.ui.settings.growUmlStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

internal class DirectRuntime private constructor(
    private val context: Context,
) {
    enum class Phase { Idle, Provisioning, Booting, Ready, Stopping, Recovery, Error }

    enum class Screen { Boot, Terminal, Graphics, Settings, Recovery, Error }

    data class State(
        val screen: Screen = Screen.Boot,
        val phase: Phase = Phase.Idle,
        val memoryMib: Int = DIRECT_MEMORY_DEFAULT,
        val cpus: Int = DIRECT_CPU_DEFAULT,
        val activeMemoryMib: Int = 0,
        val activeCpus: Int = 0,
        val kernel: String = DIRECT_KERNEL_LABEL,
        val diskInstalled: Boolean = false,
        val diskValid: Boolean = false,
        val diskNeedsRecovery: Boolean = false,
        val diskBytes: Long = 0,
        val diskUsed: Long = 0,
        val diskProgress: Pair<Long, Long>? = null,
        val growing: Boolean = false,
        val uncleanStop: Boolean = false,
        val effective: String = "",
        val error: String? = null,
        val logOpen: Boolean = false,
        val confirmReset: Boolean = false,
        val terminalExited: Boolean = false,
        val terminalEpoch: Int = 0,
        val graphics: Boolean = false,
        val graphicsOn: Boolean = false,
        val log: List<String> = emptyList(),
    ) {
        val busy get() = phase == Phase.Provisioning || phase == Phase.Booting || phase == Phase.Stopping || growing
        val running get() = phase == Phase.Booting || phase == Phase.Ready || phase == Phase.Stopping
    }

    private val prefs = context.getSharedPreferences("direct", Context.MODE_PRIVATE)

    private val dir = diskDirectory(context.filesDir)
    private val logFile = File(context.filesDir, "direct/boot.log")

    private val _state =
        MutableStateFlow(
            State(
                memoryMib = directMemoryChoice(prefs.getInt(MEMORY, DIRECT_MEMORY_DEFAULT)),
                cpus = directCpuChoice(prefs.getInt(CPUS, DIRECT_CPU_DEFAULT)),
                uncleanStop = prefs.getBoolean(RUNNING, false),
                graphics = prefs.getBoolean(GRAPHICS, false),
            ),
        )
    val state: StateFlow<State> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())

    internal val umlRuntime =
        UmlRuntime(
            onPhase = { phase ->
                when (phase) {
                    UmlRuntime.Phase.Starting -> prefs.edit().putBoolean(RUNNING, true).commit()
                    UmlRuntime.Phase.Idle -> prefs.edit().putBoolean(RUNNING, false).commit()
                    else -> Unit
                }
            },
        )

    private var boot: DirectBoot? = null
    private var agentJob: BackendJob? = null
    private var footJob: BackendJob? = null

    @Volatile private var terminal: BackendTerminalSession? = null
    private var lastGrid: IntArray? = null
    private var settingsReturn = Screen.Boot
    private var opened = false
    private var lastTick = 0L

    val waylandHost by lazy { DirectWayland(context, File(context.filesDir, "direct/graphics")) }
    private val waypipe = DirectWaypipe(context, dir, { boot?.backend() }, ::log)
    private val vhost = DirectVhost(context, dir, ::log)
    private val image by lazy { DirectImage(File(context.filesDir, "direct/graphics/wayland-0"), ::log) }

    init {
        dir.mkdirs()
        logFile.parentFile?.mkdirs()
        log(
            "startup components=uml,disk,dns,terminal,foreground-service " +
                "launcher=false widgets=false voice=false themes=false wayland=false proot=false",
        )
    }

    private fun log(line: String) {
        Log.i(TAG, line)
        if (logFile.length() > MAX_LOG_FILE) {
            val old = File(logFile.path + ".old")
            old.delete()
            logFile.renameTo(old)
        }
        runCatching { logFile.appendText(line + "\n") }
        _state.update { it.copy(log = (it.log + line).takeLast(MAX_LOG_LINES)) }
    }

    private fun disk() = UmlDisk(dir.apply { mkdirs() }, audit = { event -> log("disk $event") }) { phase, done, total ->
        if (done == total || done - lastTick >= 1048576L) {
            lastTick = done
            _state.update { it.copy(diskProgress = done to total) }
        }
    }

    private fun refreshDisk() {
        val target = disk().target
        val installed = target.isFile
        val ext4 = if (installed) runCatching { validateUmlDisk(target) }.getOrNull() else null
        val used = if (installed) runCatching { ext4Usage(target).used }.getOrNull() ?: 0 else 0
        _state.update {
            it.copy(
                diskInstalled = installed,
                diskValid = ext4?.valid == true,
                diskNeedsRecovery = ext4?.needsRecovery == true,
                diskBytes = target.length(),
                diskUsed = used,
                uncleanStop = prefs.getBoolean(RUNNING, false),
            )
        }
    }

    fun onOpen() {
        if (opened) return
        opened = true
        refreshDisk()
        if (_state.value.running) return
        scope.launch {
            when (val launch = directLaunch(_state.value.diskInstalled, _state.value.diskValid, _state.value.diskNeedsRecovery, _state.value.uncleanStop)) {
                DirectLaunch.Provision -> {
                    if (provision()) startNow(manual = false)
                }
                DirectLaunch.Boot -> startNow(manual = false)
                DirectLaunch.Recovery -> showRecovery()
                DirectLaunch.Error -> showError(context.getString(R.string.direct_error_disk))
            }
        }
    }

    private suspend fun provision(): Boolean =
        withContext(Dispatchers.IO) {
            _state.update { it.copy(screen = Screen.Boot, phase = Phase.Provisioning, error = null) }
            log("disk provisioning: signed Debian UML image, resumable")
            try {
                val hash = disk().ensureInstalled()
                lastTick = 0
                log(if (hash == null) "disk already installed" else "disk installed sha256=$hash")
                refreshDisk()
                _state.update { it.copy(phase = Phase.Idle, diskProgress = null) }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("disk provisioning failed: ${e.stackTraceToString()}")
                _state.update { it.copy(phase = Phase.Error, error = e.message, diskProgress = null) }
                false
            }
        }

    private fun startNow(manual: Boolean) {
        if (_state.value.busy) return
        if (!manual && prefs.getBoolean(RUNNING, false)) {
            showRecovery()
            return
        }
        scope.launch {
            try {
                if (!_state.value.diskInstalled && !provision()) return@launch
                val target = disk().target
                val ext4 = runCatching { validateUmlDisk(target) }.getOrElse {
                    showError(it.message ?: it.toString())
                    return@launch
                }
                if (!ext4.valid) {
                    showError(context.getString(R.string.direct_error_disk))
                    return@launch
                }
                if ((ext4.needsRecovery || prefs.getBoolean(RUNNING, false)) && !manual) {
                    showRecovery()
                    return@launch
                }
                File(dir, "hostfs").listFiles()?.forEach { runCatching { it.deleteRecursively() } }
                vhost.onMemory = image::onMemory
                vhost.onSlot = image::onSlot
                val vhostSocket = withContext(Dispatchers.IO) { vhost.start() }
                _state.update {
                    it.copy(
                        screen = Screen.Boot,
                        phase = Phase.Booting,
                        error = null,
                        terminalExited = false,
                        effective = "",
                    )
                }
                val memory = _state.value.memoryMib
                val cpus = _state.value.cpus
                log("boot requested mem=${memory}M cpus=$cpus seccomp=on kernel=$DIRECT_KERNEL_LABEL")
                DirectService.start(context)
                umlRuntime.bootMemoryMib = memory
                umlRuntime.bootCpus = cpus
                umlRuntime.bootSeccomp = DIRECT_SECCOMP
                umlRuntime.begin(terminal = true)
                _state.update { it.copy(activeMemoryMib = umlRuntime.activeMemoryMib, activeCpus = umlRuntime.activeCpus) }
                val session = DirectBoot(context, umlRuntime, dir, ::log, vhostSocket)
                boot = session
                withContext(Dispatchers.IO) { session.boot() }
                _state.update { it.copy(screen = Screen.Terminal, phase = Phase.Ready, effective = session.effective) }
                installGuestTools()
                watch(session)
                if (_state.value.graphics) startGraphics()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("boot failed: ${e.stackTraceToString()}")
                val session = boot
                val clean = if (session == null) true else runCatching { session.shutdown() }.getOrDefault(false)
                umlRuntime.finish(failed = !clean)
                boot = null
                vhost.stop()
                _state.update { it.copy(screen = Screen.Error, phase = if (clean) Phase.Idle else Phase.Error, error = e.message) }
                DirectService.stop(context)
            }
        }
    }

    fun requestStart() {
        refreshDisk()
        startNow(manual = true)
    }

    private fun installGuestTools() {
        val hostfs = File(dir, "hostfs").apply { mkdirs() }
        val tools = listOf(
            Triple("debai-wl/debai-wl-test", "debai-wl-test", true),
            Triple("debai-wl/debai-wl-agent", "debai-wl-agent", true),
            Triple("debai-wl/g2-keymap.xkb", "g2-keymap.xkb", false),
        )
        for ((asset, name, executable) in tools) {
            val target = File(hostfs, name)
            val copied = runCatching {
                context.assets.open(asset).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }.isSuccess
            if (!copied) {
                log("guest tool $asset not installed")
                continue
            }
            if (executable) target.setExecutable(true)
            log("guest tool $name installed in hostfs")
        }
    }

    private fun watch(session: DirectBoot) {
        scope.launch {
            while (boot === session && session.alive()) kotlinx.coroutines.delay(2000)
            if (boot === session && _state.value.phase == Phase.Ready) {
                log("UML process ended unexpectedly")
                if (_state.value.graphicsOn) stopGraphics()
                terminal = null
                boot = null
                umlRuntime.finish(failed = true)
                vhost.stop()
                _state.update { it.copy(screen = Screen.Recovery, phase = Phase.Recovery, terminalExited = true) }
                DirectService.stop(context)
            }
        }
    }

    fun requestStop(restart: Boolean = false) {
        if (_state.value.phase !in setOf(Phase.Booting, Phase.Ready, Phase.Error)) return
        scope.launch {
            _state.update { it.copy(phase = Phase.Stopping) }
            log("stop requested")
            if (_state.value.graphicsOn) stopGraphics()
            terminal?.let { runCatching { it.close() } }
            terminal = null
            val session = boot
            val clean = withContext(Dispatchers.IO) {
                if (session == null) true else runCatching { session.shutdown() }.getOrDefault(false)
            }
            umlRuntime.finish(failed = !clean)
            boot = null
            vhost.stop()
            if (clean) {
                prefs.edit().putBoolean(RUNNING, false).commit()
                _state.update { it.copy(screen = Screen.Boot, phase = Phase.Idle, terminalExited = false) }
                DirectService.stop(context)
                if (restart) startNow(manual = true)
            } else {
                _state.update { it.copy(screen = Screen.Recovery, phase = Phase.Recovery) }
                DirectService.stop(context)
            }
        }
    }

    fun requestRestart() {
        if (_state.value.running) requestStop(restart = true) else requestStart()
    }

    fun resetDisk() {
        if (_state.value.busy || _state.value.running) return
        scope.launch(Dispatchers.IO) {
            log("disk reset requested")
            if (_state.value.graphicsOn) stopGraphics()
            vhost.stop()
            prefs.edit().putBoolean(RUNNING, false).commit()
            runCatching { dir.deleteRecursively() }
            dir.mkdirs()
            lastTick = 0
            refreshDisk()
            _state.update { it.copy(screen = Screen.Boot, phase = Phase.Idle, confirmReset = false, error = null, diskProgress = null) }
        }
    }

    fun benchmarkTransport() {
        if (_state.value.busy) return
        scope.launch(Dispatchers.IO) {
            val backend = boot?.backend() ?: run { log("bench: no UML session"); return@launch }
            val total = 10L * 1024 * 1024
            log("bench: $total bytes each way over the supervisor channel")
            var received = 0L
            val downStart = System.nanoTime()
            val down = backend.exec("dd if=/dev/zero bs=1M count=10 2>/dev/null", receive = { _, data -> received += data.size })
            val downResult = runCatching { down.future.get(180, TimeUnit.SECONDS) }
            val downMs = (System.nanoTime() - downStart) / 1_000_000
            log("bench down: bytes=$received exit=${downResult.getOrNull()?.exit} ms=$downMs rate=${rate(received, downMs)} MiB/s")
            val up = backend.exec("head -c $total > /dev/null")
            val chunk = ByteArray(65536)
            var sent = 0L
            val upStart = System.nanoTime()
            while (sent < total) {
                val n = minOf(chunk.size.toLong(), total - sent).toInt()
                backend.ptyInputBytes(up.id, if (n == chunk.size) chunk else chunk.copyOf(n))
                sent += n
            }
            val upResult = runCatching { up.future.get(180, TimeUnit.SECONDS) }
            val upMs = (System.nanoTime() - upStart) / 1_000_000
            log("bench up: bytes=$sent exit=${upResult.getOrNull()?.exit} ms=$upMs rate=${rate(sent, upMs)} MiB/s")
        }
    }

    private fun rate(bytes: Long, ms: Long): String =
        if (ms <= 0) "?" else "%.2f".format(bytes / 1048576.0 / (ms / 1000.0))

    fun growDisk(gib: Int) {
        if (_state.value.busy || _state.value.running) return
        if (gib !in UML_STORAGE_CHOICES) return
        scope.launch(Dispatchers.IO) {
            _state.update { it.copy(growing = true, diskProgress = null) }
            log("disk growth to $gib GiB requested")
            try {
                val backup = growUmlStorage(context, dir, disk(), gib, ::log) { done, total ->
                    if (done == total || done - lastTick >= 16777216L) {
                        lastTick = done
                        _state.update { it.copy(diskProgress = done to total) }
                    }
                }
                log("disk grown to $gib GiB, backup=${backup.name}")
            } catch (e: Exception) {
                log("disk growth failed: ${e.stackTraceToString()}")
                _state.update { it.copy(error = e.message) }
            } finally {
                lastTick = 0
                refreshDisk()
                _state.update { it.copy(growing = false, diskProgress = null) }
            }
        }
    }

    @Synchronized
    fun attachTerminal(
        cols: Int,
        rows: Int,
        cellWidth: Int,
        cellHeight: Int,
    ): InteractiveSession? {
        lastGrid = intArrayOf(cols, rows, cellWidth, cellHeight)
        terminal?.let { return it }
        if (!TerminalLibrary.available) {
            log("terminal library unavailable")
            _state.update { it.copy(terminalExited = true) }
            return null
        }
        val backend = boot?.backend() ?: return null
        val session =
            runCatching {
                BackendTerminalSession(
                    backend,
                    null,
                    cols,
                    rows,
                    cellWidth,
                    cellHeight,
                    onExit = { code ->
                        main.post {
                            terminal = null
                            log("terminal exited with $code")
                            _state.update { it.copy(terminalExited = true, terminalEpoch = it.terminalEpoch + 1) }
                        }
                    },
                )
            }.getOrElse {
                log("terminal failed: ${it.stackTraceToString()}")
                _state.update { state -> state.copy(terminalExited = true) }
                return null
            }
        terminal = session
        return session
    }

    val terminalSession: InteractiveSession? get() = terminal

    fun newTerminal() {
        val grid = lastGrid ?: return
        if (attachTerminal(grid[0], grid[1], grid[2], grid[3]) == null) return
        _state.update { it.copy(terminalExited = false, terminalEpoch = it.terminalEpoch + 1) }
    }

    fun setGraphics(on: Boolean) {
        prefs.edit().putBoolean(GRAPHICS, on).apply()
        _state.update { it.copy(graphics = on) }
        if (on) startGraphics() else stopGraphics()
    }

    fun startGraphics() {
        if (_state.value.graphicsOn) {
            openGraphics()
            return
        }
        if (_state.value.phase != Phase.Ready) {
            log("graphics: Debian is not running")
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                waylandHost.start()
                val backend = boot?.backend()
                if (backend != null && guestHasDebaiWl(backend)) {
                    if (startDebaiWl(backend)) {
                        _state.update { it.copy(graphicsOn = true, screen = Screen.Graphics) }
                    } else {
                        log("graphics: debai-wl did not start, no other transport is tried")
                        _state.update { it.copy(graphicsOn = false) }
                    }
                } else if (waypipe.start(waylandHost.socket)) {
                    _state.update { it.copy(graphicsOn = true, screen = Screen.Graphics) }
                    log("graphics: no /dev/debai-wl, waypipe started, foot requested")
                } else {
                    log("graphics: waypipe failed")
                    _state.update { it.copy(graphicsOn = false) }
                }
            } catch (e: Exception) {
                log("graphics failed: ${e.stackTraceToString()}")
                _state.update { it.copy(graphicsOn = false) }
            }
        }
    }

    private fun guestHasDebaiWl(backend: UmlBackend): Boolean =
        runCatching { backend.exec("test -e /dev/debai-wl").future.get(15, TimeUnit.SECONDS).exit == 0 }
            .getOrDefault(false)

    private fun startDebaiWl(backend: UmlBackend): Boolean {
        image.onKey = { code, pressed ->
            val id = agentJob?.id
            if (id != null) backend.ptyInputBytes(id, "key $code ${if (pressed) 1 else 0}\n".toByteArray())
        }
        image.onRelease = { slot ->
            val id = agentJob?.id
            if (id != null) backend.ptyInputBytes(id, "release $slot\n".toByteArray())
        }
        val mount = "mkdir -p /mnt/host /run/user/0; mount -t hostfs none /mnt/host 2>/dev/null; "
        agentJob =
            backend.pty(
                mount + "exec /mnt/host/debai-wl-agent /tmp/g2-wayland-0 - /mnt/host/g2-keymap.xkb",
                30,
                120,
            ) { bytes -> log("agent: " + bytes.decodeToString().trim()) }
        val ready =
            runCatching {
                backend.exec(
                    "i=0; while [ ! -S /tmp/g2-wayland-0 ] && [ \$i -lt 100 ]; do i=\$((i+1)); sleep 0.1; done; " +
                        "[ -S /tmp/g2-wayland-0 ]",
                ).future.get(20, TimeUnit.SECONDS).exit == 0
            }.getOrDefault(false)
        if (!ready) {
            log("graphics: agent socket /tmp/g2-wayland-0 missing")
            stopGuestGraphics(backend)
            return false
        }
        footJob =
            backend.pty(
                mount + "cd /root; exec env HOME=/root WAYLAND_DISPLAY=/tmp/g2-wayland-0 XDG_RUNTIME_DIR=/run/user/0 foot",
                40,
                100,
            ) { bytes -> log("foot: " + bytes.decodeToString().trim()) }
        log("graphics: debai-wl agent ready, foot requested")
        return true
    }

    private fun stopGuestGraphics(backend: UmlBackend?) {
        footJob?.let { job -> runCatching { backend?.kill(job.id) } }
        agentJob?.let { job -> runCatching { backend?.kill(job.id) } }
        footJob = null
        agentJob = null
        image.onKey = null
        image.onRelease = null
        image.reset()
    }

    fun stopGraphics() {
        stopGuestGraphics(boot?.backend())
        waypipe.stop()
        waylandHost.closeAll()
        _state.update { it.copy(graphicsOn = false, screen = if (it.screen == Screen.Graphics) Screen.Terminal else it.screen) }
        log("graphics: stopped")
    }

    fun openGraphics() = _state.update { it.copy(screen = Screen.Graphics) }

    fun closeGraphics() = _state.update { it.copy(screen = if (it.phase == Phase.Ready) Screen.Terminal else Screen.Boot) }

    fun setMemory(mib: Int) {
        if (mib !in DIRECT_MEMORY_CHOICES) return
        prefs.edit().putInt(MEMORY, mib).apply()
        _state.update { it.copy(memoryMib = mib) }
    }

    fun setCpus(cpus: Int) {
        if (cpus !in DIRECT_CPU_CHOICES) return
        prefs.edit().putInt(CPUS, cpus).apply()
        _state.update { it.copy(cpus = cpus) }
    }

    fun openSettings() {
        settingsReturn = _state.value.screen
        _state.update { it.copy(screen = Screen.Settings) }
    }

    fun openRecovery() = showRecovery()

    fun closeSettings() = _state.update { it.copy(screen = settingsReturn) }

    fun toggleLog() = _state.update { it.copy(logOpen = !it.logOpen) }

    fun askReset() = _state.update { it.copy(confirmReset = true) }

    fun cancelReset() = _state.update { it.copy(confirmReset = false) }

    fun onBack(): Boolean =
        when {
            _state.value.logOpen -> {
                toggleLog()
                true
            }
            _state.value.confirmReset -> {
                cancelReset()
                true
            }
            _state.value.screen == Screen.Settings -> {
                closeSettings()
                true
            }
            else -> false
        }

    private fun showRecovery() {
        refreshDisk()
        log(
            "recovery screen: uncleanStop=${_state.value.uncleanStop} ext4NeedsRecovery=${_state.value.diskNeedsRecovery} " +
                "diskValid=${_state.value.diskValid}",
        )
        _state.update { it.copy(screen = Screen.Recovery, phase = Phase.Recovery) }
    }

    private fun showError(message: String) {
        log("error screen: $message")
        _state.update { it.copy(screen = Screen.Error, phase = Phase.Error, error = message) }
    }

    companion object {
        private const val TAG = "direct"
        private const val MEMORY = "memoryMib"
        private const val CPUS = "cpus"
        private const val RUNNING = "running"
        private const val GRAPHICS = "graphics"
        private const val MAX_LOG_LINES = 500
        private const val MAX_LOG_FILE = 4194304L

        @Volatile private var instance: DirectRuntime? = null

        fun get(context: Context): DirectRuntime =
            instance ?: synchronized(this) {
                instance ?: DirectRuntime(context.applicationContext).also { instance = it }
            }

        fun active(): DirectRuntime? = instance

        fun diskDir(context: Context): File = File(context.filesDir, "direct/uml")
    }
}
