package dev.omalauncher.linux

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LinuxAppsShellTest {
    private class FakeFs(
        private val entries: Map<String, List<GuestEntry>>,
        private val texts: Map<String, String>,
        private val present: Set<String>,
    ) : GuestFiles {
        override fun normalize(path: String): String {
            val out = ArrayDeque<String>()
            for (part in path.split('/')) {
                when (part) {
                    "", "." -> {}
                    ".." -> out.removeLastOrNull()
                    else -> out.addLast(part)
                }
            }
            return "/" + out.joinToString("/")
        }

        override fun parent(path: String): String? = if (normalize(path) == "/") null else normalize("$path/..")

        override suspend fun resolve(path: String): String = normalize(path)

        override suspend fun isDir(path: String): Boolean = path in entries

        override suspend fun isFile(path: String): Boolean = path in present

        override suspend fun length(path: String): Long = texts[path]?.length?.toLong() ?: 0

        override suspend fun list(
            dir: String,
            showHidden: Boolean,
        ): List<GuestEntry> = entries[dir].orEmpty()

        override suspend fun mkdir(
            dir: String,
            name: String,
        ): String = error("mkdir")

        override suspend fun createFile(
            dir: String,
            name: String,
        ): String = error("create")

        override suspend fun rename(
            path: String,
            name: String,
        ): String = error("rename")

        override suspend fun delete(path: String) = error("delete")

        override suspend fun paste(
            paths: List<String>,
            dir: String,
            move: Boolean,
        ) = error("paste")

        override suspend fun freeName(
            dir: String,
            name: String,
        ): String = name

        override suspend fun localFile(path: String): File = error("local")

        override suspend fun readBytes(
            path: String,
            limit: Long,
        ): ByteArray = texts[path]?.toByteArray() ?: throw IOException("missing $path")

        override suspend fun readAll(
            paths: List<String>,
            limit: Long,
        ): Map<String, ByteArray> = paths.mapNotNull { p -> texts[p]?.toByteArray()?.let { p to it } }.toMap()

        override suspend fun writeBytes(
            path: String,
            bytes: ByteArray,
        ) = error("write")

        override suspend fun upload(
            path: String,
            source: File,
        ) = error("upload")

        override suspend fun download(
            path: String,
            dest: File,
        ) = error("download")

        override suspend fun existing(paths: List<String>): Set<String> = paths.filterTo(HashSet()) { it in present }

        override suspend fun existingDirs(paths: List<String>): Set<String> = paths.filterTo(HashSet()) { it in entries }
    }

    private fun entry(dir: String, name: String) = GuestEntry(name, "$dir/$name", isDir = false, isLink = false, size = 1, modified = 0, children = null)

    private val userDir = "/root/.local/share/applications"

    private val systemDir = "/usr/share/applications"

    @Test
    fun theUserEntryWinsByFileNameAndCliAppsComeFromExistingPrograms() =
        runBlocking {
            val terminalIcon = "/root/.local/share/icons/hicolor/256x256/apps/omalauncher-cli.png"
            val fs =
                FakeFs(
                    entries =
                        mapOf(
                            userDir to listOf(entry(userDir, "foo.desktop")),
                            systemDir to listOf(entry(systemDir, "foo.desktop"), entry(systemDir, "bar.desktop"), entry(systemDir, "baz.desktop")),
                        ),
                    texts =
                        mapOf(
                            "$userDir/foo.desktop" to "[Desktop Entry]\nType=Application\nName=User Foo\nExec=foo\n",
                            "$systemDir/foo.desktop" to "[Desktop Entry]\nType=Application\nName=System Foo\nExec=foo\n",
                            "$systemDir/bar.desktop" to "[Desktop Entry]\nType=Application\nName=Bar\nExec=bar\nNoDisplay=true\n",
                            "$systemDir/baz.desktop" to "[Desktop Entry]\nType=Link\nName=Baz\n",
                        ),
                    present = setOf("/usr/bin/htop", terminalIcon),
                )
            val apps = loadLinuxApps(fs, userDir)
            assertEquals(listOf("htop", "User Foo"), apps.map { it.name })
            assertEquals(terminalIcon, resolveLinuxIcon(fs, iconPaths(apps.first())))
        }
}
