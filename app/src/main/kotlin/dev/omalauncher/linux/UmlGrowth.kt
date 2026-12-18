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

internal val UML_STORAGE_CHOICES = listOf(2, 4, 8, 16, 32, 64)

private val maintenanceHeader = """
    stty -echo; PS1=''
    export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
    mount -t proc proc /proc
    readonly_root() {
      test "$(blockdev --getro /dev/ubda)" = 1 && grep -q ' / ext4 ro,' /proc/mounts
    }
    tools_ok() {
      e2fsck -V && resize2fs -P /dev/ubda
    }
""".trimIndent() + "\n"

private const val POWER_OFF = "sync\nperl -e 'syscall(142,0xfee1dead,0x28121969,0x4321fedc,0)'\n"

internal fun umlGrowthScript(): String = maintenanceHeader + """
    if readonly_root && test -b /dev/ubdb &&
      e2fsck -fn /dev/ubdb && e2fsck -fp /dev/ubdb &&
      resize2fs /dev/ubdb && sync && e2fsck -fn /dev/ubdb; then
      echo
      echo UML_GROW_CHECKED
    fi
""".trimIndent() + "\n" + POWER_OFF

private fun maintenance(command: ProcessBuilder, script: String, log: (String) -> Unit): Set<String> {
    val process = command.start()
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
        process.outputStream.write(script.toByteArray())
        process.outputStream.flush()
        check(process.waitFor(660, TimeUnit.SECONDS)) { "UML storage timeout" }
        reader.join()
        check(process.exitValue() == 0 && "reboot: Power down" in markers) { "UML maintenance shutdown failed" }
        return markers
    } finally {
        if (process.isAlive) process.destroyForcibly().waitFor()
    }
}

internal fun sourceHasE2fsprogs(native: File, dir: File, source: File, log: (String) -> Unit): Boolean {
    val script = maintenanceHeader + """
        if readonly_root; then
          echo
          echo UML_SOURCE_RO
          if tools_ok; then echo UML_TOOLS_OK; else echo UML_TOOLS_MISSING; fi
        fi
    """.trimIndent() + "\n" + POWER_OFF
    val markers = maintenance(umlKernelCommand(native, dir, source, rootReadOnly = true), script, log)
    check("UML_SOURCE_RO" in markers && ("UML_TOOLS_OK" in markers || "UML_TOOLS_MISSING" in markers))
    return "UML_TOOLS_OK" in markers
}

internal fun ensureE2fsprogs(native: File, dir: File, copy: File, net: UmlNetConfig, log: (String) -> Unit) {
    val script = maintenanceHeader + """
        export HOME=/root DEBIAN_FRONTEND=noninteractive
        mount -t sysfs sysfs /sys
        mkdir -p /dev/pts
        mount -t devpts devpts /dev/pts
        apt4() {
          timeout 300 apt-get -o Acquire::ForceIPv4=true -o Acquire::Languages=none -o Acquire::GzipIndexes=true \
            -o Dir::Cache::pkgcache= -o Dir::Cache::srcpkgcache= -o APT::Update::Error-Mode=any "${'$'}@" </dev/null
        }
        if mount -t tmpfs -o size=64m tmpfs /var/lib/apt/lists &&
           cp -L /etc/resolv.conf /dev/uml-resolv && mount --bind /dev/uml-resolv /etc/resolv.conf; then
        (
        ${umlNetConfigScript(net, diagnostics = false)}
        ) </dev/null
        if apt4 update && apt4 --no-remove --no-install-recommends -y --reinstall install e2fsprogs &&
           tools_ok; then echo UML_TOOLS_INSTALLED; fi
        umount /etc/resolv.conf
        umount /var/lib/apt/lists
        fi
        sync
        mount -n -o remount,ro /dev/ubda / && grep -q ' / ext4 ro,' /proc/mounts && echo UML_COPY_RO
    """.trimIndent() + "\n" + POWER_OFF
    val markers = maintenance(umlKernelCommand(native, dir, copy, net = net), script, log)
    check("UML_TOOLS_INSTALLED" in markers && "UML_COPY_RO" in markers && validateUmlDisk(copy).clean) {
        "UML e2fsprogs installation failed"
    }
}

internal fun resizeOffline(native: File, dir: File, source: File, copy: File, log: (String) -> Unit) {
    val command = umlKernelCommand(native, dir, source, growthCopy = copy)
    check("UML_GROW_CHECKED" in maintenance(command, umlGrowthScript(), log))
}

private fun sparseCopy(source: File, copy: File, size: Long, progress: ((Long, Long) -> Unit)? = null) {
    Files.setPosixFilePermissions(copy.toPath(), PosixFilePermissions.fromString("rw-------"))
    RandomAccessFile(copy, "rw").use { out ->
        source.inputStream().use { input ->
            val data = ByteArray(65536)
            val zeros = ByteArray(data.size)
            val total = source.length()
            while (true) {
                val count = input.read(data)
                if (count < 0) break
                if (count == data.size && data.contentEquals(zeros)) out.seek(out.filePointer + count)
                else out.write(data, 0, count)
                progress?.invoke(minOf(out.filePointer, total), total)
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
    prepare: ((File) -> Unit)? = null,
    progress: ((Long, Long) -> Unit)? = null,
    resize: (File, File) -> Unit,
): File = exclusive {
    val source = target
    val parent = checkNotNull(source.parentFile)
    val size = gib * GIB
    require(gib in UML_STORAGE_CHOICES && size > source.length())
    check(Files.isRegularFile(source.toPath(), NOFOLLOW_LINKS) && validateUmlDisk(source).clean)
    val copy = File(parent, "debian13.growing")
    check(parent.usableSpace >= size + source.length() + 256L * 1048576) { "Insufficient Android storage" }
    check(copy.createNewFile()) { "Inspect interrupted growth: $copy" }
    try {
        if (prepare == null) {
            sparseCopy(source, copy, size, progress)
            resize(source, copy)
        } else {
            val root = File.createTempFile("uml-tools-", ".ext4", parent)
            try {
                sparseCopy(source, root, source.length(), progress)
                prepare(root)
                check(validateUmlDisk(root).clean)
                sparseCopy(root, copy, size)
                resize(root, copy)
            } finally {
                root.delete()
            }
        }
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
