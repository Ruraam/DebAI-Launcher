package dev.omalauncher.linux

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.Base64

internal interface GuestFiles {
    fun normalize(path: String): String

    fun parent(path: String): String?

    suspend fun resolve(path: String): String

    suspend fun isDir(path: String): Boolean

    suspend fun isFile(path: String): Boolean

    suspend fun length(path: String): Long

    suspend fun list(
        dir: String,
        showHidden: Boolean,
    ): List<GuestEntry>

    suspend fun mkdir(
        dir: String,
        name: String,
    ): String

    suspend fun createFile(
        dir: String,
        name: String,
    ): String

    suspend fun rename(
        path: String,
        name: String,
    ): String

    suspend fun delete(path: String)

    suspend fun paste(
        paths: List<String>,
        dir: String,
        move: Boolean,
    )

    suspend fun freeName(
        dir: String,
        name: String,
    ): String

    suspend fun localFile(path: String): File

    suspend fun readBytes(
        path: String,
        limit: Long,
    ): ByteArray

    suspend fun readAll(
        paths: List<String>,
        limit: Long,
    ): Map<String, ByteArray>

    suspend fun writeBytes(
        path: String,
        bytes: ByteArray,
    )

    suspend fun upload(
        path: String,
        source: File,
    )

    suspend fun download(
        path: String,
        dest: File,
    )

    suspend fun existing(paths: List<String>): Set<String>

    suspend fun existingDirs(paths: List<String>): Set<String>
}

internal suspend fun GuestFiles.firstExisting(candidates: List<String>): String? {
    if (candidates.isEmpty()) return null
    val found = existing(candidates)
    return candidates.firstOrNull { it in found }
}

internal class HostGuestFiles(private val guest: GuestFs) : GuestFiles {
    override fun normalize(path: String) = guest.normalize(path)

    override fun parent(path: String) = guest.parent(path)

    override suspend fun resolve(path: String) = guest.resolve(path)

    override suspend fun isDir(path: String) = guest.isDir(path)

    override suspend fun isFile(path: String) = guest.host(path).isFile

    override suspend fun length(path: String): Long = guest.host(path).length()

    override suspend fun list(
        dir: String,
        showHidden: Boolean,
    ) = guest.list(dir, showHidden)

    override suspend fun mkdir(
        dir: String,
        name: String,
    ) = guest.mkdir(dir, name)

    override suspend fun createFile(
        dir: String,
        name: String,
    ) = guest.createFile(dir, name)

    override suspend fun rename(
        path: String,
        name: String,
    ) = guest.rename(path, name)

    override suspend fun delete(path: String) = guest.delete(path)

    override suspend fun paste(
        paths: List<String>,
        dir: String,
        move: Boolean,
    ) = guest.paste(paths, dir, move)

    override suspend fun freeName(
        dir: String,
        name: String,
    ) = guest.freeName(dir, name)

    override suspend fun localFile(path: String) = guest.host(path)

    override suspend fun readBytes(
        path: String,
        limit: Long,
    ): ByteArray {
        val file = guest.host(path)
        if (file.length() > limit) throw IOException("too big: $path")
        return file.readBytes()
    }

    override suspend fun readAll(
        paths: List<String>,
        limit: Long,
    ): Map<String, ByteArray> =
        paths.mapNotNull { path ->
            runCatching {
                val file = guest.host(path)
                if (file.length() > limit) null else path to file.readBytes()
            }.getOrNull()
        }.toMap()

    override suspend fun writeBytes(
        path: String,
        bytes: ByteArray,
    ) {
        val file = guest.host(path)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    override suspend fun upload(
        path: String,
        source: File,
    ) {
        val file = guest.host(path)
        file.parentFile?.mkdirs()
        source.copyTo(file, overwrite = true)
    }

    override suspend fun download(
        path: String,
        dest: File,
    ) {
        guest.host(path).copyTo(dest, overwrite = true)
    }

    override suspend fun existing(paths: List<String>): Set<String> =
        paths.filterTo(LinkedHashSet()) {
            val file = guest.host(it, followLast = false)
            Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)
        }

    override suspend fun existingDirs(paths: List<String>): Set<String> =
        paths.filterTo(LinkedHashSet()) { runCatching { guest.host(it).isDirectory }.getOrDefault(false) }
}

internal class ShellGuestFiles(
    private val commands: LinuxCommands,
    private val handOverDir: File,
) : GuestFiles {
    private fun q(text: String) = shellQuote(text)

    private suspend fun run(
        script: String,
        timeout: Int = 60,
    ): ShellResult = commands.run(script, timeout)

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

    override suspend fun resolve(path: String): String {
        val result = run("realpath -m -- ${q(path)}")
        if (result.code != 0) throw IOException(result.err.trim().ifEmpty { "cannot resolve $path" })
        return result.out.trim().ifEmpty { normalize(path) }
    }

    override suspend fun isDir(path: String) = run("test -d ${q(path)}").code == 0

    override suspend fun isFile(path: String) = run("test -f ${q(path)}").code == 0

    override suspend fun length(path: String): Long =
        run("stat -c %s -- ${q(path)}").let { if (it.code == 0) it.out.trim().toLongOrNull() ?: 0 else 0 }

    override suspend fun list(
        dir: String,
        showHidden: Boolean,
    ): List<GuestEntry> {
        val base = resolve(dir)
        val hidden = if (showHidden) "" else "case \"\$n\" in .*) continue;; esac"
        val script =
            """
            d=${q(base)}
            for p in "${'$'}d"/* "${'$'}d"/.[!.]* "${'$'}d"/..?*; do
              { [ -e "${'$'}p" ] || [ -L "${'$'}p" ]; } || continue
              n=${'$'}{p##*/}
              $hidden
              l=0; if [ -L "${'$'}p" ]; then l=1; fi
              if [ -d "${'$'}p" ]; then t=d; elif [ -e "${'$'}p" ]; then t=f; else t=x; fi
              sz=0; mt=0; ch=-
              if [ "${'$'}t" != x ]; then
                sz=$(stat -c %s -- "${'$'}p" 2>/dev/null || echo 0)
                mt=$(stat -c %Y -- "${'$'}p" 2>/dev/null || echo 0)
              fi
              if [ "${'$'}t" = d ]; then ch=$(find "${'$'}p" -mindepth 1 -maxdepth 1 2>/dev/null | wc -l); fi
              nm=$(printf %s "${'$'}n" | base64 -w0)
              printf '%s\t%s\t%s\t%s\t%s\t%s\n' "${'$'}t" "${'$'}l" "${'$'}sz" "${'$'}mt" "${'$'}ch" "${'$'}nm"
            done
            """.trimIndent()
        val result = run(script)
        if (result.code != 0 && result.out.isBlank()) throw IOException(result.err.trim().ifEmpty { "cannot list $dir" })
        return result.out.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val fields = line.split('\t')
                if (fields.size != 6) return@mapNotNull null
                val name = String(Base64.getDecoder().decode(fields[5]), Charsets.UTF_8)
                GuestEntry(
                    name = name,
                    path = if (base == "/") "/$name" else "$base/$name",
                    isDir = fields[0] == "d",
                    isLink = fields[1] == "1",
                    size = fields[2].toLongOrNull() ?: 0,
                    modified = (fields[3].toLongOrNull() ?: 0) * 1000,
                    children = fields[4].toIntOrNull(),
                )
            }.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() })).toList()
    }

    private fun checkName(name: String) {
        if (name.isBlank() || '/' in name || name == "." || name == "..") throw IOException("invalid name")
    }

    override suspend fun mkdir(
        dir: String,
        name: String,
    ): String {
        checkName(name)
        val path = normalize("$dir/$name")
        val result = run("mkdir -- ${q(path)}")
        if (result.code != 0) throw IOException(result.err.trim().ifEmpty { "cannot create $name" })
        return path
    }

    override suspend fun createFile(
        dir: String,
        name: String,
    ): String {
        checkName(name)
        val path = normalize("$dir/$name")
        val result = run("( set -C; : > ${q(path)} ) 2>/dev/null")
        if (result.code != 0) throw IOException("$name already exists")
        return path
    }

    override suspend fun rename(
        path: String,
        name: String,
    ): String {
        checkName(name)
        val target = normalize("${parent(path) ?: "/"}/$name")
        if (run("test -e ${q(target)} || test -L ${q(target)}").code == 0) throw IOException("$name already exists")
        val result = run("mv -- ${q(path)} ${q(target)}")
        if (result.code != 0) throw IOException(result.err.trim().ifEmpty { "cannot rename to $name" })
        return target
    }

    override suspend fun delete(path: String) {
        val target = normalize(path)
        if (target == "/") throw IOException("cannot delete /")
        val result = run("rm -rf -- ${q(target)}")
        if (result.code != 0) throw IOException(result.err.trim().ifEmpty { "cannot delete $path" })
    }

    override suspend fun paste(
        paths: List<String>,
        dir: String,
        move: Boolean,
    ) {
        val to = normalize(resolve(dir))
        for (path in paths) {
            val from = normalize(resolve(path))
            if (to == from || to.startsWith("$from/")) throw IOException("can't put a folder inside itself")
            if (move && parent(from) == to) continue
            val name = freeName(to, path.substringAfterLast('/'))
            val dest = normalize("$to/$name")
            val result = run("${if (move) "mv" else "cp -a"} -- ${q(path)} ${q(dest)}")
            if (result.code != 0) throw IOException(result.err.trim().ifEmpty { "cannot copy $name" })
        }
    }

    override suspend fun freeName(
        dir: String,
        name: String,
    ): String {
        val taken = list(dir, showHidden = true).map { it.name }.toSet()
        return copyName(name) { it in taken }
    }

    override suspend fun localFile(path: String): File {
        val source = resolve(path)
        val name = source.substringAfterLast('/').takeIf { it.isNotEmpty() } ?: "guest"
        handOverDir.mkdirs()
        val dest = File(handOverDir, copyName(name) { File(handOverDir, it).exists() })
        fetch(source, dest)
        return dest
    }

    private suspend fun fetch(
        source: String,
        dest: File,
    ) {
        val size = run("stat -c %s -- ${q(source)}")
        if (size.code != 0) throw IOException(size.err.trim().ifEmpty { "cannot read $source" })
        val total = size.out.trim().toLongOrNull() ?: 0
        dest.outputStream().use { out ->
            var offset = 0L
            while (offset < total) {
                val result = run("dd if=${q(source)} bs=$CHUNK skip=${offset / CHUNK} count=1 2>/dev/null | base64 -w0", timeout = 120)
                if (result.code != 0) throw IOException("cannot read $source")
                out.write(Base64.getDecoder().decode(result.out.trim()))
                offset += CHUNK
            }
        }
    }

    override suspend fun download(
        path: String,
        dest: File,
    ) = fetch(resolve(path), dest)

    override suspend fun existing(paths: List<String>): Set<String> {
        if (paths.isEmpty()) return emptySet()
        val script = paths.joinToString("\n") { p -> "if [ -e ${q(p)} ] || [ -L ${q(p)} ]; then echo ${q(p)}; fi" }
        val result = run(script)
        if (result.code != 0) throw IOException(result.err.trim().ifEmpty { "cannot check paths" })
        return result.out.lineSequence().filter { it.isNotBlank() }.toSet()
    }

    override suspend fun existingDirs(paths: List<String>): Set<String> {
        if (paths.isEmpty()) return emptySet()
        val script = paths.joinToString("\n") { p -> "if [ -d ${q(p)} ]; then echo ${q(p)}; fi" }
        val result = run(script)
        if (result.code != 0) throw IOException(result.err.trim().ifEmpty { "cannot check paths" })
        return result.out.lineSequence().filter { it.isNotBlank() }.toSet()
    }

    override suspend fun readBytes(
        path: String,
        limit: Long,
    ): ByteArray {
        val size = run("stat -c %s -- ${q(path)}")
        if (size.code != 0) throw IOException(size.err.trim().ifEmpty { "cannot read $path" })
        if ((size.out.trim().toLongOrNull() ?: 0) > limit) throw IOException("too big: $path")
        val result = run("base64 -w0 -- ${q(path)}", timeout = 120)
        if (result.code != 0) throw IOException(result.err.trim().ifEmpty { "cannot read $path" })
        return Base64.getDecoder().decode(result.out.trim())
    }

    override suspend fun readAll(
        paths: List<String>,
        limit: Long,
    ): Map<String, ByteArray> {
        if (paths.isEmpty()) return emptyMap()
        val script =
            buildString {
                appendLine("limit=$limit")
                for ((index, path) in paths.withIndex()) {
                    val p = q(path)
                    appendLine("if [ -f $p ] && [ \"\$(stat -c %s -- $p)\" -le \"\$limit\" ]; then echo \"@@$index@@\"; base64 -w0 -- $p; echo; fi")
                }
            }
        val result = run(script.trimEnd(), timeout = 120)
        if (result.code != 0) throw IOException(result.err.trim().ifEmpty { "cannot read files" })
        val out = LinkedHashMap<String, ByteArray>()
        var index = -1
        val data = StringBuilder()
        fun flush() {
            if (index in paths.indices) out[paths[index]] = Base64.getDecoder().decode(data.toString())
            data.clear()
        }
        for (line in result.out.lineSequence()) {
            val marker = Regex("^@@(\\d+)@@$").find(line.trim())
            if (marker != null) {
                flush()
                index = marker.groupValues[1].toInt()
            } else if (index >= 0) {
                data.append(line.trim())
            }
        }
        flush()
        return out
    }

    override suspend fun writeBytes(
        path: String,
        bytes: ByteArray,
    ) {
        val target = truncate(path)
        for (chunk in bytes.toList().chunked(CHUNK).map { it.toByteArray() }) append(target, chunk, path)
    }

    override suspend fun upload(
        path: String,
        source: File,
    ) {
        val target = truncate(path)
        source.inputStream().use { input ->
            val data = ByteArray(CHUNK)
            while (true) {
                val count = input.read(data)
                if (count < 0) break
                if (count == 0) continue
                append(target, data.copyOf(count), path)
            }
        }
    }

    private suspend fun truncate(path: String): String {
        val target = q(path)
        parent(path)?.takeIf { it != "/" }?.let { dir ->
            val made = run("mkdir -p -- ${q(dir)}")
            if (made.code != 0) throw IOException(made.err.trim().ifEmpty { "cannot create $dir" })
        }
        val result = run(": > $target")
        if (result.code != 0) throw IOException(result.err.trim().ifEmpty { "cannot write $path" })
        return target
    }

    private suspend fun append(
        target: String,
        chunk: ByteArray,
        path: String,
    ) {
        val encoded = Base64.getEncoder().encodeToString(chunk)
        val result = run("printf %s ${q(encoded)} | base64 -d >> $target")
        if (result.code != 0) throw IOException(result.err.trim().ifEmpty { "cannot write $path" })
    }

    private companion object {
        const val CHUNK = 512 * 1024
    }
}
