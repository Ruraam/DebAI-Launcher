package dev.omalauncher.direct

import dev.omalauncher.linux.UmlBootMode
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class S1PolicyTest {
    @Test
    fun theBenchDefaultsToSystemdAndNeverInstallsTheDebianAsset() {
        assertEquals(UmlBootMode.Systemd, defaultBootMode("s1"))
        assertEquals(UmlBootMode.Shell, defaultBootMode("direct"))
        assertEquals(UmlBootMode.Shell, defaultBootMode("foss"))
        assertFalse(provisionsFromAsset("s1"))
        assertTrue(provisionsFromAsset("direct"))
    }

    @Test
    fun theBenchKeepsItsOwnDiskDirectory() {
        val base = Files.createTempDirectory("s1-policy").toFile()
        try {
            assertTrue(diskDirectory(base, "s1").path.endsWith("s1/uml"))
            assertTrue(diskDirectory(base, "direct").path.endsWith("direct/uml"))
        } finally {
            base.deleteRecursively()
        }
    }
}
