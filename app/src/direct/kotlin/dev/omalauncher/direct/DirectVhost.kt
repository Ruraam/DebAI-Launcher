package dev.omalauncher.direct

import android.content.Context
import java.io.File
import kotlin.concurrent.thread

internal class DirectVhost(
    private val context: Context,
    private val dir: File,
    private val log: (String) -> Unit,
) {
    private var process: Process? = null

    fun start(): File? {
        val binary = File(context.applicationInfo.nativeLibraryDir, "libdebaivhost.so")
        if (!binary.isFile) {
            log("vhost: missing libdebaivhost.so")
            return null
        }
        val socket = File(dir, "vhost.sock").apply { delete() }
        val started =
            try {
                ProcessBuilder(binary.absolutePath, socket.absolutePath).redirectErrorStream(true).start()
            } catch (e: Exception) {
                log("vhost: ${e.message}")
                return null
            }
        process = started
        thread(name = "vhost") { runCatching { started.inputStream.bufferedReader().forEachLine { log("vhost: $it") } } }
        thread(name = "vhost-wait") {
            val code = runCatching { started.waitFor() }.getOrNull()
            if (process === started) {
                process = null
                socket.delete()
            }
            log("vhost: exited code=$code; transport lost until the VM restarts")
        }
        repeat(50) {
            if (socket.exists()) return socket
            Thread.sleep(100)
        }
        log("vhost: socket missing")
        stop()
        return null
    }

    fun stop() {
        process?.destroy()
        process = null
        File(dir, "vhost.sock").delete()
    }
}
