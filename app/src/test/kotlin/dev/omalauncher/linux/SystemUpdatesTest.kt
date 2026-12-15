package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class SystemUpdatesTest {
    @Test fun parsesAnUpgradableLine() {
        assertEquals(
            "bash 5.2.37-2+b9 → 5.2.37-2+b10",
            SystemUpdates.parseUpgradableLine("bash/stable 5.2.37-2+b10 arm64 [upgradable from: 5.2.37-2+b9]"),
        )
        assertNull(SystemUpdates.parseUpgradableLine("Listing..."))
        assertNull(SystemUpdates.parseUpgradableLine("bash/stable 5.2.37-2+b10 arm64"))
    }

    @Test fun checkScriptListsUpgradableAndMarksAptFailure() {
        val dir = createTempDirectory("updates").toFile()
        val bin = File(dir, "bin").apply { mkdirs() }
        File(bin, "apt").apply {
            writeText(
                """
                #!/bin/sh
                echo 'Listing...'
                echo 'bash/stable 5.2.37-2+b10 arm64 [upgradable from: 5.2.37-2+b9]'
                """.trimIndent(),
            )
            setExecutable(true)
        }
        File(bin, "apt-get").apply {
            writeText("#!/bin/sh\n[ -e \"$dir/fail\" ] && exit 1\nexit 0\n")
            setExecutable(true)
        }
        fun check(): String {
            val process = ProcessBuilder("sh", "-c", SystemUpdates.CHECK_SCRIPT).redirectErrorStream(true)
            process.environment()["PATH"] = "${bin.path}:/usr/bin:/bin"
            return process.start().inputStream.bufferedReader().use { it.readText() }
        }

        val ok = check()
        assertTrue(ok.startsWith("#apt\nListing...\nbash/stable"))
        assertTrue("#mise" in ok)

        File(dir, "fail").writeText("")
        val failed = check()
        assertTrue(failed.startsWith("#apt-error\n#apt\n"))

        dir.deleteRecursively()
    }
}
