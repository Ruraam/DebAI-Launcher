package dev.omalauncher.direct

import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import java.io.File
import android.os.ParcelFileDescriptor
import java.io.FileDescriptor
import kotlin.concurrent.thread

internal class DirectVhost(
    private val context: Context,
    private val dir: File,
    private val log: (String) -> Unit,
) {
    var onMemory: ((Int, Long, Long, Long) -> Unit)? = null
    var onSlot: ((Long, Long, Long, Boolean, Long) -> Unit)? = null

    private var process: Process? = null
    private var server: LocalServerSocket? = null
    private var connection: LocalSocket? = null

    fun start(): File? {
        val binary = File(context.applicationInfo.nativeLibraryDir, "libdebaivhost.so")
        if (!binary.isFile) {
            log("vhost: missing libdebaivhost.so")
            return null
        }
        val socket = File(dir, "vhost.sock").apply { delete() }
        val control = File(dir, "vhost-ctl.sock").apply { delete() }
        val listener =
            try {
                LocalServerSocket(control.absolutePath)
            } catch (e: Exception) {
                log("vhost: control socket ${e.message}")
                return null
            }
        server = listener
        val started =
            try {
                ProcessBuilder(binary.absolutePath, socket.absolutePath, control.absolutePath)
                    .redirectErrorStream(true)
                    .start()
            } catch (e: Exception) {
                log("vhost: ${e.message}")
                listener.close()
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
        thread(name = "vhost-ctl") { controlLoop(listener) }
        repeat(50) {
            if (socket.exists()) return socket
            Thread.sleep(100)
        }
        log("vhost: socket missing")
        stop()
        return null
    }

    private fun controlLoop(listener: LocalServerSocket) {
        try {
            val conn = listener.accept()
            connection = conn
            val input = conn.inputStream
            val chunk = ByteArray(1024)
            val pending = StringBuilder()
            while (true) {
                val n = input.read(chunk)
                if (n <= 0) break
                val fds: Array<FileDescriptor>? = conn.ancillaryFileDescriptors
                pending.append(String(chunk, 0, n))
                var fdIndex = 0
                while (true) {
                    val end = pending.indexOf('\n')
                    if (end < 0) break
                    val line = pending.substring(0, end)
                    pending.delete(0, end + 1)
                    val parts = line.split(' ')
                    when (parts.getOrNull(0)) {
                        "mem" -> {
                            val fd = fds?.getOrNull(fdIndex++)
                            if (fd != null) {
                                onMemory?.invoke(ParcelFileDescriptor.dup(fd).detachFd(), parts[1].toLong(), parts[2].toLong(), parts[3].toLong())
                            }
                        }
                        "slot" -> onSlot?.invoke(
                            parts[1].toLong(),
                            parts[2].toLong(),
                            parts[3].toLong(),
                            parts.getOrNull(4) == "1",
                            parts[5].toLong(),
                        )
                    }
                }
            }
        } catch (e: Exception) {
            log("vhost control: ${e.message}")
        }
    }

    fun stop() {
        process?.destroy()
        process = null
        runCatching { connection?.close() }
        connection = null
        runCatching { server?.close() }
        server = null
        File(dir, "vhost.sock").delete()
        File(dir, "vhost-ctl.sock").delete()
    }
}
