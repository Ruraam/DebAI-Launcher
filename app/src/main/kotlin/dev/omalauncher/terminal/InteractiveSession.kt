package dev.omalauncher.terminal

interface InteractiveSession : AutoCloseable {
    var onOutput: () -> Unit
    var onEvent: (VtEvent) -> Unit
    val vt: Vt
    val hasOutput: Boolean
    val exitCode: Int?

    fun send(bytes: ByteArray): Boolean
    fun type(text: String): Boolean
    fun press(key: VtKey, mods: Int = 0, text: String? = null, unshifted: Int = 0): Boolean
    fun paste(text: String): Boolean
    fun focus(gained: Boolean): Boolean
    fun resize(cols: Int, rows: Int, cellWidth: Int = 0, cellHeight: Int = 0)
    fun hangUp()
}
