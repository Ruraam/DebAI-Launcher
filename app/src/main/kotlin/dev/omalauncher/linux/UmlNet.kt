package dev.omalauncher.linux

internal fun selectGuestDns(servers: List<String>): UmlNetConfig {
    val cleaned = servers.map { it.substringBefore('%').trim() }
    val dns4 = cleaned.firstOrNull { it.matches(Regex("""\d{1,3}(\.\d{1,3}){3}""")) }
    val dns6 = cleaned.firstOrNull {
        ':' in it && it.matches(Regex("""[0-9a-fA-F:]+""")) &&
            !it.lowercase().let { v -> v.startsWith("fe8") || v.startsWith("fe9") || v.startsWith("fea") || v.startsWith("feb") }
    }
    return UmlNetConfig(dns4, dns6)
}

internal fun parsePssKb(smapsRollup: String): Long? = parseKbField(smapsRollup, "Pss:")

internal fun parseKbField(status: String, field: String): Long? =
    status.lineSequence().firstOrNull { it.startsWith(field) }
        ?.trim()?.split(Regex("""\s+"""))?.getOrNull(1)?.toLongOrNull()

internal fun supervisorDeviceFrom(lines: List<String>): String? {
    var found: String? = null
    for (line in lines) {
        Regex("""UML_SUPERVISOR_DEVICE=(/dev/ttyS\d+)""").find(line)?.groupValues?.get(1)?.let { found = it }
    }
    return found
}

internal fun umlProcessLabel(cmdline: String): String? {
    val exe = cmdline.trim().substringBefore(' ')
    return when {
        "libumlrun" in exe -> "relay"
        exe == "uml-userspace" -> "stub"
        "libumnet" in exe -> "umnet"
        exe == "passt" || "libumpasst" in exe -> "passt"
        "libumlstub" in exe -> "stub"
        "libuml.so" in exe -> "kernel"
        else -> null
    }
}
