package dev.omalauncher.ui.settings

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.LocalPanelScrollEnd
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.passesKeys
import dev.omalauncher.ui.takesPassedKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@Composable
fun UmlProbeScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lines = remember { mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val logFile = remember { File(context.cacheDir, "uml-probe.log") }
    fun log(line: String) {
        lines.add(line)
        while (lines.size > 500) lines.removeAt(0)
        try {
            logFile.appendText(line + "\n")
        } catch (e: Exception) {
            // The on-screen log remains the record if the cache is unavailable.
        }
    }
    var proc by remember { mutableStateOf<Process?>(null) }
    OverlayPanel(stringResource(R.string.uml_probe_title), onDismiss, contentWidth = ReadingWidth, scrollsUnderBars = true) {
        Row(Modifier.padding(top = 8.dp)) {
            BracketAction(
                stringResource(if (busy) R.string.packages_loading else R.string.uml_probe_boot),
                Palette.accent,
                Modifier
                    .takesPassedKeys()
                    .passesKeys(),
            ) {
                if (!busy) {
                    busy = true
                    scope.launch(Dispatchers.IO) {
                        try {
                            runUmlBoot(context, { line -> log(line) }) { started -> proc = started }
                        } catch (e: Exception) {
                            log("ERROR ${e.javaClass.simpleName}: ${e.message}")
                        } finally {
                            withContext(Dispatchers.Main) {
                                busy = false
                                proc = null
                            }
                        }
                    }
                }
            }
            BracketAction(
                stringResource(R.string.uml_probe_stop),
                Palette.red,
                Modifier
                    .padding(start = 12.dp)
                    .takesPassedKeys()
                    .passesKeys(),
            ) {
                proc?.destroyForcibly()
            }
            BracketAction(
                stringResource(R.string.uml_probe_share),
                Palette.muted,
                Modifier
                    .padding(start = 12.dp)
                    .takesPassedKeys()
                    .passesKeys(),
            ) {
                val send =
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, lines.joinToString("\n"))
                    }
                context.startActivity(Intent.createChooser(send, context.getString(R.string.uml_probe_share)))
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = LocalPanelScrollEnd.current,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(lines) { line ->
                BasicText(line, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
            }
        }
    }
}

private fun runUmlBoot(
    context: Context,
    log: (String) -> Unit,
    onProcess: (Process?) -> Unit,
) {
    val nativeLib = File(context.applicationInfo.nativeLibraryDir)
    val kernel = File(nativeLib, "libuml.so")
    val stub = File(nativeLib, "libumlstub.so")
    log("kernel=${kernel.absolutePath} exists=${kernel.exists()}")
    log("stub=${stub.absolutePath} exists=${stub.exists()}")
    if (!kernel.exists() || !stub.exists()) {
        log("MISSING_BINARIES")
        return
    }
    val dir = File(context.filesDir, "uml-probe").apply { mkdirs() }
    val rootfs = File(dir, "rootfs.ext4")
    if (!rootfs.exists()) {
        context.assets.open("uml/rootfs.ext4").use { input ->
            rootfs.outputStream().use { output -> input.copyTo(output) }
        }
        log("rootfs extracted bytes=${rootfs.length()}")
    }
    val builder =
        ProcessBuilder(
            kernel.absolutePath,
            "mem=256M",
            "stub_exe=${stub.absolutePath}",
            "ubd0=${rootfs.absolutePath}",
            "root=/dev/ubda",
            "rw",
            "init=/bin/sh",
            "initcall_debug",
            "con=null",
            "con0=fd:0,fd:1",
        )
    builder.environment().apply {
        put("TMPDIR", File(dir, "tmp").apply { mkdirs() }.absolutePath)
        put("HOME", dir.absolutePath)
    }
    val proc = builder.redirectErrorStream(true).start()
    onProcess(proc)
    val reader =
        thread {
            try {
                proc.inputStream.bufferedReader().forEachLine { line -> log(line) }
            } catch (e: Exception) {
                log("reader:${e.javaClass.simpleName}")
            }
        }
    thread {
        try {
            proc.outputStream.use { out ->
                out.write("echo UML_BOOT_OK_MARKER\nuname -a\nid\npoweroff -f\n".toByteArray())
                out.flush()
                while (proc.isAlive) {
                    Thread.sleep(250)
                }
            }
        } catch (e: Exception) {
            log("stdin:${e.javaClass.simpleName}")
        }
    }
    val finished = proc.waitFor(90, TimeUnit.SECONDS)
    if (!finished) {
        log("TIMEOUT destroying")
        proc.destroyForcibly()
        proc.waitFor(5, TimeUnit.SECONDS)
    }
    reader.join(2000)
    onProcess(null)
    log("EXIT=${runCatching { proc.exitValue() }.getOrNull()}")
}
