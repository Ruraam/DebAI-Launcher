package dev.omalauncher.linux

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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

class Apt(
    private val context: Context,
    private val proot: Proot,
) {
    val lock = Mutex()

    val states = mutableStateMapOf<String, JobState>()

    val revision = mutableIntStateOf(0)

    val core = CORE_PACKAGES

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
            runCatching { parseDpkgStatus(statusFile.readText()) }.getOrDefault(emptyList())
                .filter { it.name in manual }
                .sortedBy { it.name }
        }
    }

    suspend fun install(pkg: Package) = run(pkg.name, R.string.linux_job_installing, aptInstall(listOf(pkg.name)))

    suspend fun remove(name: String) =
        run(name, R.string.linux_job_removing, "DEBIAN_FRONTEND=noninteractive apt-get purge -y --auto-remove ${shellQuote(name)} && rm -rf /var/cache/apt/archives/*.deb")

    private val shell = GuestShell(proot)

    private suspend fun output(script: String): String =
        runCatching { shell.run(script, timeoutSeconds = 60).out }.getOrElse {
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
