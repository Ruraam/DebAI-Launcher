package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UmlAgentsTest {
    private fun syntax(script: String) {
        val process = ProcessBuilder("bash", "-n", "-c", script).inheritIO().start()
        assertEquals(script, 0, process.waitFor())
    }

    @Test fun allRecipesUseGuestPathsAndParseAsBash() {
        val inventory = umlAgentInventory()
        syntax(inventory)
        for (agent in AGENTS) {
            assertTrue("echo ${agent.bin};" in inventory)
            for (update in listOf(false, true)) {
                val script = umlAgentScript(agent, update)
                syntax(script)
                assertFalse(script.contains("/data/user/"))
                assertFalse(script.contains("danger-full-access"))
                assertTrue(script.contains("df -Pk /root"))
                if (agent.own == null) {
                    assertTrue(script.contains(shellQuote(agent.pkg)))
                    assertEquals(agent.node, script.contains("node@lts"))
                }
            }
        }
    }

    @Test fun installedToolSkipsNetworkAndChanges() {
        val script = umlAgentScript(AGENTS.single { it.bin == "codex" })
        val probe = """
            mise() { [ "$1" = which ]; }
            codex() { :; }
            df() { exit 1; }
            curl() { exit 1; }
            $script
        """.trimIndent()
        assertEquals(0, ProcessBuilder("bash", "-c", probe).inheritIO().start().waitFor())
    }
}
