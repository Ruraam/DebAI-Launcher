package dev.omalauncher.ui.settings

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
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

internal fun validateUmlDisk(file: File) {
    val block = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN)
    RandomAccessFile(file, "r").use {
        it.seek(1024)
        it.readFully(block.array())
    }
    require(block.getShort(56).toInt() == 0xef53.toShort().toInt()) { "Invalid ext4 magic" }
    val shift = block.getInt(24)
    require(shift in 0..2 && block.getInt(4).toLong() * (1024L shl shift) == file.length()) { "Invalid ext4 size" }
    require(block.getInt(96) and 0x40 != 0) { "Missing extents" }
}

private fun connection(version: Int, asset: String) =
    (URL("$BASE$version/$asset").openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000
        readTimeout = 20000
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

internal class UmlDisk(private val dir: File, private val tick: (DiskPhase, Long, Long) -> Unit) {
    val target = File(dir, "debian13.ext4")
    val version = File(dir, "debian13.version")

    private fun copy(input: InputStream, file: File, total: Long, offset: Long = 0, phase: DiskPhase = DiskPhase.Download): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(131072)
        if (offset > 0) file.inputStream().use { previous ->
            while (true) {
                val n = previous.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
                tick(phase, offset, total)
            }
        }
        var count = offset
        FileOutputStream(file, offset > 0).use { output ->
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

    fun install(input: InputStream, manifest: UmlManifest? = null): String {
        check(!target.exists())
        val stage = File(dir, "debian13.install")
        stage.delete()
        try {
            val size = manifest?.rawSize ?: minOf(LIMIT, dir.usableSpace - 16777216L)
            val hash = copy(input, stage, size, phase = if (manifest == null) DiskPhase.Import else DiskPhase.Extract)
            if (manifest != null) require(stage.length() == size && hash == manifest.rawHash) { "Invalid raw SHA-256" }
            validateUmlDisk(stage)
            version.writeText(manifest?.version?.toString() ?: "ext4")
            Files.createLink(target.toPath(), stage.toPath())
            return hash
        } finally {
            stage.delete()
        }
    }

    fun download(manifest: UmlManifest): String {
        check(!target.exists())
        File(dir, "debian13.install").delete()
        val part = File(dir, "${manifest.hash}.part")
        if (part.length() > manifest.size) check(part.delete())
        val have = part.length()
        check(dir.usableSpace >= manifest.rawSize + manifest.size - have + 16777216L) { "Insufficient space" }
        val c = connection(manifest.version, "debian-trixie-arm64.ext4.gz")
        val hash = try {
            if (have == manifest.size) {
                copy(java.io.ByteArrayInputStream(byteArrayOf()), part, manifest.size, have)
            } else {
                if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
                val offset = when (c.responseCode) {
                    206 -> {
                        require(c.getHeaderField("Content-Range") == "bytes $have-${manifest.size - 1}/${manifest.size}")
                        have
                    }
                    200 -> 0L
                    else -> error("HTTP ${c.responseCode}")
                }
                c.inputStream.use { copy(it, part, manifest.size, offset) }
            }
        } finally {
            c.disconnect()
        }
        check(part.length() == manifest.size) { "Interrupted transfer" }
        if (hash != manifest.hash) {
            part.delete()
            error("Invalid gzip SHA-256")
        }
        return GZIPInputStream(part.inputStream().buffered(), 65536).use { install(it, manifest) }.also { part.delete() }
    }
}
