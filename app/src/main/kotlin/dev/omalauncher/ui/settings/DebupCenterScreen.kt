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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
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
import dev.omalauncher.ui.BracketAction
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
import kotlinx.coroutines.launch

private enum class DebupSection {
    Search,
    Catalog,
    Installed,
    Updates,
    History,
    Diagnostic,
    Configuration,
}

@Composable
fun DebupCenterScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
) {
    var section by remember { mutableStateOf<DebupSection?>(null) }
    var showPackages by remember { mutableStateOf(false) }
    var packagesTab by remember { mutableStateOf(PackageTab.All) }
    var packagesUpdatesOnly by remember { mutableStateOf(false) }
    var packagesSeed by remember { mutableStateOf("") }
    val apt = runtime.apt

    fun openPackages(
        forSection: DebupSection,
        seed: String = "",
    ) {
        packagesTab =
            when (forSection) {
                DebupSection.Catalog -> PackageTab.Debup
                else -> PackageTab.All
            }
        packagesUpdatesOnly = forSection == DebupSection.Updates
        packagesSeed = seed
        showPackages = true
    }

    OverlayPanel(
        stringResource(
            when (section) {
                null -> R.string.debup_center_title
                DebupSection.Search -> R.string.debup_section_search
                DebupSection.Catalog -> R.string.debup_section_catalog
                DebupSection.Installed -> R.string.debup_section_installed
                DebupSection.Updates -> R.string.debup_section_updates
                DebupSection.History -> R.string.debup_section_history
                DebupSection.Diagnostic -> R.string.debup_section_diagnostic
                DebupSection.Configuration -> R.string.debup_section_configuration
            },
        ),
        onDismiss,
        contentWidth = ReadingWidth,
        scrollsUnderBars = true,
        onBack = if (section != null) ({ section = null }) else null,
    ) {
        when (section) {
            null ->
                MenuContent(
                    modifier = Modifier.weight(1f),
                    apt = apt,
                    runtime = runtime,
                    onSection = { target ->
                        section = target
                        if (target == DebupSection.Search || target == DebupSection.Catalog ||
                            target == DebupSection.Installed || target == DebupSection.Updates
                        ) {
                            openPackages(target)
                        }
                    },
                    onSearchGo = { seed ->
                        section = DebupSection.Search
                        openPackages(DebupSection.Search, seed)
                    },
                )
            DebupSection.History -> HistorySection(apt, startOpen = true, fixedOpen = true)
            DebupSection.Diagnostic -> DiagnosticSection(apt)
            DebupSection.Configuration -> ConfigurationSection(apt)
            else ->
                BasicText(
                    stringResource(
                        when (section) {
                            DebupSection.Search -> R.string.debup_section_search
                            DebupSection.Catalog -> R.string.debup_section_catalog
                            DebupSection.Installed -> R.string.debup_section_installed
                            else -> R.string.debup_section_updates
                        },
                    ),
                    Modifier.padding(top = 12.dp),
                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                )
        }
    }
    if (showPackages) {
        PackagesScreen(
            runtime,
            onDismiss = { showPackages = false },
            initialTab = packagesTab,
            updatesOnly = packagesUpdatesOnly,
            initialQuery = packagesSeed,
        )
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
    modifier: Modifier = Modifier,
    apt: Apt,
    runtime: Runtime,
    onSection: (DebupSection) -> Unit,
    onSearchGo: (String) -> Unit,
) {
    var menuQuery by remember { mutableStateOf("") }
    val revision = apt.revision.intValue
    val config by produceState<DebupConfig?>(null, revision) { value = apt.config() }
    val aptTotal by produceState<Int?>(null, revision) { value = apt.statsAptTotal() }
    val installedCount by produceState<Int?>(null, revision) { value = apt.installed().size }
    val doctorChecks by produceState<List<DoctorCheck>?>(null) { value = apt.doctor() }
    val pending = runtime.updates.pending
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
                                    pending == null -> R.string.packages_loading
                                    !pending.complete -> R.string.debup_status_incomplete
                                    pending.count == 0 -> R.string.debup_status_up_to_date
                                    else -> R.string.debup_status_updates
                                },
                            ),
                            style = Mono.copy(
                                color = if (pending != null && !pending.complete) Palette.red else Palette.accent,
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
                            aptTotal?.toString() ?: "…",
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
                            config?.sources?.size?.toString() ?: "…",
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
                                ?: stringResource(R.string.packages_loading),
                        onClick = { onSection(DebupSection.Catalog) },
                    ) { MenuGlyph(0) }
                }
                Box(Modifier.weight(1f)) {
                    MenuCard(
                        title = stringResource(R.string.debup_section_installed),
                        subtitle =
                            installedCount?.let { stringResource(R.string.packages_managed_count, it) }
                                ?: stringResource(R.string.packages_loading),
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
                        subtitle = stringResource(R.string.debup_section_history),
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
                            doctorChecks?.let { checks ->
                                stringResource(R.string.packages_checks_count, checks.count { it.status == "ok" }, checks.size)
                            } ?: stringResource(R.string.packages_loading),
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
                        subtitle = config?.let { stringResource(R.string.packages_config_cache) } ?: stringResource(R.string.packages_loading),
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
                    if (config?.authenticated == true && quotaRemaining != null && quotaLimit != null) {
                        stringResource(R.string.packages_quota, quotaRemaining, quotaLimit)
                    } else if (config?.authenticated == true) {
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
private fun DiagnosticSection(apt: Apt) {
    var refreshKey by remember { mutableIntStateOf(0) }
    val revision = apt.revision.intValue
    val checks by produceState<List<DoctorCheck>?>(null, refreshKey, revision) {
        value = apt.doctor()
    }
    Column(Modifier.padding(top = 8.dp)) {
        BracketAction(
            stringResource(R.string.linux_updates_check),
            Palette.accent,
            Modifier.takesPassedKeys().passesKeys(),
        ) { refreshKey++ }
        val list = checks
        if (list == null) {
            BasicText(
                stringResource(R.string.packages_loading),
                Modifier.padding(top = 8.dp),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            )
        } else {
            for (check in list) {
                Row(
                    Modifier.padding(top = 8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .background(
                                when (check.status) {
                                    "ok" -> Palette.accent
                                    "fail" -> Palette.red
                                    else -> Palette.muted
                                },
                                CircleShape,
                            ),
                    )
                    Spacer(Modifier.padding(start = 8.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(check.name, style = Mono.copy(fontSize = TextSize.Small))
                        BasicText(check.detail, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfigurationSection(apt: Apt) {
    var refreshKey by remember { mutableIntStateOf(0) }
    var tokenField by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val revision = apt.revision.intValue
    val scope = rememberCoroutineScope()
    val config by produceState<DebupConfig?>(null, refreshKey, revision) {
        value = apt.config()
    }
    val loaded = config
    Column(Modifier.padding(top = 8.dp)) {
        if (loaded == null) {
            BasicText(
                stringResource(R.string.packages_loading),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            )
            return@Column
        }
        DetailLine(stringResource(R.string.packages_detail_version), loaded.version)
        DetailLine(
            stringResource(R.string.packages_config_token),
            stringResource(
                if (loaded.authenticated) {
                    R.string.packages_config_authenticated
                } else {
                    R.string.packages_config_anonymous
                },
            ),
        )
        val remaining = loaded.quotaRemaining
        val limit = loaded.quotaLimit
        if (remaining != null && limit != null) {
            BasicText(
                stringResource(R.string.packages_quota, remaining, limit),
                Modifier.padding(top = 4.dp),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            )
        }
        DetailLine(stringResource(R.string.packages_config_cache), "${loaded.cacheSizeBytes} B")
        DetailLine(stringResource(R.string.packages_config_catalog), "${loaded.catalogEntries}")
        Row(
            Modifier.padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                stringResource(R.string.packages_config_concurrency),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            )
            Spacer(Modifier.padding(start = 8.dp))
            BracketAction(
                stringResource(R.string.packages_config_concurrency_dec),
                Palette.muted,
                Modifier.takesPassedKeys().passesKeys(),
            ) {
                if (loaded.probeConcurrency > 1 && !saving) {
                    saving = true
                    scope.launch {
                        apt.setProbeConcurrency(loaded.probeConcurrency - 1)
                        saving = false
                        refreshKey++
                    }
                }
            }
            BasicText(
                "${loaded.probeConcurrency}",
                Modifier.padding(horizontal = 8.dp),
                style = Mono.copy(fontSize = TextSize.Small),
            )
            BracketAction(
                stringResource(R.string.packages_config_concurrency_inc),
                Palette.muted,
                Modifier.takesPassedKeys().passesKeys(),
            ) {
                if (loaded.probeConcurrency < 16 && !saving) {
                    saving = true
                    scope.launch {
                        apt.setProbeConcurrency(loaded.probeConcurrency + 1)
                        saving = false
                        refreshKey++
                    }
                }
            }
        }
        BasicText(
            stringResource(R.string.packages_config_locked),
            Modifier.padding(top = 10.dp),
            style = Mono.copy(fontSize = TextSize.Item),
        )
        if (loaded.lockedPackages.isNotEmpty()) {
            for (name in loaded.lockedPackages.take(20)) {
                BasicText(name, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small), maxLines = 1)
            }
        }
        BasicText(
            stringResource(R.string.packages_config_sources),
            Modifier.padding(top = 10.dp),
            style = Mono.copy(fontSize = TextSize.Item),
        )
        for (source in loaded.sources.take(30)) {
            BasicText(
                "${source.packageName} — ${source.repo} (${source.status})",
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                maxLines = 1,
            )
        }
        BasicText(
            stringResource(R.string.packages_config_token),
            Modifier.padding(top = 12.dp, bottom = 4.dp),
            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
        )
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
                    .clip(LauncherStyle.shape(12.dp))
                    .background(Palette.surface)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
        )
        if (tokenField.isNotBlank() && !saving) {
            BracketAction(
                stringResource(R.string.packages_config_token_set),
                Palette.accent,
                Modifier
                    .padding(top = 8.dp)
                    .takesPassedKeys()
                    .passesKeys(),
            ) {
                saving = true
                scope.launch {
                    if (apt.setToken(tokenField)) {
                        tokenField = ""
                        refreshKey++
                    }
                    saving = false
                }
            }
        }
    }
}
