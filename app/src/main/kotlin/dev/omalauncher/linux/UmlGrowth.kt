package dev.omalauncher.linux

import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal const val GIB = 1073741824L

internal fun umlGrowthScript(): String = """
    stty -echo; PS1=''
    export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
    mount -t proc proc /proc
    if ! command -v e2fsck || ! command -v resize2fs; then
      echo
      echo UML_NEEDS_E2FSPROGS
    elif grep -q ' / ext4 ro,' /proc/mounts && test -b /dev/ubdb &&
      e2fsck -fn /dev/ubdb && e2fsck -fp /dev/ubdb &&
      resize2fs /dev/ubdb && sync && e2fsck -fn /dev/ubdb; then
      echo
      echo UML_GROW_CHECKED
    fi
    sync
    perl -e 'syscall(142,0xfee1dead,0x28121969,0x4321fedc,0)'
""".trimIndent() + "\n"

internal fun resizeOffline(native: File, dir: File, source: File, copy: File, log: (String) -> Unit) {
    val process = umlKernelCommand(native, dir, source, growthCopy = copy).start()
    val markers = mutableSetOf<String>()
    val reader = thread {
        process.inputStream.bufferedReader().useLines { lines ->
            for (line in lines) {
                val text = line.trim()
                if (text.startsWith("UML_") || text == "reboot: Power down") markers.add(text)
                log(text)
            }
        }
    }
    try {
        process.outputStream.write(umlGrowthScript().toByteArray())
        process.outputStream.flush()
        check(process.waitFor(300, TimeUnit.SECONDS)) { "UML storage timeout" }
        reader.join()
        check("UML_NEEDS_E2FSPROGS" !in markers) { "Debian: apt install e2fsprogs" }
        check(process.exitValue() == 0 && "UML_GROW_CHECKED" in markers && "reboot: Power down" in markers) {
            "UML storage verification failed"
        }
    } finally {
        if (process.isAlive) process.destroyForcibly().waitFor()
    }
}

private fun sparseCopy(source: File, copy: File, size: Long) {
    Files.setPosixFilePermissions(copy.toPath(), PosixFilePermissions.fromString("rw-------"))
    RandomAccessFile(copy, "rw").use { out ->
        source.inputStream().use { input ->
            val data = ByteArray(65536)
            val zeros = ByteArray(data.size)
            while (true) {
                val count = input.read(data)
                if (count < 0) break
                if (count == data.size && data.contentEquals(zeros)) out.seek(out.filePointer + count)
                else out.write(data, 0, count)
            }
            check(out.filePointer == source.length())
        }
        out.setLength(size)
        out.fd.sync()
    }
}

internal fun UmlDisk.grow(
    gib: Int,
    syncDir: (File) -> Unit,
    resize: (File, File) -> Unit,
): File = exclusive {
    val source = target
    val parent = checkNotNull(source.parentFile)
    val size = gib * GIB
    require(gib in listOf(2, 4, 8, 16) && size > source.length())
    check(Files.isRegularFile(source.toPath(), NOFOLLOW_LINKS) && validateUmlDisk(source).clean)
    val copy = File(parent, "debian13.growing")
    check(parent.usableSpace >= size + source.length() + 256L * 1048576) { "Insufficient Android storage" }
    check(copy.createNewFile()) { "Inspect interrupted growth: $copy" }
    try {
        sparseCopy(source, copy, size)
        resize(source, copy)
        check(copy.length() == size && validateUmlDisk(copy).clean)
        RandomAccessFile(copy, "rw").use { it.fd.sync() }
        val backup = File.createTempFile("debian13.before-${source.length()}-", ".ext4", parent)
        try {
            sparseCopy(source, backup, source.length())
            check(rootfsSha256(backup) == rootfsSha256(source)) { "UML backup verification failed" }
        } catch (e: Exception) {
            backup.delete()
            throw e
        }
        syncDir(parent)
        Files.move(copy.toPath(), source.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        syncDir(parent)
        backup
    } finally {
        copy.delete()
    }
}
