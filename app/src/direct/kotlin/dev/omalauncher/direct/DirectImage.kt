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
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

internal data class SlotGeometry(val width: Int, val height: Int, val stride: Int)

internal fun slotGeometry(flags: Long, size: Long): SlotGeometry? {
    val width = (flags and 0xffff).toInt()
    val height = (flags ushr 16).toInt()
    if (width <= 0 || height <= 0 || size <= 0 || size % height != 0L) return null
    val stride = size / height
    if (stride % 4 != 0L || stride < width * 4L || stride > Int.MAX_VALUE) return null
    return SlotGeometry(width, height, stride.toInt())
}

/**
 * A small Wayland client for the shared compositor: it turns a debai-wl slot into a wl_shm
 * buffer backed by the guest RAM file, so the compositor reads the guest's pages directly.
 */
internal class DirectImage(
    private val socketPath: File,
    private val log: (String) -> Unit,
) {
    var onInput: ((String) -> Unit)? = null
    var onRelease: ((Long) -> Unit)? = null

    private data class Region(val gpa: Long, val len: Long, val offset: Long, val fd: Int, val map: Long)

    private val regions = mutableListOf<Region>()
    private val regionsLock = Any()

    private val jobs = LinkedBlockingQueue<Any>()
    private var thread: Thread? = null
    private var session: Session? = null
    private val sessionLock = Any()

    private object Reset

    fun reset() {
        jobs.put(Reset)
    }

    private fun closeSession() {
        synchronized(sessionLock) {
            session?.close()
            session = null
        }
    }

    private data class Slot(
        val id: Long,
        val gpa: Long,
        val size: Long,
        val contiguous: Boolean,
        val hash: Long,
        val flags: Long,
    )

    fun onMemory(fd: Int, gpa: Long, len: Long, offset: Long) {
        val map = Native.mmap(fd, len)
        synchronized(regionsLock) {
            val old = regions.filter { it.gpa == gpa }
            regions.removeAll(old)
            for (region in old) Native.close(region.fd)
            regions.add(0, Region(gpa, len, offset, fd, map))
        }
        log("image: guest RAM fd=$fd gpa=0x${gpa.toString(16)} len=$len file_offset=0x${offset.toString(16)} map=0x${map.toString(16)}")
    }

    private fun regionFor(gpa: Long, size: Long): Region? =
        synchronized(regionsLock) {
            regions.firstOrNull { gpa >= it.gpa && gpa + size <= it.gpa + it.len }
        }

    fun onSlot(id: Long, gpa: Long, size: Long, contiguous: Boolean, hash: Long, flags: Long) {
        jobs.put(Slot(id, gpa, size, contiguous, hash, flags))
        ensureThread()
    }

    private fun ensureThread() {
        if (thread != null) return
        thread =
            Thread({
                while (true) {
                    when (val job = jobs.take()) {
                        is Reset -> closeSession()
                        is Slot ->
                            runCatching { run(job) }.onFailure {
                                log("image: ${it.message}")
                                closeSession()
                            }
                    }
                }
            }, "direct-image").apply { isDaemon = true; start() }
    }

    private fun run(job: Slot) {
        if (!job.contiguous) {
            log("image: slot ${job.id} not contiguous, refused")
            return
        }
        val region = regionFor(job.gpa, job.size)
        if (region == null) {
            log("image: slot ${job.id} outside the guest RAM regions, refused")
            return
        }
        val page = 16384L
        val inRegion = job.gpa - region.gpa
        val fileOffset = region.offset + inRegion
        if (fileOffset % page != 0L || job.size <= 0L) {
            log("image: slot ${job.id} not aligned or empty, refused")
            return
        }
        val geometry = slotGeometry(job.flags, job.size)
        if (geometry == null) {
            log("image: slot ${job.id} has no usable geometry (flags=0x${job.flags.toString(16)} size=${job.size}), refused")
            return
        }
        val poolEnd = fileOffset + job.size
        if (poolEnd > Int.MAX_VALUE) {
            log("image: slot ${job.id} beyond the 32-bit pool")
            return
        }
        val measured = Native.fnv(region.map + fileOffset, job.size)
        log(
            "image: slot ${job.id} gpa=0x${job.gpa.toString(16)} file=0x${fileOffset.toString(16)} " +
                "${geometry.width}x${geometry.height} stride=${geometry.stride} hash guest=0x${job.hash.toString(16)} " +
                "mapped=0x${measured.toString(16)} " + if (measured == job.hash) "MATCH" else "MISMATCH",
        )
        if (measured != job.hash) return
        synchronized(sessionLock) {
            var s = session
            if (s == null) {
                s = Session(connect(), log) { line -> onInput?.invoke(line) }
                session = s
                s.start()
                s.setup()
            }
            try {
                s.show(region.fd, fileOffset, geometry.width, geometry.height, geometry.stride)
            } finally {
                onRelease?.invoke(job.id)
            }
        }
    }

    private fun connect(): Int {
        val socket = LocalSocket()
        socket.connect(LocalSocketAddress(socketPath.path, LocalSocketAddress.Namespace.FILESYSTEM))
        val fd = ParcelFileDescriptor.dup(socket.fileDescriptor).detachFd()
        socket.close()
        log("image: compositor socket fd=$fd")
        return fd
    }
}

private class Session(
    fd: Int,
    private val log: (String) -> Unit,
    input: (String) -> Unit,
) {
    private val client = WlClient(fd, log, input)
    private var compositor = -1
    private var shm = -1
    private var xdgBase = -1
    private var surface = -1
    private var xdgSurface = -1
    private var toplevel = -1

    fun start() = client.start()

    fun setup() {
        val globals = client.roundtrip()
        compositor = globals["wl_compositor"]?.id ?: error("no wl_compositor")
        shm = globals["wl_shm"]?.id ?: error("no wl_shm")
        xdgBase = globals["xdg_wm_base"]?.id ?: error("no xdg_wm_base")
        surface = client.newId()
        client.request(compositor, 0) { int(surface) }
        xdgSurface = client.newId()
        client.request(xdgBase, 2) { int(xdgSurface); int(surface) }
        toplevel = client.newId()
        client.request(xdgSurface, 1) { int(toplevel) }
        client.request(toplevel, 2) { string("debai-wl") }
        client.expectConfigure(xdgSurface = xdgSurface, xdgBase = xdgBase)
        client.request(surface, 6) {}
        client.awaitConfigure()
        log("image: surface=$surface xdg=$xdgSurface toplevel=$toplevel")
        val seat = globals["wl_seat"]
        if (seat != null) {
            val keyboard = client.newId()
            client.expectKeyboard(keyboard)
            client.request(seat.id, 1) { int(keyboard) }
            val pointer = client.newId()
            client.expectPointer(pointer)
            client.request(seat.id, 0) { int(pointer) }
        } else {
            log("image: no wl_seat, the window gets no input")
        }
    }

    fun show(ramFd: Int, offset: Long, width: Int, height: Int, stride: Int) {
        val pool = client.newId()
        val end = offset + stride.toLong() * height
        client.request(shm, 0, ramFd) { int(pool); fd(ramFd); int(end.toInt()) }
        val buffer = client.newId()
        client.request(pool, 0) {
            int(buffer)
            int(offset.toInt())
            int(width)
            int(height)
            int(stride)
            uint(1)
        }
        client.expectRelease(buffer)
        client.request(surface, 1) { int(buffer); int(0); int(0) }
        client.request(surface, 9) { int(0); int(0); int(stride); int(height) }
        client.request(surface, 6) {}
        client.awaitRelease()
        client.request(buffer, 0) {}
        client.request(pool, 1) {}
    }

    fun close() = client.close()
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
    private val input: (String) -> Unit,
) {
    private var nextId = 3
    private val events = LinkedBlockingQueue<WlEvent>()
    private var registryId = -1
    private var callbackId = -1
    private var xdgBaseId = -1
    private var xdgSurfaceId = -1
    private var bufferId = -1
    private var keyboardId = -1
    private var pointerId = -1

    fun newId() = nextId++

    fun start() {
        Thread({
            val buf = ByteBuffer.allocateDirect(64 * 1024).order(ByteOrder.LITTLE_ENDIAN)
            val fdTmp = IntArray(8)
            val fds = ArrayDeque<Int>()
            val args = Args(buf, fds)
            var len = 0
            var loggedFirst = false
            try {
                while (true) {
                    val n = Native.recv(fd, buf, len, fdTmp)
                    if (n <= 0) {
                        log("image: recv ended $n")
                        break
                    }
                    if (!loggedFirst) {
                        loggedFirst = true
                        log("image: first read $n bytes")
                    }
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

    private var loggedEvents = 0

    private fun dispatch(objectId: Int, opcode: Int, args: Args) {
        if (loggedEvents < 200) {
            loggedEvents++
            log("image: event obj=$objectId op=$opcode")
        }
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
                args.int()
                events.put(WlEvent.Callback(objectId))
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
            objectId == keyboardId && opcode == 0 -> {
                args.int()
                val keymapFd = args.fd()
                args.int()
                if (keymapFd >= 0) Native.close(keymapFd)
            }
            objectId == keyboardId && opcode == 3 -> {
                args.int()
                args.int()
                val key = args.int()
                val state = args.int()
                input("key $key ${if (state == 1) 1 else 0}")
            }
            objectId == pointerId && opcode == 0 -> {
                args.int()
                args.int()
                input("motion ${args.int()} ${args.int()}")
            }
            objectId == pointerId && opcode == 2 -> {
                args.int()
                input("motion ${args.int()} ${args.int()}")
            }
            objectId == pointerId && opcode == 3 -> {
                args.int()
                args.int()
                val button = args.int()
                val state = args.int()
                input("button $button ${if (state == 1) 1 else 0}")
            }
            objectId == pointerId && opcode == 4 -> {
                args.int()
                val axis = args.int()
                val value = args.int()
                input("axis $axis $value")
            }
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
        if (n != e.size) log("image: short send $n/${e.size}")
    }

    fun roundtrip(): Map<String, Global> {
        val globals = mutableMapOf<String, Global>()
        registryId = newId()
        request(1, 1) { int(registryId) }
        callbackId = newId()
        request(1, 0) { int(callbackId) }
        while (true) {
            when (val event = events.poll(5, TimeUnit.SECONDS) ?: error("registry roundtrip timed out")) {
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
            when (val event = events.poll(20, TimeUnit.SECONDS) ?: error("no configure in time")) {
                is WlEvent.Configure -> {
                    log("image: configure serial=${event.serial}")
                    request(xdgSurfaceId, 4) { int(event.serial) }
                    return
                }
                is WlEvent.Ping -> request(xdgBaseId, 3) { int(event.serial) }
                is WlEvent.Failure -> error(event.message)
                else -> {}
            }
        }
    }

    fun expectKeyboard(id: Int) {
        keyboardId = id
    }

    fun expectPointer(id: Int) {
        pointerId = id
    }

    fun expectRelease(buffer: Int) {
        bufferId = buffer
    }

    fun awaitRelease() {
        while (true) {
            val event = events.poll(2, TimeUnit.SECONDS) ?: error("no buffer release in time")
            when (event) {
                is WlEvent.Release -> if (event.id == bufferId) return
                is WlEvent.Failure -> error(event.message)
                else -> {}
            }
        }
    }

    fun close() {
        Native.close(fd)
    }
}
