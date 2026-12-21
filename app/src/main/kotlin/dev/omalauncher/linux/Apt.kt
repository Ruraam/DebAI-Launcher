package dev.omalauncher.linux

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

data class Package(
    val name: String,
    val version: String,
    val description: String,
    val repo: String?,
    val installed: Boolean,
    val debupRepo: String? = null,
    val updateAvailable: Boolean = false,
    val installedVersion: String? = null,
    val installedSource: String? = null,
    val architecture: String? = null,
    val category: String? = null,
    val architectures: List<String> = emptyList(),
)

data class LinuxUpdate(
    val name: String,
    val installed: String,
    val available: String,
    val repo: String?,
)

data class LinuxUpdates(
    val apt: List<LinuxUpdate>,
    val debup: List<LinuxUpdate>,
    val aptError: String?,
    val debupError: String?,
    val checkedAt: Long,
) {
    val total get() = apt.size + debup.size
    val complete get() = aptError == null && debupError == null
    val all get() = apt + debup
}

class Apt internal constructor(
    private val context: Context,
    private val shell: LinuxCommands,
) {
    constructor(context: Context, engine: LinuxEngine) : this(context, ProotCommands(engine))

    val backend get() = shell.id
    var error by mutableStateOf<String?>(null)
        private set

    val lock = Mutex()

    val states = mutableStateMapOf<String, JobState>()

    val revision = mutableIntStateOf(0)

    val core = CORE_PACKAGES

    var protectedPkgs by mutableStateOf<Set<String>>(emptySet())
        private set

    var upgradeBlocked by mutableStateOf(false)
        private set

    private val reads = Mutex()

    private suspend fun <T> read(block: suspend () -> T): T =
        if (backend == LinuxEngineId.UML) reads.withLock { withContext(Dispatchers.IO) { block() } } else block()

    private suspend fun dpkgStatus(): String = read {
        if (backend == LinuxEngineId.UML) {
            val result = shell.run("awk '/^(Package|Version|Description|Status|Essential|Protected): / || /^$/' /var/lib/dpkg/status")
            check(result.code == 0 && result.out.isNotBlank()) { "dpkg status: ${result.code}" }
            result.out
        } else shell.dpkgStatus()
    }

    internal fun clearError() {
        error = null
    }

    internal suspend fun upgradeUml(publish: (JobState) -> Unit): Boolean {
        check(backend == LinuxEngineId.UML)
        upgradeBlocked = false
        return trackLinuxJob(R.string.linux_job_updating, lock, publish) { report ->
            if (distUpgradeThreatensProtected()) {
                upgradeBlocked = true
                false to OutputTail().apply { add("UML: protected packages") }
            } else {
                withContext(NonCancellable) {
                    shell.runJob("DEBIAN_FRONTEND=noninteractive dbp -u -y", report).also { revision.intValue++ }
                }
            }
        }.first
    }

    private suspend fun trackedJob(action: Int, script: String, publish: (JobState) -> Unit) =
        trackLinuxJob(action, lock, publish) { report ->
            withContext(NonCancellable) { shell.runJob(script, report) }
        }

    private val debupSearchCache = HashMap<String, List<Package>>()

    private var jsonProbeRevision = -1

    private var jsonSearchWorks = false

    private suspend fun jsonSearch(q: String): List<Package>? {
        if (jsonProbeRevision != revision.intValue) {
            jsonProbeRevision = revision.intValue
            val parsed = DebupJson.parseSearchResults(output("dbp --json search ${shellQuote(q)}", timeoutSeconds = 90))
            jsonSearchWorks = parsed != null
            return parsed
        }
        if (!jsonSearchWorks) return null
        return DebupJson.parseSearchResults(output("dbp --json search ${shellQuote(q)}", timeoutSeconds = 90))
    }

    private suspend fun installedVersions(): Map<String, String> =
        withContext(Dispatchers.IO) {
            runCatching { parseDpkgStatus(dpkgStatus()).associate { it.name to it.version } }.getOrDefault(emptyMap())
        }

    suspend fun searchAptOnly(query: String): List<Package> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val versions = installedVersions()
        val tracked = debupTracked()
        val out = output("apt-cache search -- ${shellQuote(q)}")
        val found = rankSearch(parseSearch(out, versions.keys), q).take(MAX_RESULTS)
        if (found.isEmpty()) return found
        val candidates = parsePolicy(output("apt-cache policy ${found.joinToString(" ") { shellQuote(it.name) }}"))
        return found.map { pkg ->
            val inst = versions[pkg.name]
            pkg.copy(
                version = candidates[pkg.name].orEmpty(),
                installedVersion = inst,
                installedSource = installedSourceOf(inst, tracked[pkg.name]),
            )
        }
    }

    suspend fun search(
        query: String,
        aptOnly: List<Package>? = null,
    ): List<Package> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val versions = installedVersions()
        if (q.length >= 3) {
            val jsonResults = jsonSearch(q)
            if (jsonResults != null) {
                val tracked = debupTracked()
                val byRepo = tracked.entries.associateBy({ it.value }, { it.key })
                return jsonResults
                    .distinctBy { it.name to it.debupRepo }
                    .map { c ->
                        val fromThisSource = c.debupRepo?.let { byRepo[it] } in versions
                        if (c.debupRepo == null) {
                            c.copy(installedSource = installedSourceOf(c.installedVersion, tracked[c.name]))
                        } else {
                            c.copy(
                                installed = fromThisSource,
                                updateAvailable = c.updateAvailable && !fromThisSource,
                                installedSource = installedSourceOf(c.installedVersion, tracked[c.name]),
                            )
                        }
                    }
            }
        }
        val withVersions = aptOnly ?: searchAptOnly(q)
        if (q.length < 3) return withVersions
        val tracked = debupTracked()
        val byRepo = tracked.entries.associateBy({ it.value }, { it.key })
        val curated =
            debupSearchCache.getOrPut(q) {
                if (debupSearchCache.size > 64) debupSearchCache.clear()
                parseDebupSearch(output("dbp -s ${shellQuote(q)}", timeoutSeconds = 90))
            }
        val candidates = curated.distinctBy { it.debupRepo }
        val sourceSwitch =
            candidates.filter { c ->
                c.debupRepo?.let { byRepo[it] } !in versions && c.name in versions
            }
        val newer =
            if (sourceSwitch.isEmpty()) {
                emptySet()
            } else {
                val script =
                    sourceSwitch.joinToString("; ") { c ->
                        "(dpkg --compare-versions ${shellQuote(c.version)} gt ${shellQuote(versions.getValue(c.name))} && echo ${shellQuote(c.name)})"
                    }
                runCatching { output(script).lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet() }.getOrDefault(emptySet())
            }
        val extra =
            candidates.map { c ->
                val fromThisSource = c.debupRepo?.let { byRepo[it] } in versions
                val inst = versions[c.name]
                c.copy(
                    installed = fromThisSource,
                    updateAvailable = !fromThisSource && c.name in newer,
                    installedVersion = inst,
                    installedSource = installedSourceOf(inst, tracked[c.name]),
                )
            }
        return withVersions + extra
    }

    suspend fun catalogBrowse(): List<Package> {
        val versions = installedVersions()
        val tracked = debupTracked()
        val parsed =
            if (backend == LinuxEngineId.UML) {
                val items = DebupJson.parseCatalog(output("dbp --json catalog", timeoutSeconds = 300))
                if (items == null) error = error ?: "dbp catalog"
                items.orEmpty()
            } else {
                DebupJson.parseCatalog(output("dbp --json catalog", timeoutSeconds = 60))
                    ?: parseCatalogText(output("dbp catalog", timeoutSeconds = 60))
            }
        return parsed.map { c ->
            val inst = versions[c.name]
            c.copy(
                installed = inst != null,
                installedVersion = inst,
                installedSource = installedSourceOf(inst, tracked[c.name]),
            )
        }
    }

    suspend fun history(): List<HistoryEntry> {
        val json = DebupJson.parseHistory(output("dbp --json history --limit 30", timeoutSeconds = 60))
        if (json != null) return json
        return parseHistoryText(output("dbp history --limit 30", timeoutSeconds = 60))
    }

    suspend fun statsQuota(): Pair<Int, Int>? {
        DebupJson.parseQuota(output("dbp --json stats", timeoutSeconds = 60))?.let { return it }
        return parseQuotaText(output("dbp -S", timeoutSeconds = 60))
    }

    suspend fun statsAptTotal(): Int? {
        if (backend == LinuxEngineId.UML) {
            return output("set -o pipefail; dpkg-query -W | wc -l").trim().toIntOrNull()
        }
        DebupJson.parseAptTotal(output("dbp --json stats", timeoutSeconds = 60))?.let { return it }
        return output("dpkg-query -f '\\$\\{binary:Package\\}\\n' -W 2>/dev/null | wc -l").trim().toIntOrNull()
    }

    suspend fun doctor(): List<DoctorCheck> {
        val json = DebupJson.parseDoctor(output("dbp --json doctor", timeoutSeconds = 120))
        if (json != null) return json
        return parseDoctorText(output("dbp doctor", timeoutSeconds = 120))
    }

    suspend fun config(): DebupConfig? = DebupJson.parseConfig(output("dbp --json config", timeoutSeconds = 120))

    suspend fun setProbeConcurrency(value: Int): Boolean {
        val parsed = DebupJson.parseConfig(output("dbp --json config set probe_concurrency $value", timeoutSeconds = 60))
        return parsed?.probeConcurrency == value || DebupJson.parseConfig(output("dbp --json config", timeoutSeconds = 60))?.probeConcurrency == value
    }

    suspend fun setToken(token: String): Boolean {
        if (token.isBlank()) return false
        output("dbp token ${shellQuote(token.trim())}", timeoutSeconds = 60)
        return config()?.authenticated == true
    }

    suspend fun inspect(repo: String): InspectInfo? = DebupJson.parseInspect(output("dbp --json inspect ${shellQuote(repo)}", timeoutSeconds = 180))

    private var jsonBackendProbeRevision = -1

    private var jsonBackendOk = false

    suspend fun inspectSupported(): Boolean {
        if (jsonBackendProbeRevision != revision.intValue) {
            jsonBackendProbeRevision = revision.intValue
            jsonBackendOk = DebupJson.isJsonEnvelope(output("dbp --json stats", timeoutSeconds = 60), "stats")
        }
        return jsonBackendOk
    }

    private var trackedCache: Pair<Int, Map<String, String>>? = null

    suspend fun debupTracked(): Map<String, String> {
        trackedCache?.let { if (it.first == revision.intValue) return it.second }
        val fromJson = DebupJson.parseTrackedList(output("dbp --json list", timeoutSeconds = 60))
        val fetched =
            if (!fromJson.isNullOrEmpty()) {
                fromJson
            } else {
                parseDebupList(output("dbp -l", timeoutSeconds = 60))
            }
        trackedCache = revision.intValue to fetched
        return fetched
    }

    private val inventoryLock = Mutex()
    private data class Inventory(val revision: Int, val stamp: String, val packages: List<Package>)
    @Volatile private var inventory: Inventory? = null

    fun cachedInstalled(): List<Package>? = inventory?.takeIf { it.revision == revision.intValue }?.packages

    suspend fun installed(): List<Package> {
        if (backend == LinuxEngineId.UML) return inventoryLock.withLock {
            withContext(Dispatchers.IO) {
                val generation = revision.intValue
                val previous = inventory?.takeIf { it.revision == generation }
                val stamp = output("cat /proc/sys/kernel/random/boot_id && stat -c '%i %s %y %z' /var/lib/dpkg/status && for f in /var/lib/apt/extended_states /etc/debup/sources.list; do if test -e \"\$f\"; then stat -c '%i %s %y %z' \"\$f\"; else echo absent; fi; done")
                if (stamp.isNotBlank() && previous?.stamp == stamp) return@withContext previous.packages
                val raw = output("""
                    set -e
                    apt-mark showmanual
                    echo __DEBUP_SOURCES__
                    if test -f /etc/debup/sources.list; then cat /etc/debup/sources.list; fi
                    echo
                    echo __DPKG_STATUS__
                    awk '/^(Package|Version|Description|Status|Essential|Protected): / || /^$/' /var/lib/dpkg/status
                    echo __END_INVENTORY__
                """.trimIndent())
                val parts = raw.trimEnd().split("\n__DEBUP_SOURCES__\n", "\n__DPKG_STATUS__\n", limit = 3)
                if (parts.size != 3 || !parts.last().endsWith("\n__END_INVENTORY__")) {
                    error = "UML: dpkg"
                    return@withContext previous?.packages.orEmpty()
                }
                val tracked = parseLocalSources(parts[1]) ?: debupTracked()
                val packages = installedPackages(parts[0].lines().toSet(), tracked, parts[2].substringBeforeLast("\n__END_INVENTORY__"))
                if (generation == revision.intValue && packages.isNotEmpty()) {
                    inventory = Inventory(generation, stamp, packages)
                    trackedCache = generation to tracked
                }
                packages
            }
        }
        val manual = output("apt-mark showmanual").lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (manual.isEmpty()) return emptyList()
        val tracked = debupTracked()
        return withContext(Dispatchers.IO) {
            installedPackages(manual, tracked, runCatching { dpkgStatus() }.getOrDefault(""))
        }
    }

    private fun installedPackages(manual: Set<String>, tracked: Map<String, String>, status: String): List<Package> {
        protectedPkgs = protectedFromStatus(status, core)
        return parseDpkgStatus(status)
            .filter { it.name in manual || it.name in tracked }
            .sortedBy { it.name }
            .map { pkg ->
                val repo = tracked[pkg.name]
                pkg.copy(
                    repo = if (repo != null) "Debup" else "APT",
                    debupRepo = repo,
                    installedVersion = pkg.version.takeIf { it.isNotEmpty() },
                    installedSource = installedSourceOf(pkg.version.takeIf { it.isNotEmpty() }, repo),
                )
            }
    }

    suspend fun protectedNames(): Set<String> {
        val status = withContext(Dispatchers.IO) { runCatching { dpkgStatus() }.getOrDefault("") }
        if (backend == LinuxEngineId.UML && status.isBlank()) return emptySet()
        return protectedFromStatus(status, core).also { protectedPkgs = it }
    }

    suspend fun install(pkg: Package): Boolean =
        pkg.debupRepo?.let { debupInstall(pkg.name, it) } ?: run(pkg.name, R.string.linux_job_installing, aptInstall(listOf(pkg.name)))

    suspend fun planInstall(target: String): PlanInfo? =
        DebupJson.parsePlan(output("dbp --json install ${shellQuote(target)}", timeoutSeconds = 180))

    suspend fun planRemove(name: String): PlanInfo? =
        DebupJson.parsePlan(output("dbp --json remove ${shellQuote(name)}", timeoutSeconds = 120))

    suspend fun applyPlan(
        command: String,
        plan: PlanInfo,
        @StringRes action: Int,
    ): Boolean = run(plan.packageName, action, "dbp --json $command --apply ${shellQuote(plan.transactionId)}")

    suspend fun guestArchitecture(): String {
        val fromGuest =
            output("dpkg --print-architecture", timeoutSeconds = 30)
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
        if (fromGuest.isNotEmpty()) return normalizeArchitecture(fromGuest)
        return normalizeArchitecture(Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64")
    }

    suspend fun cancelPlan(transactionId: String): Boolean {
        if (transactionId.isBlank()) return false
        val out = output("dbp --json plan --cancel ${shellQuote(transactionId)}", timeoutSeconds = 60)
        return DebupJson.parsePlanCancelled(out)
    }

    private suspend fun planViaJob(
        name: String,
        @StringRes action: Int,
        command: String,
        target: String,
    ): PlanInfo? {
        val (ok, tail) = runCapturing(name, action, "dbp --json $command ${shellQuote(target)}")
        if (!ok) return null
        return DebupJson.parsePlan(tail.joinToString("\n"))
    }

    suspend fun debupInstall(
        name: String,
        repo: String,
    ): Boolean {
        val plan = planViaJob(name, R.string.linux_job_installing, "install", repo)
        if (plan != null) {
            return applyPlan("install", plan, R.string.linux_job_installing)
        }
        return run(name, R.string.linux_job_installing, "dbp -i -y ${shellQuote(repo)}")
    }

    suspend fun searchStreaming(
        q: String,
        onPartial: (List<Package>) -> Unit,
    ): List<Package>? =
        withContext(Dispatchers.IO) {
            val acc = mutableListOf<Package>()
            var processed = 0
            shell.runJob("dbp --jsonl search ${shellQuote(q)}") { lines ->
                while (processed < lines.size) {
                    DebupJson.parseEntryEvent(lines[processed++])?.let { pkg ->
                        acc += pkg
                        onPartial(acc.toList())
                    }
                }
            }
            if (acc.isEmpty()) {
                null
            } else {
                val versions = installedVersions()
                val tracked = debupTracked()
                val byRepo = tracked.entries.associateBy({ it.value }, { it.key })
                acc.distinctBy { it.name to it.debupRepo }.map { c ->
                    if (c.debupRepo == null) {
                        c.copy(installedSource = installedSourceOf(c.installedVersion, tracked[c.name]))
                    } else {
                        val fromThisSource = byRepo[c.debupRepo] in versions
                        c.copy(
                            installed = fromThisSource,
                            updateAvailable = c.updateAvailable && !fromThisSource,
                            installedSource = installedSourceOf(c.installedVersion, tracked[c.name]),
                        )
                    }
                }
            }
        }

    private suspend fun runCapturing(
        name: String,
        @StringRes action: Int,
        script: String,
    ): Pair<Boolean, List<String>> {
        val (ok, tail) = trackedJob(action, script) { state ->
            when (state) {
                is JobState.Idle -> states.remove(name)
                is JobState.Working -> states[name] = state.copy(log = state.log.map(DebupJson::eventText))
                is JobState.Failed -> states[name] = state.copy(log = state.log.map(DebupJson::eventText))
            }
        }
        Log.i(TAG, "${if (backend == LinuxEngineId.UML) "UML" else context.getString(action)} $name: ${if (ok) "ok" else "failed"}")
        revision.intValue++
        return ok to tail.toList()
    }

    suspend fun remove(name: String): Boolean {
        val prot = protectedNames()
        if (backend == LinuxEngineId.UML && prot.isEmpty()) return false
        if (name in prot) {
            Log.w(TAG, "refusing to remove protected package $name")
            return false
        }
        val simulation = output("apt-get -s purge -y --auto-remove ${shellQuote(name)}")
        if (backend == LinuxEngineId.UML && simulation.isBlank()) return false
        val victims = removalSet(simulation)
        val threatened = victims.intersect(prot)
        if (threatened.isNotEmpty()) {
            Log.w(TAG, "refusing to remove $name: it would also remove $threatened")
            return false
        }
        return if (name in debupTracked()) {
            val plan = planViaJob(name, R.string.linux_job_removing, "remove", name)
            if (plan != null) {
                applyPlan("remove", plan, R.string.linux_job_removing)
            } else {
                run(name, R.string.linux_job_removing, "dbp -r -y ${shellQuote(name)}")
            }
        } else {
            run(name, R.string.linux_job_removing, "DEBIAN_FRONTEND=noninteractive apt-get purge -y --auto-remove ${shellQuote(name)} && rm -rf /var/cache/apt/archives/*.deb")
        }
    }


    suspend fun linuxUpdates(): LinuxUpdates {
        if (backend != LinuxEngineId.UML) return queryUpdates()
        val now = System.currentTimeMillis()
        return try {
            lock.withLock {
                val result = read { shell.run(UML_UPDATE_CHECK, 180, env = mapOf("LC_ALL" to "C")) }
                DebupJson.parseUpdates(result, now)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "UML update check failed", e)
            LinuxUpdates(emptyList(), emptyList(), "APT", "Debup", now)
        }
    }

    private suspend fun queryUpdates(): LinuxUpdates {
        val now = System.currentTimeMillis()
        val scripted = runCatching { shell.run("debup-updates", timeoutSeconds = 240) }.getOrNull()
        if (scripted != null && scripted.code != 127) {
            return parseScriptUpdates(scripted.out, now)
        }
        val aptRun = runCatching { shell.run("apt-get update -qq >/dev/null 2>&1 && apt list --upgradable 2>/dev/null", timeoutSeconds = 180) }.getOrNull()
        val aptError = if (aptRun == null || aptRun.code != 0) "apt-get update failed" else null
        val apt = if (aptRun == null) emptyList() else parseUpgradable(aptRun.out)
        val debupRun = runCatching { shell.run("dbp -d -u 2>/dev/null", timeoutSeconds = 180) }.getOrNull()
        val tracked = debupTracked().size
        val blocks = debupRun?.let { debupBlocks(it.out) } ?: 0
        val debupError =
            when {
                debupRun == null || debupRun.code != 0 -> "dbp dry-run failed"
                tracked > 0 && blocks < tracked -> "verification incomplete"
                else -> null
            }
        val debup = if (debupRun == null) emptyList() else parseDebupDryUpgrade(debupRun.out)
        return LinuxUpdates(apt, debup, aptError, debupError, now)
    }

    suspend fun distUpgradeThreatensProtected(): Boolean {
        val prot = protectedNames()
        val simulation = output("apt-get -s dist-upgrade")
        if (backend == LinuxEngineId.UML && (prot.isEmpty() || simulation.isBlank())) return true
        return removalSet(simulation).intersect(prot).isNotEmpty()
    }

    suspend fun planUpgrade(): PlanInfo? =
        DebupJson.parsePlan(output("dbp --json upgrade", timeoutSeconds = 240))

    suspend fun applyUpgradePlan(plan: PlanInfo): Boolean =
        run("dbp-upgrade", R.string.linux_job_updating, "dbp --json upgrade --apply ${shellQuote(plan.transactionId)}")

    suspend fun undoProposal(): UndoProposal? =
        DebupJson.parseUndo(output("dbp --json undo --dry-run", timeoutSeconds = 120))

    suspend fun applyUndo(): Boolean =
        run("dbp-undo", R.string.linux_job_updating, "dbp --json undo --apply")

    suspend fun debupUpgrade(): Boolean {
        upgradeBlocked = false
        if (distUpgradeThreatensProtected()) {
            Log.w(TAG, "refusing dist-upgrade: it would remove a protected package")
            upgradeBlocked = true
            return false
        }
        return run("dbp-upgrade", R.string.linux_job_updating, "dbp -u -y")
    }

    private suspend fun output(
        script: String,
        timeoutSeconds: Int = 60,
    ): String =
        runCatching {
            val result = read { shell.run(script, timeoutSeconds = timeoutSeconds) }
            if (backend == LinuxEngineId.UML && result.code != 0) {
                if (result.timedOut || result.code == 127) {
                    error = "UML exit ${result.code}"
                    Log.w(TAG, "UML request failed exit=${result.code} timeout=$timeoutSeconds")
                }
                if (script.startsWith("apt-get -s")) return ""
            }
            result.out
        }.getOrElse {
            if (it is CancellationException) throw it
            if (backend == LinuxEngineId.UML) error = it.message ?: "UML"
            Log.w(TAG, "apt query failed", it)
            ""
        }

    private suspend fun run(
        name: String,
        @StringRes action: Int,
        script: String,
    ): Boolean {
        val (ok, _) = trackedJob(action, script) { state ->
            when (state) {
                is JobState.Idle -> states.remove(name)
                is JobState.Working -> states[name] = state.copy(log = state.log.map(DebupJson::eventText))
                is JobState.Failed -> states[name] = state.copy(log = state.log.map(DebupJson::eventText))
            }
        }
        Log.i(TAG, "${if (backend == LinuxEngineId.UML) "UML" else context.getString(action)} $name: ${if (ok) "ok" else "failed"}")
        revision.intValue++
        return ok
    }

    companion object {
        internal fun parseLocalSources(text: String): Map<String, String>? {
            val result = linkedMapOf<String, String>()
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val fields = line.split('|')
                if (fields.size != 2 || fields.first().isBlank()) return null
                val repo = fields.last().removePrefix("https://github.com/").removePrefix("http://github.com/")
                    .removeSuffix("/").removeSuffix(".git")
                if (!Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+").matches(repo)) return null
                result[fields.first()] = repo
            }
            return result
        }

        private val UML_UPDATE_CHECK = """
            cfg=${'$'}(mktemp) || exit 1
            trap 'rm -f -- "${'$'}cfg"' EXIT
            printf '%s\n' 'APT::Update::Error-Mode "any";' 'Acquire::Retries "1";' > "${'$'}cfg" || exit 1
            APT_CONFIG="${'$'}cfg" dbp --json update
        """.trimIndent()

        private const val TAG = "apt"

        private const val MAX_RESULTS = 100

        internal val CRITICAL_PACKAGES =
            setOf("apt", "dpkg", "bash", "dash", "libc6", "base-files", "base-passwd", "debup", "tar", "gzip", "libapt-pkg6.0")

        internal val OPTIONAL_PACKAGES = setOf("btop")

        internal fun protectedFromStatus(
            status: String,
            core: Set<String>,
        ): Set<String> {
            val flagged =
                status
                    .split("\n\n")
                    .mapNotNull { stanza ->
                        var name: String? = null
                        var prot = false
                        for (line in stanza.lines()) {
                            when {
                                line.startsWith("Package: ") -> name = line.removePrefix("Package: ").trim()
                                line.startsWith("Essential: ") -> prot = prot || line.removePrefix("Essential: ").trim() == "yes"
                                line.startsWith("Protected: ") -> prot = prot || line.removePrefix("Protected: ").trim() == "yes"
                            }
                        }
                        if (prot) name else null
                    }.toSet()
            return flagged + CRITICAL_PACKAGES + (core - OPTIONAL_PACKAGES)
        }

        internal fun removalSet(simulation: String): Set<String> {
            val out = HashSet<String>()
            var listing = false
            for (line in simulation.lines()) {
                if (line.startsWith("The following packages will be REMOVED:")) {
                    listing = true
                    continue
                }
                if (!listing) continue
                if (line.isBlank() || line.startsWith("WARNING") || line.startsWith("The following") || Regex("""^\d+ upgraded""").containsMatchIn(line)) {
                    listing = false
                    continue
                }
                for (token in line.trim().split(Regex("\\s+"))) {
                    val name = token.substringBefore(':')
                    if (Regex("""^[a-z0-9][a-z0-9+.-]*$""").matches(name)) out.add(name)
                }
            }
            return out
        }

        internal fun parseUpgradable(out: String): List<LinuxUpdate> =
            Regex("""^([^\s/]+)/\S+ (\S+) \S+ \[upgradable from: ([^\]]+)\]""", RegexOption.MULTILINE)
                .findAll(out)
                .map { LinuxUpdate(it.groupValues[1], it.groupValues[3].trim(), it.groupValues[2], null) }
                .toList()

        internal fun parseDebupDryUpgrade(out: String): List<LinuxUpdate> {
            val clean = out.replace(Regex("\u001B\\[[0-9;]*m"), "")
            val updates = ArrayList<LinuxUpdate>()
            var name: String? = null
            var installed = ""
            var repo: String? = null
            var latest: String? = null
            fun flush() {
                val n = name
                val l = latest
                if (n != null && l != null) updates.add(LinuxUpdate(n, installed, l.removePrefix("v"), repo))
                name = null
                installed = ""
                repo = null
                latest = null
            }
            for (raw in clean.lines()) {
                val line = raw.trim().trimStart('=').trim()
                val head =
                    Regex("""^(\S+) =(\S+)= =\((.+)\)=$""").find(line)
                        ?: Regex("""^(\S+) (\S+) \((.+)\)$""").find(line)
                if (head != null) {
                    flush()
                    name = head.groupValues[1]
                    installed = head.groupValues[2]
                    repo = head.groupValues[3]
                    continue
                }
                if (line.startsWith("Latest version: ")) latest = line.removePrefix("Latest version: ").trim().removeSuffix("=")
                if (line.startsWith("Already up to date.")) {
                    name = null
                    latest = null
                }
            }
            flush()
            return updates
        }

        internal fun parseScriptUpdates(
            out: String,
            checkedAt: Long,
        ): LinuxUpdates {
            val apt = ArrayList<LinuxUpdate>()
            val debup = ArrayList<LinuxUpdate>()
            var aptError: String? = null
            var debupError: String? = null
            for (line in out.lines()) {
                val parts = line.split("\t")
                when (parts.firstOrNull()) {
                    "APT" -> if (parts.size >= 4) apt.add(LinuxUpdate(parts[1], parts[2], parts[3], null))
                    "DEBUP" -> if (parts.size >= 4) debup.add(LinuxUpdate(parts[1], parts[2], parts[3], parts.getOrNull(4)))
                    "ERROR" -> {
                        val msg = parts.getOrNull(2).orEmpty()
                        if (parts.getOrNull(1) == "apt") aptError = msg.ifEmpty { "apt-get update failed" }
                        if (parts.getOrNull(1) == "debup") debupError = msg.ifEmpty { "dbp dry-run failed" }
                    }
                }
            }
            return LinuxUpdates(apt, debup, aptError, debupError, checkedAt)
        }

        internal fun debupBlocks(out: String): Int {
            val clean = out.replace(Regex("\u001B\\[[0-9;]*m"), "")
            return clean.lines().count { it.trim().trimStart('=').trim().startsWith("Latest version:") }
        }

        internal fun parseDebupList(out: String): Map<String, String> {
            val clean = out.replace(Regex("\u001B\\[[0-9;]*m"), "")
            val result = LinkedHashMap<String, String>()
            for (line in clean.lines()) {
                val parts =
                    if ('=' in line) {
                        line.split("=").map { it.trim() }.filter { it.isNotEmpty() }
                    } else {
                        line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                    }
                if (parts.size >= 3 && parts[2] == "active") result[parts[0]] = parts[1]
            }
            return result
        }

        internal fun parseDebupSearch(out: String): List<Package> {
            val clean = out.replace(Regex("\u001B\\[[0-9;]*m"), "")
            val results = ArrayList<Package>()
            var repo: String? = null
            var name: String? = null
            var version: String? = null
            var description = ""
            var wantDescription = false
            fun flush() {
                val r = repo
                val n = name
                val v = version
                if (r != null && n != null && v != null) {
                    results.add(Package(n, v, description, r, installed = false, debupRepo = r))
                }
                repo = null
                name = null
                version = null
                description = ""
                wantDescription = false
            }
            val head = Regex("""^\[\d+\]\s+(\S+)\s+\(curated\)$""")
            val starred = Regex("""^\[\d+\]\s+(\S+/\S+)\s+★.*$""")
            val pkgLine = Regex("""^Curated package: (\S+)""")
            val relLine = Regex("""^Release (\S+) — \S+\.deb$""")
            for (raw in clean.lines()) {
                val trimmed = raw.trim().trimStart('=').trim()
                val line =
                    if (trimmed.startsWith("[") || trimmed.startsWith("Release ") || trimmed.startsWith("Curated package:")) {
                        trimmed.replace("=", "")
                    } else {
                        trimmed
                    }
                val h = head.find(line)
                if (h != null) {
                    flush()
                    repo = if (h.groupValues[1].contains('/')) h.groupValues[1] else null
                    continue
                }
                val s = starred.find(line)
                if (s != null) {
                    flush()
                    repo = s.groupValues[1]
                    name = repo?.substringAfter('/')?.lowercase()
                    wantDescription = true
                    continue
                }
                pkgLine.find(line)?.let { name = it.groupValues[1] }
                relLine.find(line)?.let {
                    version = it.groupValues[1].removePrefix("v")
                    wantDescription = false
                }
                if (wantDescription && !line.startsWith("Release ")) {
                    description = line
                    wantDescription = false
                }
            }
            flush()
            return results.filter { it.debupRepo != null }
        }

        internal fun parseDpkgStatus(text: String): List<Package> =
            text
                .split("\n\n")
                .mapNotNull { stanza ->
                    var name: String? = null
                    var version = ""
                    var description = ""
                    var installed = false
                    for (line in stanza.lines()) {
                        when {
                            line.startsWith("Package: ") -> name = line.removePrefix("Package: ").trim()
                            line.startsWith("Version: ") -> version = line.removePrefix("Version: ").trim()
                            line.startsWith("Status: ") -> installed = line.removePrefix("Status: ").trim() == "install ok installed"
                            line.startsWith("Description: ") -> description = line.removePrefix("Description: ").trim()
                        }
                    }
                    name?.let { Package(it, version, description, null, installed) }
                }.filter { it.installed }
                .associateBy { it.name }
                .values
                .toList()

        internal fun installedNames(status: String): Set<String> = parseDpkgStatus(status).mapTo(HashSet()) { it.name }

        internal fun parseSearch(
            out: String,
            installedNames: Set<String>,
        ): List<Package> =
            out
                .lines()
                .mapNotNull { line ->
                    val name = line.substringBefore(" - ").trim()
                    if (name.isEmpty() || ' ' in name) {
                        null
                    } else {
                        Package(name, "", line.substringAfter(" - ", "").trim(), "APT", name in installedNames)
                    }
                }.distinctBy { it.name }

        internal fun rankSearch(
            results: List<Package>,
            query: String,
        ): List<Package> {
            val lower = query.lowercase()
            fun group(pkg: Package): Int {
                val name = pkg.name.lowercase()
                return when {
                    name == lower -> 0
                    name.startsWith(lower) -> 1
                    lower in name -> 2
                    lower in pkg.description.lowercase() -> 3
                    else -> 4
                }
            }
            return results.sortedWith(compareBy<Package>({ group(it) }, { it.name }))
        }

        internal fun installedSourceOf(
            installedVersion: String?,
            trackedRepo: String?,
        ): String? = if (installedVersion.isNullOrEmpty()) null else trackedRepo?.let { "Debup · $it" } ?: "APT"

        internal fun parseCatalogText(out: String): List<Package> =
            out.lines().mapNotNull { line ->
                val parts = line.split("\t")
                val name = parts.getOrNull(0)?.trim()
                val repo = parts.getOrNull(1)?.trim()
                if (name.isNullOrEmpty() || repo.isNullOrEmpty() || '/' !in repo) {
                    null
                } else {
                    Package(name, "", "", repo, installed = false, debupRepo = repo)
                }
            }

        internal fun parseHistoryText(out: String): List<HistoryEntry> {
            val pattern = Regex("""^#(\d+) (\S+) (\S+) (\S+) (\S+) -> (\S+) \[(ok|FAILED)]$""")
            return out.lines().mapNotNull { line ->
                val m = pattern.find(line.trim()) ?: return@mapNotNull null
                HistoryEntry(
                    id = m.groupValues[1].toLongOrNull() ?: 0,
                    time = m.groupValues[2],
                    action = m.groupValues[3],
                    packageName = m.groupValues[4],
                    repo = null,
                    source = null,
                    oldVersion = m.groupValues[5].takeIf { it != "-" },
                    newVersion = m.groupValues[6].takeIf { it != "-" },
                    success = m.groupValues[7] == "ok",
                    error = null,
                )
            }
        }

        internal fun parseDoctorText(out: String): List<DoctorCheck> {
            val clean = out.replace(Regex("\u001B\\[[0-9;]*m"), "")
            val pattern = Regex("""^\[(OK|WARN|FAIL)]\s+([^:]+):\s*(.*)$""")
            return clean.lines().mapNotNull { line ->
                val match = pattern.find(line.trim()) ?: return@mapNotNull null
                DoctorCheck(
                    name = match.groupValues[2].trim(),
                    status =
                        when (match.groupValues[1]) {
                            "OK" -> "ok"
                            "WARN" -> "warn"
                            else -> "fail"
                        },
                    detail = match.groupValues[3].trim(),
                )
            }
        }

        internal fun parseQuotaText(out: String): Pair<Int, Int>? {
            val quotaLine = out.lineSequence().firstOrNull { "quota" in it.lowercase() } ?: out
            val match = Regex("""(\d+)\s*/\s*(\d+)""").find(quotaLine) ?: return null
            val remaining = match.groupValues[1].toIntOrNull() ?: return null
            val limit = match.groupValues[2].toIntOrNull() ?: return null
            return remaining to limit
        }

        internal fun parsePolicy(out: String): Map<String, String> {
            val candidate = HashMap<String, String>()
            val repoVersion = HashMap<String, String>()
            val repoPrio = HashMap<String, Int>()
            var name: String? = null
            var pendingName: String? = null
            var pendingVersion: String? = null
            var pendingPrio = 0
            for (line in out.lines()) {
                val trimmed = line.trim()
                if (line.isNotEmpty() && !line[0].isWhitespace() && trimmed.endsWith(":")) {
                    name = trimmed.removeSuffix(":")
                    pendingName = null
                    pendingVersion = null
                    continue
                }
                if (trimmed.startsWith("Candidate:")) {
                    val value = trimmed.removePrefix("Candidate:").trim()
                    name?.let { candidate[it] = if (value == "(none)") "" else value }
                    continue
                }
                val versionLine = Regex("""^(\*\*\*\s*)?(\S+)\s+(\d+)$""").find(trimmed)
                if (versionLine != null) {
                    pendingName = name
                    pendingVersion = versionLine.groupValues[2]
                    pendingPrio = versionLine.groupValues[3].toIntOrNull() ?: 0
                    continue
                }
                val pending = pendingName
                val version = pendingVersion
                if (pending != null && version != null) {
                    if (!trimmed.contains("/var/lib/dpkg/status")) {
                        val previous = repoPrio[pending]
                        if (previous == null || pendingPrio > previous) {
                            repoVersion[pending] = version
                            repoPrio[pending] = pendingPrio
                        }
                    }
                    pendingName = null
                    pendingVersion = null
                }
            }
            return candidate.mapValues { (key, value) -> repoVersion[key] ?: value }
        }
    }
}
