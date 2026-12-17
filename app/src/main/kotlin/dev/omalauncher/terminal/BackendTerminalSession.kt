package dev.omalauncher.terminal

import dev.omalauncher.linux.BackendJob
import dev.omalauncher.linux.UmlBackend
import java.util.concurrent.atomic.AtomicBoolean

internal class BackendTerminalSession(
    private val backend: UmlBackend,
    command: String?,
    cols: Int,
    rows: Int,
    onOutput: () -> Unit = {},
    private val onExit: (Int) -> Unit = {},
) : AutoCloseable {
    @Volatile var onEvent: (VtEvent) -> Unit = {}

    val vt = Vt(cols, rows)

    @Volatile var hasOutput = false
        private set

    @Volatile var exitCode: Int? = null
        private set

    private val open = AtomicBoolean(true)
    private val job: BackendJob

    init {
        job = backend.pty(TerminalSession.guestScript(command), rows, cols)
        backend.addBytesListener { id, bytes ->
            if (id == job.id && open.get()) {
                val left = vt.write(bytes, bytes.size)
                if (left and Vt.REPLIES != 0) vt.replies()?.let(::send)
                if (left and Vt.EVENTS != 0) for (e in vt.events()) onEvent(e)
                hasOutput = true
                onOutput()
            }
        }
        job.future.whenComplete { result, _ ->
            open.set(false)
            val code = result?.exit ?: -1
            exitCode = code
            onExit(code)
        }
    }

    fun send(bytes: ByteArray): Boolean {
        if (!open.get()) return false
        backend.ptyInputBytes(job.id, bytes)
        return true
    }

    fun type(text: String) = send(text.encodeToByteArray())

    fun press(
        key: VtKey,
        mods: Int = 0,
        text: String? = null,
        unshifted: Int = 0,
    ): Boolean = vt.key(key, mods, text, unshifted)?.let(::send) ?: false

    fun paste(text: String) = vt.paste(text)?.let(::send) ?: false

    fun focus(gained: Boolean) = vt.focus(gained)?.let(::send) ?: false

    fun resize(
        cols: Int,
        rows: Int,
        cellWidth: Int = 0,
        cellHeight: Int = 0,
    ) {
        vt.resize(cols, rows, cellWidth, cellHeight)
        backend.resize(job.id, rows, cols)
    }

    fun hangUp() {
        backend.ptclose(job.id)
    }

    override fun close() {
        hangUp()
        vt.close()
    }
}
