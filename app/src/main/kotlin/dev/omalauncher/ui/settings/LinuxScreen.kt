package dev.omalauncher.ui.settings

import dev.omalauncher.ui.LocalPanelScrollEnd
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import dev.omalauncher.linux.UmlRuntime
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.Runtime
import dev.omalauncher.R
import dev.omalauncher.linux.AGENTS
import dev.omalauncher.linux.JobState
import dev.omalauncher.linux.LinuxState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import dev.omalauncher.system.hasPermission
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.JobLog
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.card
import dev.omalauncher.ui.passesKeys
import dev.omalauncher.ui.takesPassedKeys

@Composable
internal fun umlStatus(runtime: Runtime): String {
    val phase by runtime.umlRuntime.state.collectAsState()
    val label = when (phase) {
        UmlRuntime.Phase.Idle -> R.string.settings_linux_stopped
        UmlRuntime.Phase.Starting -> R.string.linux_session_starting
        UmlRuntime.Phase.Ready -> R.string.uml_ready
        UmlRuntime.Phase.Stopping -> R.string.uml_stopping
        UmlRuntime.Phase.Error -> R.string.settings_linux_failed
    }
    return "UML · " + stringResource(label)
}

@Composable
private fun BackendChoice(runtime: Runtime, onStorage: () -> Unit) {
    val selected = runtime.umlSelected
    val phase by runtime.umlRuntime.state.collectAsState()
    val scope = rememberCoroutineScope()
    val disk = runtime.umlDisk.target
    val keys = Modifier.takesPassedKeys().passesKeys()
    var blocked by remember(phase, selected) { mutableStateOf(false) }
    var info by remember(phase, selected) { mutableStateOf("") }
    val failed = stringResource(R.string.settings_linux_failed)
    LaunchedEffect(phase, selected) {
        if (selected && phase == UmlRuntime.Phase.Ready) {
            info = runCatching {
                val result = runtime.commands.run("cat /etc/debian_version && uname -srmo && df -h /", 15)
                if (result.code == 0) result.out else failed
            }.getOrDefault(failed)
        }
    }
    Column(Modifier.card(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val stable = "PRoot"
            BracketAction(stable, if (!selected) Palette.accent else Palette.muted, keys) {
                blocked = !runtime.selectUml(false)
            }
            BracketAction(stringResource(R.string.uml_terminal_on_demand, "UML"), if (selected) Palette.accent else Palette.muted, keys) {
                if (!disk.isFile) onStorage() else blocked = !runtime.selectUml(true)
            }
        }
        if (blocked) BasicText(stringResource(R.string.linux_job_waiting), style = Mono.copy(color = Palette.red))
        if (selected) {
            BasicText(umlStatus(runtime), style = Mono.copy(color = Palette.accent))
            BasicText(stringResource(R.string.linux_installed_size, formatSize(disk.length())), style = Mono.copy(color = Palette.muted))
            if (info.isNotBlank()) BasicText(info, style = Mono.copy(fontSize = TextSize.Small))
            val running = phase == UmlRuntime.Phase.Starting || phase == UmlRuntime.Phase.Ready || phase == UmlRuntime.Phase.Stopping
            val memory by runtime.umlRuntime.configuredMemory.collectAsState()
            val active = runtime.umlRuntime.activeMemoryMib
            val context = LocalContext.current
            val available = remember(memory, phase) {
                val info = android.app.ActivityManager.MemoryInfo()
                context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(info)
                (info.availMem - info.threshold).coerceAtLeast(0) / 1048576
            }
            BasicText(stringResource(R.string.uml_memory) + " · " + stringResource(R.string.uml_memory_configured) + " $memory MiB", style = Mono.copy(fontSize = TextSize.Small, color = Palette.muted))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (mib in dev.omalauncher.linux.UML_MEMORY_CHOICES) {
                    val label = if (mib >= 1024) "${mib / 1024}G" else "${mib}M"
                    BracketAction(label, if (mib == memory) Palette.accent else Palette.muted, keys) {
                        blocked = !runtime.selectUmlMemoryForNextBoot(mib)
                    }
                }
            }
            if (memory > available) BasicText("⚠ " + stringResource(R.string.uml_memory_low) + " · $available MiB < $memory MiB", style = Mono.copy(fontSize = TextSize.Small, color = Palette.red))
            if (phase == UmlRuntime.Phase.Ready || phase == UmlRuntime.Phase.Stopping) {
                BasicText(stringResource(R.string.uml_memory_active) + " · $active MiB", style = Mono.copy(fontSize = TextSize.Small, color = Palette.muted))
            }
            if (running && active != memory) BasicText(stringResource(R.string.uml_memory_running) + " → $memory MiB", style = Mono.copy(fontSize = TextSize.Small, color = Palette.muted))
            val cpus by runtime.umlRuntime.configuredCpus.collectAsState()
            val seccomp by runtime.umlRuntime.configuredSeccomp.collectAsState()
            val activeCpus = runtime.umlRuntime.activeCpus
            val activeSeccomp = runtime.umlRuntime.activeSeccomp
            BasicText(stringResource(R.string.uml_cpus, cpus) + " · " + stringResource(R.string.uml_mode) + " " + stringResource(if (seccomp) R.string.uml_seccomp else R.string.uml_ptrace), style = Mono.copy(fontSize = TextSize.Small, color = Palette.muted))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (n in dev.omalauncher.linux.UML_CPU_CHOICES) {
                    BracketAction(stringResource(R.string.uml_cpus, n), if (n == cpus) Palette.accent else Palette.muted, keys) {
                        blocked = !runtime.selectUmlCpusForNextBoot(n)
                    }
                }
                BracketAction(stringResource(R.string.uml_seccomp), if (seccomp) Palette.accent else Palette.muted, keys) {
                    blocked = !runtime.selectUmlSeccompForNextBoot(true)
                }
                BracketAction(stringResource(R.string.uml_ptrace), if (!seccomp) Palette.accent else Palette.muted, keys) {
                    blocked = !runtime.selectUmlSeccompForNextBoot(false)
                }
            }
            if (!seccomp) BasicText("⚠ " + stringResource(R.string.uml_ptrace_single), style = Mono.copy(fontSize = TextSize.Small, color = Palette.red))
            if (phase == UmlRuntime.Phase.Ready || phase == UmlRuntime.Phase.Stopping) {
                BasicText(stringResource(R.string.uml_memory_active) + " · vCPU $activeCpus · " + stringResource(if (activeSeccomp) R.string.uml_seccomp else R.string.uml_ptrace), style = Mono.copy(fontSize = TextSize.Small, color = Palette.muted))
            }
            var growing by remember { mutableStateOf(false) }
            var growMessage by remember { mutableStateOf("") }
            var growBackup by remember { mutableStateOf<String?>(null) }
            var growError by remember { mutableStateOf<String?>(null) }
            var growProgress by remember { mutableStateOf<Pair<Long, Long>?>(null) }
            val storageScope = rememberCoroutineScope()
            val usage = remember(disk, growing) { runCatching { dev.omalauncher.linux.ext4Usage(disk) }.getOrNull() }
            val androidFree = remember(disk, growing) { disk.parentFile?.usableSpace ?: 0L }
            BasicText(stringResource(R.string.uml_storage), style = Mono.copy(fontSize = TextSize.Small, color = Palette.muted))
            if (usage != null) BasicText(stringResource(R.string.uml_storage_usage, formatSize(usage.used), formatSize(usage.available)), style = Mono.copy(fontSize = TextSize.Small))
            BasicText(stringResource(R.string.uml_storage_android, formatSize(androidFree)), style = Mono.copy(fontSize = TextSize.Small, color = Palette.muted))
            if (running) BasicText(stringResource(R.string.uml_storage_running), style = Mono.copy(fontSize = TextSize.Small, color = Palette.muted))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (gib in dev.omalauncher.linux.UML_STORAGE_CHOICES) {
                    if (gib * dev.omalauncher.linux.GIB <= disk.length()) continue
                    BracketAction("${gib}G", Palette.accent, keys) {
                        if (running || growing) return@BracketAction
                        growing = true
                        growMessage = ""
                        growBackup = null
                        growError = null
                        storageScope.launch(Dispatchers.IO) {
                            var last = 0L
                            try {
                                val backup = dev.omalauncher.ui.settings.growUmlStorage(
                                    context, File(context.filesDir, "uml-probe"), runtime.umlDisk, gib,
                                    { line -> growMessage = line.take(140) },
                                ) { done, total ->
                                    if (done - last >= 16777216L || done == total) {
                                        last = done
                                        growProgress = done to total
                                    }
                                }
                                growBackup = backup.name
                            } catch (e: Exception) {
                                growError = e.message ?: e.toString()
                            } finally {
                                growProgress = null
                                growing = false
                            }
                        }
                    }
                }
            }
            if (growing) BasicText(
                stringResource(R.string.uml_storage_progress, formatSize(growProgress?.first ?: 0L), formatSize(growProgress?.second ?: 0L)),
                style = Mono.copy(fontSize = TextSize.Small),
            )
            growBackup?.let { BasicText(stringResource(R.string.uml_storage_backup, it), style = Mono.copy(fontSize = TextSize.Small)) }
            growError?.let { BasicText(stringResource(R.string.uml_storage_failed) + " " + it, style = Mono.copy(fontSize = TextSize.Small, color = Palette.red)) }
            if (growMessage.isNotBlank()) BasicText(growMessage, style = Mono.copy(fontSize = TextSize.Small))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                when (phase) {
                    UmlRuntime.Phase.Ready, UmlRuntime.Phase.Starting ->
                        BracketAction(stringResource(R.string.linux_stop), Palette.red, keys, runtime::stopUml)
                    UmlRuntime.Phase.Idle, UmlRuntime.Phase.Error ->
                        BracketAction(stringResource(R.string.uml_probe_start_debian), Palette.accent, keys) {
                            scope.launch {
                                runCatching { runtime.umlRuntime.terminal() }.onFailure { info = failed }
                            }
                        }
                    UmlRuntime.Phase.Stopping -> Unit
                }
                BracketAction(stringResource(R.string.uml_probe_title), Palette.muted, keys, onStorage)
            }
            BasicText(stringResource(R.string.uml_proot_only), style = Mono.copy(fontSize = TextSize.Small, color = Palette.muted))
        }
    }
}

@Composable
fun LinuxScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
    onStorage: () -> Unit,
) {
    val state by runtime.bootstrap.state.collectAsState()
    OverlayPanel(stringResource(R.string.linux_title), onDismiss, contentWidth = ReadingWidth, scrollsUnderBars = true) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(LocalPanelScrollEnd.current).padding(horizontal = 4.dp)) {
            if (runtime.umlAvailable || runtime.umlSelected) {
                BackendChoice(runtime, onStorage)
                Spacer(Modifier.height(8.dp))
            }
            if (!runtime.umlSelected) when (val s = state) {
                LinuxState.Checking -> BasicText(stringResource(R.string.settings_checking), style = Mono.copy(color = Palette.muted))
                LinuxState.NotInstalled -> InstallOffer(runtime)
                is LinuxState.Installing, is LinuxState.Failed -> LinuxProgress(s, runtime.bootstrap.chosenAgents, runtime::retryLinux, runtime::cancelLinux.takeIf { runtime.bootstrap.cancellable })
                LinuxState.Installed -> Installed(runtime)
                LinuxState.Removing -> BasicText(stringResource(R.string.linux_removing), style = Mono.copy(color = Palette.accent))
            }
        }
    }
}

/**
 * Android 13+ asks to post notifications. Its answer may never come back: on the welcome screen, becoming the home app
 * moves home to a new task, away from the dialog.
 */
@Composable
fun rememberLinuxInstall(runtime: Runtime): (List<String>) -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return { bins ->
        runtime.installLinux(AGENTS.filter { it.bin in bins })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !context.hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
private fun InstallOffer(runtime: Runtime) {
    var picked by rememberSaveable { mutableStateOf(listOf(AGENTS.first().bin)) }
    val install = rememberLinuxInstall(runtime)
    BasicText(stringResource(R.string.linux_offer_title), style = Mono.copy(fontSize = TextSize.Large))
    Spacer(Modifier.height(8.dp))
    BasicText(
        stringResource(R.string.linux_offer_body),
        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
    )
    Spacer(Modifier.height(16.dp))
    PrimaryButton(if (picked.isEmpty()) stringResource(R.string.linux_install) else pluralStringResource(R.plurals.linux_install_with_agents, picked.size, picked.size), Modifier.takesPassedKeys().passesKeys()) {
        install(picked)
    }
    Spacer(Modifier.height(24.dp))
    AgentPicker(picked) { bin -> picked = if (bin in picked) picked - bin else picked + bin }
}

@Composable
private fun Installed(runtime: Runtime) {
    var size by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { size = withContext(Dispatchers.IO) { diskUsage(runtime.proot.rootfs) } }
    var confirm by remember { mutableStateOf(false) }
    Row(
        Modifier.card(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(stringResource(R.string.linux_arch), style = Mono.copy(fontSize = TextSize.Item))
            BasicText(
                stringResource(R.string.linux_installed_size, size?.let(::formatSize) ?: stringResource(R.string.linux_measuring)),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    RunningRow(runtime)
    if (runtime.gpu.supported && !runtime.linuxStopped) {
        Spacer(Modifier.height(8.dp))
        GpuRow(runtime)
    }
    Spacer(Modifier.height(8.dp))
    CpuPinningRow(runtime)
    Spacer(Modifier.height(16.dp))
    val ask = remember { FocusRequester() }
    val cancel = remember { FocusRequester() }
    if (!confirm) {
        BracketAction(stringResource(R.string.linux_remove), Palette.red, Modifier.focusRequester(ask).passesKeys(cancel)) { confirm = true }
    } else {
        Column(
            Modifier.card(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicText(stringResource(R.string.linux_remove_ask), style = Mono.copy(color = Palette.red))
            BasicText(
                stringResource(R.string.linux_remove_body),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            )
            Row {
                BracketAction(stringResource(R.string.linux_remove_confirm), Palette.red, Modifier.passesKeys(), runtime::removeLinux)
                BracketAction(stringResource(R.string.linux_cancel), Palette.muted, Modifier.focusRequester(cancel).passesKeys(ask)) { confirm = false }
            }
        }
    }
}

@Composable
private fun RunningRow(runtime: Runtime) {
    val stopped = runtime.linuxStopped
    val running = runtime.linuxRunning
    var asked by remember { mutableStateOf(false) }
    val confirm = asked && running && !stopped
    Column(Modifier.card(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(stringResource(R.string.linux_session_title), style = Mono.copy(fontSize = TextSize.Item))
                val status =
                    when {
                        stopped -> R.string.linux_session_stopped
                        running -> R.string.linux_session_running
                        else -> R.string.linux_session_starting
                    }
                BasicText(
                    stringResource(status),
                    style = Mono.copy(color = if (running) Palette.green else Palette.muted, fontSize = TextSize.Small),
                )
            }
            val passed = Modifier.takesPassedKeys().passesKeys()
            when {
                stopped -> BracketAction(stringResource(R.string.linux_start), Palette.accent, passed, runtime::startLinux)
                running && !confirm -> BracketAction(stringResource(R.string.linux_stop), Palette.red, passed) { asked = true }
            }
        }
        if (confirm) {
            BasicText(stringResource(R.string.linux_stop_ask), style = Mono.copy(color = Palette.red))
            BasicText(
                stringResource(R.string.linux_stop_body),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            )
            Row {
                BracketAction(stringResource(R.string.linux_stop_confirm), Palette.red, Modifier.takesPassedKeys().passesKeys()) {
                    asked = false
                    runtime.stopLinux()
                }
                BracketAction(stringResource(R.string.linux_cancel), Palette.muted, Modifier.passesKeys()) { asked = false }
            }
        }
    }
}

@Composable
private fun GpuRow(runtime: Runtime) {
    val gpu = runtime.gpu
    val state = gpu.state
    val status =
        when {
            state is JobState.Working -> stringResource(R.string.linux_job_working, stringResource(state.action))
            gpu.active -> stringResource(R.string.linux_gpu_on, gpu.device ?: "GPU")
            gpu.wanted && state is JobState.Failed -> stringResource(R.string.linux_gpu_off_failed)
            gpu.wanted -> stringResource(R.string.linux_gpu_waiting)
            state is JobState.Failed -> stringResource(R.string.linux_gpu_failed)
            else -> stringResource(R.string.linux_gpu_offer, gpu.driverLabel)
        }
    Column(Modifier.card()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(stringResource(R.string.linux_gpu_title), style = Mono.copy(fontSize = TextSize.Item))
                BasicText(
                    status,
                    style = Mono.copy(color = if (gpu.active) Palette.green else Palette.muted, fontSize = TextSize.Small),
                )
            }
            val passed = Modifier.takesPassedKeys().passesKeys()
            when {
                state is JobState.Working -> {}
                gpu.wanted -> {
                    if (state is JobState.Failed) BracketAction(stringResource(R.string.linux_retry), Palette.accent, passed) { runtime.setGpu(true) }
                    BracketAction(stringResource(R.string.linux_gpu_turn_off), Palette.red, passed) { runtime.setGpu(false) }
                }
                else -> BracketAction(stringResource(R.string.linux_gpu_turn_on), Palette.accent, passed) { runtime.setGpu(true) }
            }
        }
        JobLog(state)
    }
}

@Composable
private fun CpuPinningRow(runtime: Runtime) {
    val proot = runtime.proot
    val on = proot.cpuPinning
    Row(Modifier.card(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            BasicText(stringResource(R.string.linux_cpu_pinning_title), style = Mono.copy(fontSize = TextSize.Item))
            BasicText(
                stringResource(if (on) R.string.linux_cpu_pinning_on else R.string.linux_cpu_pinning_off),
                style = Mono.copy(color = if (on) Palette.green else Palette.muted, fontSize = TextSize.Small),
            )
        }
        val passed = Modifier.takesPassedKeys().passesKeys()
        if (on) {
            BracketAction(stringResource(R.string.linux_gpu_turn_off), Palette.red, passed) { proot.changeCpuPinning(false) }
        } else {
            BracketAction(stringResource(R.string.linux_gpu_turn_on), Palette.accent, passed) { proot.changeCpuPinning(true) }
        }
    }
}

/** The rootfs is full of absolute guest links. */
private fun diskUsage(dir: File): Long {
    var total = 0L
    runCatching {
        Files.walkFileTree(
            dir.toPath(),
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(
                    file: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    if (attrs.isRegularFile) total += attrs.size()
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(
                    file: Path,
                    exc: IOException,
                ) = FileVisitResult.CONTINUE
            },
        )
    }
    return total
}

private fun formatSize(bytes: Long): String =
    if (bytes >= 1L shl 30) "%.1f GB".format(bytes / (1L shl 30).toDouble()) else "${bytes shr 20} MB"
