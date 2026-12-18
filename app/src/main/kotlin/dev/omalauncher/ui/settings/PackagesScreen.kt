package dev.omalauncher.ui.settings

import dev.omalauncher.ui.LocalPanelScrollEnd
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.Runtime
import dev.omalauncher.R
import dev.omalauncher.linux.Apt
import dev.omalauncher.linux.HistoryEntry
import dev.omalauncher.linux.InspectInfo
import dev.omalauncher.linux.JobState
import dev.omalauncher.linux.LinuxUpdate
import dev.omalauncher.linux.LinuxUpdates
import dev.omalauncher.linux.Package
import dev.omalauncher.linux.CompatState
import dev.omalauncher.linux.SourceProvenance
import dev.omalauncher.linux.filterByProvenance
import dev.omalauncher.linux.matchesInstalledQuery
import dev.omalauncher.linux.shouldBrowseCatalog
import dev.omalauncher.linux.PlanInfo
import dev.omalauncher.linux.compatState
import dev.omalauncher.linux.normalizeArchitecture
import dev.omalauncher.linux.UndoProposal
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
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
import android.os.Build
import dev.omalauncher.ui.home.SearchField
import dev.omalauncher.ui.passesKeys
import dev.omalauncher.ui.takesPassedKeys

enum class PackageTab {
    All,
    Apt,
    Debup,
}

private enum class PackageStateFilter {
    All,
    Installed,
    Available,
    Updates,
}

private enum class PackageCompatFilter {
    All,
    Compatible,
    Unknown,
    Incompatible,
}

private fun compatOf(
    pkg: Package,
    deviceArch: String,
    verifiedArch: String? = null,
): PackageCompatFilter =
    when (pkg.compatState(deviceArch, verifiedArch)) {
        CompatState.DeclaredCompatible, CompatState.VerifiedCompatible -> PackageCompatFilter.Compatible
        CompatState.Unknown -> PackageCompatFilter.Unknown
        CompatState.DeclaredIncompatible -> PackageCompatFilter.Incompatible
    }

private fun stateOf(
    pkg: Package,
    update: LinuxUpdate?,
): PackageStateFilter =
    when {
        pkg.updateAvailable || update != null -> PackageStateFilter.Updates
        pkg.installed -> PackageStateFilter.Installed
        else -> PackageStateFilter.Available
    }

@Composable
fun PackagesScreen(
    runtime: Runtime,
    onDismiss: () -> Unit,
    initialTab: PackageTab = PackageTab.All,
    updatesOnly: Boolean = false,
    showSearch: Boolean = true,
    initialQuery: String = "",
) {
    OverlayPanel(stringResource(R.string.packages_title), onDismiss, contentWidth = ReadingWidth, scrollsUnderBars = true) {
        PackagesContent(
            runtime = runtime,
            initialTab = initialTab,
            updatesOnly = updatesOnly,
            showSearch = showSearch,
            initialQuery = initialQuery,
        )
    }
}

@Composable
internal fun ColumnScope.PackagesContent(
    runtime: Runtime,
    initialTab: PackageTab = PackageTab.All,
    updatesOnly: Boolean = false,
    showSearch: Boolean = true,
    initialQuery: String = "",
    preferCompatible: Boolean = false,
    embedded: Boolean = false,
    installedOnly: Boolean = false,
) {
    val apt = runtime.packages
    val scope = rememberCoroutineScope()
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var tab by remember(initialTab) { mutableStateOf(initialTab) }
    var stateFilter by remember { mutableStateOf(PackageStateFilter.All) }
    var compatFilter by remember(preferCompatible) { mutableStateOf(if (preferCompatible) PackageCompatFilter.Compatible else PackageCompatFilter.All) }
    var filtersOpen by remember { mutableStateOf(false) }
    var browseCategory by remember { mutableStateOf<String?>(null) }
    var browseArch by remember { mutableStateOf<String?>(null) }
    var detailFor by remember { mutableStateOf<Package?>(null) }
    var detailAutoPlan by remember { mutableStateOf(false) }
    var quota by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var updates by remember { mutableStateOf<LinuxUpdates?>(null) }
    var checking by remember { mutableStateOf(false) }
    var updating by remember { mutableStateOf(false) }
    var blocked by remember { mutableStateOf(false) }
    val revision = apt.revision.intValue
    val deviceArch by produceState(
        normalizeArchitecture(Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64"),
        revision,
    ) { value = apt.guestArchitecture() }
    val browse = shouldBrowseCatalog(installedOnly, query, tab == PackageTab.Debup)
    var loaded by remember(apt, revision, installedOnly) {
        mutableStateOf(if (installedOnly) apt.cachedInstalled()?.let { "" to it } else null)
    }
    LaunchedEffect(apt, revision, installedOnly) {
        if (installedOnly) loaded = "" to apt.installed()
    }
    LaunchedEffect(apt, query, revision, browse, installedOnly) {
        if (installedOnly) return@LaunchedEffect
        val q = query.trim()
        if (q.isNotEmpty()) delay(350)
        if (q.isEmpty() && !browse) {
            loaded = q to apt.installed()
        } else if (browse) {
            loaded = q to apt.catalogBrowse()
        } else {
            val aptOnly = apt.searchAptOnly(q)
            loaded = q to aptOnly
            val streamed = apt.searchStreaming(q) { partial -> loaded = q to partial }
            loaded = q to (streamed ?: apt.search(q, aptOnly))
        }
    }
    val searching = !installedOnly && loaded?.first != query.trim()
    val aptTotal by produceState<Int?>(null, revision, query.isBlank(), browse) {
        value = if (query.isBlank() && !browse) apt.statsAptTotal() else null
    }

    fun act(block: suspend () -> Boolean) {
        scope.launch { if (block() && apt.backend == dev.omalauncher.linux.LinuxEngineId.PROOT) runtime.refreshApps() }
    }

    if (showSearch) {
        SearchField(query, onChange = { query = it }, onGo = {}, placeholder = stringResource(R.string.packages_search))
    }
        if (showSearch) {
            val all = loaded?.second.orEmpty()
            val aptCount = all.count { it.debupRepo == null }
            FlowRow(
                Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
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
        if (showSearch && (query.isNotBlank() || browse)) {
            val all = loaded?.second.orEmpty()
            val sourceFiltered =
                when (tab) {
                    PackageTab.All -> all
                    PackageTab.Apt -> all.filter { it.debupRepo == null }
                    PackageTab.Debup -> all.filter { it.debupRepo != null }
                }
            fun countFor(filter: PackageStateFilter): Int =
                sourceFiltered.count { stateOf(it, null) == filter }
            fun compatCountFor(filter: PackageCompatFilter): Int =
                sourceFiltered.count { compatOf(it, deviceArch) == filter }
            fun categoryLabelRes(category: String): Int =
                when (category) {
                    "browser" -> R.string.packages_category_browser
                    "chat" -> R.string.packages_category_chat
                    "media" -> R.string.packages_category_media
                    "office" -> R.string.packages_category_office
                    "development" -> R.string.packages_category_development
                    "terminal" -> R.string.packages_category_terminal
                    "gaming" -> R.string.packages_category_gaming
                    "security" -> R.string.packages_category_security
                    "network" -> R.string.packages_category_network
                    "system" -> R.string.packages_category_system
                    "audio" -> R.string.packages_category_audio
                    "video" -> R.string.packages_category_video
                    "graphics" -> R.string.packages_category_graphics
                    "ai" -> R.string.packages_category_ai
                    "filemanager" -> R.string.packages_category_filemanager
                    "virtualization" -> R.string.packages_category_virtualization
                    "utilities" -> R.string.packages_category_utilities
                    else -> R.string.packages_category_other
                }
            val activeLabels = ArrayList<String>()
            if (stateFilter != PackageStateFilter.All) {
                activeLabels.add(
                    stringResource(
                        when (stateFilter) {
                            PackageStateFilter.Installed -> R.string.packages_state_installed
                            PackageStateFilter.Available -> R.string.packages_state_available
                            else -> R.string.packages_state_updates
                        },
                    ),
                )
            }
            if (compatFilter != PackageCompatFilter.All) {
                activeLabels.add(
                    stringResource(
                        when (compatFilter) {
                            PackageCompatFilter.Compatible -> R.string.packages_compat_ok
                            PackageCompatFilter.Unknown -> R.string.packages_compat_unknown
                            else -> R.string.packages_incompatible
                        },
                    ),
                )
            }
            browseCategory?.let { activeLabels.add(stringResource(categoryLabelRes(it))) }
            browseArch?.let { activeLabels.add(it) }
            Row(
                Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PackageTabPill(
                    if (activeLabels.isEmpty()) {
                        stringResource(R.string.packages_filters_title)
                    } else {
                        stringResource(R.string.packages_tab_count, stringResource(R.string.packages_filters_title), activeLabels.size)
                    },
                    filtersOpen,
                ) { filtersOpen = !filtersOpen }
                if (activeLabels.isNotEmpty() && !filtersOpen) {
                    BasicText(
                        activeLabels.joinToString(" · "),
                        Modifier
                            .weight(1f)
                            .padding(start = 8.dp)
                            .clickable { filtersOpen = true }
                            .takesPassedKeys()
                            .passesKeys(),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        maxLines = 1,
                    )
                }
            }
            if (filtersOpen) {
                Column(Modifier.padding(top = 4.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        PackageTabPill(
                            stringResource(R.string.packages_tab_count, stringResource(R.string.packages_state_all), sourceFiltered.size),
                            stateFilter == PackageStateFilter.All,
                        ) { stateFilter = PackageStateFilter.All }
                        PackageTabPill(
                            stringResource(R.string.packages_tab_count, stringResource(R.string.packages_state_installed), countFor(PackageStateFilter.Installed)),
                            stateFilter == PackageStateFilter.Installed,
                        ) { stateFilter = PackageStateFilter.Installed }
                        PackageTabPill(
                            stringResource(R.string.packages_tab_count, stringResource(R.string.packages_state_available), countFor(PackageStateFilter.Available)),
                            stateFilter == PackageStateFilter.Available,
                        ) { stateFilter = PackageStateFilter.Available }
                        PackageTabPill(
                            stringResource(R.string.packages_tab_count, stringResource(R.string.packages_state_updates), countFor(PackageStateFilter.Updates)),
                            stateFilter == PackageStateFilter.Updates,
                        ) { stateFilter = PackageStateFilter.Updates }
                    }
                    FlowRow(
                        Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        PackageTabPill(
                            stringResource(R.string.packages_tab_count, stringResource(R.string.packages_state_all), sourceFiltered.size),
                            compatFilter == PackageCompatFilter.All,
                        ) { compatFilter = PackageCompatFilter.All }
                        PackageTabPill(
                            stringResource(R.string.packages_tab_count, stringResource(R.string.packages_compat_ok), compatCountFor(PackageCompatFilter.Compatible)),
                            compatFilter == PackageCompatFilter.Compatible,
                        ) { compatFilter = PackageCompatFilter.Compatible }
                        PackageTabPill(
                            stringResource(R.string.packages_tab_count, stringResource(R.string.packages_compat_unknown), compatCountFor(PackageCompatFilter.Unknown)),
                            compatFilter == PackageCompatFilter.Unknown,
                        ) { compatFilter = PackageCompatFilter.Unknown }
                        PackageTabPill(
                            stringResource(R.string.packages_tab_count, stringResource(R.string.packages_incompatible), compatCountFor(PackageCompatFilter.Incompatible)),
                            compatFilter == PackageCompatFilter.Incompatible,
                        ) { compatFilter = PackageCompatFilter.Incompatible }
                    }
                    if (browse) {
                        val categoryOrder = listOf("browser", "chat", "media", "office", "development", "terminal", "gaming", "security", "network", "system", "audio", "video", "graphics", "ai", "filemanager", "virtualization", "utilities", "other")
                        FlowRow(
                            Modifier.padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            PackageTabPill(
                                stringResource(R.string.packages_tab_count, stringResource(R.string.packages_state_all), all.size),
                                browseCategory == null,
                            ) { browseCategory = null }
                            for (category in categoryOrder) {
                                val count = all.count { (it.category ?: "other") == category }
                                if (count > 0) {
                                    PackageTabPill(
                                        stringResource(R.string.packages_tab_count, stringResource(categoryLabelRes(category)), count),
                                        browseCategory == category,
                                    ) { browseCategory = category }
                                }
                            }
                        }
                        val archOrder = listOf("arm64", "amd64", "armhf", "i386", "all")
                        FlowRow(
                            Modifier.padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            PackageTabPill(
                                stringResource(R.string.packages_tab_count, stringResource(R.string.packages_state_all), all.size),
                                browseArch == null,
                            ) { browseArch = null }
                            for (arch in archOrder) {
                                val count = all.count { arch in it.architectures }
                                if (count > 0) {
                                    PackageTabPill(
                                        stringResource(R.string.packages_tab_count, arch, count),
                                        browseArch == arch,
                                    ) { browseArch = arch }
                                }
                            }
                        }
                    }
                    BracketAction(
                        stringResource(R.string.packages_filter_reset),
                        Palette.muted,
                        Modifier
                            .padding(top = 6.dp)
                            .takesPassedKeys()
                            .passesKeys(),
                    ) {
                        stateFilter = PackageStateFilter.All
                        compatFilter = PackageCompatFilter.All
                        browseCategory = null
                        browseArch = null
                    }
                }
            }
        }
        if (query.isBlank() && !browse) {
            BasicText(
                stringResource(R.string.packages_intro),
                Modifier.padding(vertical = 8.dp),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            )
            aptTotal?.let { total ->
                BasicText(
                    stringResource(R.string.packages_tab_count, stringResource(R.string.packages_total_label), total),
                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                )
            }
        }
        if (!embedded && query.isBlank()) {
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
                                quota = apt.statsQuota()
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
                                        if (apt.backend == dev.omalauncher.linux.LinuxEngineId.PROOT) runtime.refreshApps()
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
                                        if (apt.backend == dev.omalauncher.linux.LinuxEngineId.PROOT) runtime.refreshApps()
                                    } else {
                                        blocked = apt.upgradeBlocked
                                    }
                                }
                            }
                        }
                    }
                }
                quota?.let { (remaining, limit) ->
                    BasicText(
                        stringResource(R.string.packages_quota, remaining, limit),
                        Modifier.padding(top = 6.dp),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    )
                }
                JobLog(apt.states["dbp-upgrade"] ?: JobState.Idle)
            }
            if (!updatesOnly) {
                HistorySection(apt)
            }
            Spacer(Modifier.padding(bottom = 8.dp))
        }
        val list = loaded?.second.orEmpty()
        val effectiveList =
            if (installedOnly) {
                list.filter { matchesInstalledQuery(it, query) }
            } else {
                list
            }
        val sourceFiltered =
            filterByProvenance(
                effectiveList,
                when (tab) {
                    PackageTab.All -> SourceProvenance.All
                    PackageTab.Apt -> SourceProvenance.Apt
                    PackageTab.Debup -> SourceProvenance.Debup
                },
            )
        val browseFiltered =
            if (browse) {
                sourceFiltered
                    .filter { browseCategory == null || (it.category ?: "other") == browseCategory }
                    .filter { browseArch == null || browseArch in it.architectures }
            } else {
                sourceFiltered
            }
        val compatFiltered =
            if (compatFilter == PackageCompatFilter.All) {
                browseFiltered
            } else {
                browseFiltered.filter { compatOf(it, deviceArch) == compatFilter }
            }
        val shown =
            if ((query.isBlank() && !browse) || stateFilter == PackageStateFilter.All) {
                compatFiltered
            } else {
                compatFiltered.filter { pkg ->
                    stateOf(pkg, updates?.all?.firstOrNull { it.name == pkg.name }) == stateFilter
                }
            }
        val sortedShown =
            shown.sortedBy { pkg ->
                when (compatOf(pkg, deviceArch)) {
                    PackageCompatFilter.Compatible -> 0
                    PackageCompatFilter.All, PackageCompatFilter.Unknown -> 1
                    PackageCompatFilter.Incompatible -> 2
                }
            }
        val status =
            when {
                searching -> stringResource(if (query.isBlank()) R.string.packages_loading else R.string.packages_searching)
                browse -> pluralStringResource(R.plurals.packages_results, shown.size, shown.size)
                query.isBlank() -> stringResource(R.string.packages_installed, sourceFiltered.size)
                shown.isEmpty() -> stringResource(R.string.packages_none)
                else -> pluralStringResource(R.plurals.packages_results, shown.size, shown.size)
            }
        if (!updatesOnly) {
        BasicText(status, Modifier.padding(bottom = 6.dp), style = Mono.copy(color = Palette.muted))
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = LocalPanelScrollEnd.current,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Linux apt lists a package in two repos (one the user added) twice.
            items(sortedShown, key = { "${it.repo}/${it.name}" }) { pkg ->
                val update = updates?.all?.firstOrNull { it.name == pkg.name }
                PackageRow(
                    pkg = pkg,
                    core = pkg.name in apt.core || pkg.name in apt.protectedPkgs,
                    state = apt.states[pkg.name] ?: JobState.Idle,
                    update = update,
                    browse = browse,
                    deviceArch = deviceArch,
                    onOpen = {
                        detailFor = pkg
                        detailAutoPlan = false
                    },
                    onInstall = {
                        detailFor = pkg
                        detailAutoPlan = true
                    },
                    onRemove = {
                        detailFor = pkg
                        detailAutoPlan = true
                    },
                    onUpdate = {
                        detailFor = pkg
                        detailAutoPlan = true
                    },
                )
            }
        }
        }
    detailFor?.let { pkg ->
        PackageDetailOverlay(
            pkg = pkg,
            core = pkg.name in apt.core || pkg.name in apt.protectedPkgs,
            state = apt.states[pkg.name] ?: JobState.Idle,
            update = updates?.all?.firstOrNull { it.name == pkg.name },
            apt = apt,
            autoStartPlan = detailAutoPlan,
            browse = browse,
            deviceArch = deviceArch,
            onDismiss = {
                detailFor = null
                detailAutoPlan = false
            },
            onApplyPlan = { plan ->
                val ok =
                    apt.applyPlan(
                        if (plan.action == "remove") "remove" else "install",
                        plan,
                        if (plan.action == "remove") R.string.linux_job_removing else R.string.linux_job_installing,
                    )
                if (ok && apt.backend == dev.omalauncher.linux.LinuxEngineId.PROOT) runtime.refreshApps()
                ok
            },
            onInstall = { act { apt.install(pkg) } },
            onRemove = { act { apt.remove(pkg.name) } },
            onUpdate = {
                act {
                    val repo = updates?.all?.firstOrNull { it.name == pkg.name }?.repo ?: pkg.debupRepo
                    if (repo != null) apt.debupInstall(pkg.name, repo) else apt.install(pkg)
                }
            },
        )
    }
}

@Composable
internal fun DetailLine(
    label: String,
    value: String,
) {
    Row(Modifier.padding(vertical = 2.dp)) {
        BasicText(label, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        Spacer(Modifier.padding(start = 8.dp))
        BasicText(value, style = Mono.copy(fontSize = TextSize.Small))
    }
}

private fun formatHistoryTime(raw: String): String {
    val parser =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    val parsed = runCatching { parser.parse(raw) }.getOrNull() ?: return raw
    return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(parsed)
}

@Composable
private fun HistoryCard(
    apt: Apt,
    entry: HistoryEntry,
    proposal: UndoProposal?,
    onRestored: () -> Unit,
) {
    var expanded by remember(entry.id) { mutableStateOf(false) }
    var confirming by remember(entry.id) { mutableStateOf(false) }
    var restoring by remember(entry.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val canRestore =
        proposal != null && entry.success && entry.packageName == proposal.packageName &&
            entry.oldVersion == proposal.fromVersion
    val actionLabel =
        when (entry.action) {
            "install" -> stringResource(R.string.packages_install)
            "remove" -> stringResource(R.string.packages_remove)
            "upgrade" -> stringResource(R.string.packages_history_upgrade)
            "update" -> stringResource(R.string.linux_updates_update_one)
            else -> entry.action
        }
    Column(Modifier.card(10.dp).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(entry.packageName, Modifier.weight(1f), style = Mono.copy(fontSize = TextSize.Item), maxLines = 1)
            BasicText(
                stringResource(if (entry.success) R.string.packages_history_success else R.string.packages_history_failed),
                style = Mono.copy(
                    color = if (entry.success) Palette.accent else Palette.red,
                    fontSize = TextSize.Small,
                ),
                maxLines = 1,
            )
        }
        BasicText(
            formatHistoryTime(entry.time),
            Modifier.padding(top = 4.dp),
            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            maxLines = 1,
        )
        val sourceText = entry.repo ?: entry.source
        val typeText =
            if (sourceText != null) {
                "$actionLabel · $sourceText"
            } else {
                actionLabel
            }
        BasicText(typeText, Modifier.padding(top = 2.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small), maxLines = 2)
        DetailLine(
            stringResource(R.string.packages_detail_version),
            "${entry.oldVersion ?: "-"} → ${entry.newVersion ?: "-"}",
        )
        if (expanded) {
            entry.repo?.let { repo ->
                DetailLine(stringResource(R.string.packages_detail_repository), repo)
            }
            entry.error?.let { error ->
                BasicText(error, Modifier.padding(top = 2.dp), style = Mono.copy(color = Palette.red, fontSize = TextSize.Small))
            }
            if (entry.time.isNotEmpty()) {
                BasicText(entry.time, Modifier.padding(top = 2.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small), maxLines = 1)
            }
        }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BracketAction(
                stringResource(R.string.packages_history_details),
                Palette.muted,
                Modifier.takesPassedKeys().passesKeys(),
            ) { expanded = !expanded }
            if (canRestore && !confirming) {
                Spacer(Modifier.padding(start = 8.dp))
                BracketAction(
                    stringResource(R.string.packages_history_restore),
                    Palette.accent,
                    Modifier.takesPassedKeys().passesKeys(),
                ) { confirming = true }
            }
        }
        if (confirming && proposal != null) {
            BasicText(
                stringResource(
                    R.string.packages_history_restore_body,
                    proposal.packageName,
                    proposal.fromVersion,
                    proposal.repo,
                    proposal.currentVersion ?: "-",
                ),
                Modifier.padding(top = 6.dp),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            )
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                BracketAction(
                    stringResource(R.string.packages_confirm),
                    Palette.accent,
                    Modifier.takesPassedKeys().passesKeys(),
                ) {
                    if (!restoring) {
                        restoring = true
                        scope.launch {
                            if (apt.applyUndo()) onRestored()
                            restoring = false
                            confirming = false
                        }
                    }
                }
                Spacer(Modifier.padding(start = 8.dp))
                BracketAction(
                    stringResource(R.string.linux_cancel),
                    Palette.muted,
                    Modifier.takesPassedKeys().passesKeys(),
                ) { confirming = false }
            }
        }
    }
}

@Composable
internal fun HistorySection(
    apt: Apt,
    startOpen: Boolean = false,
    fixedOpen: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var show by remember { mutableStateOf(startOpen || fixedOpen) }
    var refreshKey by remember { mutableIntStateOf(0) }
    val revision = apt.revision.intValue
    if (!fixedOpen) {
        BracketAction(
            stringResource(R.string.packages_history_title),
            Palette.accent,
            Modifier
                .padding(top = 8.dp)
                .takesPassedKeys()
                .passesKeys(),
        ) { show = !show }
    }
    if (show) {
        val history by produceState<List<HistoryEntry>?>(null, revision, refreshKey) {
            value = apt.history()
        }
        val proposal by produceState<UndoProposal?>(null, revision, refreshKey) {
            value = apt.undoProposal()
        }
        val entries = history
        if (fixedOpen) {
            val restoreProposal = proposal
            LazyColumn(
                modifier = modifier,
                contentPadding = LocalPanelScrollEnd.current,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    entries == null -> item {
                        BasicText(
                            stringResource(R.string.packages_loading),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        )
                    }
                    entries.isEmpty() -> item {
                        Column(Modifier.card(10.dp).padding(12.dp)) {
                            BasicText(
                                stringResource(R.string.packages_history_empty),
                                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                            )
                        }
                    }
                    else -> items(entries, key = { it.id }) { entry ->
                        HistoryCard(apt, entry, restoreProposal) { refreshKey++ }
                    }
                }
            }
        } else if (entries == null) {
            BasicText(
                stringResource(R.string.packages_loading),
                Modifier.padding(top = 6.dp),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            )
        } else if (entries.isEmpty()) {
            BasicText(
                stringResource(R.string.packages_history_empty),
                Modifier.padding(top = 6.dp),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
            )
        } else {
            val restoreProposal = proposal
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (entry in entries) {
                    HistoryCard(apt, entry, restoreProposal) { refreshKey++ }
                }
            }
        }
    }
}

@Composable
private fun PackageDetailOverlay(
    pkg: Package,
    core: Boolean,
    state: JobState,
    update: LinuxUpdate?,
    apt: Apt,
    autoStartPlan: Boolean = false,
    browse: Boolean = false,
    deviceArch: String,
    onDismiss: () -> Unit,
    onApplyPlan: suspend (PlanInfo) -> Boolean,
    onInstall: () -> Unit,
    onRemove: () -> Unit,
    onUpdate: () -> Unit,
) {
    var plan by remember(pkg.name, pkg.debupRepo) { mutableStateOf<PlanInfo?>(null) }
    var planning by remember(pkg.name, pkg.debupRepo) { mutableStateOf(false) }
    var fallbackIntent by remember(pkg.name, pkg.debupRepo) { mutableStateOf<String?>(null) }
    val detailScope = rememberCoroutineScope()
    fun cancelPreparedPlan() {
        val prepared = plan
        plan = null
        if (prepared != null) {
            detailScope.launch { apt.cancelPlan(prepared.transactionId) }
        }
    }
    fun dismissCancellingPlan() {
        if (plan != null) cancelPreparedPlan()
        onDismiss()
    }
    fun startPlan() {
        val removeIntent = pkg.installed && !pkg.updateAvailable && update == null
        planning = true
        detailScope.launch {
            plan =
                if (removeIntent) {
                    apt.planRemove(pkg.name)
                } else {
                    apt.planInstall(pkg.debupRepo ?: pkg.name)
                }
            planning = false
            if (plan == null) {
                fallbackIntent =
                    when {
                        removeIntent -> "remove"
                        pkg.updateAvailable || update != null -> "update"
                        else -> "install"
                    }
            }
        }
    }
    LaunchedEffect(autoStartPlan, pkg.name, pkg.debupRepo) {
        if (autoStartPlan) startPlan()
    }
    var inspectInfo by remember(pkg.debupRepo) { mutableStateOf<InspectInfo?>(null) }
    var inspectLoaded by remember(pkg.debupRepo) { mutableStateOf(false) }
    var inspectSupported by remember(pkg.debupRepo) { mutableStateOf(true) }
    LaunchedEffect(pkg.debupRepo) {
        if (pkg.debupRepo != null) {
            inspectSupported = apt.inspectSupported()
            inspectInfo = apt.inspect(pkg.debupRepo)
        }
        inspectLoaded = true
    }
    OverlayPanel(pkg.name, onDismiss, contentWidth = ReadingWidth, scrollsUnderBars = true, onBack = { dismissCancellingPlan() }) {
        LazyColumn(contentPadding = LocalPanelScrollEnd.current, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Column {
                    if (pkg.description.isNotEmpty()) {
                        BasicText(
                            pkg.description,
                            Modifier.padding(bottom = 8.dp),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        )
                    }
                    DetailLine(
                        stringResource(R.string.packages_detail_source),
                        listOfNotNull(pkg.repo, pkg.debupRepo?.takeIf { it != pkg.repo }).joinToString(" · "),
                    )
                    pkg.installedVersion?.let { installed ->
                        DetailLine(
                            stringResource(R.string.packages_state_installed),
                            listOfNotNull(installed, pkg.installedSource).joinToString(" · "),
                        )
                    }
                    if (pkg.version.isNotEmpty()) {
                        DetailLine(stringResource(R.string.packages_detail_version), pkg.version)
                    }
                    (pkg.architecture ?: inspectInfo?.architecture)?.let { arch ->
                        DetailLine(stringResource(R.string.packages_detail_architecture), arch)
                    }
                    if (pkg.debupRepo != null) {
                        DetailLine(
                            stringResource(R.string.packages_detail_compat),
                            stringResource(
                                when (pkg.compatState(deviceArch, inspectInfo?.architecture)) {
                                    CompatState.DeclaredCompatible -> R.string.packages_compat_ok
                                    CompatState.VerifiedCompatible -> R.string.packages_compat_verified
                                    CompatState.Unknown -> R.string.packages_compat_unknown
                                    CompatState.DeclaredIncompatible -> R.string.packages_incompatible
                                },
                            ),
                        )
                    }
                    inspectInfo?.maintainer?.takeIf { it.isNotEmpty() }?.let { maintainer ->
                        DetailLine(stringResource(R.string.packages_detail_maintainer), maintainer)
                    }
                    Column(Modifier.padding(top = 8.dp)) {
                        when {
                            state is JobState.Working -> BasicText(stringResource(R.string.linux_job_working, stringResource(state.action)), style = Mono.copy(color = Palette.accent))
                            planning -> BasicText(stringResource(R.string.packages_loading), style = Mono.copy(color = Palette.accent))
                            plan != null -> {
                                val p = plan!!
                                DetailLine(
                                    stringResource(R.string.packages_detail_version),
                                    "${p.versionFrom ?: "-"} -> ${p.versionTo ?: "-"}",
                                )
                                if (p.sourceFrom != p.sourceTo) {
                                    DetailLine(
                                        stringResource(R.string.packages_detail_source),
                                        "${p.sourceFrom ?: "-"} -> ${p.sourceTo ?: "-"}",
                                    )
                                }
                                if (p.removals.isNotEmpty()) {
                                    DetailLine(stringResource(R.string.packages_plan_removals), p.removals.joinToString(", "))
                                }
                                p.sizeBytes?.let { size ->
                                    DetailLine(stringResource(R.string.packages_detail_size), "$size B")
                                }
                                Row(Modifier.padding(top = 6.dp)) {
                                    BracketAction(
                                        stringResource(
                                            when {
                                                p.action == "remove" -> R.string.packages_remove
                                                p.versionFrom == null -> R.string.packages_install
                                                else -> R.string.linux_updates_update_one
                                            },
                                        ),
                                        Palette.accent,
                                        Modifier.takesPassedKeys().passesKeys(),
                                    ) {
                                        detailScope.launch {
                                            val ok = onApplyPlan(p)
                                            plan = null
                                            if (ok) onDismiss()
                                        }
                                    }
                                    Spacer(Modifier.padding(start = 8.dp))
                                    BracketAction(
                                        stringResource(R.string.linux_cancel),
                                        Palette.muted,
                                        Modifier.takesPassedKeys().passesKeys(),
                                    ) { cancelPreparedPlan() }
                                }
                            }
                            fallbackIntent != null -> {
                                val intent = fallbackIntent!!
                                DetailLine(
                                    stringResource(R.string.packages_detail_version),
                                    "${pkg.installedVersion ?: "-"} -> ${pkg.version}",
                                )
                                pkg.debupRepo?.let { repo ->
                                    DetailLine(stringResource(R.string.packages_detail_source), repo)
                                }
                                Row(Modifier.padding(top = 6.dp)) {
                                    BracketAction(
                                        stringResource(
                                            when (intent) {
                                                "remove" -> R.string.packages_remove
                                                "update" -> R.string.linux_updates_update_one
                                                else -> R.string.packages_install
                                            },
                                        ),
                                        if (intent == "remove") Palette.red else Palette.accent,
                                        Modifier.takesPassedKeys().passesKeys(),
                                    ) {
                                        when (intent) {
                                            "remove" -> onRemove()
                                            "update" -> onUpdate()
                                            else -> onInstall()
                                        }
                                        fallbackIntent = null
                                        onDismiss()
                                    }
                                    Spacer(Modifier.padding(start = 8.dp))
                                    BracketAction(
                                        stringResource(R.string.linux_cancel),
                                        Palette.muted,
                                        Modifier.takesPassedKeys().passesKeys(),
                                    ) { fallbackIntent = null }
                                }
                            }
                            pkg.debupRepo != null && compatOf(pkg, deviceArch, inspectInfo?.architecture) == PackageCompatFilter.Incompatible -> BasicText(stringResource(R.string.packages_incompatible), style = Mono.copy(color = Palette.muted))
                            browse && pkg.debupRepo != null && inspectLoaded && inspectSupported && inspectInfo == null -> BasicText(stringResource(R.string.packages_inspect_unavailable), style = Mono.copy(color = Palette.muted))
                            pkg.debupRepo != null && pkg.updateAvailable -> BracketAction(stringResource(R.string.linux_updates_update_one), Palette.accent, Modifier.takesPassedKeys().passesKeys()) { startPlan() }
                            pkg.installed && core -> BasicText(stringResource(R.string.packages_required), Modifier.padding(horizontal = 8.dp), style = Mono.copy(color = Palette.muted))
                            pkg.installed && update != null -> BracketAction(stringResource(R.string.linux_updates_update_one), Palette.accent, Modifier.takesPassedKeys().passesKeys()) { startPlan() }
                            pkg.installed -> BracketAction(stringResource(R.string.packages_remove), Palette.red, Modifier.takesPassedKeys().passesKeys()) { startPlan() }
                            else -> BracketAction(stringResource(R.string.packages_install), Palette.accent, Modifier.takesPassedKeys().passesKeys()) { startPlan() }
                        }
                    }
                    JobLog(state)
                }
            }
            if (pkg.debupRepo != null) {
                item {
                    BasicText(
                        stringResource(R.string.packages_detail_inspect),
                        style = Mono.copy(fontSize = TextSize.Item),
                    )
                }
                if (!inspectLoaded) {
                    item {
                        BasicText(
                            stringResource(R.string.packages_loading),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        )
                    }
                } else if (inspectInfo == null) {
                    item {
                        BasicText(
                            stringResource(R.string.packages_inspect_unavailable),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        )
                    }
                } else {
                    val info = inspectInfo!!
                    items(info.scripts.entries.toList(), key = { "script:" + it.key }) { (scriptName, content) ->
                        Column(
                            Modifier
                                .card(10.dp)
                                .padding(10.dp),
                        ) {
                            BasicText(scriptName, style = Mono.copy(fontSize = TextSize.Item))
                            BasicText(content, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small), maxLines = 6)
                        }
                    }
                    item {
                        BasicText(
                            stringResource(R.string.packages_detail_files) + " (" + info.files.size + ")",
                            style = Mono.copy(fontSize = TextSize.Item),
                        )
                    }
                    items(info.files.take(20)) { file ->
                        BasicText(file, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PackageTabPill(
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
    browse: Boolean = false,
    deviceArch: String,
    onOpen: () -> Unit,
    onInstall: () -> Unit,
    onRemove: () -> Unit,
    onUpdate: () -> Unit,
) {
    Column(
        Modifier.card(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier
                    .weight(1f)
                    .clickable(onClick = onOpen)
                    .takesPassedKeys()
                    .passesKeys(),
            ) {
                BasicText(pkg.name, style = Mono.copy(fontSize = TextSize.Item), maxLines = 1)
                BasicText(
                    listOfNotNull(
                        pkg.repo,
                        pkg.architecture ?: pkg.architectures.firstOrNull(),
                        pkg.version.takeIf { it.isNotEmpty() },
                    ).joinToString(" · "),
                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    maxLines = 2,
                )
                if (pkg.description.isNotEmpty()) {
                    BasicText(pkg.description, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small), maxLines = 2)
                }
                if (pkg.debupRepo != null && compatOf(pkg, deviceArch) == PackageCompatFilter.Incompatible) {
                    BasicText(stringResource(R.string.packages_incompatible_short), style = Mono.copy(color = Palette.red, fontSize = TextSize.Small), maxLines = 1)
                } else if (pkg.debupRepo != null && compatOf(pkg, deviceArch) == PackageCompatFilter.Unknown) {
                    BasicText(stringResource(R.string.packages_compat_unknown), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small), maxLines = 1)
                }
                val instVer = pkg.installedVersion
                if (!instVer.isNullOrEmpty() && instVer != pkg.version) {
                    BasicText(
                        stringResource(
                            R.string.packages_installed_line,
                            instVer,
                            pkg.installedSource ?: pkg.repo.orEmpty(),
                        ),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        maxLines = 1,
                    )
                }
            }
            when {
                state is JobState.Working -> BasicText(stringResource(R.string.linux_job_working, stringResource(state.action)), style = Mono.copy(color = Palette.accent))
                browse && !pkg.installed && compatOf(pkg, deviceArch) == PackageCompatFilter.Incompatible -> BracketAction(stringResource(R.string.packages_incompatible_short), Palette.muted, Modifier.takesPassedKeys().passesKeys(), onOpen)
                browse && !pkg.installed -> BracketAction(stringResource(R.string.packages_detail_inspect), Palette.accent, Modifier.takesPassedKeys().passesKeys(), onOpen)
                pkg.debupRepo != null && pkg.updateAvailable -> BracketAction(stringResource(R.string.linux_updates_update_one), Palette.accent, Modifier.takesPassedKeys().passesKeys(), onUpdate)
                pkg.installed && core -> BasicText(stringResource(R.string.packages_required), Modifier.padding(horizontal = 8.dp), style = Mono.copy(color = Palette.muted))
                pkg.installed && update != null -> BracketAction(stringResource(R.string.linux_updates_update_one), Palette.accent, Modifier.takesPassedKeys().passesKeys(), onUpdate)
                pkg.installed -> BracketAction(stringResource(R.string.packages_remove), Palette.red, Modifier.takesPassedKeys().passesKeys(), onRemove)
                else -> BracketAction(stringResource(R.string.packages_install), Palette.accent, Modifier.takesPassedKeys().passesKeys(), onInstall)
            }
        }
        JobLog(state)
    }
}
