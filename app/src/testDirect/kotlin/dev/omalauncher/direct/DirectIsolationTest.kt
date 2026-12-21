package dev.omalauncher.direct

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DirectIsolationTest {
    private val forbidden =
        listOf(
            "dev.omalauncher.Runtime",
            "Proot(",
            "WaylandServer",
            "WidgetEngine",
            "ThemeStore",
            "VoiceSession",
            "StyleStore",
            "AndroidAppCatalog",
            "TerminalWindows",
            "LinuxService",
            "uml-probe",
        )

    @Test
    fun directSourcesStayOutOfTheLauncher() {
        val root = File("src/direct/kotlin")
        assertTrue("$root is missing", root.isDirectory)
        val hits =
            root.walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
                file.readLines().withIndex().flatMap { (index, line) ->
                    forbidden.filter { it in line }.map { token -> "${file.path}:${index + 1}: $token" }
                }
            }.toList()
        assertTrue("the direct entry point reaches the launcher:\n" + hits.joinToString("\n"), hits.isEmpty())
    }

    @Test
    fun theStartupJournalNamesWhatIsNotInitialised() {
        val runtime = File("src/direct/kotlin/dev/omalauncher/direct/DirectRuntime.kt").readText()
        assertTrue(runtime.contains("components=uml,disk,dns,terminal,foreground-service"))
        assertTrue(runtime.contains("launcher=false widgets=false voice=false themes=false wayland=false proot=false"))
    }
}
