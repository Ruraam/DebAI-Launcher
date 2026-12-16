package dev.omalauncher.linux

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

internal fun umlKernelCommand(
    nativeDir: File,
    dir: File,
    rootfs: File,
    readOnlyMedia: File? = null,
): ProcessBuilder {
    val hostRoot = File(dir, "hostfs")
    val tmp = File(dir, "tmp")
    for (folder in listOf(hostRoot, tmp)) {
        if (Files.notExists(folder.toPath(), NOFOLLOW_LINKS)) Files.createDirectory(folder.toPath())
        check(Files.isDirectory(folder.toPath(), NOFOLLOW_LINKS)) { "Invalid UML runtime directory: $folder" }
    }
    check(hostRoot.list()?.isEmpty() == true) { "UML hostfs directory must be empty" }
    val builder = ProcessBuilder(
        File(nativeDir, "libuml.so").absolutePath,
        "mem=256M",
        "stub_exe=${File(nativeDir, "libumlstub.so").absolutePath}",
        "ubd0=${rootfs.absolutePath}",
        "root=/dev/ubda",
        "rw",
        "init=/bin/sh",
        "initcall_debug",
        "con=null",
        "con0=fd:0,fd:1",
        "hostfs=${hostRoot.absolutePath}",
    )
    if (readOnlyMedia != null) builder.command().add("ubd1r=${readOnlyMedia.absolutePath}")
    builder.environment().apply {
        clear()
        put("PATH", "/system/bin")
        put("TMPDIR", tmp.absolutePath)
        put("HOME", dir.absolutePath)
    }
    return builder.redirectErrorStream(true)
}
