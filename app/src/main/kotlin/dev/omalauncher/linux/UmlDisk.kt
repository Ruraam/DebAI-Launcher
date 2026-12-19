package dev.omalauncher.linux

import dev.omalauncher.net.openHttp
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.zip.GZIPInputStream

private const val KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEz3oNRckM//N+wVdTc/haOYzDHfZgJ6pRU8iieYF5H5MPt1UcEmkHKgxX3KEba3UH+86thL/zwJl/6FywkKEanw=="
private const val BASE = "https://github.com/Ruraam/DebAI-Launcher/releases/download/uml-rootfs-v"
private const val LIMIT = 4294967296L

internal data class UmlManifest(val version: Int, val size: Long, val hash: String, val rawSize: Long, val rawHash: String)

internal fun verifyUmlManifest(bytes: ByteArray, signature: ByteArray): UmlManifest {
    val verifier = Signature.getInstance("SHA256withECDSA")
    verifier.initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(KEY))))
    verifier.update(bytes)
    check(verifier.verify(signature)) { "Invalid UML manifest signature" }
    val fields = bytes.decodeToString().trim().split(" ")
    require(fields.size == 6 && fields[0] == "uml1-arm64-trixie")
    val manifest = UmlManifest(fields[1].toInt(), fields[2].toLong(), fields[3], fields[4].toLong(), fields[5])
    require(manifest.version > 0 && manifest.size in 1..LIMIT && manifest.rawSize in 2048..LIMIT)
    require(listOf(manifest.hash, manifest.rawHash).all { it.matches(Regex("[a-f0-9]{64}")) })
    return manifest
}

internal data class Ext4State(val valid: Boolean, val needsRecovery: Boolean) {
    val clean get() = valid && !needsRecovery
}

internal data class Ext4Usage(val size: Long, val used: Long, val available: Long)

internal fun ext4Usage(file: File): Ext4Usage {
    val block = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN)
    RandomAccessFile(file, "r").use {
        it.seek(1024)
        it.readFully(block.array())
    }
    require(block.getShort(56).toInt() == 0xef53.toShort().toInt()) { "Invalid ext4 magic" }
    val blockSize = 1024L shl block.getInt(24)
    fun count(offset: Int) = (block.getInt(offset).toLong() and 0xffffffffL) * blockSize
    val size = count(4)
    val free = count(12)
    require(size == file.length()) { "Invalid ext4 size" }
    return Ext4Usage(size, size - free, free - count(8))
}

internal fun validateUmlDisk(file: File): Ext4State {
    val block = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN)
    RandomAccessFile(file, "r").use {
        it.seek(1024)
        it.readFully(block.array())
    }
    require(block.getShort(56).toInt() == 0xef53.toShort().toInt()) { "Invalid ext4 magic" }
    val shift = block.getInt(24)
    require(shift in 0..2 && block.getInt(4).toLong() * (1024L shl shift) == file.length()) { "Invalid ext4 size" }
    require(block.getInt(96) and 0x40 != 0) { "Missing extents" }
    return Ext4State(block.getShort(58).toInt() == 1, block.getInt(96) and 4 != 0)
}

private fun connection(version: Int, asset: String) =
    openHttp("$BASE$version/$asset", readTimeout = 20000).apply {
        setRequestProperty("Accept-Encoding", "identity")
    }

internal fun umlManifest(version: Int): UmlManifest? {
    fun fetch(asset: String): ByteArray? {
        val c = connection(version, asset)
        try {
            if (c.responseCode == 404) return null
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return c.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                while (out.size() < 4096) {
                    val b = input.read()
                    if (b < 0) return@use out.toByteArray()
                    out.write(b)
                }
                error("Oversized manifest")
            }
        } finally {
            c.disconnect()
        }
    }
    val bytes = fetch("uml.manifest") ?: return null
    return verifyUmlManifest(bytes, checkNotNull(fetch("uml.manifest.sig"))).also { require(it.version == version) }
}

internal enum class DiskPhase { Download, Extract, Import }

internal class UmlDisk(
    private val dir: File,
    private val audit: (String) -> Unit = {},
    private val tick: (DiskPhase, Long, Long) -> Unit,
) {
    private val active = File(dir, "debian13")
    private val pending = File(dir, "debian13.pending")
    private val legacy = File(dir, "debian13.ext4")
    private val stage = File(pending, "debian13.ext4")
    private val stagedVersion = File(pending, "debian13.version")
    val target: File get() = if (legacy.exists()) legacy else File(active, legacy.name)
    val version: File get() = File(target.parentFile, stagedVersion.name)

    fun <T> exclusive(action: () -> T): T =
        RandomAccessFile(File(dir, "debian13.lock"), "rw").use { lock ->
            checkNotNull(lock.channel.tryLock()) { "UML disk busy" }.use {
                if (target.exists()) {
                    val disk = target.absolutePath
                    val busy = File("/proc").listFiles().orEmpty().any { process ->
                        process.name.toIntOrNull() != null && runCatching {
                            val args = File(process, "cmdline").readText().split('\u0000')
                            args.any { it == "ubd0=$disk" || it == "ubd0r=$disk" }
                        }.getOrDefault(false)
                    }
                    check(!busy) { "UML still owns $disk" }
                }
                action()
            }
        }

    private fun requireVacant() {
        for (file in listOf(legacy, active)) {
            check(Files.notExists(file.toPath(), NOFOLLOW_LINKS)) { "UML disk occupied or inaccessible: $file" }
        }
    }

    private fun prepare() {
        audit("before install")
        requireVacant()
        if (Files.notExists(pending.toPath(), NOFOLLOW_LINKS)) Files.createDirectory(pending.toPath())
        check(Files.isDirectory(pending.toPath(), NOFOLLOW_LINKS))
        Files.deleteIfExists(stage.toPath())
        Files.deleteIfExists(stagedVersion.toPath())
    }

    private fun copy(input: InputStream, file: File, total: Long, phase: DiskPhase): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(131072)
        var count = 0L
        FileOutputStream(file).use { output ->
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                count += n
                require(count <= total)
                output.write(buffer, 0, n)
                digest.update(buffer, 0, n)
                tick(phase, count, total)
            }
            output.fd.sync()
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun install(input: InputStream, manifest: UmlManifest? = null): String = exclusive {
        prepare()
        publish(input, manifest)
    }

    private fun publish(input: InputStream, manifest: UmlManifest?): String {
        try {
            val size = manifest?.rawSize ?: minOf(LIMIT, dir.usableSpace - 16777216L)
            val hash = copy(input, stage, size, phase = if (manifest == null) DiskPhase.Import else DiskPhase.Extract)
            if (manifest != null) require(stage.length() == size && hash == manifest.rawHash) { "Invalid raw SHA-256" }
            validateUmlDisk(stage)
            FileOutputStream(stagedVersion).use { output ->
                output.write((manifest?.version?.toString() ?: "ext4").toByteArray())
                output.fd.sync()
            }
            audit("verified SHA-256=$hash; ATOMIC_MOVE $pending -> $active")
            requireVacant()
            Files.move(pending.toPath(), active.toPath(), ATOMIC_MOVE)
            audit("installed")
            return hash
        } catch (e: Exception) {
            audit("publication failed: ${e.stackTraceToString()}")
            throw e
        }
    }

    fun ensureInstalled(fetch: (Int) -> UmlManifest? = ::umlManifest): String? {
        if (target.isFile) return null
        requireVacant()
        var manifest = checkNotNull(fetch(1))
        while (true) manifest = fetch(manifest.version + 1) ?: break
        audit("Verified UML manifest v${manifest.version}")
        return download(manifest)
    }

    fun download(manifest: UmlManifest): String = exclusive {
        prepare()
        val part = File(dir, "${manifest.hash}.part")
        if (part.length() > manifest.size) check(part.delete())
        val have = part.length()
        audit("archive bytes=$have/${manifest.size}")
        check(dir.usableSpace >= manifest.rawSize + manifest.size - have + 16777216L) { "Insufficient space" }
        if (have < manifest.size) {
            val c = connection(manifest.version, "debian-trixie-arm64.ext4.gz")
            try {
                receiveRootfs(c, part, signedSize = manifest.size) { done, total -> tick(DiskPhase.Download, done, total) }
            } finally {
                c.disconnect()
            }
        }
        val hash = rootfsSha256(part) { tick(DiskPhase.Download, manifest.size, manifest.size) }
        if (hash != manifest.hash) {
            part.delete()
            error("Invalid gzip SHA-256")
        }
        part.inputStream().buffered().use { archive ->
            GZIPInputStream(archive, 65536).use { publish(it, manifest) }
        }.also { part.delete() }
    }
}
