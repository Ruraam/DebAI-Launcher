package dev.omalauncher.direct

import android.content.Context
import android.net.ConnectivityManager
import android.net.LocalSocket
import android.net.LocalSocketAddress
import dev.omalauncher.linux.UmlBackend
import dev.omalauncher.linux.UmlBootMode
import dev.omalauncher.linux.UmlDisk
import dev.omalauncher.linux.UmlRuntime
import dev.omalauncher.linux.probePackageDisk
import dev.omalauncher.linux.probeSupervisorDisk
import dev.omalauncher.linux.selectGuestDns
import dev.omalauncher.linux.umlGuestInitScript
import dev.omalauncher.linux.umlKernelCommand
import dev.omalauncher.linux.umlNetConfigScript
import dev.omalauncher.linux.validateUmlDisk
import dev.omalauncher.ui.settings.markerEmitted
import dev.omalauncher.ui.settings.runBackendStages
import dev.omalauncher.ui.settings.shutdown as guestShutdown
import java.io.File
import java.io.InputStreamReader
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

internal class DirectBoot(
    private val context: Context,
    private val runtime: UmlRuntime,
    private val dir: File,
    private val log: (String) -> Unit,
    private val bootMode: UmlBootMode = UmlBootMode.Shell,
) {
    private val seenLines = Collections.synchronizedList(mutableListOf<String>())
    private val transport = AtomicReference<LocalSocket?>(null)
    private val writes = ArrayBlockingQueue<String>(512)
    private var process: Process? = null
    private var backend: UmlBackend? = null
    private var writer: Thread? = null
    private var reader: Thread? = null
    private lateinit var rootfs: File

    var effective = ""
        private set

    fun backend(): UmlBackend? = backend.takeIf { runtime.shell() === it }

    fun alive(): Boolean = process?.isAlive == true

    fun boot() {
        val native = File(context.applicationInfo.nativeLibraryDir)
        val kernel = File(native, "libuml.so")
        check(kernel.isFile) { "libuml.so is missing from the APK" }
        log("kernel=$DIRECT_KERNEL_LABEL file=${kernel.name} bytes=${kernel.length()} sha256=${sha256(kernel).take(16)}…")
        val disk = UmlDisk(dir) { _, _, _ -> }
        rootfs = disk.target
        check(rootfs.isFile) { "UML disk is missing" }
        val before = validateUmlDisk(rootfs)
        check(before.valid) { "UML disk is not a valid ext4 image" }
        log("disk=${rootfs.name} bytes=${rootfs.length()} ext4=${if (before.needsRecovery) "journal to replay" else "clean"}")

        val net = selectGuestDns(dnsServers())
        log("network dns4=${net.dns4 ?: "none"} dns6=${net.dns6 ?: "none"}")
        val supervisorDeb = context.assets.open("uml/supervisor.deb").use { it.readBytes() }
        val supervisorMedia = probeSupervisorDisk(dir, supervisorDeb)
        val initMedia = context.assets.open("uml/init.deb").use { probePackageDisk(File(dir, "init.ubd"), it.readBytes()) }
        val supervisorSock = File(dir, "supervisor.sock").apply { delete() }

        val memory = runtime.activeMemoryMib
        val cpus = runtime.activeCpus
        val seccomp = runtime.activeSeccomp
        log("kernel command: mem=${memory}M ncpus=$cpus seccomp=${if (seccomp) "on" else "off"}")
        check(seccomp) { "The direct app only boots in SECCOMP mode" }

        val proc = umlKernelCommand(
            native,
            dir,
            rootfs,
            net = net,
            supervisorMedia = supervisorMedia,
            supervisorSock = supervisorSock,
            initMedia = initMedia,
            memoryMib = memory,
            cpus = cpus,
            seccomp = seccomp,
        ).start()
        process = proc

        val client = UmlBackend(
            sendFrame = { line ->
                if (!writes.offer(line)) {
                    log("transport queue full")
                    runCatching { transport.get()?.close() }
                }
            },
        )
        backend = client
        connect(client, proc, supervisorSock)
        startReader(proc)

        runBackendStages(client, proc, seenLines, supervisorDeb.size.toLong(), log, bootMode = bootMode)
        val config = umlNetConfigScript(net, diagnostics = false)
        val result = client.exec(config).future.get(30, TimeUnit.SECONDS)
        check(result.exit == 0) { "Guest network setup exited ${result.exit}" }
        checkEffective(client, memory, cpus)
        client.ping().get(10, TimeUnit.SECONDS)
        check(runtime.publish(client)) { "UML did not publish the terminal session" }
        log("UML published: terminal session ready")
    }

    private fun dnsServers(): List<String> {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        val network = manager.activeNetwork ?: return emptyList()
        return manager.getLinkProperties(network)?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(131072)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun connect(
        client: UmlBackend,
        proc: Process,
        supervisorSock: File,
    ) {
        val sockPath = supervisorSock.absolutePath
        thread(name = "direct-uml-transport") {
            var connected: LocalSocket? = null
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            while (System.nanoTime() < deadline && connected == null) {
                val candidate = LocalSocket()
                try {
                    candidate.connect(LocalSocketAddress(sockPath, LocalSocketAddress.Namespace.FILESYSTEM))
                    connected = candidate
                } catch (_: Exception) {
                    runCatching { candidate.close() }
                    Thread.sleep(250)
                }
            }
            if (connected == null) {
                client.disconnect()
                log("UML_BACKEND_TRANSPORT_FAILED")
                return@thread
            }
            transport.set(connected)
            val socket = connected
            val ack = java.util.concurrent.Semaphore(0)
            writer = thread(name = "direct-uml-writer") {
                try {
                    val out = socket.outputStream
                    while (!client.disconnected) {
                        val frame = writes.poll(1, TimeUnit.SECONDS) ?: continue
                        val payload = frame.removePrefix("@@").removeSuffix("\n")
                        for (start in payload.indices step 1536) {
                            val end = minOf(start + 1536, payload.length)
                            val tag = if (end == payload.length) "@!" else "@+"
                            out.write((tag + payload.substring(start, end) + "\n").toByteArray())
                            out.flush()
                            check(ack.tryAcquire(10, TimeUnit.SECONDS)) { "UML serial ACK timeout" }
                        }
                    }
                } catch (e: Exception) {
                    if (!client.disconnected) log("UML_SERIAL_WRITE_FAILED ${e.message}")
                    runCatching { socket.close() }
                }
            }
            log("UML_BACKEND_TRANSPORT_OK")
            try {
                connected.inputStream.bufferedReader().forEachLine { line ->
                    if (line == "@OK") ack.release() else client.onLine(line.trimEnd('\r'))
                }
            } catch (e: Exception) {
                log("BACKEND_TRANSPORT ${e.javaClass.simpleName}")
            } finally {
                client.disconnect()
                runCatching { socket.close() }
                ack.release()
                writer?.join(2000)
                if (!proc.isAlive) supervisorSock.delete()
            }
        }
    }

    private fun startReader(proc: Process) {
        reader = thread(name = "direct-uml-console") {
            try {
                val input = InputStreamReader(proc.inputStream, Charsets.UTF_8)
                val chars = CharArray(8192)
                var pending = ""
                while (true) {
                    val n = try {
                        input.read(chars)
                    } catch (_: java.io.InterruptedIOException) {
                        continue
                    }
                    if (n < 0) break
                    pending += String(chars, 0, n)
                    var idx = pending.indexOf('\n')
                    while (idx >= 0) {
                        val clean = pending.substring(0, idx).trimEnd('\r')
                        if (clean.isNotEmpty()) {
                            seenLines.add(clean)
                            log(clean)
                        }
                        pending = pending.substring(idx + 1)
                        idx = pending.indexOf('\n')
                    }
                    if (pending.length > 65536) {
                        log(pending)
                        pending = ""
                    }
                }
                pending.trimEnd('\r').takeIf { it.isNotEmpty() }?.let {
                    seenLines.add(it)
                    log(it)
                }
            } catch (e: Exception) {
                if (proc.isAlive) log("console reader: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun checkEffective(
        client: UmlBackend,
        memoryMib: Int,
        cpus: Int,
    ) {
        val script = """
            echo DIRECT_CPUS $(nproc)
            awk '/MemTotal/ {print "DIRECT_RAM_MIB " int(${'$'}2/1024)}' /proc/meminfo
            echo DIRECT_ID $(id -u)
            mode=$(dmesg 2>/dev/null | grep -o 'Userspace mode: [A-Za-z]*' | tail -1); rc=${'$'}?
            echo DIRECT_MODE ${'$'}mode
            echo DIRECT_DMESG_EXIT ${'$'}rc
            echo DIRECT_UNAME $(uname -srm)
        """.trimIndent()
        val result = client.exec(script).future.get(20, TimeUnit.SECONDS)
        result.stdout.lineSequence().filter { it.isNotBlank() }.forEach { log("guest: $it") }
        val seen = parseDirectEffective(result.stdout)
        val console = synchronized(seenLines) { consoleUserspaceMode(seenLines.toList()) }
        log("userspace mode: console=${console ?: "none"} guest=${seen.mode ?: "none"}")
        directEffectiveProblem(seen, memoryMib, cpus, consoleMode = console)?.let { error(it) }
        effective = "nproc=${seen.cpus} · MemTotal=${seen.ramMib} MiB · mode=${console ?: seen.mode} · ${seen.uname}"
    }

    fun shutdown(): Boolean {
        val proc = process ?: return true
        runtime.stop()
        val client = backend
        if (bootMode == UmlBootMode.Systemd) return shutdownSystemd(proc, client)
        var acknowledged = false
        if (client != null) {
            runCatching { client.quit().get(6, TimeUnit.SECONDS) }
                .onSuccess {
                    acknowledged = true
                    log("supervisor stop acknowledged")
                }
                .onFailure { log("supervisor stop not confirmed: ${it.message}") }
        }
        runCatching {
            val wait = if (acknowledged) {
                "if wait \$(cat /tmp/sup.pid); then echo UML_SUPERVISOR_REAPED; else echo UML_SUPERVISOR_WAIT_FAILED; fi; "
            } else {
                ""
            }
            val line = wait + "cd /; if test -x /usr/lib/debai/uml-shutdown.pl; then exec /usr/lib/debai/uml-shutdown.pl; fi\n"
            synchronized(proc.outputStream) {
                proc.outputStream.write((line + guestShutdown(true)).toByteArray())
                proc.outputStream.flush()
            }
        }.onFailure { log("shutdown write failed: ${it.message}") }

        val finished = proc.waitFor(120, TimeUnit.SECONDS)
        if (!finished) {
            log("shutdown timeout, killing UML")
            proc.destroy()
            if (!proc.waitFor(10, TimeUnit.SECONDS)) {
                proc.destroyForcibly()
                proc.waitFor(10, TimeUnit.SECONDS)
            }
        }
        client?.disconnect()
        runCatching { transport.getAndSet(null)?.close() }
        reader?.join(5000)
        val ext4 = runCatching { validateUmlDisk(rootfs) }.getOrNull()
        val clean =
            acknowledged && ext4?.clean == true && finished && proc.exitValue() == 0 &&
                markerEmitted(seenLines, "UML_SUPERVISOR_REAPED") &&
                markerEmitted(seenLines, "UML_TASKS_DRAINED") &&
                markerEmitted(seenLines, "UML_READ_ONLY")
        log(
            "shutdown: " + if (clean) "verified clean (ext4 clean, exit 0)" else
                "NOT verified (ext4=$ext4 exit=${runCatching { proc.exitValue() }.getOrNull()} acknowledged=$acknowledged)",
        )
        process = null
        backend = null
        return clean
    }

    private fun shutdownSystemd(proc: Process, client: UmlBackend?): Boolean {
        var requested = false
        if (client != null && client.accepting) {
            runCatching {
                client.exec("sync; systemctl poweroff --no-block")
                requested = true
                log("systemd poweroff requested")
            }.onFailure { log("systemd poweroff request failed: ${it.message}") }
        }
        val finished = proc.waitFor(120, TimeUnit.SECONDS)
        if (!finished) {
            log("shutdown timeout, killing UML")
            proc.destroy()
            if (!proc.waitFor(10, TimeUnit.SECONDS)) {
                proc.destroyForcibly()
                proc.waitFor(10, TimeUnit.SECONDS)
            }
        }
        client?.disconnect()
        runCatching { transport.getAndSet(null)?.close() }
        reader?.join(5000)
        val ext4 = runCatching { validateUmlDisk(rootfs) }.getOrNull()
        val clean = requested && ext4?.clean == true && finished && proc.exitValue() == 0
        log(
            "shutdown: " + if (clean) "verified clean (systemd, ext4 clean, exit 0)" else
                "NOT verified (systemd ext4=$ext4 exit=${runCatching { proc.exitValue() }.getOrNull()} requested=$requested)",
        )
        process = null
        backend = null
        return clean
    }
}
