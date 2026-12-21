@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.omalauncher.direct

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.omalauncher.R

private val Bg = Color(0xFF0B0D10)
private val Fg = Color(0xFFE6E6E6)
private val Muted = Color(0xFF8A8F98)
private val Accent = Color(0xFF5FD1A0)
private val Red = Color(0xFFE06C75)

private fun style(
    color: Color = Fg,
    size: TextUnit = 15.sp,
    weight: FontWeight = FontWeight.Normal,
) = TextStyle(color = color, fontSize = size, fontFamily = FontFamily.Monospace, fontWeight = weight)

private fun size(bytes: Long): String =
    if (bytes >= 1073741824L) "%.1f GiB".format(bytes / 1073741824.0) else "%d MiB".format(bytes / 1048576L)

class DirectActivity : ComponentActivity() {
    private val runtime get() = DirectRuntime.get(this)

    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemBars()
        setContent {
            val state by runtime.state.collectAsState()
            BackHandler { if (!runtime.onBack()) moveTaskToBack(true) }
            DirectRoot(runtime, state)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        runtime.onOpen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (runtime.state.value.screen == DirectRuntime.Screen.Graphics && runtime.waylandHost.keyboard.handle(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}

@Composable
private fun DirectRoot(
    runtime: DirectRuntime,
    state: DirectRuntime.State,
) {
    Box(Modifier.fillMaxSize().background(Bg).systemBarsPadding()) {
        when {
            state.logOpen -> LogScreen(runtime, state)
            state.screen == DirectRuntime.Screen.Terminal -> TerminalScreen(runtime, state)
            state.screen == DirectRuntime.Screen.Graphics -> GraphicsScreen(runtime, state)
            state.screen == DirectRuntime.Screen.Settings -> SettingsScreen(runtime, state)
            state.screen == DirectRuntime.Screen.Recovery -> RecoveryScreen(runtime, state)
            state.screen == DirectRuntime.Screen.Error -> ErrorScreen(runtime, state)
            else -> BootScreen(runtime, state)
        }
        if (state.confirmReset) ResetDialog(runtime)
    }
}

@Composable
private fun Title(text: String, color: Color = Fg) {
    BasicText(text, style = style(color, 26.sp, FontWeight.Bold))
}

@Composable
private fun Action(
    label: String,
    color: Color = Accent,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    BasicText(
        "[ $label ]",
        Modifier.clickable(enabled = enabled, onClick = onClick).padding(vertical = 6.dp),
        style = style(if (enabled) color else Muted, 15.sp),
    )
}

@Composable
private fun Info(
    label: String,
    value: String,
    valueColor: Color = Fg,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        BasicText(label, Modifier.width(112.dp), style = style(Muted, 13.sp))
        BasicText(value, Modifier.weight(1f), style = style(valueColor, 13.sp))
    }
}

@Composable
private fun Progress(state: DirectRuntime.State) {
    val (done, total) = state.diskProgress ?: return
    if (total <= 0) return
    Spacer(Modifier.height(6.dp))
    BasicText("${size(done)} / ${size(total)} · ${100 * done / total}%", style = style(Muted, 12.sp))
    Spacer(Modifier.height(4.dp))
    Box(Modifier.fillMaxWidth().height(4.dp).background(Muted)) {
        Box(Modifier.fillMaxWidth(done.toFloat() / total).height(4.dp).background(Accent))
    }
}

@Composable
private fun LogTail(
    state: DirectRuntime.State,
    lines: Int = 8,
) {
    if (state.log.isEmpty()) return
    Spacer(Modifier.height(8.dp))
    for (line in state.log.takeLast(lines)) {
        BasicText(line, style = style(Muted, 11.sp))
    }
}

@Composable
private fun BootScreen(
    runtime: DirectRuntime,
    state: DirectRuntime.State,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Title(stringResource(R.string.direct_app_name))
        BasicText(stringResource(R.string.direct_boot_subtitle), style = style(Muted, 13.sp))
        Spacer(Modifier.height(10.dp))
        Info(stringResource(R.string.direct_kernel), "${state.kernel} · UML")
        Info(stringResource(R.string.direct_memory), "${state.memoryMib} MiB")
        Info(stringResource(R.string.direct_cpus), "${state.cpus}")
        Info(stringResource(R.string.direct_mode), stringResource(R.string.direct_seccomp))
        Info(
            stringResource(R.string.direct_disk),
            if (state.diskInstalled) {
                stringResource(R.string.direct_disk_size, size(state.diskBytes), size(state.diskUsed))
            } else {
                stringResource(R.string.direct_disk_missing)
            },
        )
        if (state.effective.isNotEmpty()) Info(stringResource(R.string.direct_effective), state.effective, Accent)
        Progress(state)
        state.error?.let {
            Spacer(Modifier.height(8.dp))
            BasicText(it, style = style(Red, 13.sp))
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            when {
                state.busy -> BasicText(stringResource(R.string.direct_busy), style = style(Muted, 14.sp))
                !state.diskInstalled -> Action(stringResource(R.string.direct_install)) { runtime.requestStart() }
                state.running -> Action(stringResource(R.string.direct_stop), Red) { runtime.requestStop() }
                else -> Action(stringResource(R.string.direct_start)) { runtime.requestStart() }
            }
            if (!state.busy) Action(stringResource(R.string.direct_settings), Muted) { runtime.openSettings() }
            Action(stringResource(R.string.direct_log), Muted) { runtime.toggleLog() }
        }
        if (state.uncleanStop || state.diskNeedsRecovery) {
            Action(stringResource(R.string.direct_recovery), Red) { runtime.openRecovery() }
        }
        LogTail(state)
    }
}

@Composable
private fun TerminalScreen(
    runtime: DirectRuntime,
    state: DirectRuntime.State,
) {
    Box(Modifier.fillMaxSize()) {
        DirectTerminal(runtime, Modifier.fillMaxSize())
        FlowRow(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (state.graphicsOn) Action(stringResource(R.string.direct_graphics_open), Muted) { runtime.openGraphics() }
            Action(stringResource(R.string.direct_settings), Muted) { runtime.openSettings() }
        }
        if (state.terminalExited) {
            Column(
                Modifier.align(Alignment.Center).background(Bg).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BasicText(stringResource(R.string.direct_terminal_exited), style = style(Fg, 16.sp))
                Action(stringResource(R.string.direct_new_terminal)) { runtime.newTerminal() }
                Action(stringResource(R.string.direct_stop), Red) { runtime.requestStop() }
            }
        }
    }
}

@Composable
private fun GraphicsScreen(
    runtime: DirectRuntime,
    state: DirectRuntime.State,
) {
    Box(Modifier.fillMaxSize()) {
        DirectWaylandScreen(runtime.waylandHost, Modifier.fillMaxSize())
        FlowRow(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Action(stringResource(R.string.activity_terminal), Muted) { runtime.closeGraphics() }
            Action(stringResource(R.string.direct_settings), Muted) { runtime.openSettings() }
        }
    }
}

@Composable
private fun SettingsScreen(
    runtime: DirectRuntime,
    state: DirectRuntime.State,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Title(stringResource(R.string.direct_settings_title))
        Info(stringResource(R.string.direct_kernel), "${state.kernel} · ${stringResource(R.string.direct_fixed)}")
        Info(stringResource(R.string.direct_mode), "${stringResource(R.string.direct_seccomp)} · ${stringResource(R.string.direct_fixed)}")
        BasicText(stringResource(R.string.direct_no_fallback), style = style(Muted, 12.sp))

        Spacer(Modifier.height(10.dp))
        BasicText(stringResource(R.string.direct_memory), style = style(Fg, 15.sp, FontWeight.Bold))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (mib in DIRECT_MEMORY_CHOICES) {
                Action("${mib / 1024} GiB", if (mib == state.memoryMib) Accent else Muted) { runtime.setMemory(mib) }
            }
        }
        if (state.running) {
            Info(stringResource(R.string.direct_active), "${state.activeMemoryMib} MiB")
            BasicText(stringResource(R.string.direct_next_boot), style = style(Muted, 12.sp))
        }

        Spacer(Modifier.height(10.dp))
        BasicText(stringResource(R.string.direct_cpus), style = style(Fg, 15.sp, FontWeight.Bold))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (n in DIRECT_CPU_CHOICES) {
                Action("$n", if (n == state.cpus) Accent else Muted) { runtime.setCpus(n) }
            }
        }
        if (state.running) {
            Info(stringResource(R.string.direct_active), "${state.activeCpus}")
            BasicText(stringResource(R.string.direct_next_boot), style = style(Muted, 12.sp))
        }

        Spacer(Modifier.height(10.dp))
        BasicText(stringResource(R.string.direct_disk), style = style(Fg, 15.sp, FontWeight.Bold))
        Info(
            stringResource(R.string.direct_disk),
            if (state.diskInstalled) {
                stringResource(R.string.direct_disk_size, size(state.diskBytes), size(state.diskUsed))
            } else {
                stringResource(R.string.direct_disk_missing)
            },
        )
        Progress(state)
        val next = nextGrowth(state.diskBytes)
        when {
            state.running -> BasicText(stringResource(R.string.direct_disk_grow_running), style = style(Muted, 12.sp))
            state.growing -> BasicText(stringResource(R.string.direct_disk_growing), style = style(Accent, 13.sp))
            next != null -> Action(stringResource(R.string.direct_disk_grow, next)) { runtime.growDisk(next) }
        }
        Action(stringResource(R.string.direct_bench), Muted) { runtime.benchmarkTransport() }

        Spacer(Modifier.height(10.dp))
        BasicText(stringResource(R.string.direct_graphics), style = style(Fg, 15.sp, FontWeight.Bold))
        BasicText(stringResource(R.string.direct_graphics_hint), style = style(Muted, 12.sp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Action(
                stringResource(if (state.graphics) R.string.direct_graphics_disable else R.string.direct_graphics_enable),
                if (state.graphics) Red else Accent,
            ) { runtime.setGraphics(!state.graphics) }
            if (state.graphicsOn) Action(stringResource(R.string.direct_graphics_open), Muted) { runtime.openGraphics() }
        }

        Spacer(Modifier.height(14.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (state.running) Action(stringResource(R.string.direct_stop), Red) { runtime.requestStop() }
            Action(stringResource(R.string.direct_restart), Muted) { runtime.requestRestart() }
            Action(stringResource(R.string.direct_back), Muted) { runtime.closeSettings() }
        }
        LogTail(state, 6)
    }
}

private fun nextGrowth(bytes: Long): Int? =
    dev.omalauncher.linux.UML_STORAGE_CHOICES.firstOrNull { it * dev.omalauncher.linux.GIB > bytes }

@Composable
private fun RecoveryScreen(
    runtime: DirectRuntime,
    state: DirectRuntime.State,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Title(stringResource(R.string.direct_recovery_title), Red)
        BasicText(stringResource(R.string.direct_recovery_body), style = style(Fg, 14.sp))
        Spacer(Modifier.height(6.dp))
        Info(
            stringResource(R.string.direct_state),
            directSystemState(!state.uncleanStop, state.diskValid && !state.diskNeedsRecovery),
            if (state.uncleanStop || state.diskNeedsRecovery) Red else Accent,
        )
        Info(
            stringResource(R.string.direct_disk),
            if (state.diskInstalled) {
                stringResource(R.string.direct_disk_size, size(state.diskBytes), size(state.diskUsed))
            } else {
                stringResource(R.string.direct_disk_missing)
            },
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Action(stringResource(R.string.direct_recovery_start)) { runtime.requestStart() }
            Action(stringResource(R.string.direct_log), Muted) { runtime.toggleLog() }
            Action(stringResource(R.string.direct_reset), Red) { runtime.askReset() }
        }
        Action(stringResource(R.string.direct_settings), Muted) { runtime.openSettings() }
        LogTail(state, 10)
    }
}

@Composable
private fun ErrorScreen(
    runtime: DirectRuntime,
    state: DirectRuntime.State,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Title(stringResource(R.string.direct_error_title), Red)
        BasicText(state.error ?: stringResource(R.string.direct_error_disk), style = style(Fg, 14.sp))
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Action(stringResource(R.string.direct_retry)) { runtime.requestStart() }
            Action(stringResource(R.string.direct_log), Muted) { runtime.toggleLog() }
            Action(stringResource(R.string.direct_reset), Red) { runtime.askReset() }
        }
        Action(stringResource(R.string.direct_settings), Muted) { runtime.openSettings() }
        LogTail(state, 12)
    }
}

@Composable
private fun LogScreen(
    runtime: DirectRuntime,
    state: DirectRuntime.State,
) {
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Action(stringResource(R.string.direct_back), Muted) { runtime.toggleLog() }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.fillMaxSize(), reverseLayout = true) {
            items(state.log.size) { index ->
                val line = state.log.getOrNull(state.log.lastIndex - index) ?: return@items
                BasicText(line, Modifier.padding(vertical = 1.dp), style = style(Muted, 11.sp))
            }
        }
    }
}

@Composable
private fun ResetDialog(runtime: DirectRuntime) {
    Box(Modifier.fillMaxSize().background(Color(0xAA000000)).clickable { runtime.cancelReset() }, contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(20.dp).background(Bg).clickable {}.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BasicText(stringResource(R.string.direct_reset), style = style(Fg, 18.sp, FontWeight.Bold))
            BasicText(stringResource(R.string.direct_reset_question), style = style(Fg, 14.sp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Action(stringResource(R.string.direct_reset_confirm), Red) { runtime.resetDisk() }
                Action(stringResource(R.string.direct_cancel), Muted) { runtime.cancelReset() }
            }
        }
    }
}
