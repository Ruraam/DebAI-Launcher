package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class UmlKernelTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun onlyExplicitMediaAndEnvironmentReachTheKernel() {
        val dir = folder.newFolder("probe")
        val disk = folder.newFile("disk")
        val native = folder.newFolder("lib")
        val normal = umlKernelCommand(native, dir, disk)
        assertEquals(setOf("PATH", "TMPDIR", "HOME"), normal.environment().keys)
        assertTrue("hostfs=${dir.absolutePath}/hostfs" in normal.command())
        assertTrue("ubd0=${disk.absolutePath}" in normal.command())
        assertTrue("con0=fd:0,fd:1" in normal.command())
        assertTrue(normal.command().none { it.startsWith("ubd1") })
        val media = folder.newFile("package")
        assertEquals(normal.command() + "ubd1r=${media.absolutePath}", umlKernelCommand(native, dir, disk, media).command())
    }

    @Test
    fun refusesRedirectedOrPopulatedHostDirectory() {
        val native = folder.newFolder("lib")
        val disk = folder.newFile("disk")
        val dir = folder.newFolder("probe")
        val other = folder.newFolder("other")
        val path = dir.resolve("hostfs").toPath()
        Files.createSymbolicLink(path, other.toPath())
        assertTrue(runCatching { umlKernelCommand(native, dir, disk) }.isFailure)
        Files.delete(path)
        Files.createDirectory(path)
        Files.createFile(path.resolve("existing"))
        assertTrue(runCatching { umlKernelCommand(native, dir, disk) }.isFailure)
        assertTrue(Files.exists(path.resolve("existing")))
    }
}
