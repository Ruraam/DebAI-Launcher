package dev.omalauncher.direct

import android.content.Context
import android.net.LocalSocketAddress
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
    var onSlot: ((Long, Long, Long, Boolean, Long, Long) -> Unit)? = null

    private var process: Process? = null
    private var connection: LocalSocket? = null

    fun start(): File? {
        val binary = File(context.applicationInfo.nativeLibraryDir, "libdebaivhost.so")
        if (!binary.isFile) {
            log("vhost: missing libdebaivhost.so")
            return null
        }
        val socket = File(dir, "vhost.sock").apply { delete() }
        val control = File(dir, "vhost-ctl.sock").apply { delete() }
        val started =
            try {
                ProcessBuilder(binary.absolutePath, socket.absolutePath, control.absolutePath)
                    .redirectErrorStream(true)
                    .start()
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
        thread(name = "vhost-ctl") { controlLoop(control) }
        repeat(50) {
            if (socket.exists()) return socket
            Thread.sleep(100)
        }
        log("vhost: socket missing")
        stop()
        return null
    }

    private fun controlLoop(path: File) {
        try {
            var conn: LocalSocket? = null
            repeat(50) {
                if (conn == null) {
                    conn = runCatching {
                        LocalSocket().apply { connect(LocalSocketAddress(path.path, LocalSocketAddress.Namespace.FILESYSTEM)) }
                    }.getOrNull()
                    if (conn == null) Thread.sleep(100)
                }
            }
            val socket = conn ?: run {
                log("vhost control: not connected")
                return
            }
            connection = socket
            val input = socket.inputStream
            val chunk = ByteArray(1024)
            val pending = StringBuilder()
            while (true) {
                val n = input.read(chunk)
                if (n <= 0) break
                val fds: Array<FileDescriptor>? = socket.ancillaryFileDescriptors
                pending.append(String(chunk, 0, n))
                var fdIndex = 0
                while (true) {
                    val end = pending.indexOf('\n')
                    if (end < 0) break
                    val line = pending.substring(0, end)
                    pending.delete(0, end + 1)
                    val parts = line.split(' ')
                    runCatching {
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
                                parts[5].toULong().toLong(),
                                parts.getOrNull(6)?.toULong()?.toLong() ?: 0L,
                            )
                        }
                    }.onFailure { log("vhost control line: ${it.message}") }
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
        File(dir, "vhost.sock").delete()
        File(dir, "vhost-ctl.sock").delete()
    }
}
