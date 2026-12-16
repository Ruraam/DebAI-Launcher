package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LinuxEngineTest {
    private class TestEngine : LinuxEngine {
        override val id = LinuxEngineId.PROOT
        override val capabilities = EngineCapabilities(true, false, false, WaylandTransport.SOCKET_FD, null, true, false)
        override val filesDir: File get() = error("no host storage")
        override val rootfsDir: File get() = error("no rootfs mapping")
        var kept = false
        override fun process(script: String, keepChildren: Boolean): ProcessBuilder {
            kept = keepChildren
            return ProcessBuilder("/bin/sh", "-c", script).redirectErrorStream(true)
        }
        override fun prepare() = Unit
        override fun ptyCommand(script: String) = error("no PTY")
        override fun guestFile(guestPath: String) = null
        override fun guestPath(host: File) = null
        override fun hostFile(guestPath: String) = error("no host mapping")
        override fun readGuestText(guestPath: String) = error("no guest mapping")
        override fun terminate(process: Process) = error("unexpected termination")
        override fun stop() = Unit
        override fun killAll() = Unit
    }

    @Test
    fun commandsUseTheEngineWithoutReadingTheHostFilesystem() {
        val engine = TestEngine()
        val output = mutableListOf<String>()
        assertEquals(7, engine.run("echo stdout; echo stderr >&2; exit 7", true) { output.add(it) })
        assertEquals(listOf("stdout", "stderr"), output)
        assertTrue(engine.kept)
        val (ok, tail) = engine.runJob("echo done")
        assertTrue(ok)
        assertFalse(engine.kept)
        assertEquals(listOf("done"), tail.toList())
    }
}
