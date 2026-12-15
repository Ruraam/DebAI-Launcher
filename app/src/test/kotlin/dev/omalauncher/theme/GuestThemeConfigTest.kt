package dev.omalauncher.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class GuestThemeConfigTest {
    @Test fun btopWrapperIsValidShellWithoutConfigFlag() {
        assertFalse(GuestThemeConfig.BTOP, " -c " in GuestThemeConfig.BTOP)
        val script = File(Files.createTempDirectory("btop").toFile(), "btop")
        script.writeText(GuestThemeConfig.BTOP)
        val check = ProcessBuilder("sh", "-n", script.absolutePath).redirectErrorStream(true).start()
        assertEquals(check.inputStream.readBytes().toString(Charsets.UTF_8), 0, check.waitFor())
    }

    @Test fun btopWrapperNarrowsThroughConfigHomeNotDashC() {
        val dir = Files.createTempDirectory("btop-home").toFile()
        val config = File(dir, ".config/btop/btop.conf")
        config.parentFile.mkdirs()
        config.writeText("color_theme = \"Default\"\nshown_boxes = \"cpu mem\"\npresets = \"cpu:0:default\"\n")
        val bin = File(dir, "fakebin")
        bin.mkdirs()
        val stty = File(bin, "stty")
        stty.writeText("#!/bin/sh\necho '24 50'\n")
        val btop = File(dir, "fake-btop")
        val record = File(dir, "record.txt")
        btop.writeText("#!/bin/sh\n{ echo \"args=\$*\"; echo \"xdg=\$XDG_CONFIG_HOME\"; } > \"$record\"\n")
        listOf(stty, btop).forEach { it.setExecutable(true) }
        val wrapper = File(dir, "btop")
        wrapper.writeText(GuestThemeConfig.BTOP)
        val run =
            ProcessBuilder("sh", wrapper.absolutePath)
                .directory(dir)
                .environment()
                .apply {
                    put("HOME", dir.absolutePath)
                    put("PATH", bin.absolutePath + ":" + get("PATH"))
                    put("OMALAUNCHER_BTOP_BIN", btop.absolutePath)
                    remove("XDG_CONFIG_HOME")
                }
        val process = run.redirectErrorStream(true).start()
        assertEquals(process.inputStream.readBytes().toString(Charsets.UTF_8), 0, process.waitFor())
        val recorded = record.readText()
        assertTrue(recorded, recorded.startsWith("args=\n"))
        assertTrue(recorded, "omalauncher-btop-narrow" in recorded)
        val narrow = File("/tmp/omalauncher-btop-narrow/btop/btop.conf").readText()
        assertTrue(narrow, "shown_boxes = \"proc\"" in narrow)
        assertTrue(narrow, "presets = \"proc:0:default\"" in narrow)
        assertTrue(narrow, "color_theme = \"Default\"" in narrow)
        assertFalse(narrow, "\"cpu mem\"" in narrow)
    }
}
