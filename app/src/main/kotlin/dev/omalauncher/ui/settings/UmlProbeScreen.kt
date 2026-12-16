package dev.omalauncher.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.HttpURLConnection
import android.os.StatFs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.PickActivity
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
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.InputStreamReader
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val PICK_MS = 110_000L
private const val ROOTFS_RELEASE_BASE = "https://github.com/Ruraam/DebAI-Launcher/releases/download/rootfs-v1.0.0"
private const val ROOTFS_ASSET = "debian-trixie-arm64.ext4"
private const val ROOTFS_SHA_ASSET = "debian-trixie-arm64.ext4.sha256"

@Composable
fun UmlProbeScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lines = remember { mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }
    var proc by remember { mutableStateOf<Process?>(null) }
    var rootfsChoice by remember { mutableStateOf<String?>(null) }
    var downloadBusy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val logFile = remember { File(context.cacheDir, "uml-probe.log") }
    val dir = remember { File(context.filesDir, "uml-probe").apply { mkdirs() } }
    fun log(line: String) {
        lines.add(line)
        while (lines.size > 2000) lines.removeAt(0)
        try {
            logFile.appendText(line + "\n")
        } catch (e: Exception) {
            // The on-screen log remains the record if the cache is unavailable.
        }
    }
    fun ensureDebianRootfs() {
        val debian = File(dir, "debian13.ext4")
        if (debian.exists()) return
        if (context.assets.getAssetNames().contains("uml/debian13.ext4")) return
        scope.launch {
            val target = importRootfs(context, runtime, dir, debian)
            if (target != null) log("debian rootfs imported ${target.name}")
        }
    }
    fun startRootfsDownload() {
        if (downloadBusy) return
        val target = File(dir, "debian13.ext4")
        if (target.exists()) {
            log("debian rootfs already installed")
            return
        }
        val stat = StatFs(context.filesDir.path)
        if (stat.availableBytes < 800_000_000L) {
            log("not enough disk space: free=${stat.availableBytes}")
            return
        }
        downloadBusy = true
        log("downloading $ROOTFS_ASSET")
        thread {
            val ok = downloadRootfsImage(context, target, log)
            downloadBusy = false
            if (ok) {
                log("debian rootfs installed bytes=${target.length()}")
            } else {
                target.delete()
                log("debian rootfs download failed")
            }
        }
    }
    fun startBoot() {
        if (busy) return
        busy = true
        scope.launch(Dispatchers.IO) {
            try {
                runUmlBoot(context, rootfsChoice, { line -> log(line) }) { started -> proc = started }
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
    val rootfsReady = File(dir, "debian13.ext4").exists()
    OverlayPanel(stringResource(R.string.uml_probe_title), onDismiss, contentWidth = ReadingWidth, scrollsUnderBars = true) {
        FlowRow(
            Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            BracketAction(
                stringResource(R.string.uml_probe_rootfs_busybox),
                if (rootfsChoice == "busybox") Palette.accent else Palette.muted,
                Modifier
                    .takesPassedKeys()
                    .passesKeys(),
            ) {
                rootfsChoice = "busybox"
            }
            BracketAction(
                stringResource(R.string.uml_probe_rootfs_debian13),
                if (rootfsChoice == "debian13") Palette.accent else Palette.muted,
                Modifier
                    .takesPassedKeys()
                    .passesKeys(),
            ) {
                rootfsChoice = "debian13"
                ensureDebianRootfs()
            }
            BracketAction(
                stringResource(R.string.uml_probe_download_rootfs),
                Palette.accent,
                Modifier
                    .takesPassedKeys()
                    .passesKeys(),
            ) {
                if (!downloadBusy) startRootfsDownload()
            }
            BracketAction(
                stringResource(R.string.uml_probe_start_debian),
                if (rootfsReady) Palette.accent else Palette.muted,
                Modifier
                    .takesPassedKeys()
                    .passesKeys(),
            ) {
                if (rootfsReady) {
                    rootfsChoice = "debian13"
                    startBoot()
                }
            }
            BracketAction(
                stringResource(R.string.uml_probe_check_rootfs_update),
                Palette.muted,
                Modifier
                    .takesPassedKeys()
                    .passesKeys(),
            ) {
                checkRootfsUpdate(context, dir, log)
            }
            BracketAction(
                stringResource(if (busy) R.string.packages_loading else R.string.uml_probe_boot),
                Palette.accent,
                Modifier
                    .takesPassedKeys()
                    .passesKeys(),
            ) {
                if (!busy) startBoot()
            }
            BracketAction(
                stringResource(R.string.uml_probe_stop),
                Palette.red,
                Modifier
                    .takesPassedKeys()
                    .passesKeys(),
            ) {
                proc?.destroyForcibly()
            }
            BracketAction(
                stringResource(R.string.uml_probe_share),
                Palette.muted,
                Modifier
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

private fun hostRssKb(): String {
    for (dir in File("/proc").listFiles().orEmpty()) {
        val pid = dir.name.toIntOrNull() ?: continue
        val cmdline =
            runCatching { File(dir, "cmdline").readBytes().decodeToString().replace('\u0000', ' ') }.getOrNull()
                ?: continue
        if ("libuml" !in cmdline) continue
        val status = runCatching { File(dir, "status").readText() }.getOrNull() ?: continue
        val rss = status.lineSequence().firstOrNull { it.startsWith("VmRSS:") }?.trim()
        if (rss != null) return "pid=$pid $rss"
    }
    return "not-found"
}

private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private fun expectedRootfsSha(context: Context): String? {
    return try {
        val url = URL(ROOTFS_RELEASE_BASE + "/" + ROOTFS_SHA_ASSET)
        val text = url.openStream().bufferedReader().use { it.readText() }
        text.trim().split(" ")[0].takeIf { it.length == 64 }
    } catch (e: Exception) {
        null
    }
}

private fun checkRootfsUpdate(context: Context, dir: File, log: (String) -> Unit) {
    val target = File(dir, "debian13.ext4")
    if (!target.exists()) {
        log("no debian rootfs installed")
        return
    }
    val expected = expectedRootfsSha(context)
    if (expected == null) {
        log("cannot read the expected sha256 from the release")
        return
    }
    val actual = sha256(target)
    if (actual != expected) {
        log("update available: $actual")
    } else {
        log("rootfs up to date")
    }
}

private fun downloadRootfsImage(
    context: Context,
    target: File,
    log: (String) -> Unit,
): Boolean {
    return try {
        val url = URL(ROOTFS_RELEASE_BASE + "/" + ROOTFS_ASSET)
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 60000
        conn.instanceFollowRedirects = true
        conn.connect()
        val total = conn.contentLength
        target.outputStream().use { out ->
            val input = conn.inputStream
            val buffer = ByteArray(65536)
            var read = input.read(buffer)
            while (read >= 0) {
                out.write(buffer, 0, read)
                out.flush()
                log("downloaded ${target.length()}/$total")
                read = input.read(buffer)
            }
        }
        val shaText = URL(ROOTFS_RELEASE_BASE + "/" + ROOTFS_SHA_ASSET).openStream().bufferedReader().use { it.readText() }
        val expected = shaText.trim().split(" ")[0]
        val actual = sha256(target)
        if (actual != expected) {
            target.delete()
            log("sha mismatch: expected $expected actual $actual")
            return false
        }
        log("sha verified: $actual")
        true
    } catch (e: Exception) {
        log("download error:${e.javaClass.simpleName}:${e.message}")
        return false
    }
}

private fun runUmlBoot(
    context: Context,
    choice: String?,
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
    val debian = File(dir, "debian13.ext4")
    if (!debian.exists()) {
        try {
            context.assets.open("uml/debian13.ext4").use { input ->
                debian.outputStream().use { output -> input.copyTo(output) }
            }
            log("debian rootfs extracted bytes=${debian.length()}")
        } catch (e: Exception) {
            log("debian asset unavailable:${e.javaClass.simpleName}")
        }
    }
    val busybox = File(dir, "rootfs.ext4")
    if (!busybox.exists()) {
        try {
            context.assets.open("uml/rootfs.ext4").use { input ->
                busybox.outputStream().use { output -> input.copyTo(output) }
            }
            log("busybox rootfs extracted bytes=${busybox.length()}")
        } catch (e: Exception) {
            log("busybox asset unavailable:${e.javaClass.simpleName}")
        }
    }
    val rootfs =
        when (choice) {
            null -> if (debian.exists() && debian.length() > 0) debian else busybox.takeIf { it.exists() && it.length() > 0 }
            "busybox" -> busybox.takeIf { it.exists() && it.length() > 0 }
            "debian13" -> debian.takeIf { it.exists() && it.length() > 0 }
            else -> null
        }
    if (rootfs == null) {
        val what = when (choice) {
            "busybox" -> "BusyBox"
            "debian13" -> "Debian 13"
            else -> "rootfs"
        }
        log("no $what rootfs; import it with the image picker")
        return
    }
    log("rootfs=${rootfs.name}")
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
                InputStreamReader(proc.inputStream, Charsets.UTF_8).buffered(8192).forEachLine { line ->
                    val clean = line.trimEnd('\r')
                    if (clean.isNotEmpty()) log(clean)
                }
            } catch (e: Exception) {
                log("reader:${e.javaClass.simpleName}")
            }
        }
    thread {
        try {
            proc.outputStream.use { out ->
                out.write(
                    (
                        "echo UML_BOOT_OK_MARKER\n" +
                            "uname -a\n" +
                            "id\n" +
                            "cat /etc/os-release\n" +
                            "poweroff -f\n"
                    ).toByteArray(),
                )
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
        if (proc.isAlive) log("HOST_RSS ${hostRssKb()}")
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

private suspend fun importRootfs(
    context: Context,
    runtime: Runtime,
    dir: File,
    target: File,
): File? {
    val picked = PickActivity.picked()
    try {
        context.startActivity(Intent(context, PickActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        return null
    }
    val uris = withTimeoutOrNull(PICK_MS) { picked.await() } ?: return null
    if (uris.isEmpty()) return null
    val uri = uris[0]
    val src = runtime.phoneFolders.copyIn(uri, dir)
    if (src != target) {
        if (target.exists()) target.delete()
        if (!src.renameTo(target)) {
            src.copyTo(target, overwrite = true)
        }
    }
    return target
}
