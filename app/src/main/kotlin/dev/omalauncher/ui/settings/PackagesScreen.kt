package dev.omalauncher.ui.settings

import dev.omalauncher.ui.LocalPanelScrollEnd
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.Runtime
import dev.omalauncher.R
import dev.omalauncher.linux.JobState
import dev.omalauncher.linux.LinuxUpdate
import dev.omalauncher.linux.LinuxUpdates
import dev.omalauncher.linux.Package
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.JobLog
import dev.omalauncher.ui.LauncherStyle
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.OverlayPanel
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.card
import dev.omalauncher.ui.home.SearchField
import dev.omalauncher.ui.passesKeys
import dev.omalauncher.ui.takesPassedKeys

private enum class PackageTab {
    All,
    Apt,
    Debup,
}

@Composable
fun PackagesScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
) {
    val apt = runtime.apt
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(PackageTab.All) }
    val revision = apt.revision.intValue
    val loaded by produceState<Pair<String, List<Package>>?>(null, query, revision) {
        val q = query.trim()
        if (q.isNotEmpty()) delay(350)
        value = q to (if (q.isEmpty()) apt.installed() else apt.search(q))
    }
    val searching = loaded?.first != query.trim()

    fun act(block: suspend () -> Boolean) {
        scope.launch { if (block()) runtime.refreshApps() }
    }

    OverlayPanel(stringResource(R.string.packages_title), onDismiss, contentWidth = ReadingWidth, scrollsUnderBars = true) {
        SearchField(query, onChange = { query = it }, onGo = {}, placeholder = stringResource(R.string.packages_search))
        if (query.isNotBlank()) {
            val all = loaded?.second.orEmpty()
            val aptCount = all.count { it.debupRepo == null }
            Row(
                Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PackageTabPill(
                    stringResource(R.string.packages_tab_count, stringResource(R.string.packages_tab_all), all.size),
                    tab == PackageTab.All,
                ) { tab = PackageTab.All }
                PackageTabPill(
                    stringResource(R.string.packages_tab_count, stringResource(R.string.packages_tab_apt), aptCount),
                    tab == PackageTab.Apt,
                ) { tab = PackageTab.Apt }
                PackageTabPill(
                    stringResource(R.string.packages_tab_count, stringResource(R.string.packages_tab_debup), all.size - aptCount),
                    tab == PackageTab.Debup,
                ) { tab = PackageTab.Debup }
            }
        }
        BasicText(
            stringResource(R.string.packages_intro),
            Modifier.padding(vertical = 8.dp),
            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
        )
        var updates by remember { mutableStateOf<LinuxUpdates?>(null) }
        var checking by remember { mutableStateOf(false) }
        var updating by remember { mutableStateOf(false) }
        var blocked by remember { mutableStateOf(false) }
        if (query.isBlank()) {
            Column(
                Modifier
                    .card(10.dp)
                    .padding(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        stringResource(R.string.linux_updates_title),
                        Modifier.weight(1f),
                        style = Mono.copy(fontSize = TextSize.Item),
                    )
                    if (!checking && !updating) {
                        BracketAction(
                            stringResource(R.string.linux_updates_check),
                            Palette.accent,
                            Modifier.takesPassedKeys().passesKeys(),
                        ) {
                            scope.launch {
                                checking = true
                                updates = apt.linuxUpdates()
                                checking = false
                            }
                        }
                    }
                }
                val currentUpdates = updates
                when {
                    checking -> BasicText(
                        stringResource(R.string.packages_loading),
                        Modifier.padding(top = 6.dp),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    )
                    currentUpdates != null && !currentUpdates.complete -> {
                        if (currentUpdates.aptError != null) {
                            BasicText(
                                stringResource(R.string.settings_updates_apt_failed),
                                Modifier.padding(top = 6.dp),
                                style = Mono.copy(color = Palette.red, fontSize = TextSize.Small),
                            )
                        } else {
                            BasicText(
                                pluralStringResource(R.plurals.settings_updates_apt_count, currentUpdates.apt.size, currentUpdates.apt.size),
                                Modifier.padding(top = 6.dp),
                                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                            )
                        }
                        if (currentUpdates.debupError != null) {
                            BasicText(
                                stringResource(R.string.settings_updates_debup_failed),
                                Modifier.padding(top = 2.dp),
                                style = Mono.copy(color = Palette.red, fontSize = TextSize.Small),
                            )
                        } else {
                            BasicText(
                                pluralStringResource(R.plurals.settings_updates_debup_count, currentUpdates.debup.size, currentUpdates.debup.size),
                                Modifier.padding(top = 2.dp),
                                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                            )
                        }
                        for (u in currentUpdates.all) {
                            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
                                BasicText(u.name, style = Mono.copy(fontSize = TextSize.Small))
                                Spacer(Modifier.padding(start = 8.dp))
                                BasicText(
                                    "${u.installed} → ${u.available} · ${u.repo ?: stringResource(R.string.linux_updates_apt)}",
                                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                                    maxLines = 1,
                                )
                            }
                        }
                        if (blocked) {
                            BasicText(
                                stringResource(R.string.linux_updates_blocked),
                                Modifier.padding(top = 6.dp),
                                style = Mono.copy(color = Palette.red, fontSize = TextSize.Small),
                            )
                        }
                        if (currentUpdates.total > 0 && !updating) {
                            BracketAction(
                                stringResource(R.string.linux_updates_all),
                                Palette.accent,
                                Modifier
                                    .padding(top = 6.dp)
                                    .takesPassedKeys()
                                    .passesKeys(),
                            ) {
                                scope.launch {
                                    updating = true
                                    blocked = false
                                    val ok = apt.debupUpgrade()
                                    updating = false
                                    if (ok) {
                                        updates = currentUpdates.copy(apt = emptyList(), debup = emptyList(), checkedAt = System.currentTimeMillis())
                                        runtime.refreshApps()
                                    } else {
                                        blocked = apt.upgradeBlocked
                                    }
                                }
                            }
                        }
                    }
                    currentUpdates != null -> {
                        val list = currentUpdates.all
                        BasicText(
                            pluralStringResource(R.plurals.settings_updates_apt_count, currentUpdates.apt.size, currentUpdates.apt.size),
                            Modifier.padding(top = 6.dp),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        )
                        BasicText(
                            pluralStringResource(R.plurals.settings_updates_debup_count, currentUpdates.debup.size, currentUpdates.debup.size),
                            Modifier.padding(top = 2.dp),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        )
                        if (list.isEmpty()) {
                            BasicText(
                                stringResource(R.string.linux_updates_none),
                                Modifier.padding(top = 6.dp),
                                style = Mono.copy(color = Palette.accent, fontSize = TextSize.Small),
                            )
                        }
                        for (u in list) {
                            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
                                BasicText(u.name, style = Mono.copy(fontSize = TextSize.Small))
                                Spacer(Modifier.padding(start = 8.dp))
                                BasicText(
                                    "${u.installed} → ${u.available} · ${u.repo ?: stringResource(R.string.linux_updates_apt)}",
                                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                                    maxLines = 1,
                                )
                            }
                        }
                        if (blocked) {
                            BasicText(
                                stringResource(R.string.linux_updates_blocked),
                                Modifier.padding(top = 6.dp),
                                style = Mono.copy(color = Palette.red, fontSize = TextSize.Small),
                            )
                        }
                        if (!updating && list.isNotEmpty()) {
                            BracketAction(
                                stringResource(R.string.linux_updates_all),
                                Palette.accent,
                                Modifier
                                    .padding(top = 6.dp)
                                    .takesPassedKeys()
                                    .passesKeys(),
                            ) {
                                scope.launch {
                                    updating = true
                                    blocked = false
                                    val ok = apt.debupUpgrade()
                                    updating = false
                                    if (ok) {
                                        updates = currentUpdates.copy(apt = emptyList(), debup = emptyList(), checkedAt = System.currentTimeMillis())
                                        runtime.refreshApps()
                                    } else {
                                        blocked = apt.upgradeBlocked
                                    }
                                }
                            }
                        }
                    }
                }
                JobLog(apt.states["dbp-upgrade"] ?: JobState.Idle)
            }
            Spacer(Modifier.padding(bottom = 8.dp))
        }
        val list = loaded?.second.orEmpty()
        val shown =
            if (query.isBlank()) {
                list
            } else {
                when (tab) {
                    PackageTab.All -> list
                    PackageTab.Apt -> list.filter { it.debupRepo == null }
                    PackageTab.Debup -> list.filter { it.debupRepo != null }
                }
            }
        val status =
            when {
                searching -> stringResource(if (query.isBlank()) R.string.packages_loading else R.string.packages_searching)
                query.isBlank() -> stringResource(R.string.packages_installed, list.size)
                shown.isEmpty() -> stringResource(R.string.packages_none)
                else -> pluralStringResource(R.plurals.packages_results, shown.size, shown.size)
            }
        BasicText(status, Modifier.padding(bottom = 6.dp), style = Mono.copy(color = Palette.muted))
        LazyColumn(contentPadding = LocalPanelScrollEnd.current, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Linux apt lists a package in two repos (one the user added) twice.
            items(shown, key = { "${it.repo}/${it.name}" }) { pkg ->
                val update = updates?.all?.firstOrNull { it.name == pkg.name }
                PackageRow(
                    pkg = pkg,
                    core = pkg.name in apt.core || pkg.name in apt.protectedPkgs,
                    state = apt.states[pkg.name] ?: JobState.Idle,
                    update = update,
                    onInstall = { act { apt.install(pkg) } },
                    onRemove = { act { apt.remove(pkg.name) } },
                    onUpdate = {
                        act {
                            val repo = update?.repo ?: pkg.debupRepo
                            if (repo != null) apt.debupInstall(pkg.name, repo) else apt.install(pkg)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun PackageTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val background by animateColorAsState(if (selected) Palette.surface else Color.Transparent, tween(220), label = "packageTabBackground")
    val foreground by animateColorAsState(if (selected) Palette.accent else Palette.muted, tween(220), label = "packageTabForeground")
    BasicText(
        label,
        Modifier
            .clip(LauncherStyle.shape(18.dp))
            .background(background)
            .clickable(onClick = onClick)
            .takesPassedKeys()
            .passesKeys()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        style = Mono.copy(color = foreground),
        maxLines = 1,
    )
}

@Composable
private fun PackageRow(
    pkg: Package,
    core: Boolean,
    state: JobState,
    update: LinuxUpdate?,
    onInstall: () -> Unit,
    onRemove: () -> Unit,
    onUpdate: () -> Unit,
) {
    var confirming by remember(pkg.name, pkg.installed) { mutableStateOf(false) }
    Column(
        Modifier.card(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    BasicText(pkg.name, style = Mono.copy(fontSize = TextSize.Item))
                    Spacer(Modifier.padding(start = 8.dp))
                    BasicText(
                        listOfNotNull(pkg.repo, pkg.version).joinToString(" "),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        maxLines = 1,
                    )
                }
                if (pkg.description.isNotEmpty()) {
                    BasicText(pkg.description, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small), maxLines = 2)
                }
            }
            val confirm = remember { FocusRequester() }
            when {
                state is JobState.Working -> BasicText(stringResource(R.string.linux_job_working, stringResource(state.action)), style = Mono.copy(color = Palette.accent))
                pkg.debupRepo != null && pkg.updateAvailable -> BracketAction(stringResource(R.string.linux_updates_update_one), Palette.accent, Modifier.takesPassedKeys().passesKeys(), onUpdate)
                pkg.installed && core -> BasicText(stringResource(R.string.packages_required), Modifier.padding(horizontal = 8.dp), style = Mono.copy(color = Palette.muted))
                pkg.installed && update != null && !confirming -> BracketAction(stringResource(R.string.linux_updates_update_one), Palette.accent, Modifier.takesPassedKeys().passesKeys(), onUpdate)
                pkg.installed && confirming -> BracketAction(stringResource(R.string.packages_confirm), Palette.red, Modifier.focusRequester(confirm).passesKeys(), onRemove)
                pkg.installed -> BracketAction(stringResource(R.string.packages_remove), Palette.red, Modifier.takesPassedKeys().passesKeys(confirm)) { confirming = true }
                else -> BracketAction(stringResource(R.string.packages_install), Palette.accent, Modifier.takesPassedKeys().passesKeys(), onInstall)
            }
        }
        JobLog(state)
    }
}
