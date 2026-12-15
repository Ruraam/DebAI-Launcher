package dev.omalauncher.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DebianLogoTest {
    private fun paths(svg: String) =
        Regex("""<path[^>]*\sd="([^"]+)"""").findAll(svg).map { it.groupValues[1].replace(Regex("\\s+"), " ").trim() }.toList()

    private fun viewBox(svg: String) = Regex("""viewBox="([^"]+)"""").findFirst(svg)!!.groupValues[1]

    @Test fun cleanedSwirlKeepsTheOfficialPathsVerbatim() {
        val raw = File("src/main/assets/licenses/debian-openlogo-nd.svg").readText()
        val cleaned = File("src/main/assets/debian-swirl.svg").readText()
        assertEquals(viewBox(raw), viewBox(cleaned))
        assertEquals(paths(raw), paths(cleaned))
        assertTrue(paths(cleaned).isNotEmpty())
        assertFalse(cleaned, "Adobe" in cleaned)
        assertFalse(cleaned, "ns_ai" in cleaned)
        assertFalse(cleaned, "metadata" in cleaned.lowercase())
    }
}
