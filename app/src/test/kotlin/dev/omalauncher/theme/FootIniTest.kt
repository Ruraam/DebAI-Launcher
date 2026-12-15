package dev.omalauncher.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FootIniTest {
    private val omarchy =
        """
        [colors-dark]
        foreground=a9b1d6
        background=1a1b26
        blur=yes
        selection-foreground=1a1b26
        selection-background=7aa2f7

        cursor=1a1b26 c0caf5

        regular0=1a1b26
        """.trimIndent() + "\n"

    @Test fun darkSectionBecomesColors() {
        val out = footIniDebian(omarchy)
        assertTrue(out.startsWith("[colors]\nforeground=a9b1d6\n"))
        assertFalse("colors-dark" in out)
        assertFalse("blur=" in out)
        assertFalse("\ncursor=" in out)
    }

    @Test fun cursorPairMovesToCursorSectionSwapped() {
        val out = footIniDebian(omarchy)
        assertTrue(out.endsWith("\n[cursor]\ncolor=c0caf5 1a1b26\n"))
    }

    @Test fun lightSectionBecomesColorsAndAlphaStays() {
        val out = footIniDebian("[colors-light]\nbackground=ffffff\nalpha=0.9\n")
        assertEquals("[colors]\nbackground=ffffff\nalpha=0.9\n", out)
    }

    @Test fun leavesOtherSectionsAlone() {
        val input = "[main]\nterm=xterm-256color\n[cursor]\nstyle=block\n"
        assertEquals(input, footIniDebian(input))
    }
}
