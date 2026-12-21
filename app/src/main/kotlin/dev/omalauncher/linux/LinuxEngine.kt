package dev.omalauncher.linux

import java.io.File

enum class LinuxEngineId {
    PROOT,
    WASM_KERNEL,
    UML,
}

enum class WaylandTransport {
    SOCKET_FD,
    VSOCK,
    RELAY,
}

data class EngineCapabilities(
    val nativeGuestCode: Boolean,
    val realGuestKernel: Boolean,
    val initSystem: Boolean,
    val waylandTransport: WaylandTransport,
    val guestMemoryCapMiB: Int?,
    val supportsPtyResize: Boolean,
    val supportsModuleLoading: Boolean,
)

interface LinuxEngine {
    val id: LinuxEngineId

    val capabilities: EngineCapabilities

    val filesDir: File

    val rootfsDir: File

    fun prepare()

    fun process(
        script: String,
        keepChildren: Boolean = false,
    ): ProcessBuilder

    fun ptyCommand(script: String): Pair<List<String>, List<String>>

    fun guestFile(guestPath: String): File?

    fun guestPath(host: File): String?

    fun hostFile(guestPath: String): File

    fun readGuestText(guestPath: String): String

    fun terminate(process: Process)

    fun stop()

    fun killAll()
}
