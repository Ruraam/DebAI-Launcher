package dev.omalauncher.direct

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SlotGeometryTest {
    private fun flags(width: Int, height: Int) = (width.toLong() and 0xffff) or ((height.toLong() and 0xffff) shl 16)

    @Test
    fun widthHeightAndStrideComeOutOfFlagsAndSize() {
        assertEquals(SlotGeometry(700, 457, 2800), slotGeometry(flags(700, 457), 2800L * 457))
    }

    @Test
    fun aStrideWiderThanWidthIsKept() {
        assertEquals(SlotGeometry(700, 10, 2816), slotGeometry(flags(700, 10), 2816L * 10))
    }

    @Test
    fun noGeometryIsRefused() {
        assertNull(slotGeometry(0, 4096))
        assertNull(slotGeometry(flags(0, 457), 4096))
        assertNull(slotGeometry(flags(700, 0), 4096))
    }

    @Test
    fun aSizeThatIsNotWholeRowsIsRefused() {
        assertNull(slotGeometry(flags(700, 457), 1000))
        assertNull(slotGeometry(flags(700, 457), 0))
    }

    @Test
    fun aStrideNarrowerThanWidthIsRefused() {
        assertNull(slotGeometry(flags(700, 10), 10L * 2048))
        assertNull(slotGeometry(flags(700, 10), 10L * 2798))
    }
}
