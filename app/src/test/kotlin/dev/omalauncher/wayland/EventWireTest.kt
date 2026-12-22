package dev.omalauncher.wayland

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class EventWireTest {
    private fun args(event: Event, fds: List<Int> = emptyList()): Args {
        val buf = ByteBuffer.allocateDirect(event.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(event.bytes, 0, event.size)
        buf.position(0)
        return Args(buf, ArrayDeque(fds)).also { it.reset(8, event.size) }
    }

    @Test
    fun registryBindCarriesEveryArgument() {
        val event = Event(3, 0)
        event.int(7)
        event.string("xdg_wm_base")
        event.int(1)
        event.int(42)
        val args = args(event)
        assertEquals(7, args.uint())
        assertEquals("xdg_wm_base", args.string())
        assertEquals(1, args.uint())
        assertEquals(42, args.newId())
    }

    @Test
    fun createPoolCarriesTheFdArgumentAndSize() {
        val event = Event(6, 0)
        event.int(9)
        event.fd(11)
        event.int(65536)
        val args = args(event, listOf(11))
        assertEquals(9, args.newId())
        assertEquals(11, args.fd())
        assertEquals(65536, args.int())
    }
}
