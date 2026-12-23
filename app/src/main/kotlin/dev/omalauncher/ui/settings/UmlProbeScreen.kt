package dev.omalauncher.ui.settings

import android.content.Context
import dev.omalauncher.system.openUrl
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.system.Os
import android.system.OsConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.omalauncher.PickActivity
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.linux.DiskPhase
import dev.omalauncher.linux.UmlRuntime
import dev.omalauncher.linux.UmlBackend
import dev.omalauncher.linux.UmlDisk
import dev.omalauncher.linux.UmlNetConfig
import dev.omalauncher.linux.GIB
import dev.omalauncher.linux.grow
import dev.omalauncher.linux.resizeOffline
import dev.omalauncher.linux.ensureE2fsprogs
import dev.omalauncher.linux.sourceHasE2fsprogs
import dev.omalauncher.linux.parsePssKb
import dev.omalauncher.linux.probeDebupDisk
import dev.omalauncher.linux.probePackageDisk
import dev.omalauncher.linux.probeSupervisorDisk
import dev.omalauncher.linux.selectGuestDns
import dev.omalauncher.linux.supervisorDeviceFrom
import dev.omalauncher.linux.umlDiagnostics
import dev.omalauncher.linux.UmlBootMode
import dev.omalauncher.linux.umlGuestInitScript
import dev.omalauncher.linux.umlKernelCommand
import dev.omalauncher.linux.umlManifest
import dev.omalauncher.linux.umlNetConfigScript
import dev.omalauncher.linux.umlOnlineScript
import dev.omalauncher.linux.umlSupervisorDiscoveryLine
import dev.omalauncher.linux.umlProcessLabel
import dev.omalauncher.linux.validateUmlDisk
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.LocalPanelScrollEnd
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.passesKeys
import dev.omalauncher.ui.takesPassedKeys
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val PICK_MS = 110_000L

private enum class ProbeMode { NORMAL, DIAGNOSTICS, NET, BACKEND, TERMINAL }

private val ProbeMode.supervised get() = this == ProbeMode.BACKEND || this == ProbeMode.TERMINAL

private object Probe {
    var supervised = false
    var debian by mutableStateOf(false)
    var growing by mutableStateOf(false)
    var running by mutableStateOf(false)
    var proc by mutableStateOf<Process?>(null)
    var transfer by mutableStateOf<Job?>(null)
    var phase by mutableStateOf(DiskPhase.Download)
    var progress by mutableStateOf(0L to 0L)
    val lines = mutableStateListOf<String>()
    val scope = CoroutineScope(Dispatchers.IO)

    @Synchronized
    fun logLines(file: File, newLines: List<String>) {
        if (newLines.isEmpty()) return
        lines.addAll(newLines)
        if (lines.size > 2000) lines.subList(0, lines.size - 2000).clear()
        runCatching { file.appendText(newLines.joinToString("") { "$it\n" }) }
            .onFailure { android.util.Log.w("UML", "Log export", it) }
    }

    fun log(file: File, line: String) = logLines(file, listOf(line))
}

private fun auditDisk(dir: File, event: String, log: (String) -> Unit) {
    log("UML disk $event uid=${Os.getuid()} gid=${Os.getgid()} pid=${Os.getpid()} guest=${Probe.proc?.isAlive} running=${Probe.running}")
    val paths = listOf(
        "", "debian13.ext4", "debian13.install", "debian13.version", "debian13.lock",
        "debian13.pending", "debian13.pending/debian13.ext4", "debian13.pending/debian13.version",
        "debian13", "debian13/debian13.ext4", "debian13/debian13.version",
    )
    val archives = dir.list().orEmpty().filter { it.matches(Regex("[a-f0-9]{64}[.]part")) }
    for (name in paths + archives) {
        val file = File(dir, name)
        val state = runCatching {
            val st = Os.lstat(file.path)
            "uid=${st.st_uid} gid=${st.st_gid} mode=${st.st_mode.toString(8)} dev=${st.st_dev} " +
                "ino=${st.st_ino} links=${st.st_nlink} bytes=${st.st_size} " +
                "read=${file.canRead()} write=${file.canWrite()} execute=${file.canExecute()}"
        }.getOrElse { it.message ?: it.javaClass.simpleName }
        log("${file.path} $state")
    }
    val open = File("/proc/self/fd").listFiles()?.mapNotNull { fd ->
        val path = runCatching { Os.readlink(fd.path) }.getOrNull() ?: return@mapNotNull null
        if (path.startsWith(dir.path + "/")) "${fd.name}=$path" else null
    }
    log("UML disk fds=$open")
}

internal fun startUmlTerminal(context: Context, runtime: UmlRuntime) {
    check(!Probe.running && !Probe.growing && Probe.transfer == null) { "UML disk busy" }
    Probe.debian = true
    launchBoot(context, runtime, true, ProbeMode.TERMINAL)
}

internal fun growUmlStorage(
    context: Context,
    dir: File,
    disk: UmlDisk,
    gib: Int,
    log: (String) -> Unit,
    progress: ((Long, Long) -> Unit)? = null,
): File {
    val native = File(context.applicationInfo.nativeLibraryDir)
    return disk.grow(gib, { parent ->
        val fd = Os.open(parent.absolutePath, OsConstants.O_RDONLY, 0)
        try {
            Os.fsync(fd)
        } finally {
            Os.close(fd)
        }
    }, prepare = { working ->
        if (!sourceHasE2fsprogs(native, dir, working, log)) {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val dns = cm?.activeNetwork?.let { cm.getLinkProperties(it)?.dnsServers }
                ?.mapNotNull { it.hostAddress }.orEmpty()
            ensureE2fsprogs(native, dir, working, selectGuestDns(dns), log)
        }
    }, progress = progress) { source, copy ->
        resizeOffline(native, dir, source, copy, log)
    }
}

private fun launchBoot(context: Context, runtime: UmlRuntime, useDebian: Boolean, mode: ProbeMode) {
    val dir = File(context.filesDir, "uml-probe").apply { mkdirs() }
    val logFile = File(context.cacheDir, "share/uml-probe.log").apply { parentFile?.mkdirs() }
    val disk = UmlDisk(dir) { _, _, _ -> }
    val version = runCatching { disk.version.readText() }.getOrNull() ?: "ext4"
    fun log(line: String) = Probe.log(logFile, line)

    if (logFile.length() > 4194304L) {
        val old = File(logFile.path + ".old")
        old.delete()
        logFile.renameTo(old)
    }
    Probe.supervised = mode.supervised
    Probe.running = true
    Probe.scope.launch {
        var failed = true
        try {
            log("BOOT ${System.currentTimeMillis()} Debian=$useDebian version=$version mode=$mode")
            disk.exclusive {
                if (mode == ProbeMode.TERMINAL) {
                    check(disk.target.isFile) { "Missing Debian image" }
                    if (runtime.phase == UmlRuntime.Phase.Stopping) return@exclusive
                }
                if (useDebian) auditDisk(dir, "boot", ::log)
                val media = if ((mode == ProbeMode.DIAGNOSTICS || mode == ProbeMode.NET) && useDebian) {
                    runCatching { probeDebupDisk(dir) }
                        .onFailure { log("Debup: ${it.message}") }.getOrNull()
                } else {
                    null
                }
                val net = if (mode == ProbeMode.NET || mode.supervised) {
                    val cm = context.getSystemService(ConnectivityManager::class.java)
                    val servers = cm?.activeNetwork?.let { cm.getLinkProperties(it)?.dnsServers }
                        ?.mapNotNull { it.hostAddress }.orEmpty()
                    selectGuestDns(servers)
                } else {
                    null
                }
                val extra = when {
                    mode == ProbeMode.NET && useDebian && net != null ->
                        umlNetConfigScript(net) + umlDiagnostics(media != null) + umlOnlineScript(media != null)
                    mode == ProbeMode.DIAGNOSTICS && useDebian -> umlDiagnostics(media != null)
                    else -> ""
                }
                try {
                    runUmlBoot(context.applicationContext, runtime, useDebian, disk.target, media, extra, net, mode, { Probe.logLines(logFile, it) }, ::log) { Probe.proc = it }
                    failed = false
                } finally {
                    Probe.proc?.let { process ->
                        if (process.isAlive) {
                            process.destroyForcibly()
                            process.waitFor()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            log(e.stackTraceToString())
        } finally {
            Probe.proc = null
            if (mode.supervised) runtime.finish(failed)
            Probe.running = false
        }
    }
}


@Composable
fun UmlProbeScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val dir = remember { File(context.filesDir, "uml-probe").apply { mkdirs() } }
    val logFile = remember { File(context.cacheDir, "share/uml-probe.log").apply { parentFile?.mkdirs() } }
    val automatic = runtime.umlSelected
    val debian = Probe.debian
    val busy = Probe.running || Probe.growing || Probe.transfer != null
    val disk = remember(dir) { UmlDisk(dir) { _, _, _ -> } }
    var growth by remember(debian, busy) { mutableStateOf(0) }
    val ready = disk.target.isFile
    val version = if (ready) runCatching { disk.version.readText() }.getOrNull() ?: "ext4" else "—"
    fun log(line: String) = Probe.log(logFile, line)

    fun audit(event: String) = auditDisk(dir, event, ::log)

    LaunchedEffect(dir) {
        kotlinx.coroutines.withContext(Dispatchers.IO) { audit("screen opened") }
    }

    fun transfer(action: suspend (UmlDisk) -> Unit) {
        if (Probe.running || Probe.growing || Probe.transfer != null) return
        val job = Probe.scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                val jobContext = coroutineContext
                action(UmlDisk(dir, ::audit) { phase, done, total ->
                    jobContext.ensureActive()
                    if (phase != Probe.phase || done == total || kotlin.math.abs(done - Probe.progress.first) >= 1048576L) {
                        Probe.phase = phase
                        Probe.progress = done to total
                    }
                })
            } catch (e: Exception) {
                log(e.stackTraceToString())
                audit("transfer failed")
            }
        }
        Probe.transfer = job
        job.invokeOnCompletion {
            Probe.progress = 0L to 0L
            Probe.transfer = null
        }
        job.start()
    }

    fun expand(gib: Int) {
        if (Probe.running || Probe.growing || Probe.transfer != null) return
        Probe.growing = true
        Probe.scope.launch {
            try {
                log("UML_GROW_BEGIN GiB=$gib")
                val backup = growUmlStorage(context, dir, disk, gib, ::log) { done, total -> Probe.progress = done to total }
                log("UML_GROW_OK bytes=${disk.target.length()} backup=$backup")
            } catch (e: Exception) {
                log("UML_GROW_FAILED $e")
            } finally {
                Probe.progress = 0L to 0L
                Probe.growing = false
            }
        }
    }

    fun boot(mode: ProbeMode = ProbeMode.NORMAL) {
        if (Probe.running || Probe.growing || Probe.transfer != null || (debian && !ready)) return
        if (mode == ProbeMode.TERMINAL && !runtime.selectUml(true)) return
        if (mode.supervised) runtime.umlRuntime.begin(terminal = mode == ProbeMode.TERMINAL)
        launchBoot(context.applicationContext, runtime.umlRuntime, debian, mode)
    }

    val keys = Modifier.takesPassedKeys().passesKeys()
    OverlayPanel(stringResource(R.string.uml_probe_title), onDismiss, contentWidth = ReadingWidth, scrollsUnderBars = true) {
        FlowRow(
            Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            BracketAction(stringResource(R.string.uml_probe_rootfs_busybox), if (!debian) Palette.accent else Palette.muted, keys) {
                if (!busy) Probe.debian = false
            }
            BracketAction(stringResource(R.string.uml_probe_rootfs_debian13), if (debian) Palette.accent else Palette.muted, keys) {
                if (!busy) Probe.debian = true
            }
            if (debian) {
                if (ready) {
                    val source = if (version == "ext4") version else "v$version"
                    BasicText(
                        stringResource(R.string.linux_installed_size, "$source · ${disk.target.length() / 1048576} MiB"),
                        style = Mono.copy(color = Palette.muted),
                    )
                }
                if (!ready && !busy) {
                    BracketAction(stringResource(R.string.uml_probe_download_rootfs), Palette.accent, keys) {
                        transfer { installer ->
                            installer.ensureInstalled()?.let { log("Installed SHA-256 $it") }
                        }
                    }
                    BracketAction(stringResource(R.string.uml_probe_import), Palette.muted, keys) {
                        val picked = PickActivity.picked()
                        context.startActivity(Intent(context, PickActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        transfer { installer ->
                            val uri = withTimeoutOrNull(PICK_MS) { picked.await() }?.firstOrNull() ?: return@transfer
                            val input = checkNotNull(context.contentResolver.openInputStream(uri))
                            val hash = input.use { installer.install(it) }
                            log("Manual ext4 SHA-256 $hash")
                        }
                    }
                }
                if (!busy) {
                    BracketAction(stringResource(R.string.uml_probe_check_rootfs_update), Palette.muted, keys) {
                        transfer {
                            val next = (version.toIntOrNull() ?: 0) + 1
                            val manifest = umlManifest(next)
                            log(if (manifest == null) "No image v$next" else "Signed image available v${manifest.version}")
                        }
                    }
                }
            }
            if (Probe.growing) {
                BasicText(stringResource(R.string.uml_growth_busy), style = Mono.copy(color = Palette.muted))
            } else if (Probe.transfer != null) {
                BracketAction(stringResource(R.string.linux_cancel), Palette.red, keys) { Probe.transfer?.cancel() }
            } else if (Probe.running) {
                BracketAction(stringResource(R.string.uml_probe_stop), Palette.red, keys) {
                    if (Probe.supervised) runtime.stopUml() else Probe.proc?.let { process ->
                        Probe.scope.launch {
                            runCatching {
                                process.outputStream.write(shutdown(debian).toByteArray())
                                process.outputStream.flush()
                            }.onFailure { log("Stop: ${it.message}") }
                        }
                    }
                }
            } else if (!debian || ready) {
                BracketAction(stringResource(if (debian) R.string.uml_probe_start_debian else R.string.uml_probe_boot), Palette.accent, keys) { boot() }
                if (debian) {
                    BracketAction(stringResource(R.string.uml_probe_diagnostics), Palette.accent, keys) { boot(ProbeMode.DIAGNOSTICS) }
                    BracketAction(stringResource(R.string.uml_probe_net_diagnostics), Palette.accent, keys) { boot(ProbeMode.NET) }
                    BracketAction(stringResource(R.string.uml_terminal_on_demand, if (automatic) "UML" else "PRoot"), if (automatic) Palette.accent else Palette.muted, keys) {
                        if (!runtime.selectUml(!automatic)) log("UML selection busy")
                    }
                    BracketAction(stringResource(R.string.activity_terminal) + " · UML", Palette.accent, keys) { boot(ProbeMode.TERMINAL) }
                    BracketAction(stringResource(R.string.uml_probe_backend_test), Palette.accent, keys) { boot(ProbeMode.BACKEND) }
                    val choices = listOf(2, 4, 8, 16).filter { it * GIB > disk.target.length() }
                    if (choices.isNotEmpty()) {
                        BracketAction(stringResource(R.string.uml_growth_size, growth.takeIf { it > 0 } ?: choices.first()), Palette.muted, keys) {
                            growth = choices[(choices.indexOf(growth) + 1) % choices.size]
                        }
                        if (growth > 0) {
                            BasicText(stringResource(R.string.uml_growth_note), style = Mono.copy(color = Palette.muted))
                            BracketAction(stringResource(R.string.uml_growth_apply, growth), Palette.red, keys) { expand(growth) }
                            BracketAction(stringResource(R.string.linux_cancel), Palette.muted, keys) { growth = 0 }
                        }
                    }
                }
            }
            val shareLabel = stringResource(R.string.uml_probe_share)
            BracketAction(shareLabel, Palette.muted, keys) {
                if (logFile.isFile) {
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", logFile)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send, shareLabel))
                }
            }
        }
        val (done, total) = Probe.progress
        if (total > 0) {
            val phase = when (Probe.phase) {
                DiskPhase.Extract -> R.string.linux_stage_extract
                DiskPhase.Import -> R.string.uml_probe_import
                DiskPhase.Download -> R.string.linux_step_download
            }
            val amount = if (phase == R.string.uml_probe_import) {
                "${done / 1048576} MiB"
            } else {
                "${done / 1048576} / ${total / 1048576} MiB · ${100 * done / total}%"
            }
            BasicText("${stringResource(phase)} · $amount", style = Mono.copy(color = Palette.foreground))
            if (phase != R.string.uml_probe_import) Box(Modifier.fillMaxWidth().height(4.dp).background(Palette.muted)) {
                Box(Modifier.fillMaxWidth(done.toFloat() / total).height(4.dp).background(Palette.accent))
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = LocalPanelScrollEnd.current,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            reverseLayout = true,
        ) {
            items(Probe.lines.size) { index ->
                val line = Probe.lines.getOrNull(Probe.lines.lastIndex - index) ?: return@items
                BasicText(line, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
            }
        }
    }
}

private fun umlProcs(): List<Pair<String, Pair<Int, File>>> =
    File("/proc").listFiles().orEmpty().mapNotNull { dir ->
        val pid = dir.name.toIntOrNull() ?: return@mapNotNull null
        val cmdline = runCatching { File(dir, "cmdline").readText().replace('\u0000', ' ') }.getOrDefault("")
        val name = cmdline.ifBlank { runCatching { File(dir, "comm").readText().trim() }.getOrDefault("") }
        val label = umlProcessLabel(name) ?: return@mapNotNull null
        label to (pid to dir)
    }

private fun hostRssKb(): String {
    val (pid, dir) = umlProcs().firstOrNull { it.first == "kernel" }?.second ?: return "not-found"
    val status = runCatching { File(dir, "status").readText() }.getOrNull() ?: return "not-found"
    val rss = status.lineSequence().firstOrNull { it.startsWith("VmRSS:") }?.trim()
    return if (rss != null) "pid=$pid $rss" else "not-found"
}

private fun hostPssKb(): String {
    val sums = linkedMapOf<String, Long>()
    val unreadable = mutableSetOf<String>()
    for ((label, entry) in umlProcs()) {
        val dir = entry.second
        val rollup = runCatching { File(dir, "smaps_rollup").readText() }.getOrNull()
        val kb = rollup?.let { parsePssKb(it) }
        if (kb != null) sums[label] = (sums[label] ?: 0L) + kb else unreadable.add(label)
    }
    val parts = listOf("kernel", "stub", "relay", "umnet", "passt")
        .filter { it in sums || it in unreadable }
        .map { label ->
            when {
                sums[label] != null && label in unreadable -> "$label=${sums[label]}+unreadable"
                sums[label] != null -> "$label=${sums[label]}"
                else -> "$label=unreadable"
            }
        }
    if (parts.isEmpty()) return "not-found"
    val total = sums.values.sum()
    return (parts + if (unreadable.isEmpty()) "total=$total" else "total-readable=$total").joinToString(" ")
}

private fun hostTcpProbe(marker: String, ip: String, log: (String) -> Unit) {
    try {
        java.net.Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress(ip, 443), 4000)
        }
        log("${marker}_OK")
    } catch (e: Exception) {
        log("${marker}_FAILED ${e.javaClass.simpleName}")
    }
}

private fun hostPssDebug(): String {
    val tokens = mutableListOf<String>()
    for (dir in File("/proc").listFiles().orEmpty()) {
        if (dir.name.toIntOrNull() == null) continue
        val cmdline =
            runCatching { File(dir, "cmdline").readBytes().decodeToString().replace('\u0000', ' ') }.getOrNull()
                ?: continue
        if ("libuml" in cmdline || "libumpasst" in cmdline || "libumnet" in cmdline || cmdline.startsWith("passt")) {
            tokens.add(cmdline.trim().substringBefore(' ').take(40))
        }
    }
    return tokens.take(10).joinToString(" | ").ifEmpty { "none" }
}

internal fun shutdown(debian: Boolean) =
    if (debian) {
        "sync\nmount -n -o remount,ro /dev/ubda / && echo UML_READ_ONLY\n" +
            "perl -e 'syscall(142,0xfee1dead,0x28121969,0x4321fedc,0); die \"poweroff failed\"'\n"
    } else {
        "poweroff -f\n"
    }

internal fun probeCommands(debian: Boolean, extra: String = ""): String {
    val common = "stty -echo 2>/dev/null; PS1=''\necho UML_BOOT_OK_MARKER\nuname -a\nid\ncat /etc/os-release\n"
    if (!debian) return common + shutdown(false)
    val init = umlGuestInitScript()
    return common + """
        $init
        echo "UML_EFFECTIVE_CPUS $(nproc) possible=$(cat /sys/devices/system/cpu/possible 2>/dev/null)"
        echo "UML_EFFECTIVE_RAM_MIB $(awk '/MemTotal/ {print int(${'$'}2/1024)}' /proc/meminfo)"
        echo "UML_EFFECTIVE_MODE $(dmesg 2>/dev/null | grep -o 'Userspace mode: [A-Za-z]*' | tail -1)"
        bash --version
        getconf GNU_LIBC_VERSION
        ps -e -o pid,ppid,comm
        bash -c 'trap "echo UML_SIGNAL_OK" USR1; kill -USR1 $$'
        bash -c '(exec /bin/true) && echo UML_FORK_EXEC_OK'
        perl -Mthreads -e 'print threads->create(sub { "UML_THREADS_OK" })->join(), "\n"'
        if grep -qx UML_PERSIST_V1 /var/lib/uml-probe-state; then echo UML_PERSIST_OK; fi
        printf '%s\n' UML_PERSIST_V1 > /var/lib/uml-probe-state && grep -qx UML_PERSIST_V1 /var/lib/uml-probe-state && echo UML_RW_OK
        sync
    """.trimIndent() + "\n" + extra + shutdown(true)
}

private fun runUmlBoot(
    context: Context,
    runtime: UmlRuntime,
    debian: Boolean,
    debianDisk: File,
    media: File?,
    extra: String,
    net: UmlNetConfig?,
    mode: ProbeMode,
    logLines: (List<String>) -> Unit,
    log: (String) -> Unit,
    onProcess: (Process?) -> Unit,
) {
    val nativeLib = File(context.applicationInfo.nativeLibraryDir)
    val kernel = File(nativeLib, "libuml.so")
    val stub = File(nativeLib, "libumlstub.so")
    log("kernel=${kernel.absolutePath} exists=${kernel.exists()}")
    log("stub=${stub.absolutePath} exists=${stub.exists()}")
    if (!kernel.exists() || !stub.exists()) {
        error("MISSING_BINARIES")
    }
    if (mode == ProbeMode.NET && (!File(nativeLib, "libumnet.so").exists() || !File(nativeLib, "libumpasst.so").exists())) {
        error("MISSING_NET_HELPERS")
    }
    if (mode.supervised && (!File(nativeLib, "libumlrun.so").exists() || !File(nativeLib, "libumpasst.so").exists())) {
        error("MISSING_NET_HELPERS")
    }
    if (mode == ProbeMode.NET) log("NET dns4=${net?.dns4} dns6=${net?.dns6}")
    val dir = File(context.filesDir, "uml-probe").apply { mkdirs() }
    val rootfs = if (debian) debianDisk else File(dir, "rootfs.ext4")
    if (!debian && !rootfs.exists()) {
        val temp = File(dir, "busybox.install")
        context.assets.open("uml/rootfs.ext4").use { input ->
            temp.outputStream().use { output -> input.copyTo(output) }
        }
        check(temp.renameTo(rootfs))
    }
    if (debian) log("UML_EXT4_BEFORE ${validateUmlDisk(rootfs)}")
    if (mode == ProbeMode.NET || mode == ProbeMode.BACKEND) {
        hostTcpProbe("HOST_IPV6_TCP", "2606:4700:4700::1111", log)
        hostTcpProbe("HOST_IPV4_TCP", "1.1.1.1", log)
    }
    log("rootfs=${rootfs.name}")
    if (media != null) log("Debup 5.0.0: verified read-only /dev/ubdb")
    var supervisorDebSize = 0L
    val supervisorMedia = if (mode.supervised) {
        runCatching {
            val deb = context.assets.open("uml/supervisor.deb").use { it.readBytes() }
            supervisorDebSize = deb.size.toLong()
            val sha = java.security.MessageDigest.getInstance("SHA-256").digest(deb)
                .joinToString("") { "%02x".format(it) }
            log("SUPERVISOR_DEB bytes=${deb.size} sha256=$sha")
            probeSupervisorDisk(dir, deb)
        }.getOrElse {
            error("MISSING_SUPERVISOR_DEB ${it.message}")
        }
    } else {
        null
    }
    val supervisorSock = if (mode.supervised) {
        File(dir, "supervisor.sock").apply { delete() }
    } else {
        null
    }
    val initMedia = if (debian) {
        context.assets.open("uml/init.deb").use { probePackageDisk(File(dir, "init.ubd"), it.readBytes()) }
    } else {
        null
    }
    val proc = umlKernelCommand(
        nativeLib, dir, rootfs, media,
        net.takeIf { mode == ProbeMode.NET || mode.supervised },
        supervisorMedia,
        supervisorSock,
        initMedia,
        memoryMib = if (mode.supervised) runtime.activeMemoryMib else runtime.bootMemoryMib,
        cpus = runtime.activeCpus,
        seccomp = runtime.activeSeccomp,
    ).start()
    onProcess(proc)
    val transportSocket = java.util.concurrent.atomic.AtomicReference<LocalSocket?>(null)
    val writes = java.util.concurrent.ArrayBlockingQueue<String>(512)
    val backend = if (mode.supervised) {
        UmlBackend(
            sendFrame = { line ->
                if (!writes.offer(line)) {
                    log("UML_TRANSPORT_QUEUE_FULL")
                    runCatching { transportSocket.get()?.close() }
                }
            },
            onOutput = { id, stream, text ->
                if (mode != ProbeMode.TERMINAL) text.split('\n').forEach { part ->
                    val clean = part.trimEnd('\r')
                    if (clean.isNotEmpty()) log("BACKEND $stream $id $clean")
                }
            },
        )
    } else {
        null
    }
    val seenLines = java.util.Collections.synchronizedList(mutableListOf<String>())
    if (backend != null && supervisorSock != null) {
        val backendClient = backend
        val browser = dev.omalauncher.linux.UmlBrowser(backendClient) { context.openUrl(it) }
        if (mode == ProbeMode.TERMINAL) backendClient.onBrowser = browser::open
        val sockPath = supervisorSock.absolutePath
        thread {
            var connectedSocket: LocalSocket? = null
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            while (System.nanoTime() < deadline && connectedSocket == null) {
                val candidate = LocalSocket()
                try {
                    candidate.connect(LocalSocketAddress(sockPath, LocalSocketAddress.Namespace.FILESYSTEM))
                    connectedSocket = candidate
                } catch (e: Exception) {
                    runCatching { candidate.close() }
                    Thread.sleep(250)
                }
            }
            if (connectedSocket == null) {
                backendClient.disconnect()
                browser.close()
                log("UML_BACKEND_TRANSPORT_FAILED")
                return@thread
            }
            transportSocket.set(connectedSocket)
            val socket = connectedSocket
            val ack = java.util.concurrent.Semaphore(0)
            val writer = thread(name = "uml-serial-writer") {
                try {
                    val out = socket.outputStream
                    while (!backendClient.disconnected) {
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
                    if (!backendClient.disconnected) log("UML_SERIAL_WRITE_FAILED ${e.message}")
                    runCatching { socket.close() }
                }
            }
            log("UML_BACKEND_TRANSPORT_OK")
            try {
                connectedSocket.inputStream.bufferedReader().forEachLine { line ->
                    if (line == "@OK") ack.release() else backendClient.onLine(line.trimEnd('\r'))
                }
            } catch (e: Exception) {
                log("BACKEND_TRANSPORT ${e.javaClass.simpleName}")
            } finally {
                backendClient.disconnect()
                browser.close()
                runCatching { socket.close() }
                ack.release()
                writer.join(2000)
            }
        }
    }
    val reader =
        thread {
            try {
                val input = InputStreamReader(proc.inputStream, Charsets.UTF_8)
                val chars = CharArray(8192)
                var pending = ""
                while (true) {
                    val n = try {
                        input.read(chars)
                    } catch (e: java.io.InterruptedIOException) {
                        continue
                    }
                    if (n < 0) break
                    pending += String(chars, 0, n)
                    val chunk = mutableListOf<String>()
                    var idx = pending.indexOf('\n')
                    while (idx >= 0) {
                        val clean = pending.substring(0, idx).trimEnd('\r')
                        if (clean.isNotEmpty()) {
                            seenLines.add(clean)
                            chunk.add(clean)
                        }
                        pending = pending.substring(idx + 1)
                        idx = pending.indexOf('\n')
                    }
                    if (pending.length > 65536) {
                        chunk.add(pending)
                        pending = ""
                    }
                    logLines(chunk)
                }
                val clean = pending.trimEnd('\r')
                if (clean.isNotEmpty()) {
                    seenLines.add(clean)
                    log(clean)
                }
            } catch (e: Exception) {
                if (proc.isAlive) log("reader:${e.javaClass.simpleName}")
            }
        }
    thread {
        try {
            proc.outputStream.use { out ->
                if (!mode.supervised) out.write(probeCommands(debian, extra).toByteArray())
                out.flush()
                while (proc.isAlive) {
                    Thread.sleep(250)
                }
            }
        } catch (e: Exception) {
            log("stdin:${e.javaClass.simpleName}")
        }
    }
    thread {
        Thread.sleep(3000)
        if (proc.isAlive) {
            log("HOST_RSS ${hostRssKb()}")
            log("HOST_PSS ${hostPssKb()}")
            log("HOST_PSS_DEBUG ${hostPssDebug()}")
        }
    }
    var failed = false
    var acknowledged = false
    if (backend != null) {
        try {
            runBackendStages(backend, proc, seenLines, supervisorDebSize, log)
            if (mode == ProbeMode.TERMINAL) {
                val config = umlNetConfigScript(checkNotNull(net), diagnostics = false)
                val result = backend.exec(config).future.get(20, TimeUnit.SECONDS)
                log("UML_TERMINAL_NETWORK_EXIT=${result.exit}")
                check(result.exit == 0) { "UML network setup failed" }
                if (runtime.phase != UmlRuntime.Phase.Stopping && !backend.disconnected) {
                    backend.ping().get(10, TimeUnit.SECONDS)
                    log("UML_TERMINAL_POST_NETWORK_PONG")
                    if (runtime.publish(backend)) {
                        log("UML_TERMINAL_READY")
                        while (runtime.phase == UmlRuntime.Phase.Ready && proc.isAlive && !backend.disconnected) Thread.sleep(200)
                        log("UML_TERMINAL_PSS_KIB ${hostPssKb()}")
                    }
                }
                failed = runtime.phase != UmlRuntime.Phase.Stopping
            } else if (runtime.phase != UmlRuntime.Phase.Stopping) {
                runBackendTest(backend, log)
                if (runtime.phase != UmlRuntime.Phase.Stopping) runBackendNetStage(backend, net, log)
            }
        } catch (e: Exception) {
            failed = true
            log("UML_BACKEND_FAILED ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            runtime.stop()
            runCatching { backend.quit().get(6, TimeUnit.SECONDS) }
                .onSuccess {
                    acknowledged = true
                    log("UML_BACKEND_STOP_OK")
                }
                .onFailure { log("UML_BACKEND_STOP_UNCONFIRMED") }
            runCatching {
                val wait = if (acknowledged) {
                    "if wait \$(cat /tmp/sup.pid); then echo UML_SUPERVISOR_REAPED; else echo UML_SUPERVISOR_WAIT_FAILED; fi; "
                } else ""
                val line = wait + "cd /; if test -x /usr/lib/debai/uml-shutdown.pl; then exec /usr/lib/debai/uml-shutdown.pl; fi\n"
                proc.outputStream.write((line + shutdown(true)).toByteArray())
                proc.outputStream.flush()
            }.onFailure { log("UML_BACKEND_STOP_IO_FAILED $it") }
        }
    }
    val timeoutSeconds = when (mode) {
        ProbeMode.NET -> 480L
        ProbeMode.BACKEND, ProbeMode.TERMINAL -> 30L
        else -> 90L
    }
    val finished = proc.waitFor(timeoutSeconds, TimeUnit.SECONDS)
    if (!finished) {
        log("TIMEOUT destroying")
        proc.destroy()
        if (!proc.waitFor(5, TimeUnit.SECONDS)) {
            proc.destroyForcibly()
            proc.waitFor(5, TimeUnit.SECONDS)
        }
    }
    backend?.disconnect()
    runCatching { transportSocket.getAndSet(null)?.close() }
    reader.join(5000)
    if (!proc.isAlive) supervisorSock?.delete()
    if (backend != null) {
        val state = if (!proc.isAlive) runCatching { validateUmlDisk(rootfs) }.getOrNull() else null
        log("UML_EXT4_AFTER $state")
        val clean = acknowledged && markerEmitted(seenLines, "UML_SUPERVISOR_REAPED") && state?.clean == true && finished && proc.exitValue() == 0 && markerEmitted(seenLines, "UML_TASKS_DRAINED") &&
            markerEmitted(seenLines, "UML_READ_ONLY")
        failed = failed || !clean
        log(if (clean) "UML_BACKEND_POWERDOWN_OK" else "UML_BACKEND_POWERDOWN_UNVERIFIED")
    }
    check(!proc.isAlive)
    onProcess(null)
    log("EXIT=${runCatching { proc.exitValue() }.getOrNull()}")
    check(!failed) { "UML session failed or shutdown unverified" }
}

private fun awaitSnapshot(backend: UmlBackend, id: String, needle: String, seconds: Long): String {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
    var out = ""
    while (System.nanoTime() < deadline) {
        out = backend.snapshot(id).first
        if (needle in out) return out
        Thread.sleep(200)
    }
    return out
}

internal fun markerEmitted(lines: Collection<String>, marker: String): Boolean = synchronized(lines) {
    lines.any { raw ->
        val line = raw.trim()
        line == marker || (line.endsWith(marker) && line.length - marker.length <= 2)
    }
}

private const val SUPERVISOR_VERSION = "0.1.10"

internal fun supervisorLaunchLine(device: String): String =
    "/usr/lib/debai/uml-supervisor.pl $device > /tmp/supervisor.out 2> /tmp/supervisor.err & " +
        "echo \$! > /tmp/sup.pid; sleep 1; " +
        "if kill -0 \$(cat /tmp/sup.pid) 2>/dev/null; then echo UML_STAGE_SUPERVISOR_STARTED; " +
        "else echo UML_STAGE_SUPERVISOR_START_FAILED; cat /tmp/supervisor.err; fi"

private fun awaitSeen(seen: List<String>, marker: String, seconds: Long): Boolean {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
    while (System.nanoTime() < deadline) {
        if (markerEmitted(seen, marker)) return true
        Thread.sleep(100)
    }
    return markerEmitted(seen, marker)
}

internal fun runBackendStages(
    backend: UmlBackend,
    proc: Process,
    seen: List<String>,
    debSize: Long,
    log: (String) -> Unit,
    bootMode: UmlBootMode = UmlBootMode.Shell,
) {
    fun sendLine(line: String) {
        log("BACKEND_STDIN ${line.take(80)}")
        synchronized(proc.outputStream) {
            proc.outputStream.write((line + "\n").toByteArray())
            proc.outputStream.flush()
        }
    }
    fun stage(id: String, line: String, okMarker: String, failedMarker: String? = null, seconds: Long = 15) {
        sendLine(line)
        var ok = false
        var failed = false
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (System.nanoTime() < deadline && !ok && !failed) {
            ok = markerEmitted(seen, okMarker)
            failed = failedMarker != null && markerEmitted(seen, failedMarker)
            if (!ok && !failed) Thread.sleep(100)
        }
        if (!ok) {
            log("UML_BACKEND_STAGE_${id}_FAILED")
            log("UML_BACKEND_DEBUG ${backendDebugState(proc, seen)}")
            throw IllegalStateException("stage $id failed")
        }
        log("UML_BACKEND_STAGE_${id}_OK")
    }
    var shellReady = false
    val shellDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
    while (!shellReady && System.nanoTime() < shellDeadline) {
        sendLine("echo UML_SHELL_READY")
        shellReady = awaitSeen(seen, "UML_SHELL_READY", 1)
    }
    if (!shellReady) {
        log("UML_BACKEND_STAGE_SHELL_FAILED")
        throw IllegalStateException("guest shell not ready")
    }
    log("UML_BACKEND_STAGE_SHELL_OK")
    synchronized(proc.outputStream) {
        proc.outputStream.write(umlGuestInitScript("UML_STAGE_INIT_OK", bootMode).toByteArray())
        proc.outputStream.flush()
    }
    var initOk = false
    var initFailed = false
    val initDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(75)
    while (System.nanoTime() < initDeadline && !initOk && !initFailed) {
        initOk = markerEmitted(seen, "UML_STAGE_INIT_OK")
        initFailed = markerEmitted(seen, "UML_STAGE_INIT_FAILED")
        if (!initOk && !initFailed) Thread.sleep(100)
    }
    if (!initOk) {
        log("UML_BACKEND_STAGE_INIT_FAILED")
        throw IllegalStateException("guest init failed")
    }
    log("UML_BACKEND_STAGE_INIT_OK")
    if (bootMode == UmlBootMode.Systemd) {
        log("UML_BACKEND_STAGE_SYSTEMD_EXEC")
        val hello =
            runCatching { backend.hello.get(180, TimeUnit.SECONDS) }
                .onFailure { log("UML_BACKEND_SYSTEMD_HELLO_FAILED ${it.javaClass.simpleName}: ${it.message}") }
        if (hello.isFailure) {
            log("UML_BACKEND_DEBUG ${backendDebugState(proc, seen)}")
            throw IllegalStateException("systemd did not start the supervisor")
        }
        log("UML_BACKEND_HELLO_OK")
        return
    }
    sendLine("PS1=''; stty -echo && echo 0 > /proc/sys/kernel/printk && echo UML_STAGE_TTY_OK || echo UML_STAGE_TTY_FAILED")
    var ttyOk = false
    var ttyFailed = false
    val ttyDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
    while (System.nanoTime() < ttyDeadline && !ttyOk && !ttyFailed) {
        ttyOk = markerEmitted(seen, "UML_STAGE_TTY_OK")
        ttyFailed = markerEmitted(seen, "UML_STAGE_TTY_FAILED")
        if (!ttyOk && !ttyFailed) Thread.sleep(100)
    }
    if (!ttyOk) {
        log("UML_BACKEND_STAGE_TTY_FAILED")
        throw IllegalStateException("tty stage not acknowledged")
    }
    log("UML_BACKEND_STAGE_TTY_OK")
    stage(
        "PERSIST",
        "if grep -qx UML_PERSIST_V1 /var/lib/uml-probe-state 2>/dev/null; then echo UML_PERSIST_OK; fi; " +
            "echo UML_PERSIST_V1 > /var/lib/uml-probe-state && echo UML_BOOT_WRITTEN",
        "UML_BOOT_WRITTEN",
    )
    stage("PING", "echo UML_STAGE_PING_OK", "UML_STAGE_PING_OK")
    stage(
        "QUERY",
        "v=\$(dpkg-query -W -f='\${Version}' debai-uml-supervisor 2>/dev/null); " +
            "echo installed=\$v; if test -n \"\$v\" && dpkg --compare-versions \"\$v\" ge $SUPERVISOR_VERSION; " +
            "then echo UML_KEEP_SUPERVISOR; fi; echo UML_STAGE_QUERY_DONE",
        "UML_STAGE_QUERY_DONE",
    )
    if (markerEmitted(seen, "UML_KEEP_SUPERVISOR")) {
        log("UML_BACKEND_STAGE_SUPERVISOR_PRESENT_OK")
    } else {
        stage("MEDIA", "ls -l /dev/ubdc; echo UML_STAGE_MEDIA_OK", "UML_STAGE_MEDIA_OK")
    stage(
        "COPY",
        "timeout 10 head -c $debSize /dev/ubdc > /tmp/supervisor.deb && echo UML_STAGE_COPY_OK || echo UML_STAGE_COPY_FAILED",
        "UML_STAGE_COPY_OK", "UML_STAGE_COPY_FAILED", 20,
    )
    stage(
        "SHA",
        "sha256sum /tmp/supervisor.deb && ls -l /tmp/supervisor.deb && echo UML_STAGE_SHA_OK || echo UML_STAGE_SHA_FAILED",
        "UML_STAGE_SHA_OK", "UML_STAGE_SHA_FAILED",
    )
    stage(
        "INSPECT",
        "timeout 10 dpkg-deb -I /tmp/supervisor.deb > /tmp/sup-inspect.log 2>&1; echo inspect_rc=\$?; head -20 /tmp/sup-inspect.log; echo UML_STAGE_INSPECT_OK",
        "UML_STAGE_INSPECT_OK", seconds = 20,
    )
    stage(
        "SUPERVISOR",
        "timeout 60 dpkg -i /tmp/supervisor.deb && echo UML_STAGE_SUPERVISOR_INSTALLED || echo UML_STAGE_SUPERVISOR_FAILED",
        "UML_STAGE_SUPERVISOR_INSTALLED", "UML_STAGE_SUPERVISOR_FAILED", 75,
    )
    }
    stage(
        "VERIFY",
        "test -x /usr/lib/debai/uml-shutdown.pl && test -x /usr/lib/debai/uml-supervisor.pl && echo UML_STAGE_VERIFY_OK || echo UML_STAGE_VERIFY_FAILED",
        "UML_STAGE_VERIFY_OK", "UML_STAGE_VERIFY_FAILED",
    )
    stage(
        "DEVICES",
        "ls /sys/class/tty; echo ---DEV---; ls -l /dev/ttyS* 2>/dev/null; echo ---DRIVERS---; grep -i serial /proc/tty/drivers; echo ---CONSOLE---; readlink /sys/class/tty/console; echo UML_STAGE_DEVICES_LISTED",
        "UML_STAGE_DEVICES_LISTED",
    )
    sendLine(umlSupervisorDiscoveryLine())
    var device: String? = null
    val deviceDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
    while (System.nanoTime() < deviceDeadline && device == null) {
        device = supervisorDeviceFrom(seen)
        if (device == null) Thread.sleep(100)
    }
    if (device == null) {
        log("UML_BACKEND_STAGE_DEVICE_FAILED")
        log("UML_BACKEND_DEBUG ${backendDebugState(proc, seen)}")
        throw IllegalStateException("no supervisor serial device found")
    }
    log("UML_BACKEND_STAGE_DEVICE_OK $device")
    sendLine(supervisorLaunchLine(device))
    var started = false
    var startFailed = false
    val startDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
    while (System.nanoTime() < startDeadline && !started && !startFailed) {
        started = markerEmitted(seen, "UML_STAGE_SUPERVISOR_STARTED")
        startFailed = markerEmitted(seen, "UML_STAGE_SUPERVISOR_START_FAILED")
        if (!started && !startFailed) Thread.sleep(100)
    }
    if (!started) {
        log("UML_BACKEND_STAGE_START_FAILED")
        log("UML_BACKEND_DEBUG ${backendDebugState(proc, seen)}")
        throw IllegalStateException("supervisor process did not stay up")
    }
    log("UML_BACKEND_STAGE_START_OK")
    backend.hello.get(30, TimeUnit.SECONDS)
    log("UML_BACKEND_HELLO_OK")
}

private fun runBackendTest(backend: UmlBackend, log: (String) -> Unit) {
    val execJob = backend.exec(
        "pwd; printf '%s\\n' \"\$UMLTESTVAR\"",
        env = mapOf("UMLTESTVAR" to "backend-ok"),
        cwd = "/tmp",
    )
    val result = execJob.future.get(15, TimeUnit.SECONDS)
    if (result.exit == 0 && "/tmp" in result.stdout && "backend-ok" in result.stdout) {
        log("UML_BACKEND_EXEC_OK")
    } else {
        log("UML_BACKEND_EXEC_FAILED exit=${result.exit} out=${result.stdout} err=${result.stderr}")
    }
    val order = java.util.Collections.synchronizedList(mutableListOf<String>())
    val slow = backend.exec("sleep 2; echo slow-done")
    slow.future.whenComplete { _, _ -> order.add(slow.id) }
    val fast = backend.exec("echo fast-done")
    fast.future.whenComplete { _, _ -> order.add(fast.id) }
    val fastResult = fast.future.get(15, TimeUnit.SECONDS)
    val slowResult = slow.future.get(15, TimeUnit.SECONDS)
    if (order.toList() == listOf(fast.id, slow.id) && "fast-done" in fastResult.stdout && "slow-done" in slowResult.stdout) {
        log("UML_BACKEND_PARALLEL_OK")
    } else {
        log("UML_BACKEND_PARALLEL_FAILED order=$order")
    }
    val pty = backend.pty("bash --noprofile --norc -i", 31, 91)
    backend.ptyInput(pty.id, "stty size; echo pty-ready\n")
    awaitSnapshot(backend, pty.id, "31 91", 10)
    backend.resize(pty.id, 24, 80)
    backend.ptyInput(pty.id, "stty size\n")
    awaitSnapshot(backend, pty.id, "24 80", 10)
    backend.ptyInput(pty.id, "echo hello-pty\n")
    val ptyOut = awaitSnapshot(backend, pty.id, "hello-pty", 10)
    if ("31 91" in ptyOut && "24 80" in ptyOut && "pty-ready" in ptyOut && "hello-pty" in ptyOut) {
        log("UML_BACKEND_PTY_OK")
    } else {
        log("UML_BACKEND_PTY_FAILED out=$ptyOut")
    }
    backend.ptclose(pty.id)
    runCatching { pty.future.get(10, TimeUnit.SECONDS) }
    val longJob = backend.exec("echo long-started; sleep 30")
    awaitSnapshot(backend, longJob.id, "long-started", 5)
    backend.kill(longJob.id)
    val longResult = longJob.future.get(15, TimeUnit.SECONDS)
    if (longResult.exit < 0) {
        log("UML_BACKEND_CANCEL_OK")
    } else {
        log("UML_BACKEND_CANCEL_FAILED exit=${longResult.exit}")
    }
}

private fun runBackendNetStage(backend: UmlBackend, net: UmlNetConfig?, log: (String) -> Unit) {
    if (net == null) {
        log("UML_BACKEND_STAGE_NET_SKIPPED")
        return
    }
    val job = backend.exec(umlNetConfigScript(net))
    val result = try {
        job.future.get(150, TimeUnit.SECONDS)
    } catch (e: Exception) {
        val (out, err) = backend.snapshot(job.id)
        log("UML_BACKEND_STAGE_NET_FAILED ${e.javaClass.simpleName} out_tail=${out.takeLast(300)} err_tail=${err.takeLast(300)}")
        throw IllegalStateException("network stage via backend failed")
    }
    if (result.exit == 0 && markerEmitted(result.stdout.lines(), "UML_NET_END")) {
        log("UML_BACKEND_STAGE_NET_OK")
    } else {
        log("UML_BACKEND_STAGE_NET_FAILED exit=${result.exit}")
        throw IllegalStateException("network stage via backend failed")
    }
}

private fun backendDebugState(proc: Process, seen: List<String>): String {
    fun childrenOf(parent: Int): List<Pair<Int, String>> =
        File("/proc").listFiles().orEmpty().mapNotNull { dir ->
            val childPid = dir.name.toIntOrNull() ?: return@mapNotNull null
            val stat = runCatching { File(dir, "stat").readText() }.getOrNull() ?: return@mapNotNull null
            val fields = stat.substringAfterLast(')').trim().split(Regex("""\s+"""))
            if (fields.getOrNull(1)?.toIntOrNull() != parent) return@mapNotNull null
            val cmdline = runCatching {
                File(dir, "cmdline").readBytes().decodeToString().replace('\u0000', ' ')
            }.getOrNull().orEmpty()
            childPid to cmdline.trim().substringBefore(' ').take(32)
        }
    val appPid = Os.getpid()
    val direct = childrenOf(appPid)
    val launcherPid = direct.firstOrNull { "libumlrun" in it.second || "libumnet" in it.second }?.first
    val level2 = launcherPid?.let { childrenOf(it) }.orEmpty()
    val kernelPid = level2.firstOrNull { "libuml" in it.second }?.first
    val level3 = kernelPid?.let { childrenOf(it) }.orEmpty()
    val tail = synchronized(seen) { seen.takeLast(3) }
    return "alive=${proc.isAlive} seen=${seen.size} last=$tail app=$appPid direct=$direct launcherChildren=$level2 kernelChildren=$level3"
}
