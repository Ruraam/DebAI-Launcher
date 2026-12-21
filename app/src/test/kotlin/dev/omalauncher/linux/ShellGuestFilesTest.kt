package dev.omalauncher.linux

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ShellGuestFilesTest {
    @get:Rule val folder = TemporaryFolder()

    private class FakeCommands(
        private val answer: (String) -> ShellResult = { ShellResult("", "", 0) },
    ) : LinuxCommands {
        val scripts = mutableListOf<String>()
        override val id = LinuxEngineId.UML

        override suspend fun run(
            command: String,
            timeoutSeconds: Int,
            env: Map<String, String>,
            cwd: String?,
            stdin: String?,
            line: ((String) -> Unit)?,
        ): ShellResult {
            scripts += command
            return answer(command)
        }
    }

    private fun files(commands: LinuxCommands) = ShellGuestFiles(commands, folder.newFolder())

    @Test
    fun pathsNormalizeLikeTheGuest() {
        val shell = files(FakeCommands())
        assertEquals("/a/b", shell.normalize("/a/./x/../b"))
        assertEquals("/", shell.normalize(".."))
        assertEquals("/a", shell.parent("/a/b"))
        assertNull(shell.parent("/"))
    }

    @Test
    fun listingDecodesNamesAndMetadata() =
        runBlocking {
            val fake =
                FakeCommands { script ->
                    when {
                        "realpath" in script -> ShellResult("/root\n", "", 0)
                        "for p in" in script ->
                            ShellResult(
                                listOf(
                                    listOf("d", "0", "4096", "1700000000", "3", encoded("sub dir")),
                                    listOf("f", "0", "12", "1700000001", "-", encoded("a.txt")),
                                ).joinToString("") { it.joinToString("\t") + "\n" },
                                "",
                                0,
                            )
                        else -> ShellResult("", "", 0)
                    }
                }
            val entries = files(fake).list("/root", showHidden = true)
            assertEquals(listOf("sub dir", "a.txt"), entries.map { it.name })
            assertEquals("/root/sub dir", entries[0].path)
            assertTrue(entries[0].isDir)
            assertEquals(3, entries[0].children ?: -1)
            assertEquals(12L, entries[1].size)
            assertEquals(1700000001000, entries[1].modified)
        }

    @Test
    fun readsManyFilesInOneCommand() =
        runBlocking {
            val fake =
                FakeCommands { script ->
                    if ("@@" in script) {
                        ShellResult("@@0@@\n" + Base64.getEncoder().encodeToString("un".toByteArray()) + "\n@@2@@\n" + Base64.getEncoder().encodeToString("trois".toByteArray()) + "\n", "", 0)
                    } else {
                        ShellResult("", "", 0)
                    }
                }
            val got = files(fake).readAll(listOf("/a", "/b", "/c"), 1024)
            assertEquals(mapOf("/a" to "un", "/c" to "trois"), got.mapValues { String(it.value) })
            assertEquals(1, fake.scripts.size)
        }

    @Test
    fun writesBytesInChunksThroughBase64() =
        runBlocking {
            val fake = FakeCommands()
            val data = ByteArray(600 * 1024) { (it % 251).toByte() }
            files(fake).writeBytes("/root/blob", data)
            val decoded = ByteArrayOutputStream()
            for (script in fake.scripts.filter { "base64 -d" in it }) {
                val chunk = Regex("printf %s '([^']*)'").find(script)!!.groupValues[1]
                decoded.write(Base64.getDecoder().decode(chunk))
            }
            assertArrayEquals(data, decoded.toByteArray())
            assertEquals(2, fake.scripts.count { "base64 -d" in it })
        }

    @Test(expected = IOException::class)
    fun mkdirFailureCarriesTheGuestMessage() {
        runBlocking {
            files(FakeCommands { ShellResult("", "mkdir: cannot create directory", 1) }).mkdir("/root", "x")
        }
    }

    @Test(expected = IOException::class)
    fun listingFailureCarriesTheGuestMessage() {
        runBlocking {
            val fake =
                FakeCommands {
                    if ("realpath" in it) ShellResult("/root\n", "", 0) else ShellResult("", "guest is stopping", 1)
                }
            files(fake).list("/root", showHidden = true)
        }
    }

    @Test
    fun checksManyDirectoriesInOneCommand() =
        runBlocking {
            val fake = FakeCommands { if ("/a" in it) ShellResult("/a\n/c\n", "", 0) else ShellResult("", "", 0) }
            val got = files(fake).existingDirs(listOf("/a", "/b", "/c"))
            assertEquals(setOf("/a", "/c"), got)
            assertEquals(1, fake.scripts.size)
        }

    private fun encoded(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())
}
