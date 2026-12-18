package dev.omalauncher.linux

data class HistoryEntry(
    val id: Long,
    val time: String,
    val action: String,
    val packageName: String,
    val repo: String?,
    val source: String?,
    val oldVersion: String?,
    val newVersion: String?,
    val success: Boolean,
    val error: String?,
)

data class InspectInfo(
    val repo: String,
    val packageName: String,
    val version: String,
    val architecture: String?,
    val description: String,
    val maintainer: String,
    val tag: String,
    val sizeBytes: Long?,
    val sha256: String,
    val scripts: Map<String, String>,
    val files: List<String>,
)

data class PlanInfo(
    val transactionId: String,
    val action: String,
    val packageName: String,
    val repo: String?,
    val sourceFrom: String?,
    val sourceTo: String?,
    val versionFrom: String?,
    val versionTo: String?,
    val removals: List<String>,
    val sizeBytes: Long?,
)

data class UndoProposal(
    val packageName: String,
    val repo: String,
    val tag: String,
    val fromVersion: String,
    val currentVersion: String?,
)

data class DoctorCheck(
    val name: String,
    val status: String,
    val detail: String,
)

data class ConfigSource(
    val packageName: String,
    val repo: String,
    val status: String,
)

data class DebupConfig(
    val version: String,
    val authenticated: Boolean,
    val quotaRemaining: Int?,
    val quotaLimit: Int?,
    val sources: List<ConfigSource>,
    val cacheSizeBytes: Long,
    val catalogEntries: Int,
    val probeConcurrency: Int,
    val lockedPackages: List<String>,
)

internal object DebupJson {
    fun parseUpdates(result: ShellResult, checkedAt: Long): LinuxUpdates {
        val failed = LinuxUpdates(emptyList(), emptyList(), "APT", "Debup", checkedAt)
        val root = rootOf(result.out, "updates") ?: return failed
        val errors = root["errors"] as? Map<*, *> ?: return failed
        val aptError = errors["apt"] as? String
        val debupError = errors["github"] as? String
        if (aptError == null && debupError == null && (result.code != 0 || root["complete"] != true)) return failed
        fun entries(key: String): List<LinuxUpdate>? {
            val rows = root[key] as? List<*> ?: return null
            return rows.map {
                val row = it as? Map<*, *> ?: return null
                LinuxUpdate(
                    row["name"] as? String ?: return null,
                    row["installed_version"] as? String ?: return null,
                    row["available_version"] as? String ?: return null,
                    row["repo"] as? String,
                )
            }
        }
        val apt = entries("apt") ?: return failed
        val debup = entries("github") ?: return failed
        return LinuxUpdates(apt, debup, aptError, debupError, checkedAt)
    }

    fun parsePlanId(out: String): String? {
        val last = out.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.lastOrNull() ?: return null
        val root = runCatching { Parser(last).parse() }.getOrNull() as? Map<*, *> ?: return null
        return ((root["plan"] as? Map<*, *>)?.get("transaction_id") as? String)?.takeIf { it.isNotEmpty() }
    }

    private val controls = Regex("""\x1B(?:\[[0-?]*[ -/]*[@-~]|\][^\x07\x1B]*(?:\x07|\x1B\\))""")

    fun eventText(raw: String): String {
        val line = controls.replace(raw, "").trimEnd('\r').substringAfterLast('\r')
        val parsed = runCatching { Parser(line).parse() }.getOrNull() as? Map<*, *> ?: return line
        parsed["event"]?.let { return "debup: ${parsed["stage"] ?: it}" }
        if ((parsed["schema"] as? Number)?.toLong() == 1L) {
            return when {
                parsed["action"] == "plan" -> "debup: plan ready"
                parsed["applied"] == true -> "debup: finished"
                parsed["complete"] == true -> "debup: finished"
                else -> "debup: failed"
            }
        }
        return line
    }

    private fun rootOf(
        out: String,
        command: String,
    ): Map<*, *>? {
        val root = runCatching { Parser(out).parse() }.getOrNull() as? Map<*, *> ?: return null
        if ((root["schema"] as? Number)?.toLong() != 1L) return null
        if (root["command"] != null && root["command"] != command) return null
        return root
    }

    fun parseCatalog(out: String): List<Package>? {
        val root = rootOf(out, "catalog") ?: return null
        val entries = root["entries"] as? List<*> ?: return null
        return entries.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val name = obj["name"] as? String ?: return@mapNotNull null
            val repo = obj["repo"] as? String ?: return@mapNotNull null
            Package(
                name,
                "",
                "",
                repo,
                installed = false,
                debupRepo = repo,
                category = obj["category"] as? String,
                architectures = (obj["architectures"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
            )
        }
    }

    fun parseHistory(out: String): List<HistoryEntry>? {
        val root = rootOf(out, "history") ?: return null
        val entries = root["entries"] as? List<*> ?: return null
        return entries.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            HistoryEntry(
                id = (obj["id"] as? Number)?.toLong() ?: 0,
                time = obj["time"] as? String ?: "",
                action = obj["action"] as? String ?: "",
                packageName = obj["package"] as? String ?: return@mapNotNull null,
                repo = obj["repo"] as? String,
                source = obj["source"] as? String,
                oldVersion = obj["old_version"] as? String,
                newVersion = obj["new_version"] as? String,
                success = obj["success"] as? Boolean ?: false,
                error = obj["error"] as? String,
            )
        }
    }

    fun parseQuota(out: String): Pair<Int, Int>? {
        val root = rootOf(out, "stats") ?: return null
        val quota = root["quota"] as? Map<*, *> ?: return null
        val remaining = (quota["remaining"] as? Number)?.toInt() ?: return null
        val limit = (quota["limit"] as? Number)?.toInt() ?: return null
        return remaining to limit
    }

    fun parseInspect(out: String): InspectInfo? {
        val root = rootOf(out, "inspect") ?: return null
        val data = root["data"] as? Map<*, *> ?: return null
        val scriptsObj = data["maintainer_scripts"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
        val scripts = scriptsObj.entries.mapNotNull { (key, value) ->
            val name = key as? String ?: return@mapNotNull null
            val content = ((value as? Map<*, *>)?.get("content") as? String) ?: return@mapNotNull null
            name to content
        }.toMap()
        val files = (data["files"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        return InspectInfo(
            repo = data["repo"] as? String ?: return null,
            packageName = data["package"] as? String ?: return null,
            version = data["version"] as? String ?: "",
            architecture = data["architecture"] as? String,
            description = data["description"] as? String ?: "",
            maintainer = data["maintainer"] as? String ?: "",
            tag = data["tag"] as? String ?: "",
            sizeBytes = (data["size_bytes"] as? Number)?.toLong(),
            sha256 = data["sha256"] as? String ?: "",
            scripts = scripts,
            files = files,
        )
    }

    private fun entryToPackage(obj: Map<*, *>): Package? {
        val name = obj["name"] as? String ?: return null
        val source = obj["source"] as? String ?: "apt"
        val repo = obj["repo"] as? String
        val versionInstalled = obj["version_installed"] as? String
        val state = obj["state"] as? String ?: ""
        val debupRepo = if (source == "apt") null else repo
        return Package(
            name = name,
            version = obj["version_available"] as? String ?: "",
            description = obj["description"] as? String ?: "",
            repo = if (source == "apt") "APT" else repo ?: "Debup",
            installed = if (source == "apt") versionInstalled != null else false,
            debupRepo = debupRepo,
            updateAvailable = debupRepo != null && state == "update_available",
            installedVersion = versionInstalled,
            installedSource =
                if (versionInstalled == null) {
                    null
                } else if (source == "apt") {
                    "APT"
                } else {
                    repo
                },
            architecture = obj["architecture"] as? String,
            category = obj["category"] as? String,
            architectures = (obj["architectures"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
        )
    }

    fun parseEntryEvent(line: String): Package? {
        val root = runCatching { Parser(line).parse() }.getOrNull() as? Map<*, *> ?: return null
        if (root["event"] != "entry") return null
        val entry = root["entry"] as? Map<*, *> ?: return null
        return entryToPackage(entry)
    }

    fun parsePlan(out: String): PlanInfo? {
        val last = out.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.lastOrNull() ?: return null
        val root = runCatching { Parser(last).parse() }.getOrNull() as? Map<*, *> ?: return null
        if ((root["schema"] as? Number)?.toLong() != 1L) return null
        val plan = root["plan"] as? Map<*, *> ?: return null
        return PlanInfo(
            transactionId = plan["transaction_id"] as? String ?: return null,
            action = plan["action"] as? String ?: "",
            packageName = plan["package"] as? String ?: "",
            repo = plan["repo"] as? String,
            sourceFrom = plan["source_from"] as? String,
            sourceTo = plan["source_to"] as? String,
            versionFrom = plan["version_from"] as? String,
            versionTo = plan["version_to"] as? String,
            removals = (plan["removals"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
            sizeBytes = (plan["size_bytes"] as? Number)?.toLong(),
        )
    }

    fun parseTrackedList(out: String): Map<String, String>? {
        val root = rootOf(out, "list") ?: return null
        val packages = root["packages"] as? List<*> ?: return null
        val result = LinkedHashMap<String, String>()
        for (entry in packages) {
            val obj = entry as? Map<*, *> ?: continue
            val name = obj["package"] as? String ?: continue
            val repo = obj["repo"] as? String ?: continue
            if (name.isNotEmpty() && repo.isNotEmpty()) result[name] = repo
        }
        return result
    }

    fun parseUndo(out: String): UndoProposal? {
        val root = rootOf(out, "undo") ?: return null
        val proposal = root["proposal"] as? Map<*, *> ?: return null
        return UndoProposal(
            packageName = proposal["package"] as? String ?: return null,
            repo = proposal["repo"] as? String ?: return null,
            tag = proposal["tag"] as? String ?: "",
            fromVersion = proposal["from_version"] as? String ?: return null,
            currentVersion = proposal["current_version"] as? String,
        )
    }

    fun parsePlanCancelled(out: String): Boolean {
        val root = rootOf(out, "plan") ?: return false
        return root["cancelled"] == true && root["action"] == "cancel"
    }

    fun parseDoctor(out: String): List<DoctorCheck>? {
        val root = rootOf(out, "doctor") ?: return null
        val checks = root["checks"] as? List<*> ?: return null
        return checks.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            DoctorCheck(
                name = obj["name"] as? String ?: return@mapNotNull null,
                status = obj["status"] as? String ?: "",
                detail = obj["detail"] as? String ?: "",
            )
        }
    }

    fun parseConfig(out: String): DebupConfig? {
        val root = rootOf(out, "config") ?: return null
        val data = root["data"] as? Map<*, *> ?: return null
        val quota = data["quota"] as? Map<*, *>
        val sources =
            (data["sources"] as? List<*>)?.mapNotNull { entry ->
                val obj = entry as? Map<*, *> ?: return@mapNotNull null
                ConfigSource(
                    packageName = obj["package"] as? String ?: return@mapNotNull null,
                    repo = obj["repo"] as? String ?: "",
                    status = obj["status"] as? String ?: "",
                )
            } ?: emptyList()
        return DebupConfig(
            version = data["version"] as? String ?: "",
            authenticated = data["authenticated"] as? Boolean ?: false,
            quotaRemaining = (quota?.get("remaining") as? Number)?.toInt(),
            quotaLimit = (quota?.get("limit") as? Number)?.toInt(),
            sources = sources,
            cacheSizeBytes = (data["cache_size_bytes"] as? Number)?.toLong() ?: 0,
            catalogEntries = (data["catalog_entries"] as? Number)?.toInt() ?: 0,
            probeConcurrency = (data["probe_concurrency"] as? Number)?.toInt() ?: 4,
            lockedPackages = (data["locked_packages"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
        )
    }

    fun parseAptTotal(out: String): Int? {
        val root = rootOf(out, "stats") ?: return null
        return (root["apt_packages"] as? Number)?.toInt()
    }

    fun isJsonEnvelope(
        out: String,
        command: String,
    ): Boolean = rootOf(out, command) != null

    fun parseSearchResults(out: String): List<Package>? {
        val root = runCatching { Parser(out).parse() }.getOrNull() as? Map<*, *> ?: return null
        if ((root["schema"] as? Number)?.toLong() != 1L) return null
        if (root["command"] != null && root["command"] != "search") return null
        val results = root["results"] as? List<*> ?: return null
        return results.mapNotNull { (it as? Map<*, *>)?.let { entryToPackage(it) } }
    }

    private class Parser(
        private val text: String,
    ) {
        private var pos = 0

        fun parse(): Any? {
            val value = value()
            ws()
            require(pos == text.length) { "trailing content" }
            return value
        }

        private fun ws() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        private fun peek(): Char {
            ws()
            require(pos < text.length) { "unexpected end" }
            return text[pos]
        }

        private fun value(): Any? =
            when (peek()) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> num()
            }

        private fun lit(word: String, value: Any?): Any? {
            require(text.startsWith(word, pos)) { "bad literal" }
            pos += word.length
            return value
        }

        private fun obj(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            pos++
            if (peek() == '}') {
                pos++
                return map
            }
            while (true) {
                val key = str()
                require(peek() == ':') { "expected colon" }
                pos++
                map[key] = value()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("expected comma or end of object")
                }
            }
        }

        private fun arr(): List<Any?> {
            val list = ArrayList<Any?>()
            pos++
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(value())
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("expected comma or end of array")
                }
            }
        }

        private fun str(): String {
            require(peek() == '"') { "expected string" }
            pos++
            val sb = StringBuilder()
            while (pos < text.length) {
                val c = text[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(pos < text.length) { "bad escape" }
                        when (val e = text[pos++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = text.substring(pos, pos + 4)
                                pos += 4
                                val code = hex.toInt(16)
                                if (code in 0xD800..0xDBFF && text.startsWith("\\u", pos)) {
                                    val lowHex = text.substring(pos + 2, pos + 6)
                                    val low = lowHex.toInt(16)
                                    if (low in 0xDC00..0xDFFF) {
                                        pos += 6
                                        sb.append(Character.toChars(0x10000 + ((code - 0xD800) shl 10) + (low - 0xDC00)))
                                    } else {
                                        sb.append(code.toChar())
                                    }
                                } else {
                                    sb.append(code.toChar())
                                }
                            }
                            else -> throw IllegalArgumentException("bad escape")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("unterminated string")
        }

        private fun num(): Any {
            val start = pos
            if (pos < text.length && text[pos] == '-') pos++
            while (pos < text.length && (text[pos].isDigit() || text[pos] in ".eE+-")) pos++
            val raw = text.substring(start, pos)
            require(raw.isNotEmpty() && raw != "-") { "bad number" }
            return if (raw.any { it == '.' || it == 'e' || it == 'E' }) raw.toDouble() else raw.toLong()
        }
    }
}
