package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class SystemUpdatesTest {
    private fun fakeBin(dir: File): File {
        val bin = File(dir, "bin").apply { mkdirs() }
        fun write(
            name: String,
            body: String,
        ) =
            File(bin, name).apply {
                writeText(body)
                setExecutable(true)
            }
        write(
            "apt-get",
            "#!/bin/sh\nexit 0\n",
        )
        write(
            "apt",
            """
            #!/bin/sh
            echo 'Listing...'
            [ -e "$dir/apt-update" ] && echo 'bash/stable 5.2.37-2+b10 arm64 [upgradable from: 5.2.37-2+b9]'
            """.trimIndent() + "\n",
        )
        write(
            "dbp",
            """
            #!/bin/sh
            case "${'$'}*" in
              -l)
                if [ -e "$dir/debup-clean" ]; then
                  printf 'debup                    Ruraam/debup                        active\n'
                  printf 'termscp                  veeso/termscp                       active\n'
                else
                  printf '=debup = =Ruraam/debup = =active=\n'
                  printf '=termscp = =veeso/termscp = =active=\n'
                fi
                ;;
              "-d -u")
                esc=$(printf '\033')
                if [ -e "$dir/debup-clean" ]; then
                  printf 'Package information\n'
                  printf 'debup \033[0;36m4.2.2\033[0m (\033[0;90mRuraam/debup\033[0m)\n'
                  printf 'Latest version: 4.2.2\n'
                  printf 'Already up to date.\n'
                  printf 'Package information\n'
                  printf 'termscp \033[0;36m1.2.3-1\033[0m (\033[0;90mveeso/termscp\033[0m)\n'
                  if [ -e "$dir/debup-update" ]; then
                    printf 'Latest version: 1.2.4\n'
                  elif [ -e "$dir/debup-incomplete" ]; then
                    printf 'curl: (22) The requested URL returned error: 404\n'
                  else
                    printf 'Latest version: 1.2.3\n'
                    printf 'Already up to date.\n'
                  fi
                else
                printf '=\033[0;34m::=\033[0m =\033[1mUpgrading APT packages...\033[0m\n'
                printf '=\033[1;33m[Dry-run] Would run: apt dist-upgrade=\033[0m\n'
                printf '=\033[1;33mPackage information=\033[0m\n'
                printf '=debup =\033[0;36m4.2.2\033[0m= =\033[0;90m(Ruraam/debup)\033[0m=\n'
                printf '=\033[0;32mLatest version: 4.2.2=\033[0m\n'
                printf '=\033[0;32mAlready up to date.=\033[0m\n'
                if [ -e "$dir/debup-update" ]; then
                  printf '=\033[1;33mPackage information=\033[0m\n'
                  printf '=termscp =\033[0;36m1.2.3-1\033[0m= =\033[0;90m(veeso/termscp)\033[0m=\n'
                  printf '=\033[0;32mLatest version: 1.2.4=\033[0m\n'
                elif [ -e "$dir/debup-incomplete" ]; then
                  printf 'curl: (22) The requested URL returned error: 404\n'
                else
                  printf '=\033[1;33mPackage information=\033[0m\n'
                  printf '=termscp =\033[0;36m1.2.3-1\033[0m= =\033[0;90m(veeso/termscp)\033[0m=\n'
                  printf '=\033[0;32mLatest version: 1.2.3=\033[0m\n'
                  printf '=\033[0;32mAlready up to date.=\033[0m\n'
                fi
                fi
                ;;
            esac
            """.trimIndent() + "\n",
        )
        return bin
    }

    private fun runScript(
        dir: File,
        bin: File,
        mode: String?,
    ): Pair<Int, String> {
        val cmd = mutableListOf("sh", File("src/main/assets/debup-updates.sh").absolutePath)
        if (mode != null) cmd.add(mode)
        val process = ProcessBuilder(cmd).redirectErrorStream(true)
        process.environment()["PATH"] = "${bin.path}:/usr/bin:/bin"
        process.environment()["HOME"] = dir.absolutePath
        val started = process.start()
        val out = started.inputStream.bufferedReader().use { it.readText() }
        return started.waitFor() to out
    }

    @Test fun scriptReportsNothingWhenBothSourcesAreCurrent() {
        val dir = createTempDirectory("updates").toFile()
        try {
            val bin = fakeBin(dir)
            val (code, out) = runScript(dir, bin, null)
            assertEquals(0, code)
            assertEquals("", out.trim())
            val (drawerCode, drawer) = runScript(dir, bin, "--drawer")
            assertEquals(0, drawerCode)
            assertTrue(drawer, drawer.startsWith("__NONE__|"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun scriptReportsAptAndDebupUpdatesSeparately() {
        val dir = createTempDirectory("updates").toFile()
        try {
            val bin = fakeBin(dir)
            File(dir, "apt-update").writeText("")
            File(dir, "debup-update").writeText("")
            val (code, out) = runScript(dir, bin, null)
            assertEquals(0, code)
            assertTrue(out, "APT\tbash\t5.2.37-2+b9\t5.2.37-2+b10" in out)
            assertTrue(out, "DEBUP\ttermscp\t1.2.3-1\t1.2.4\tveeso/termscp" in out)
            val (drawerCode, drawer) = runScript(dir, bin, "--drawer")
            assertEquals(0, drawerCode)
            assertTrue(drawer, drawer.startsWith("__OK__|Mises à jour disponibles (APT : 1 · Debup/GitHub : 1) :"))
            assertTrue(drawer, "termscp 1.2.3-1 → 1.2.4 (veeso/termscp)" in drawer)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun scriptReadsCleanDebupOutput() {
        val dir = createTempDirectory("updates").toFile()
        try {
            val bin = fakeBin(dir)
            File(dir, "debup-clean").writeText("")
            File(dir, "apt-update").writeText("")
            File(dir, "debup-update").writeText("")
            val (code, out) = runScript(dir, bin, null)
            assertEquals(0, code)
            assertTrue(out, "APT\tbash\t5.2.37-2+b9\t5.2.37-2+b10" in out)
            assertTrue(out, "DEBUP\ttermscp\t1.2.3-1\t1.2.4\tveeso/termscp" in out)
            val (drawerCode, drawer) = runScript(dir, bin, "--drawer")
            assertEquals(0, drawerCode)
            assertTrue(drawer, drawer.startsWith("__OK__|Mises à jour disponibles (APT : 1 · Debup/GitHub : 1) :"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun scriptFailsWhenDebupVerificationIsIncomplete() {
        val dir = createTempDirectory("updates").toFile()
        try {
            val bin = fakeBin(dir)
            File(dir, "debup-incomplete").writeText("")
            val (code, out) = runScript(dir, bin, null)
            assertEquals(1, code)
            assertTrue(out, "ERROR\tdebup\t" in out)
            val (drawerCode, drawer) = runScript(dir, bin, "--drawer")
            assertEquals(1, drawerCode)
            assertTrue(drawer, drawer.startsWith("__ERR__|"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
