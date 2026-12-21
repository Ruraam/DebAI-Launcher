package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DefaultAppsTest {
    private fun entry(omaterminal: Boolean) = defaultApps(File("applications"), omaterminal).firstOrNull { it.file.name == "omaterminal.desktop" }

    @Test
    fun omaterminalIsListedBesideTerminal() {
        val lines = String(entry(omaterminal = true)!!.content()).lines()
        assertTrue("Exec=$OMATERMINAL_COMMAND" in lines)
        assertTrue("Terminal=false" in lines)
        assertTrue(File("src/main/assets/icons/omaterminal.png").isFile)
        assertTrue(defaultApps(File("applications"), omaterminal = true).any { it.file.name == "foot.desktop" })
    }

    @Test
    fun aBuildWithoutTheTerminalLibraryHasNoOmaterminalEntry() {
        assertEquals(null, entry(omaterminal = false))
    }

    private fun app(id: String, name: String = id) = LinuxApp(name, id, terminal = true, id = id, wmClass = null, icon = id)

    @Test
    fun curationKeepsInternalAppsAndHidesRawTerminals() {
        val curated = curatedApps(listOf(app("foot", "Foot"), app("footclient", "Foot Client"), app("foot-server", "Foot Server"), app("nvim", "Neovim"), app("btop")), omaterminal = true)
        assertEquals(listOf("btop", "Editor", "Files", "omaterminal", "Terminal", "Voice"), curated.map { it.name })
        assertEquals("foot", curated.single { it.name == "Terminal" }.exec)
        assertEquals("omarchy-edit", curated.single { it.name == "Editor" }.exec)
    }

    @Test
    fun externalAppsStayOnlyWhenTheGuestHasThem() {
        val curated = curatedApps(listOf(app("foot")), omaterminal = false)
        assertTrue(curated.none { it.id == "btop" || it.id == "cliamp" || it.id == "omaterminal" })
        assertTrue(curated.any { it.id == "foot" })
    }
}
