package dev.omalauncher.ui.terminal

import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import dev.omalauncher.linux.Agent
import dev.omalauncher.linux.LinuxEngine
import dev.omalauncher.terminal.BackendTerminalSession
import dev.omalauncher.terminal.InteractiveSession
import dev.omalauncher.terminal.TerminalSession
import dev.omalauncher.linux.UmlRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async

/** Android may make an activity again while it's in Recents: a window outlives that. */
@MainThread
class TerminalWindows internal constructor(
    private val engine: LinuxEngine,
    private val scope: CoroutineScope,
    private val umlRuntime: UmlRuntime,
) {
    class Window internal constructor(
        val id: String,
        val command: String?,
        val name: String,
        val agent: Agent?,
        val ownSize: Double?,
        val uml: Boolean,
    ) {
        var session: InteractiveSession? = null
            internal set

        var ended = false
            internal set

        var onEnd: (() -> Unit)? = null
    }

    private val open = HashMap<String, Window>()

    /** Ids are per process, as WindowManager's handles: a Recents card from before a restart finds no window. */
    private val process = System.currentTimeMillis().toString(36)
    private var next = 0

    fun add(
        command: String?,
        name: String,
        agent: Agent?,
        ownSize: Double?,
    ): Window = Window("$process-${next++}", command, name, agent, ownSize, umlRuntime.onDemand && (command == null || agent != null)).also { open[it.id] = it }

    operator fun get(id: String?): Window? = open[id]

    suspend fun start(
        window: Window,
        cols: Int,
        rows: Int,
        cellWidth: Int,
        cellHeight: Int,
    ): InteractiveSession {
        val onExit: (Int) -> Unit = { main.post { end(window) } }
        window.session?.let { return it }
        check(!window.ended && open[window.id] === window)
        val backend = if (window.uml) checkNotNull(umlRuntime.terminal()) { "UML unavailable" } else null
        check(!window.ended && open[window.id] === window)
        window.session?.let { return it }
        val session = if (backend != null) {
            BackendTerminalSession(backend, window.command, cols, rows, cellWidth, cellHeight, onExit = onExit)
        } else {
            TerminalSession.guest(engine, window.command, cols, rows, cellWidth, cellHeight, onExit = onExit)
        }
        window.session = session
        return session
    }

    private val main = Handler(Looper.getMainLooper())

    /** Hangs its terminal up, as closing foot's window does. */
    fun close(window: Window) {
        open.remove(window.id)
        window.session?.close()
    }

    private fun end(window: Window) {
        if (window.ended) return
        window.ended = true
        open.remove(window.id)
        window.onEnd?.invoke() ?: window.session?.close()
    }

    private var faces: Pair<String, Deferred<TerminalFaces>>? = null

    suspend fun faces(family: String): TerminalFaces {
        val known = faces?.takeIf { it.first == family }
        val loading = known ?: (family to scope.async(Dispatchers.IO) { TerminalFaces.load(engine, family) }).also { faces = it }
        return loading.second.await().also { if (it === TerminalFaces.Fallback && faces === loading) faces = null }
    }

    companion object {
        /** `omarchy://terminal/<id>`; foot windows' is "window". */
        const val HOST = "terminal"
    }
}
