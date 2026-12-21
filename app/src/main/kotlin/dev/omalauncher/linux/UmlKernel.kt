package dev.omalauncher.linux

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

internal data class UmlNetConfig(val dns4: String?, val dns6: String?)

internal fun umlKernelCommand(
    nativeDir: File,
    dir: File,
    rootfs: File,
    readOnlyMedia: File? = null,
    net: UmlNetConfig? = null,
    supervisorMedia: File? = null,
    supervisorSock: File? = null,
    initMedia: File? = null,
    growthCopy: File? = null,
    rootReadOnly: Boolean = false,
    memoryMib: Int = UML_MEMORY_DEFAULT,
    cpus: Int = 1,
    seccomp: Boolean = false,
    virtioDevice: String? = null,
): ProcessBuilder {
    require(memoryMib in UML_MEMORY_CHOICES) { "unsupported UML memory size" }
    require(cpus in UML_CPU_CHOICES) { "unsupported UML CPU count" }
    require(supervisorSock == null || net != null) { "supervisor launcher needs a network config" }
    require(growthCopy == null || (net == null && readOnlyMedia == null && supervisorMedia == null && initMedia == null && growthCopy != rootfs))
    require(!rootReadOnly || growthCopy == null) { "rootReadOnly applies to the maintenance-less boot" }
    val hostRoot = File(dir, "hostfs")
    val tmp = File(dir, "tmp")
    for (folder in listOf(hostRoot, tmp)) {
        if (Files.notExists(folder.toPath(), NOFOLLOW_LINKS)) Files.createDirectory(folder.toPath())
        check(Files.isDirectory(folder.toPath(), NOFOLLOW_LINKS)) { "Invalid UML runtime directory: $folder" }
    }
    check(hostRoot.list()?.isEmpty() == true) { "UML hostfs directory must be empty" }
    val kernel = mutableListOf(
        File(nativeDir, "libuml.so").absolutePath,
        "mem=${memoryMib}M",
        "stub_exe=${File(nativeDir, "libumlstub.so").absolutePath}",
        if (!rootReadOnly && growthCopy == null) "ubd0=${rootfs.absolutePath}" else "ubd0r=${rootfs.absolutePath}",
        "root=/dev/ubda",
        if (rootReadOnly || growthCopy != null) "ro" else "rw",
        "init=/bin/sh",
        "con=null",
        "con0=fd:0,fd:1",
        "hostfs=${hostRoot.absolutePath}",
    )
    if (cpus > 1) kernel.add("ncpus=$cpus")
    if (seccomp) kernel.add("seccomp=on")
    if (virtioDevice != null) kernel.add(virtioDevice)
    if (growthCopy != null) {
        kernel.add("rootflags=noload")
        kernel.add("ubd1=${growthCopy.absolutePath}")
    } else if (rootReadOnly) {
        kernel.add("rootflags=noload")
    }
    if (readOnlyMedia != null) kernel.add("ubd1r=${readOnlyMedia.absolutePath}")
    if (supervisorMedia != null) kernel.add("ubd2r=${supervisorMedia.absolutePath}")
    if (initMedia != null) kernel.add("ubd3r=${initMedia.absolutePath}")
    val command = if (net == null) {
        kernel
    } else {
        val launcher = mutableListOf(
            File(nativeDir, if (supervisorSock != null) "libumlrun.so" else "libumnet.so").absolutePath,
            "--passt", File(nativeDir, "libumpasst.so").absolutePath,
            "--mac", "02:00:00:00:00:01",
            "--dns", net.dns4 ?: "none",
            "--ipv6",
            "--ipv6-addr", "fd00::2/64",
            "--ipv6-gw", "fe80::1",
            "--ipv6-dns", net.dns6 ?: "none",
        )
        if (supervisorSock != null) {
            launcher.add("--supervisor-sock")
            launcher.add(supervisorSock.absolutePath)
        }
        launcher.add("--")
        launcher + kernel
    }
    val builder = ProcessBuilder(command)
    builder.environment().apply {
        clear()
        put("PATH", "/system/bin")
        put("TMPDIR", tmp.absolutePath)
        put("HOME", dir.absolutePath)
    }
    return builder.redirectErrorStream(true)
}
