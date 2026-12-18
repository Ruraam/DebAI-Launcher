package dev.omalauncher.linux

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class UmlGrowthTest {
    @get:Rule val folder = TemporaryFolder()

    private fun disk(): UmlDisk {
        val disk = UmlDisk(folder.root) { _, _, _ -> }
        val bytes = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(1028, 4).putShort(1080, 0xef53.toShort()).putShort(1082, 1).putInt(1120, 64)
        folder.newFile("debian13.ext4").writeBytes(bytes.array())
        return disk
    }

    @Test
    fun onlyVerifiedGrowthPublishesAndRetainsOriginal() {
        val disk = disk()
        val before = disk.target.readBytes()
        assertTrue(folder.root.usableSpace > 3 * GIB)
        val backup = disk.grow(2, {}) { original, copy ->
            assertEquals(2 * GIB, copy.length())
            assertArrayEquals(before, original.readBytes())
            assertTrue(runCatching { disk.exclusive {} }.isFailure)
            RandomAccessFile(copy, "rw").use {
                it.seek(1028)
                it.writeInt(Integer.reverseBytes(2097152))
            }
        }
        assertArrayEquals(before, backup.readBytes())
        assertEquals(2 * GIB, disk.target.length())
        assertTrue(validateUmlDisk(disk.target).clean)
    }

    @Test
    fun failureOrInterruptionCannotReplaceGuest() {
        val disk = disk()
        val before = disk.target.readBytes()
        for (size in listOf(0, 1, 2, 17)) {
            assertTrue(runCatching { disk.grow(size, {}) { _, _ -> } }.isFailure)
            assertArrayEquals(before, disk.target.readBytes())
        }
        val stage = folder.newFile("debian13.growing").apply { writeText("interrupted") }
        assertTrue(runCatching { disk.grow(2, {}) { _, _ -> } }.isFailure)
        assertEquals("interrupted", stage.readText())
        assertArrayEquals(before, disk.target.readBytes())
    }

    @Test
    fun maintenanceNeverMountsOriginalWritable() {
        val source = folder.newFile("source")
        val copy = File(folder.root, "copy")
        val args = umlKernelCommand(folder.root, folder.root, source, growthCopy = copy).command()
        assertTrue("ubd0r=${source.absolutePath}" in args && "ubd1=${copy.absolutePath}" in args)
        assertTrue("ro" in args && "rootflags=noload" in args)
        assertFalse("rw" in args)
        assertTrue(runCatching { umlKernelCommand(folder.root, folder.root, source, growthCopy = source) }.isFailure)
    }

    @Test
    fun failedPreparationOnlyTouchesPrivateCopy() {
        val disk = disk()
        val before = disk.target.readBytes()
        var prepared = false
        val error = runCatching {
            disk.grow(2, {}, prepare = { working ->
                assertFalse(working == disk.target)
                assertTrue(runCatching { disk.exclusive {} }.isFailure)
                working.writeText("interrupted apt")
                prepared = true
                error("APT failed")
            }) { _, _ -> error("resize called") }
        }.exceptionOrNull()
        assertTrue(prepared)
        assertEquals("APT failed", error?.message)
        assertArrayEquals(before, disk.target.readBytes())
        assertFalse(File(folder.root, "debian13.growing").exists())
    }

    @Test
    fun probeProtectsBlockDeviceAndMount() {
        val source = folder.newFile()
        val args = umlKernelCommand(folder.root, folder.root, source, rootReadOnly = true).command()
        assertTrue("ubd0r=${source.absolutePath}" in args && "ro" in args && "rootflags=noload" in args)
        assertFalse("ubd0=${source.absolutePath}" in args)
    }
}
