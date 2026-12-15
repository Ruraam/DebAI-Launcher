package dev.omalauncher.linux

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File

data class Package(
    val name: String,
    val version: String,
    val description: String,
    val repo: String?,
    val installed: Boolean,
)

data class LinuxUpdate(
    val name: String,
    val installed: String,
    val available: String,
    val repo: String?,
)

class Apt(
    private val context: Context,
    private val proot: Proot,
) {
    val lock = Mutex()

    val states = mutableStateMapOf<String, JobState>()

    val revision = mutableIntStateOf(0)

    val core = CORE_PACKAGES

    var protectedPkgs by mutableStateOf<Set<String>>(emptySet())
        private set

    var upgradeBlocked by mutableStateOf(false)
        private set

    private val statusFile = File(proot.rootfs, "var/lib/dpkg/status")

    suspend fun search(query: String): List<Package> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val installed =
            withContext(Dispatchers.IO) {
                runCatching { installedNames(statusFile.readText()) }.getOrDefault(emptySet())
            }
        val out = output("apt-cache search -- ${shellQuote(q)}")
        val found = rankSearch(parseSearch(out, installed), q).take(MAX_RESULTS)
        if (found.isEmpty()) return found
        val versions = parsePolicy(output("apt-cache policy ${found.joinToString(" ") { shellQuote(it.name) }}"))
        return found.map { pkg -> pkg.copy(version = versions[pkg.name].orEmpty()) }
    }

    suspend fun installed(): List<Package> {
        val manual = output("apt-mark showmanual").lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (manual.isEmpty()) return emptyList()
        return withContext(Dispatchers.IO) {
            val status = runCatching { statusFile.readText() }.getOrDefault("")
            protectedPkgs = protectedFromStatus(status, core)
            parseDpkgStatus(status)
                .filter { it.name in manual }
                .sortedBy { it.name }
        }
    }

    suspend fun protectedNames(): Set<String> {
        val status = withContext(Dispatchers.IO) { runCatching { statusFile.readText() }.getOrDefault("") }
        return protectedFromStatus(status, core).also { protectedPkgs = it }
    }

    suspend fun install(pkg: Package) = run(pkg.name, R.string.linux_job_installing, aptInstall(listOf(pkg.name)))

    suspend fun remove(name: String): Boolean {
        val prot = protectedNames()
        if (name in prot) {
            Log.w(TAG, "refusing to remove protected package $name")
            return false
        }
        val victims = removalSet(output("apt-get -s purge -y --auto-remove ${shellQuote(name)}"))
        val threatened = victims.intersect(prot)
        if (threatened.isNotEmpty()) {
            Log.w(TAG, "refusing to remove $name: it would also remove $threatened")
            return false
        }
        return run(name, R.string.linux_job_removing, "DEBIAN_FRONTEND=noninteractive apt-get purge -y --auto-remove ${shellQuote(name)} && rm -rf /var/cache/apt/archives/*.deb")
    }

    private val shell = GuestShell(proot)

    suspend fun linuxUpdates(): List<LinuxUpdate> {
        val apt = parseUpgradable(output("apt list --upgradable 2>/dev/null"))
        val debup = parseDebupDryUpgrade(output("dbp -d -u 2>/dev/null", timeoutSeconds = 180))
        return (apt + debup).distinctBy { it.name }.sortedBy { it.name }
    }

    suspend fun debupUpgrade(): Boolean {
        upgradeBlocked = false
        val prot = protectedNames()
        val threatened = removalSet(output("apt-get -s dist-upgrade")).intersect(prot)
        if (threatened.isNotEmpty()) {
            Log.w(TAG, "refusing dist-upgrade: it would remove $threatened")
            upgradeBlocked = true
            return false
        }
        return run("dbp-upgrade", R.string.linux_job_updating, "dbp -u -y")
    }

    private suspend fun output(
        script: String,
        timeoutSeconds: Int = 60,
    ): String =
        runCatching { shell.run(script, timeoutSeconds = timeoutSeconds).out }.getOrElse {
            Log.w(TAG, "apt query failed", it)
            ""
        }

    private suspend fun run(
        name: String,
        @StringRes action: Int,
        script: String,
    ): Boolean {
        val (ok, _) = proot.trackedJob(action, script, lock) { if (it == JobState.Idle) states.remove(name) else states[name] = it }
        Log.i(TAG, "${context.getString(action)} $name: ${if (ok) "ok" else "failed"}")
        revision.intValue++
        return ok
    }

    companion object {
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
            for (line in clean.lines()) {
                val head = Regex("""^(\S+) =(\S+)= =\((.+)\)=$""").find(line.trim())
                if (head != null) {
                    flush()
                    name = head.groupValues[1]
                    installed = head.groupValues[2]
                    repo = head.groupValues[3]
                    continue
                }
                if (line.trim().startsWith("Latest version: ")) latest = line.trim().removePrefix("Latest version: ").trim()
                if (line.trim() == "Already up to date.") {
                    name = null
                    latest = null
                }
            }
            flush()
            return updates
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
                        Package(name, "", line.substringAfter(" - ", "").trim(), null, name in installedNames)
                    }
                }.distinctBy { it.name }

        internal fun rankSearch(
            results: List<Package>,
            query: String,
        ): List<Package> {
            val lower = query.lowercase()
            return results.sortedWith(
                compareBy<Package>(
                    { it.name.lowercase() != lower },
                    { !it.name.lowercase().startsWith(lower) },
                    { lower !in it.name.lowercase() },
                    { it.name },
                ),
            )
        }

        internal fun parsePolicy(out: String): Map<String, String> {
            val versions = HashMap<String, String>()
            var name: String? = null
            for (line in out.lines()) {
                val trimmed = line.trim()
                if (!line.startsWith(" ") && trimmed.endsWith(":")) {
                    name = trimmed.removeSuffix(":")
                } else if (trimmed.startsWith("Candidate:")) {
                    val candidate = trimmed.removePrefix("Candidate:").trim()
                    name?.let { versions[it] = if (candidate == "(none)") "" else candidate }
                }
            }
            return versions
        }
    }
}
