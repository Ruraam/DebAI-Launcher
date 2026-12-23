package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UmlBootModeTest {
    @Test
    fun namesRoundTripWithASafeDefault() {
        assertEquals(UmlBootMode.Shell, UmlBootMode.fromName(null))
        assertEquals(UmlBootMode.Shell, UmlBootMode.fromName("nonsense"))
        for (mode in UmlBootMode.entries) assertEquals(mode, UmlBootMode.fromName(mode.name))
    }

    @Test
    fun theQualifiedShellScriptDoesNotChange() {
        val script = umlGuestInitScript("UML_STAGE_INIT_OK")
        assertTrue(script.contains("/usr/lib/debai/uml-init"))
        assertTrue(script.contains("dpkg -i"))
        assertFalse(script.contains("exec /usr/lib/systemd/systemd"))
        assertEquals(script, umlGuestInitScript("UML_STAGE_INIT_OK", UmlBootMode.Shell))
    }

    @Test
    fun systemdMountsFirstAndThenReplacesTheShell() {
        val script = umlGuestInitScript("UML_STAGE_INIT_OK", UmlBootMode.Systemd)
        val mount = script.indexOf("mount -t proc proc /proc")
        val exec = script.indexOf("exec /usr/lib/systemd/systemd")
        assertTrue("the file systems are mounted first", mount >= 0)
        assertTrue("systemd replaces the shell after the mounts", exec > mount)
        assertTrue(script.contains("echo UML_STAGE_INIT_OK"))
        assertFalse("no Debian init package in the Arch profile", script.contains("dpkg -i"))
        assertFalse(script.contains("debai-uml-init"))
    }
}
