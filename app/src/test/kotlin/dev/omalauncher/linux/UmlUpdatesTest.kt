package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UmlUpdatesTest {
    private val complete = """
        {"schema":1,"command":"updates",
         "apt":[{"name":"bash","installed_version":"1","available_version":"2"}],
         "github":[{"name":"tool","installed_version":"3","available_version":"4","repo":"one/tool"}],
         "errors":{"apt":null,"github":null},"complete":true}
    """.trimIndent()

    @Test
    fun cachesAreIndependentAndKeepTheExistingProotPath() {
        assertEquals("updates.json", SystemUpdates.cacheName(LinuxEngineId.PROOT))
        assertNotEquals(SystemUpdates.cacheName(LinuxEngineId.PROOT), SystemUpdates.cacheName(LinuxEngineId.UML))
    }

    @Test
    fun bothSourcesRetainTheirOwnVersions() {
        val updates = DebupJson.parseUpdates(ShellResult(complete, "", 0), 123)
        assertTrue(updates.complete)
        assertEquals(listOf(LinuxUpdate("bash", "1", "2", null)), updates.apt)
        assertEquals(listOf(LinuxUpdate("tool", "3", "4", "one/tool")), updates.debup)
        assertEquals(123L, updates.checkedAt)
    }

    @Test
    fun partialCheckKeepsTheSuccessfulSource() {
        val partial = complete.replace("\"apt\":null", "\"apt\":\"offline\"").replace("true", "false")
        val updates = DebupJson.parseUpdates(ShellResult(partial, "", 1), 123)
        assertFalse(updates.complete)
        assertEquals("offline", updates.aptError)
        assertEquals(null, updates.debupError)
        assertEquals("tool", updates.debup.single().name)
    }

    @Test
    fun timeoutBadJsonAndInvalidEnvelopesCannotReportSuccess() {
        for (result in listOf(
            ShellResult("", "timeout", 124),
            ShellResult(complete, "", 127),
            ShellResult("{}", "", 0),
            ShellResult(complete.dropLast(5), "", 0),
            ShellResult(complete.replace("true", "false"), "", 0),
            ShellResult(complete.replace("available_version", "other"), "", 0),
        )) {
            val updates = DebupJson.parseUpdates(result, 0)
            assertFalse(updates.complete)
            assertTrue(updates.aptError != null && updates.debupError != null)
        }
    }
}
