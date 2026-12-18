package dev.omalauncher.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.Image
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.linux.Apt
import dev.omalauncher.linux.DebupConfig
import dev.omalauncher.linux.DoctorCheck
import dev.omalauncher.linux.JobState
import dev.omalauncher.linux.LinuxUpdates
import dev.omalauncher.linux.PlanInfo
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.JobLog
import dev.omalauncher.ui.Icons
import dev.omalauncher.ui.LauncherStyle
import dev.omalauncher.ui.LocalPanelScrollEnd
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.home.SearchField
import dev.omalauncher.ui.passesKeys
import dev.omalauncher.ui.takesPassedKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private enum class DebupSection {
    Search,
    Catalog,
    Installed,
    Updates,
    History,
    Diagnostic,
    Configuration,
}

private data class DebupRead<T>(val data: T?, val loading: Boolean)

@Composable
private fun <T> debupRead(apt: Apt, key: Any?, load: suspend () -> T?): DebupRead<T> {
    val result by produceState(DebupRead<T>(null, true), apt, key) {
        value = DebupRead(null, true)
        val data = try {
            kotlinx.coroutines.withTimeoutOrNull(150_000L) { withContext(Dispatchers.IO) { load() } }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("apt", "Debup read failed for ${apt.backend}", e)
            null
        }
        value = DebupRead(data, false)
    }
    return result
}

@Composable
private fun DebupRead<*>.placeholder() =
    stringResource(if (loading) R.string.packages_loading else R.string.debup_status_incomplete)

@Composable
fun DebupCenterScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
) {
    var section by remember { mutableStateOf<DebupSection?>(null) }
    var searchSeed by remember { mutableStateOf("") }
    val apt = runtime.packages
    val revision = apt.revision.intValue
    LaunchedEffect(apt, section, revision) { apt.clearError() }
    val centerConfig = debupRead(apt, revision) { apt.config() }
    val centerVersion = centerConfig.data?.version?.takeIf { it.isNotEmpty() }

    OverlayPanel(
        when (section) {
            null ->
                if (centerVersion != null) {
                    stringResource(R.string.debup_center_title_version, centerVersion)
                } else {
                    stringResource(R.string.debup_center_title)
                }
            DebupSection.Search -> stringResource(R.string.debup_section_search)
            DebupSection.Catalog -> stringResource(R.string.debup_section_catalog)
            DebupSection.Installed -> stringResource(R.string.debup_section_installed)
            DebupSection.Updates -> stringResource(R.string.debup_section_updates)
            DebupSection.History -> stringResource(R.string.debup_section_history)
            DebupSection.Diagnostic -> stringResource(R.string.debup_section_diagnostic)
            DebupSection.Configuration -> stringResource(R.string.debup_section_configuration)
        },
        onDismiss,
        contentWidth = ReadingWidth,
        scrollsUnderBars = true,
        onBack = if (section != null) ({ section = null }) else null,
    ) {
        if (runtime.umlSelected) {
            BasicText(umlStatus(runtime) + (apt.error?.let { " · $it" } ?: ""), style = Mono.copy(color = if (apt.error == null) Palette.muted else Palette.red))
        }
        when (section) {
            null ->
                MenuContent(
                    configRead = centerConfig,
                    modifier = Modifier.weight(1f),
                    apt = apt,
                    runtime = runtime,
                    onSection = { target -> section = target },
                    onSearchGo = { seed ->
                        searchSeed = seed
                        section = DebupSection.Search
                    },
                )
            DebupSection.Search ->
                key("debup-search") {
                    PackagesContent(
                        runtime = runtime,
                        initialTab = PackageTab.All,
                        initialQuery = searchSeed,
                        embedded = true,
                    )
                }
            DebupSection.Catalog ->
                key("debup-catalog") {
                    PackagesContent(
                        runtime = runtime,
                        initialTab = PackageTab.Debup,
                        preferCompatible = true,
                        embedded = true,
                    )
                }
            DebupSection.Installed ->
                key("debup-installed") {
                    PackagesContent(
                        runtime = runtime,
                        initialTab = PackageTab.All,
                        embedded = true,
                        installedOnly = true,
                    )
                }
            DebupSection.Updates -> UpdatesSection(runtime, Modifier.weight(1f))
            DebupSection.History ->
                HistorySection(apt, startOpen = true, fixedOpen = true, modifier = Modifier.weight(1f))
            DebupSection.Diagnostic -> DiagnosticSection(apt, Modifier.weight(1f))
            DebupSection.Configuration -> ConfigurationSection(apt, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MenuGlyph(kind: Int) {
    Canvas(Modifier.size(26.dp)) {
        val w = size.width
        val h = size.height
        val sw = 2.dp.toPx()
        when (kind) {
            0 -> {
                drawLine(Palette.accent, Offset(w * 0.16f, h * 0.18f), Offset(w * 0.16f, h * 0.86f), sw, StrokeCap.Round)
                drawLine(Palette.accent, Offset(w * 0.40f, h * 0.14f), Offset(w * 0.40f, h * 0.86f), sw, StrokeCap.Round)
                drawLine(Palette.accent, Offset(w * 0.62f, h * 0.18f), Offset(w * 0.62f, h * 0.86f), sw, StrokeCap.Round)
                drawLine(Palette.accent, Offset(w * 0.78f, h * 0.24f), Offset(w * 0.88f, h * 0.84f), sw, StrokeCap.Round)
            }
            1 -> {
                val top = Offset(w * 0.5f, h * 0.08f)
                val upperRight = Offset(w * 0.88f, h * 0.28f)
                val lowerRight = Offset(w * 0.88f, h * 0.72f)
                val bottom = Offset(w * 0.5f, h * 0.92f)
                val lowerLeft = Offset(w * 0.12f, h * 0.72f)
                val upperLeft = Offset(w * 0.12f, h * 0.28f)
                val path =
                    Path().apply {
                        moveTo(top.x, top.y)
                        lineTo(upperRight.x, upperRight.y)
                        lineTo(lowerRight.x, lowerRight.y)
                        lineTo(bottom.x, bottom.y)
                        lineTo(lowerLeft.x, lowerLeft.y)
                        lineTo(upperLeft.x, upperLeft.y)
                        close()
                    }
                drawPath(path, Palette.accent, style = Stroke(sw))
                val center = Offset(w * 0.5f, h * 0.5f)
                drawLine(Palette.accent, center, top, sw, StrokeCap.Round)
                drawLine(Palette.accent, center, lowerLeft, sw, StrokeCap.Round)
                drawLine(Palette.accent, center, lowerRight, sw, StrokeCap.Round)
            }
            else -> {
                val path =
                    Path().apply {
                        moveTo(w * 0.5f, h * 0.08f)
                        lineTo(w * 0.82f, h * 0.22f)
                        lineTo(w * 0.82f, h * 0.52f)
                        quadraticBezierTo(w * 0.82f, h * 0.80f, w * 0.5f, h * 0.92f)
                        quadraticBezierTo(w * 0.18f, h * 0.80f, w * 0.18f, h * 0.52f)
                        lineTo(w * 0.18f, h * 0.22f)
                        close()
                    }
                drawPath(path, Palette.accent, style = Stroke(sw))
                val check =
                    Path().apply {
                        moveTo(w * 0.35f, h * 0.52f)
                        lineTo(w * 0.47f, h * 0.64f)
                        lineTo(w * 0.68f, h * 0.36f)
                    }
                drawPath(check, Palette.accent, style = Stroke(sw))
            }
        }
    }
}

@Composable
private fun MenuCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Column(
        Modifier
            .height(132.dp)
            .fillMaxWidth()
            .clip(LauncherStyle.shape(18.dp))
            .background(Palette.surface)
            .clickable(onClick = onClick)
            .takesPassedKeys()
            .passesKeys()
            .padding(16.dp),
    ) {
        icon()
        Spacer(Modifier.padding(top = 10.dp))
        BasicText(title, style = Mono.copy(fontSize = TextSize.Item), maxLines = 1)
        Spacer(Modifier.padding(top = 4.dp))
        BasicText(subtitle, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small), maxLines = 2)
    }
}

@Composable
private fun MenuContent(
    configRead: DebupRead<DebupConfig>,
    modifier: Modifier = Modifier,
    apt: Apt,
    runtime: Runtime,
    onSection: (DebupSection) -> Unit,
    onSearchGo: (String) -> Unit,
) {
    var menuQuery by remember { mutableStateOf("") }
    val revision = apt.revision.intValue
    val config = configRead.data
    val aptTotal = debupRead(apt, revision) { apt.statsAptTotal() }
    val installedCount = debupRead(apt, revision) { apt.installed().size.takeIf { it > 0 } }
    val doctorChecks = debupRead(apt, revision) { apt.doctor().takeIf { it.isNotEmpty() } }
    val pending = runtime.updates.pending
    val currentPending = pending
    val archLabel =
        when (android.os.Build.SUPPORTED_ABIS.firstOrNull()) {
            "aarch64" -> "ARM64"
            "x86_64" -> "X86_64"
            "armeabi-v7a" -> "ARMHF"
            "x86" -> "I386"
            else -> android.os.Build.SUPPORTED_ABIS.firstOrNull()?.uppercase() ?: "ARM64"
        }
    LazyColumn(
        modifier = modifier,
        contentPadding = LocalPanelScrollEnd.current,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(LauncherStyle.shape(18.dp))
                    .background(Palette.surface)
                    .clickable { onSection(DebupSection.Updates) }
                    .takesPassedKeys()
                    .passesKeys()
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MenuGlyph(2)
                    Spacer(Modifier.padding(start = 10.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            stringResource(
                                when {
                                    runtime.updates.checking -> R.string.settings_checking
                                    currentPending == null -> R.string.settings_not_checked
                                    !currentPending.complete -> R.string.debup_status_incomplete
                                    currentPending.count == 0 -> R.string.debup_status_up_to_date
                                    else -> R.string.debup_status_updates
                                },
                            ),
                            style = Mono.copy(
                                color = if (currentPending != null && !currentPending.complete) Palette.red else Palette.accent,
                                fontSize = TextSize.Item,
                            ),
                            maxLines = 1,
                        )
                        BasicText(
                            stringResource(R.string.debup_status_subtitle, archLabel),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                            maxLines = 1,
                        )
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                        .height(1.dp)
                        .background(Palette.border),
                )
                Row {
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            aptTotal.data?.toString() ?: if (aptTotal.loading) "…" else "—",
                            style = Mono.copy(color = Palette.accent, fontSize = TextSize.Item),
                        )
                        Spacer(Modifier.padding(top = 4.dp))
                        BasicText(
                            stringResource(R.string.packages_total_label),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                            maxLines = 1,
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            config?.sources?.size?.toString() ?: if (configRead.loading) "…" else "—",
                            style = Mono.copy(color = Palette.accent, fontSize = TextSize.Item),
                        )
                        Spacer(Modifier.padding(top = 4.dp))
                        BasicText(
                            stringResource(R.string.debup_menu_tracked),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        item {
            SearchField(menuQuery, onChange = { menuQuery = it }, onGo = { onSearchGo(menuQuery) }, placeholder = stringResource(R.string.packages_search))
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) {
                    MenuCard(
                        title = stringResource(R.string.debup_section_catalog),
                        subtitle =
                            config?.let { stringResource(R.string.packages_catalog_refs, it.catalogEntries) }
                                ?: configRead.placeholder(),
                        onClick = { onSection(DebupSection.Catalog) },
                    ) { MenuGlyph(0) }
                }
                Box(Modifier.weight(1f)) {
                    MenuCard(
                        title = stringResource(R.string.debup_section_installed),
                        subtitle =
                            installedCount.data?.let { stringResource(R.string.packages_managed_count, it) }
                                ?: installedCount.placeholder(),
                        onClick = { onSection(DebupSection.Installed) },
                    ) { MenuGlyph(1) }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) {
                    MenuCard(
                        title = stringResource(R.string.debup_section_updates),
                        subtitle =
                            pending?.let { current ->
                                if (current.count > 0) {
                                    stringResource(R.string.packages_tab_count, stringResource(R.string.debup_section_updates), current.count)
                                } else {
                                    stringResource(R.string.debup_menu_updates_sub)
                                }
                            } ?: stringResource(R.string.debup_menu_updates_sub),
                        onClick = { onSection(DebupSection.Updates) },
                    ) {
                        Image(Icons.Refresh, contentDescription = null, modifier = Modifier.size(26.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Palette.accent))
                    }
                }
                Box(Modifier.weight(1f)) {
                    MenuCard(
                        title = stringResource(R.string.debup_section_history),
                        subtitle = stringResource(R.string.debup_menu_history_sub),
                        onClick = { onSection(DebupSection.History) },
                    ) {
                        Image(Icons.Undo, contentDescription = null, modifier = Modifier.size(26.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Palette.accent))
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) {
                    MenuCard(
                        title = stringResource(R.string.debup_section_diagnostic),
                        subtitle =
                            doctorChecks.data?.let { checks ->
                                stringResource(R.string.packages_checks_count, checks.count { it.status == "ok" }, checks.size)
                            } ?: doctorChecks.placeholder(),
                        onClick = { onSection(DebupSection.Diagnostic) },
                    ) {
                        Canvas(Modifier.size(26.dp)) {
                            val w = size.width
                            val h = size.height
                            val sw = 2.dp.toPx()
                            val path =
                                Path().apply {
                                    moveTo(w * 0.08f, h * 0.55f)
                                    lineTo(w * 0.34f, h * 0.55f)
                                    lineTo(w * 0.46f, h * 0.25f)
                                    lineTo(w * 0.60f, h * 0.75f)
                                    lineTo(w * 0.70f, h * 0.55f)
                                    lineTo(w * 0.92f, h * 0.55f)
                                }
                            drawPath(path, Palette.accent, style = Stroke(sw))
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    MenuCard(
                        title = stringResource(R.string.debup_section_configuration),
                        subtitle = config?.let { stringResource(R.string.debup_menu_config_sub) } ?: configRead.placeholder(),
                        onClick = { onSection(DebupSection.Configuration) },
                    ) {
                        Image(Icons.Gear, contentDescription = null, modifier = Modifier.size(26.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Palette.accent))
                    }
                }
            }
        }
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(LauncherStyle.shape(18.dp))
                    .background(Palette.surface)
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(Icons.GitHub, contentDescription = null, modifier = Modifier.size(22.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Palette.accent))
                    Spacer(Modifier.padding(start = 10.dp))
                    BasicText(
                        stringResource(R.string.debup_github_title),
                        style = Mono.copy(fontSize = TextSize.Item),
                        maxLines = 1,
                    )
                }
                val quotaRemaining = config?.quotaRemaining
                val quotaLimit = config?.quotaLimit
                BasicText(
                    if (config == null) configRead.placeholder() else if (config.authenticated && quotaRemaining != null && quotaLimit != null) {
                        stringResource(R.string.packages_quota, quotaRemaining, quotaLimit)
                    } else if (config.authenticated) {
                        stringResource(R.string.packages_config_authenticated)
                    } else {
                        stringResource(R.string.packages_config_anonymous)
                    },
                    Modifier.padding(top = 8.dp),
                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    maxLines = 1,
                )
                if (quotaRemaining != null && quotaLimit != null && quotaLimit > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .height(3.dp)
                            .clip(LauncherStyle.shape(2.dp))
                            .background(Palette.border),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth((quotaRemaining.toFloat() / quotaLimit.toFloat()).coerceIn(0f, 1f))
                                .height(3.dp)
                                .background(Palette.accent),
                        )
                    }
                }
            }
        }
        item {
            BasicText(
                stringResource(R.string.debup_menu_footer),
                Modifier.fillMaxWidth(),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small, textAlign = TextAlign.Center),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(LauncherStyle.shape(18.dp))
            .background(Palette.surface)
            .padding(16.dp),
    ) {
        BasicText(title, style = Mono.copy(fontSize = TextSize.Item), maxLines = 1)
        Spacer(Modifier.padding(top = 8.dp))
        content()
    }
}

private fun formatCheckedAt(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

@Composable
private fun UpdatesSection(
    runtime: Runtime,
    modifier: Modifier = Modifier,
) {
    val apt = runtime.packages
    val scope = rememberCoroutineScope()
    var updates by remember { mutableStateOf<LinuxUpdates?>(null) }
    var checking by remember { mutableStateOf(false) }
    var quota by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var planAll by remember { mutableStateOf<PlanInfo?>(null) }
    var planOne by remember { mutableStateOf<PlanInfo?>(null) }
    var planning by remember { mutableStateOf<String?>(null) }
    var planUnavailable by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }

    suspend fun recheck() {
        checking = true
        try {
            updates = apt.linuxUpdates()
            quota = apt.statsQuota()
        } finally {
            checking = false
        }
    }
    LaunchedEffect(Unit) { recheck() }
    val latestPlanAll by rememberUpdatedState(planAll)
    val latestPlanOne by rememberUpdatedState(planOne)
    DisposableEffect(Unit) {
        onDispose {
            val preparedAll = latestPlanAll
            val preparedOne = latestPlanOne
            if (preparedAll != null || preparedOne != null) {
                CoroutineScope(Dispatchers.IO).launch {
                    preparedAll?.let { apt.cancelPlan(it.transactionId) }
                    preparedOne?.let { apt.cancelPlan(it.transactionId) }
                }
            }
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = LocalPanelScrollEnd.current,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(LauncherStyle.shape(18.dp))
                    .background(Palette.surface)
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        stringResource(R.string.linux_updates_title),
                        Modifier.weight(1f),
                        style = Mono.copy(fontSize = TextSize.Item),
                        maxLines = 1,
                    )
                    if (!checking) {
                        BracketAction(
                            stringResource(R.string.linux_updates_check),
                            Palette.accent,
                            Modifier.takesPassedKeys().passesKeys(),
                        ) {
                            scope.launch {
                                planAll?.let { apt.cancelPlan(it.transactionId) }
                                planOne?.let { apt.cancelPlan(it.transactionId) }
                                planAll = null
                                planOne = null
                                planUnavailable = false
                                recheck()
                            }
                        }
                    }
                }
                val current = updates
                if (checking || current == null) {
                    BasicText(
                        stringResource(R.string.packages_loading),
                        Modifier.padding(top = 8.dp),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    )
                } else {
                    if (current.aptError == null) BasicText(
                        pluralStringResource(R.plurals.settings_updates_apt_count, current.apt.size, current.apt.size),
                        Modifier.padding(top = 8.dp),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    )
                    if (current.debupError == null) BasicText(
                        pluralStringResource(R.plurals.settings_updates_debup_count, current.debup.size, current.debup.size),
                        Modifier.padding(top = 2.dp),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    )
                    if (current.aptError != null) {
                        BasicText(
                            stringResource(R.string.settings_updates_apt_failed),
                            Modifier.padding(top = 4.dp),
                            style = Mono.copy(color = Palette.red, fontSize = TextSize.Small),
                        )
                    }
                    if (current.debupError != null) {
                        BasicText(
                            stringResource(R.string.settings_updates_debup_failed),
                            Modifier.padding(top = 2.dp),
                            style = Mono.copy(color = Palette.red, fontSize = TextSize.Small),
                        )
                    }
                    if (current.complete) BasicText(
                        stringResource(R.string.debup_updates_checked, formatCheckedAt(current.checkedAt)),
                        Modifier.padding(top = 4.dp),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        maxLines = 1,
                    )
                    quota?.let { (remaining, limit) ->
                        BasicText(
                            stringResource(R.string.packages_quota, remaining, limit),
                            Modifier.padding(top = 2.dp),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                            maxLines = 1,
                        )
                    }
                    if (planUnavailable) {
                        BasicText(
                            stringResource(R.string.packages_update_plan_unavailable),
                            Modifier.padding(top = 6.dp),
                            style = Mono.copy(color = Palette.red, fontSize = TextSize.Small),
                        )
                    }
                    if (current.total > 0) {
                        val prepared = planAll
                        if (prepared == null) {
                            if (planning == "all") {
                                BasicText(
                                    stringResource(R.string.packages_loading),
                                    Modifier.padding(top = 8.dp),
                                    style = Mono.copy(color = Palette.accent, fontSize = TextSize.Small),
                                )
                            } else {
                                BracketAction(
                                    stringResource(R.string.linux_updates_all),
                                    Palette.accent,
                                    Modifier
                                        .padding(top = 8.dp)
                                        .takesPassedKeys()
                                        .passesKeys(),
                                ) {
                                    scope.launch {
                                        planning = "all"
                                        planUnavailable = false
                                        val preparedPlan = apt.planUpgrade()
                                        planning = null
                                        if (preparedPlan != null) {
                                            planAll = preparedPlan
                                        } else {
                                            planUnavailable = true
                                        }
                                    }
                                }
                            }
                        } else {
                            BasicText(
                                stringResource(R.string.linux_updates_all),
                                Modifier.padding(top = 8.dp),
                                style = Mono.copy(fontSize = TextSize.Item),
                                maxLines = 1,
                            )
                            prepared.sourceTo?.let { sourceTo ->
                                DetailLine(stringResource(R.string.packages_detail_source), sourceTo)
                            }
                            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                BracketAction(
                                    stringResource(R.string.packages_confirm),
                                    Palette.accent,
                                    Modifier.takesPassedKeys().passesKeys(),
                                ) {
                                    if (!applying) {
                                        applying = true
                                        scope.launch {
                                            val ok = apt.applyUpgradePlan(prepared)
                                            applying = false
                                            planAll = null
                                            if (ok) {
                                                if (apt.backend == dev.omalauncher.linux.LinuxEngineId.PROOT) runtime.refreshApps()
                                                recheck()
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.padding(start = 8.dp))
                                BracketAction(
                                    stringResource(R.string.linux_cancel),
                                    Palette.muted,
                                    Modifier.takesPassedKeys().passesKeys(),
                                ) {
                                    val toCancel = prepared
                                    planAll = null
                                    scope.launch { apt.cancelPlan(toCancel.transactionId) }
                                }
                            }
                        }
                    } else if (current.complete) {
                        BasicText(
                            stringResource(R.string.linux_updates_none),
                            Modifier.padding(top = 6.dp),
                            style = Mono.copy(color = Palette.accent, fontSize = TextSize.Small),
                        )
                    }
                }
                JobLog(apt.states["dbp-upgrade"] ?: JobState.Idle)
            }
        }
        val list = updates?.all.orEmpty()
        items(list, key = { it.name }) { update ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(LauncherStyle.shape(18.dp))
                    .background(Palette.surface)
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(update.name, Modifier.weight(1f), style = Mono.copy(fontSize = TextSize.Item), maxLines = 1)
                    if (planning == update.name) {
                        BasicText(stringResource(R.string.packages_loading), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Small))
                    } else if (planOne?.packageName != update.name) {
                        BracketAction(
                            stringResource(R.string.linux_updates_update_one),
                            Palette.accent,
                            Modifier.takesPassedKeys().passesKeys(),
                        ) {
                            scope.launch {
                                planning = update.name
                                planUnavailable = false
                                val preparedPlan = apt.planInstall(update.repo ?: update.name)
                                planning = null
                                if (preparedPlan != null) {
                                    planOne = preparedPlan
                                } else {
                                    planUnavailable = true
                                }
                            }
                        }
                    }
                }
                BasicText(
                    "${update.installed} → ${update.available} · ${update.repo ?: stringResource(R.string.linux_updates_apt)}",
                    Modifier.padding(top = 4.dp),
                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    maxLines = 1,
                )
                val preparedOne = planOne
                if (preparedOne != null && preparedOne.packageName == update.name) {
                    DetailLine(
                        stringResource(R.string.packages_detail_version),
                        "${preparedOne.versionFrom ?: "-"} → ${preparedOne.versionTo ?: "-"}",
                    )
                    if (preparedOne.sourceFrom != preparedOne.sourceTo) {
                        DetailLine(
                            stringResource(R.string.packages_detail_source),
                            "${preparedOne.sourceFrom ?: "-"} → ${preparedOne.sourceTo ?: "-"}",
                        )
                    }
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        BracketAction(
                            stringResource(R.string.packages_confirm),
                            Palette.accent,
                            Modifier.takesPassedKeys().passesKeys(),
                        ) {
                            if (!applying) {
                                applying = true
                                scope.launch {
                                    val ok = apt.applyPlan("install", preparedOne, R.string.linux_job_installing)
                                    applying = false
                                    planOne = null
                                    if (ok) {
                                        if (apt.backend == dev.omalauncher.linux.LinuxEngineId.PROOT) runtime.refreshApps()
                                        recheck()
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.padding(start = 8.dp))
                        BracketAction(
                            stringResource(R.string.linux_cancel),
                            Palette.muted,
                            Modifier.takesPassedKeys().passesKeys(),
                        ) {
                            val toCancel = preparedOne
                            planOne = null
                            scope.launch { apt.cancelPlan(toCancel.transactionId) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun doctorLabel(name: String): String =
    when (name) {
        "dpkg_audit" -> stringResource(R.string.packages_doctor_dpkg_audit)
        "half_configured" -> stringResource(R.string.packages_doctor_half_configured)
        "apt_lock" -> stringResource(R.string.packages_doctor_apt_lock)
        "sources_list" -> stringResource(R.string.packages_config_sources)
        "catalog" -> stringResource(R.string.packages_config_catalog)
        "github_api" -> stringResource(R.string.packages_doctor_github_api)
        "history" -> stringResource(R.string.packages_doctor_history)
        "transaction_plans" -> stringResource(R.string.packages_doctor_transaction_plans)
        else -> name
    }

@Composable
private fun doctorSummary(
    name: String,
    detail: String,
): String =
    when (name) {
        "dpkg_audit" -> stringResource(R.string.packages_doctor_summary_dpkg_audit)
        "half_configured" -> stringResource(R.string.packages_doctor_summary_half_configured)
        "apt_lock" -> stringResource(R.string.packages_doctor_summary_apt_lock)
        "sources_list" -> stringResource(R.string.packages_doctor_summary_sources_list)
        "catalog" -> stringResource(R.string.packages_doctor_summary_catalog)
        "github_api" -> stringResource(R.string.packages_doctor_summary_github_api)
        "history" -> stringResource(R.string.packages_doctor_summary_history)
        "transaction_plans" -> stringResource(R.string.packages_doctor_summary_transaction_plans)
        else -> detail
    }

@Composable
private fun DoctorStatusIcon(status: String) {
    val color =
        when (status) {
            "ok" -> Palette.accent
            "fail" -> Palette.red
            else -> Palette.muted
        }
    Canvas(Modifier.size(26.dp)) {
        val w = size.width
        val h = size.height
        val sw = 2.dp.toPx()
        when (status) {
            "ok" -> {
                drawCircle(color, radius = w * 0.38f, center = center, style = Stroke(sw))
                val check =
                    Path().apply {
                        moveTo(w * 0.32f, h * 0.52f)
                        lineTo(w * 0.46f, h * 0.66f)
                        lineTo(w * 0.70f, h * 0.38f)
                    }
                drawPath(check, color, style = Stroke(sw))
            }
            "fail" -> {
                drawCircle(color, radius = w * 0.38f, center = center, style = Stroke(sw))
                drawLine(color, Offset(w * 0.38f, h * 0.38f), Offset(w * 0.62f, h * 0.62f), sw, StrokeCap.Round)
                drawLine(color, Offset(w * 0.62f, h * 0.38f), Offset(w * 0.38f, h * 0.62f), sw, StrokeCap.Round)
            }
            else -> {
                val triangle =
                    Path().apply {
                        moveTo(w * 0.5f, h * 0.12f)
                        lineTo(w * 0.86f, h * 0.80f)
                        lineTo(w * 0.14f, h * 0.80f)
                        close()
                    }
                drawPath(triangle, color, style = Stroke(sw))
                drawLine(color, Offset(w * 0.5f, h * 0.38f), Offset(w * 0.5f, h * 0.62f), sw, StrokeCap.Round)
                drawCircle(color, radius = w * 0.045f, center = Offset(w * 0.5f, h * 0.72f))
            }
        }
    }
}

@Composable
private fun DiagnosticSection(
    apt: Apt,
    modifier: Modifier = Modifier,
) {
    var refreshKey by remember { mutableIntStateOf(0) }
    var expandedNames by remember { mutableStateOf<Set<String>>(emptySet()) }
    val revision = apt.revision.intValue
    val checks = debupRead(apt, refreshKey to revision) { apt.doctor().takeIf { it.isNotEmpty() } }
    val list = checks.data
    LazyColumn(
        modifier = modifier,
        contentPadding = LocalPanelScrollEnd.current,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(LauncherStyle.shape(18.dp))
                    .background(Palette.surface)
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        stringResource(R.string.debup_section_diagnostic),
                        Modifier.weight(1f),
                        style = Mono.copy(fontSize = TextSize.Item),
                        maxLines = 1,
                    )
                    BracketAction(
                        stringResource(R.string.linux_updates_check),
                        Palette.accent,
                        Modifier.takesPassedKeys().passesKeys(),
                    ) { refreshKey++ }
                }
                if (list == null) {
                    BasicText(
                        checks.placeholder(),
                        Modifier.padding(top = 8.dp),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    )
                } else {
                    BasicText(
                        stringResource(
                            R.string.packages_checks_count,
                            list.count { it.status == "ok" },
                            list.size,
                        ),
                        Modifier.padding(top = 8.dp),
                        style = Mono.copy(color = Palette.accent, fontSize = TextSize.Small),
                    )
                    val warnCount = list.count { it.status == "warn" }
                    val failCount = list.count { it.status == "fail" }
                    if (warnCount > 0) {
                        BasicText(
                            stringResource(R.string.packages_tab_count, stringResource(R.string.packages_doctor_warn), warnCount),
                            Modifier.padding(top = 2.dp),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        )
                    }
                    if (failCount > 0) {
                        BasicText(
                            stringResource(R.string.packages_tab_count, stringResource(R.string.packages_history_failed), failCount),
                            Modifier.padding(top = 2.dp),
                            style = Mono.copy(color = Palette.red, fontSize = TextSize.Small),
                        )
                    }
                }
            }
        }
        if (list != null) {
            items(list, key = { it.name }) { check ->
                val expanded = check.name in expandedNames
                val statusColor =
                    when (check.status) {
                        "ok" -> Palette.accent
                        "fail" -> Palette.red
                        else -> Palette.muted
                    }
                val statusText =
                    when (check.status) {
                        "ok" -> stringResource(R.string.packages_history_success)
                        "fail" -> stringResource(R.string.packages_history_failed)
                        else -> stringResource(R.string.packages_doctor_warn)
                    }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(LauncherStyle.shape(18.dp))
                        .background(Palette.surface)
                        .padding(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DoctorStatusIcon(check.status)
                        Spacer(Modifier.padding(start = 10.dp))
                        BasicText(
                            doctorLabel(check.name),
                            Modifier.weight(1f),
                            style = Mono.copy(fontSize = TextSize.Item),
                            maxLines = 2,
                        )
                        BasicText(statusText, style = Mono.copy(color = statusColor, fontSize = TextSize.Small), maxLines = 1)
                    }
                    BasicText(
                        doctorSummary(check.name, check.detail),
                        Modifier.padding(top = 6.dp),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        maxLines = 2,
                    )
                    if (expanded) {
                        BasicText(
                            check.detail,
                            Modifier.padding(top = 4.dp),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        )
                    }
                    BracketAction(
                        stringResource(R.string.packages_history_details),
                        Palette.muted,
                        Modifier
                            .padding(top = 4.dp)
                            .takesPassedKeys()
                            .passesKeys(),
                    ) {
                        expandedNames =
                            if (expanded) {
                                expandedNames - check.name
                            } else {
                                expandedNames + check.name
                            }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfigurationSection(
    apt: Apt,
    modifier: Modifier = Modifier,
) {
    var refreshKey by remember { mutableIntStateOf(0) }
    var tokenField by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var showTokenField by remember { mutableStateOf(false) }
    val revision = apt.revision.intValue
    val scope = rememberCoroutineScope()
    val configRead = debupRead(apt, refreshKey to revision) { apt.config() }
    val loaded = configRead.data
    LazyColumn(
        modifier = modifier,
        contentPadding = LocalPanelScrollEnd.current,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionCard(stringResource(R.string.debup_config_info_title)) {
                if (loaded == null) {
                    BasicText(
                        configRead.placeholder(),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    )
                } else {
                    DetailLine(stringResource(R.string.packages_detail_version), loaded.version)
                    DetailLine(stringResource(R.string.packages_config_catalog), "${loaded.catalogEntries}")
                }
            }
        }
        if (loaded != null) {
            val current = loaded
            item {
                SectionCard(stringResource(R.string.packages_config_token)) {
                    BasicText(
                        stringResource(
                            if (current.authenticated) {
                                R.string.packages_config_authenticated
                            } else {
                                R.string.packages_config_anonymous
                            },
                        ),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    )
                    if (showTokenField) {
                        BasicTextField(
                            value = tokenField,
                            onValueChange = { tokenField = it },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            textStyle = Mono.copy(color = Palette.accent, fontSize = TextSize.Item),
                            cursorBrush = SolidColor(Palette.accent),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier =
                                Modifier
                                    .padding(top = 8.dp)
                                    .clip(LauncherStyle.shape(12.dp))
                                    .background(Palette.border)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            BracketAction(
                                stringResource(R.string.packages_config_token_set),
                                Palette.accent,
                                Modifier.takesPassedKeys().passesKeys(),
                            ) {
                                if (tokenField.isNotBlank() && !saving) {
                                    saving = true
                                    scope.launch {
                                        if (apt.setToken(tokenField)) {
                                            tokenField = ""
                                            showTokenField = false
                                            refreshKey++
                                        }
                                        saving = false
                                    }
                                }
                            }
                            Spacer(Modifier.padding(start = 8.dp))
                            BracketAction(
                                stringResource(R.string.linux_cancel),
                                Palette.muted,
                                Modifier.takesPassedKeys().passesKeys(),
                            ) {
                                tokenField = ""
                                showTokenField = false
                            }
                        }
                    } else {
                        BracketAction(
                            stringResource(R.string.packages_config_token_replace),
                            Palette.accent,
                            Modifier
                                .padding(top = 8.dp)
                                .takesPassedKeys()
                                .passesKeys(),
                        ) { showTokenField = true }
                    }
                }
            }
            item {
                SectionCard(stringResource(R.string.packages_config_quota_title)) {
                    val remaining = current.quotaRemaining
                    val limit = current.quotaLimit
                    if (remaining != null && limit != null) {
                        BasicText(
                            stringResource(R.string.packages_quota, remaining, limit),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        )
                        if (limit > 0) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp)
                                    .height(3.dp)
                                    .clip(LauncherStyle.shape(2.dp))
                                    .background(Palette.border),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth((remaining.toFloat() / limit.toFloat()).coerceIn(0f, 1f))
                                        .height(3.dp)
                                        .background(Palette.accent),
                                )
                            }
                        }
                    } else {
                        BasicText(
                            stringResource(R.string.packages_config_anonymous),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        )
                    }
                }
            }
            item {
                val cacheText =
                    when {
                        current.cacheSizeBytes < 1024 -> stringResource(R.string.packages_size_b, current.cacheSizeBytes.toInt())
                        current.cacheSizeBytes < 1024 * 1024 -> stringResource(R.string.packages_size_kb, current.cacheSizeBytes / 1024f)
                        else -> stringResource(R.string.packages_size_mb, current.cacheSizeBytes / 1024f / 1024f)
                    }
                SectionCard(stringResource(R.string.packages_config_cache)) {
                    BasicText(
                        cacheText,
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    )
                }
            }
            item {
                SectionCard(stringResource(R.string.packages_config_concurrency)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.weight(1f))
                        BracketAction(
                            stringResource(R.string.packages_config_concurrency_dec),
                            Palette.muted,
                            Modifier.takesPassedKeys().passesKeys(),
                        ) {
                            if (current.probeConcurrency > 1 && !saving) {
                                saving = true
                                scope.launch {
                                    apt.setProbeConcurrency(current.probeConcurrency - 1)
                                    saving = false
                                    refreshKey++
                                }
                            }
                        }
                        BasicText(
                            "${current.probeConcurrency}",
                            Modifier.padding(horizontal = 8.dp),
                            style = Mono.copy(fontSize = TextSize.Small),
                        )
                        BracketAction(
                            stringResource(R.string.packages_config_concurrency_inc),
                            Palette.muted,
                            Modifier.takesPassedKeys().passesKeys(),
                        ) {
                            if (current.probeConcurrency < 16 && !saving) {
                                saving = true
                                scope.launch {
                                    apt.setProbeConcurrency(current.probeConcurrency + 1)
                                    saving = false
                                    refreshKey++
                                }
                            }
                        }
                    }
                }
            }
            item {
                SectionCard(stringResource(R.string.packages_config_sources)) {
                    if (current.sources.isEmpty()) {
                        BasicText(
                            stringResource(R.string.packages_none),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        )
                    } else {
                        for (source in current.sources.take(30)) {
                            BasicText(
                                "${source.packageName} · ${source.repo} · ${source.status}",
                                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
            item {
                SectionCard(stringResource(R.string.packages_config_locked)) {
                    if (current.lockedPackages.isEmpty()) {
                        BasicText(
                            stringResource(R.string.packages_locked_none),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        )
                    } else {
                        for (name in current.lockedPackages.take(20)) {
                            BasicText(name, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
