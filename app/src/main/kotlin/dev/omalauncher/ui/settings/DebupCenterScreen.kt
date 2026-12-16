package dev.omalauncher.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.linux.Apt
import dev.omalauncher.linux.DebupConfig
import dev.omalauncher.linux.DoctorCheck
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.LauncherStyle
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.TextSize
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
    var section by remember { mutableStateOf(DebupSection.Search) }
    var showPackages by remember { mutableStateOf(false) }
    var packagesTab by remember { mutableStateOf(PackageTab.All) }
    var packagesUpdatesOnly by remember { mutableStateOf(false) }
    val apt = runtime.apt

    fun openPackages(forSection: DebupSection) {
        packagesTab =
            when (forSection) {
                DebupSection.Catalog -> PackageTab.Debup
                else -> PackageTab.All
            }
        packagesUpdatesOnly = forSection == DebupSection.Updates
        showPackages = true
    }

    LaunchedEffect(Unit) {
        openPackages(DebupSection.Search)
    }

    OverlayPanel(stringResource(R.string.debup_center_title), onDismiss, contentWidth = ReadingWidth, scrollsUnderBars = true) {
        FlowRow(
            Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            for (candidate in DebupSection.values()) {
                PackageTabPill(
                    stringResource(
                        when (candidate) {
                            DebupSection.Search -> R.string.debup_section_search
                            DebupSection.Catalog -> R.string.debup_section_catalog
                            DebupSection.Installed -> R.string.debup_section_installed
                            DebupSection.Updates -> R.string.debup_section_updates
                            DebupSection.History -> R.string.debup_section_history
                            DebupSection.Diagnostic -> R.string.debup_section_diagnostic
                            DebupSection.Configuration -> R.string.debup_section_configuration
                        },
                    ),
                    section == candidate,
                ) {
                    section = candidate
                    if (candidate == DebupSection.Search || candidate == DebupSection.Catalog ||
                        candidate == DebupSection.Installed || candidate == DebupSection.Updates
                    ) {
                        openPackages(candidate)
                    }
                }
            }
        }
        when (section) {
            DebupSection.History -> HistorySection(apt, startOpen = true, fixedOpen = true)
            DebupSection.Diagnostic -> DiagnosticSection(apt)
            DebupSection.Configuration -> ConfigurationSection(apt)
            else -> BasicText(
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
        )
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
