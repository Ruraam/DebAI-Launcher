package dev.omalauncher.linux

internal object DebupJson {
    fun parsePlanId(out: String): String? {
        val last = out.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.lastOrNull() ?: return null
        val root = runCatching { Parser(last).parse() }.getOrNull() as? Map<*, *> ?: return null
        return ((root["plan"] as? Map<*, *>)?.get("transaction_id") as? String)?.takeIf { it.isNotEmpty() }
    }

    fun eventText(line: String): String {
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

    fun parseSearchResults(out: String): List<Package>? {
        val root = runCatching { Parser(out).parse() }.getOrNull() as? Map<*, *> ?: return null
        if ((root["schema"] as? Number)?.toLong() != 1L) return null
        if (root["command"] != null && root["command"] != "search") return null
        val results = root["results"] as? List<*> ?: return null
        val packages = ArrayList<Package>()
        for (entry in results) {
            val obj = entry as? Map<*, *> ?: continue
            val name = obj["name"] as? String ?: continue
            val source = obj["source"] as? String ?: "apt"
            val repo = obj["repo"] as? String
            val versionInstalled = obj["version_installed"] as? String
            val state = obj["state"] as? String ?: ""
            val debupRepo = if (source == "apt") null else repo
            packages.add(
                Package(
                    name = name,
                    version = obj["version_available"] as? String ?: "",
                    description = obj["description"] as? String ?: "",
                    repo = if (source == "apt") "APT" else repo ?: "Debup",
                    installed = if (source == "apt") versionInstalled != null else false,
                    debupRepo = debupRepo,
                    updateAvailable = debupRepo != null && state == "update_available",
                ),
            )
        }
        return packages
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
