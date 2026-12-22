package dev.omalauncher.direct

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.ParcelFileDescriptor
import dev.omalauncher.wayland.Args
import dev.omalauncher.wayland.Event
import dev.omalauncher.wayland.Native
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.collections.ArrayDeque
import java.util.concurrent.LinkedBlockingQueue

/**
 * A small Wayland client for the shared compositor: it turns a debai-wl slot into a wl_shm
 * buffer backed by the guest RAM file, so the compositor reads the guest's pages directly.
 */
internal class DirectImage(
    private val socketPath: File,
    private val log: (String) -> Unit,
) {
    private var ramFd = -1
    private var regionGpa = 0L
    private var regionLen = 0L
    private var mmapOffset = 0L
    private var ramMap = 0L

    private val jobs = LinkedBlockingQueue<Slot>()
    private var thread: Thread? = null

    private data class Slot(val id: Long, val gpa: Long, val size: Long, val contiguous: Boolean, val hash: Long)

    fun onMemory(fd: Int, gpa: Long, len: Long, offset: Long) {
        if (ramFd >= 0) Native.close(ramFd)
        if (ramMap != 0L) Native.munmap(ramMap, regionLen)
        ramFd = fd
        regionGpa = gpa
        regionLen = len
        mmapOffset = offset
        ramMap = Native.mmap(ramFd, regionLen)
        log("image: guest RAM fd=$fd gpa=0x${gpa.toString(16)} len=$len file_offset=0x${offset.toString(16)} map=0x${ramMap.toString(16)}")
    }

    fun onSlot(id: Long, gpa: Long, size: Long, contiguous: Boolean, hash: Long) {
        jobs.put(Slot(id, gpa, size, contiguous, hash))
        ensureThread()
    }

    private fun ensureThread() {
        if (thread != null) return
        thread =
            Thread({
                while (true) {
                    val job = jobs.take()
                    runCatching { run(job) }.onFailure { log("image: ${it.message}") }
                }
            }, "direct-image").apply { isDaemon = true; start() }
    }

    private fun run(job: Slot) {
        if (ramFd < 0 || ramMap == 0L) {
            log("image: slot ${job.id} before the guest RAM fd")
            return
        }
        if (!job.contiguous) {
            log("image: slot ${job.id} not contiguous, refused")
            return
        }
        val page = 16384L
        if (job.gpa < regionGpa || job.gpa + job.size > regionGpa + regionLen) {
            log("image: slot ${job.id} outside the guest RAM region, refused")
            return
        }
        val fileOffset = mmapOffset + (job.gpa - regionGpa)
        if (fileOffset % page != 0L || job.size % page != 0L || job.size == 0L) {
            log("image: slot ${job.id} not 16 KiB aligned, refused")
            return
        }
        val stride = 2048L
        val height = (job.size / stride).toInt()
        if (height < 1 || stride * height > job.size) {
            log("image: slot ${job.id} too small")
            return
        }
        val poolEnd = fileOffset + job.size
        if (poolEnd > 0xFFFFFFFFL) {
            log("image: slot ${job.id} beyond the 32-bit pool")
            return
        }
        val measured = Native.fnv(ramMap + fileOffset, job.size)
        log(
            "image: slot ${job.id} gpa=0x${job.gpa.toString(16)} file=0x${fileOffset.toString(16)} " +
                "${stride / 4}x$height hash guest=0x${job.hash.toString(16)} mapped=0x${measured.toString(16)} " +
                if (measured == job.hash) "MATCH" else "MISMATCH",
        )
        val client = WlClient(connect(), log)
        client.start()
        try {
            val globals = client.roundtrip()
            val compositor = globals["wl_compositor"] ?: error("no wl_compositor")
            val shm = globals["wl_shm"] ?: error("no wl_shm")
            val xdgBase = globals["xdg_wm_base"] ?: error("no xdg_wm_base")
            val surface = client.newId()
            client.request(compositor.id, 0) { int(surface) }
            val xdgSurface = client.newId()
            client.request(xdgBase.id, 2) { int(xdgSurface); int(surface) }
            val toplevel = client.newId()
            client.request(xdgSurface, 1) { int(toplevel) }
            client.request(toplevel, 2) { string("debai-wl slot ${job.id}") }
            client.expectConfigure(xdgSurface = xdgSurface, xdgBase = xdgBase.id)
            client.request(surface, 6) {}
            client.awaitConfigure()
            val pool = client.newId()
            client.request(shm.id, 0, ramFd) { int(pool); fd(ramFd); int(poolEnd.toInt()) }
            val buffer = client.newId()
            client.request(pool, 0) {
                int(buffer)
                int(fileOffset.toInt())
                int((stride / 4).toInt())
                int(height)
                int(stride.toInt())
                uint(1)
            }
            client.expectRelease(buffer)
            client.request(surface, 1) { int(buffer); int(0); int(0) }
            client.request(surface, 9) { int(0); int(0); int(stride.toInt()); int(height) }
            client.request(surface, 6) {}
            client.awaitRelease()
        } finally {
            client.close()
        }
    }

    private fun connect(): Int {
        val socket = LocalSocket()
        socket.connect(LocalSocketAddress(socketPath.path, LocalSocketAddress.Namespace.FILESYSTEM))
        val fd = ParcelFileDescriptor.dup(socket.fileDescriptor).fd
        socket.close()
        return fd
    }
}

internal class Global(val name: Int, val id: Int)

private sealed interface WlEvent {
    data class Global(val name: Int, val iface: String, val version: Int) : WlEvent

    data class Configure(val serial: Int) : WlEvent

    data class Callback(val id: Int) : WlEvent

    data class Release(val id: Int) : WlEvent

    data class Ping(val serial: Int) : WlEvent

    data class Failure(val message: String) : WlEvent
}

private class WlClient(
    private val fd: Int,
    private val log: (String) -> Unit,
) {
    private var nextId = 3
    private val events = LinkedBlockingQueue<WlEvent>()
    private var registryId = -1
    private var callbackId = -1
    private var xdgBaseId = -1
    private var xdgSurfaceId = -1
    private var bufferId = -1

    fun newId() = nextId++

    fun start() {
        Thread({
            val buf = ByteBuffer.allocateDirect(64 * 1024).order(ByteOrder.LITTLE_ENDIAN)
            val fdTmp = IntArray(8)
            val fds = ArrayDeque<Int>()
            val args = Args(buf, fds)
            var len = 0
            try {
                while (true) {
                    val n = Native.recv(fd, buf, len, fdTmp)
                    if (n <= 0) break
                    for (i in 1..fdTmp[0]) fds.addLast(fdTmp[i])
                    len += n
                    var pos = 0
                    while (len - pos >= 8) {
                        val objectId = buf.getInt(pos)
                        val word = buf.getInt(pos + 4)
                        val size = word ushr 16
                        if (size < 8 || len - pos < size) break
                        args.reset(pos + 8, pos + size)
                        dispatch(objectId, word and 0xffff, args)
                        pos += size
                    }
                    if (len - pos > 0) {
                        buf.limit(len).position(pos)
                        buf.compact()
                        len -= pos
                    } else {
                        len = 0
                    }
                }
            } finally {
                events.put(WlEvent.Failure("disconnected"))
            }
        }, "direct-image-wl").apply { isDaemon = true; start() }
    }

    private fun dispatch(objectId: Int, opcode: Int, args: Args) {
        when {
            objectId == 1 && opcode == 0 -> {
                val obj = args.int()
                val code = args.int()
                events.put(WlEvent.Failure("display error object=$obj code=$code ${args.string()}"))
            }
            objectId == registryId && opcode == 0 -> {
                val name = args.int()
                val iface = args.string() ?: return
                val version = args.int()
                events.put(WlEvent.Global(name, iface, version))
            }
            objectId == callbackId && opcode == 0 -> {
                val id = args.int()
                events.put(WlEvent.Callback(id))
            }
            objectId == xdgBaseId && opcode == 0 -> {
                val serial = args.int()
                events.put(WlEvent.Ping(serial))
            }
            objectId == xdgSurfaceId && opcode == 0 -> {
                val serial = args.int()
                events.put(WlEvent.Configure(serial))
            }
            objectId == bufferId && opcode == 0 -> events.put(WlEvent.Release(objectId))
        }
    }

    fun request(objectId: Int, opcode: Int, pool: Int = -1, args: Event.() -> Unit) {
        val e = Event(objectId, opcode)
        e.args()
        val direct = ByteBuffer.allocateDirect(e.size).order(ByteOrder.LITTLE_ENDIAN)
        direct.put(e.bytes, 0, e.size)
        direct.position(0)
        val fds = if (pool >= 0) intArrayOf(pool) else IntArray(0)
        val n = Native.send(fd, direct, e.size, fds, fds.size)
        if (n < 0) error("send failed $n")
    }

    fun roundtrip(): Map<String, Global> {
        val globals = mutableMapOf<String, Global>()
        registryId = newId()
        request(1, 1) { int(registryId) }
        callbackId = newId()
        request(1, 0) { int(callbackId) }
        while (true) {
            when (val event = events.take()) {
                is WlEvent.Global -> {
                    val wanted = mapOf(
                        "wl_compositor" to 4, "wl_shm" to 1, "xdg_wm_base" to 1, "wl_seat" to 1, "wl_output" to 3,
                    )[event.iface] ?: continue
                    val id = newId()
                    request(registryId, 0) {
                        int(event.name)
                        string(event.iface)
                        int(minOf(event.version, wanted))
                        int(id)
                    }
                    globals[event.iface] = Global(event.name, id)
                }
                is WlEvent.Callback -> if (event.id == callbackId) return globals
                is WlEvent.Failure -> error(event.message)
                else -> {}
            }
        }
    }

    fun expectConfigure(xdgSurface: Int, xdgBase: Int) {
        xdgSurfaceId = xdgSurface
        xdgBaseId = xdgBase
    }

    fun awaitConfigure() {
        while (true) {
            when (val event = events.take()) {
                is WlEvent.Configure -> {
                    request(xdgSurfaceId, 4) { int(event.serial) }
                    return
                }
                is WlEvent.Ping -> request(xdgBaseId, 3) { int(event.serial) }
                is WlEvent.Failure -> error(event.message)
                else -> {}
            }
        }
    }

    fun expectRelease(buffer: Int) {
        bufferId = buffer
    }

    fun awaitRelease() {
        while (true) {
            when (val event = events.take()) {
                is WlEvent.Release -> if (event.id == bufferId) return
                is WlEvent.Failure -> return
                else -> {}
            }
        }
    }

    fun close() {
        Native.close(fd)
    }
}
