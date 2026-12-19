package dev.omalauncher.linux

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.R
import dev.omalauncher.upgrade.Versioned
import dev.omalauncher.upgrade.mapObjects
import dev.omalauncher.upgrade.strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private const val TAG = "updates"

private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L

private const val RETRY_MS = 15 * 60 * 1000L

data class ToolUpdate(
    val name: String,
    val current: String,
    val latest: String,
)

data class PendingUpdates(
    /** Each as "name old → new"; a result saved before versions were kept has just names. */
    val packages: List<String>,
    val debup: List<LinuxUpdate>,
    val tools: List<ToolUpdate>,
    val checkedAt: Long,
    val aptError: Boolean = false,
    val debupError: Boolean = false,
    val toolsError: Boolean = false,
) {
    val count get() = packages.size + debup.size + tools.size
    val complete get() = !aptError && !debupError && !toolsError
}

/** Updating is one job the user starts, never automatic: Debian upgrades are big and now and then need attention. */
class SystemUpdates(
    private val engine: LinuxEngine,
    private val apt: Apt,
    private val agents: AgentStore,
) {
    private val uml = apt.backend == LinuxEngineId.UML
    private val file = File(engine.filesDir, cacheName(apt.backend))

    var pending by mutableStateOf<PendingUpdates?>(null)
        private set

    var checking by mutableStateOf(false)
        private set

    var job by mutableStateOf<JobState>(JobState.Idle)
        private set

    var updateBlocked by mutableStateOf(false)
        private set

    fun load() {
        val data = Versioned.readFile(file, VERSION) ?: return
        pending =
            PendingUpdates(
                packages = data.optJSONArray("packages")?.strings().orEmpty(),
                debup =
                    data.optJSONArray("debup")?.mapObjects {
                        LinuxUpdate(
                            it.getString("name"),
                            it.optString("installed"),
                            it.optString("available"),
                            it.optString("repo").ifEmpty { null },
                        )
                    }.orEmpty(),
                tools =
                    data.optJSONArray("tools")?.mapObjects { ToolUpdate(it.getString("name"), it.getString("current"), it.getString("latest")) }.orEmpty(),
                checkedAt = data.optLong("checkedAt"),
                aptError = data.optBoolean("aptError"),
                debupError = data.optBoolean("debupError"),
                toolsError = data.optBoolean("toolsError"),
            )
    }

    fun forget() {
        file.delete()
        pending = null
        job = JobState.Idle
        lastAttempt = 0L
    }

    private var lastAttempt = 0L

    suspend fun check(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (checking || job is JobState.Working || (uml && !force)) return
        if (!force && (now - (pending?.checkedAt ?: 0L) < CHECK_INTERVAL_MS || now - lastAttempt < RETRY_MS)) return
        lastAttempt = now
        checking = true
        try {
            val result = withContext(Dispatchers.IO) { runCheck() }
            pending = result
            if (result.complete || uml) withContext(Dispatchers.IO) { save(result) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Update check failed for ${apt.backend}", e)
            pending = (pending ?: PendingUpdates(emptyList(), emptyList(), emptyList(), 0L)).copy(aptError = true, debupError = true)
        } finally {
            checking = false
        }
    }

    private suspend fun runCheck(): PendingUpdates {
        val unified = apt.linuxUpdates()
        val miseOut = StringBuilder()
        val miseCode = if (uml) 0 else runCatching { engine.run(MISE_SCRIPT) { miseOut.appendLine(it) } }.getOrElse { -1 }
        val miseOk = miseCode == 0
        if (!unified.complete) {
            Log.w(TAG, "check incomplete: apt=${unified.aptError} debup=${unified.debupError} mise=$miseOk")
        }
        val complete = unified.complete && miseOk
        return PendingUpdates(
            packages =
                if (unified.aptError != null) {
                    pending?.packages.orEmpty()
                } else {
                    unified.apt.map { "${it.name} ${it.installed} → ${it.available}" }
                },
            debup = if (unified.debupError != null) pending?.debup.orEmpty() else unified.debup,
            tools = if (miseOk) parseMise(miseOut.toString()) else pending?.tools.orEmpty(),
            checkedAt = if (complete) unified.checkedAt else pending?.checkedAt ?: 0L,
            aptError = unified.aptError != null,
            debupError = unified.debupError != null,
            toolsError = !miseOk,
        )
    }

    /** `mise outdated --json`: `{tool: {current, latest, ...}}`, named after the agent it is. */
    private fun parseMise(json: String): List<ToolUpdate> {
        val root = runCatching { JSONObject(json.trim().ifEmpty { "{}" }) }.getOrElse { return emptyList() }
        return root.keys().asSequence().mapNotNull { key ->
            val o = root.optJSONObject(key) ?: return@mapNotNull null
            val latest = o.optString("latest").ifEmpty { return@mapNotNull null }
            val name = AGENTS.firstOrNull { it.pkg == key || it.pkg == o.optString("name") }?.name ?: key
            ToolUpdate(name, o.optString("current").ifEmpty { "?" }, latest)
        }.toList()
    }

    private fun save(p: PendingUpdates) {
        val data =
            JSONObject()
                .put("packages", JSONArray(p.packages))
                .put(
                    "debup",
                    JSONArray(
                        p.debup.map {
                            JSONObject().put("name", it.name).put("installed", it.installed).put("available", it.available).put("repo", it.repo ?: "")
                        },
                    ),
                )
                .put("tools", JSONArray(p.tools.map { JSONObject().put("name", it.name).put("current", it.current).put("latest", it.latest) }))
                .put("checkedAt", p.checkedAt)
                .put("aptError", p.aptError)
                .put("debupError", p.debupError)
                .put("toolsError", p.toolsError)
        runCatching { Versioned.writeFile(file, VERSION, data) }
    }

    suspend fun updateAll(): Boolean {
        if (checking || job is JobState.Working || (uml && pending?.complete != true)) return false
        if (uml) {
            updateBlocked = false
            job = JobState.Working(R.string.linux_job_waiting, emptyList())
            val ok = try {
                apt.upgradeUml { job = it }.also { updateBlocked = apt.upgradeBlocked }
            } finally {
                if (job is JobState.Working) job = JobState.Idle
            }
            check(force = true)
            return ok
        }
        updateBlocked = false
        if (apt.distUpgradeThreatensProtected()) {
            Log.w(TAG, "refusing system update: it would remove a protected package")
            updateBlocked = true
            return false
        }
        // mise's too, as agents install and remove with it: mise's first, as agent jobs never take apt's.
        job = JobState.Working(R.string.linux_job_waiting, emptyList())
        val (ok, _) = agents.lock.withLock { engine.trackedJob(R.string.linux_job_updating, UPDATE_SCRIPT, apt.lock) { job = it } }
        withContext(Dispatchers.IO) { agents.load() }
        check(force = true)
        return ok
    }

    internal companion object {
        private const val VERSION = 1

        fun cacheName(id: LinuxEngineId) = if (id == LinuxEngineId.UML) "updates-uml.json" else "updates.json"

        val MISE_SCRIPT = "if command -v mise >/dev/null; then mise outdated --json 2>/dev/null; fi; true"

        /**
         * Lists refreshed (apt-get update) even if apt thinks they're current: mirrors lag each other. The old
         * versions go even when one tool fails to upgrade, or every updated agent stays installed twice
         * (1.1 GB); the tool that failed keeps its old version, since its config still selects it.
         */
        val UPDATE_SCRIPT =
            "apt-get update && dbp -u -y && rm -rf /var/cache/apt/archives/*.deb && " +
                "if command -v mise >/dev/null; then $MISE_SELF_UPDATE && $MISE_NODE_FOR_AGENTS && mise upgrade; " +
                "ok=\$?; $MISE_PRUNE; $MISE_CLEANUP; [ \$ok -eq 0 ]; fi && $OWN_UPDATES"
    }
}
