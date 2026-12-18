package dev.omalauncher.terminal

import dev.omalauncher.linux.BackendJob
import dev.omalauncher.linux.UmlBackend
import java.util.concurrent.atomic.AtomicBoolean

internal class BackendTerminalSession(
    private val backend: UmlBackend,
    command: String?,
    cols: Int,
    rows: Int,
    cellWidth: Int = 0,
    cellHeight: Int = 0,
    @Volatile override var onOutput: () -> Unit = {},
    private val onExit: (Int) -> Unit = {},
) : InteractiveSession {
    @Volatile override var onEvent: (VtEvent) -> Unit = {}

    override val vt = Vt(cols, rows, cellWidth, cellHeight)

    @Volatile override var hasOutput = false
        private set

    @Volatile override var exitCode: Int? = null
        private set

    private val open = AtomicBoolean(true)
    private val job: BackendJob

    init {
        val shell = TerminalSession.guestScript(command, ownSession = true)
        job = backend.openPty("${dev.omalauncher.linux.UML_TOOL_ENV}; cd ~ && $shell", rows, cols) { id, bytes ->
            if (open.get()) {
                val left = vt.write(bytes, bytes.size)
                if (left and Vt.REPLIES != 0) vt.replies()?.let { if (open.get()) backend.ptyInputBytes(id, it) }
                if (left and Vt.EVENTS != 0) for (e in vt.events()) onEvent(e)
                if (open.get()) {
                    hasOutput = true
                    onOutput()
                }
            }
        }
        job.future.whenComplete { result, _ ->
            open.set(false)
            val code = result?.exit ?: -1
            exitCode = code
            onExit(code)
        }
    }

    override fun send(bytes: ByteArray): Boolean {
        if (!open.get() || !backend.accepting) return false
        backend.ptyInputBytes(job.id, bytes)
        return true
    }

    override fun type(text: String) = send(text.encodeToByteArray())

    override fun press(
        key: VtKey,
        mods: Int,
        text: String?,
        unshifted: Int,
    ): Boolean = vt.key(key, mods, text, unshifted)?.let(::send) ?: false

    override fun paste(text: String) = vt.paste(text)?.let(::send) ?: false

    override fun focus(gained: Boolean) = vt.focus(gained)?.let(::send) ?: false

    override fun resize(
        cols: Int,
        rows: Int,
        cellWidth: Int,
        cellHeight: Int,
    ) {
        vt.resize(cols, rows, cellWidth, cellHeight)
        if (open.get()) backend.resize(job.id, rows, cols)
    }

    override fun hangUp() {
        if (open.getAndSet(false)) backend.ptclose(job.id)
    }

    override fun close() {
        hangUp()
        vt.close()
    }
}
