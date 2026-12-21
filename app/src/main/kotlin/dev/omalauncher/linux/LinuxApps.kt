package dev.omalauncher.linux

data class LinuxApp(
    val name: String,
    val exec: String,
    val terminal: Boolean,
    /** Desktop file id (foot.desktop -> "foot"); GUI apps usually use it as their Wayland app_id. */
    val id: String,
    val wmClass: String?,
    val icon: String? = null,
)

fun LinuxApp.matches(appId: String): Boolean {
    val id = appId.lowercase()
    return this.id.lowercase() == id || wmClass?.lowercase() == id || this.id.substringAfterLast('.').lowercase() == id
}

private val FIELD_CODE = Regex("%[fFuUdDnNickvm]")

internal fun desktopExec(line: String): String = line.replace(FIELD_CODE, "").trim()

private const val DESKTOP_LIMIT = 256L * 1024

/** A user entry replaces the system one with the same file name (XDG), so a NoDisplay=true file in ~/.local/share/applications hides a package's entry. */
internal suspend fun loadLinuxApps(
    files: GuestFiles,
    applications: String,
): List<LinuxApp> {
    val entries = LinkedHashMap<String, String>()
    for (dir in listOf(applications, "/usr/share/applications")) {
        // An entry may be a link to an absolute guest path (AUR packages link from /opt).
        val wanted = runCatching { files.list(dir, showHidden = true) }.getOrDefault(emptyList())
            .filter { it.name.endsWith(".desktop") && it.name !in entries }
        val texts = runCatching { files.readAll(wanted.map { it.path }, DESKTOP_LIMIT) }.getOrDefault(emptyMap())
        for (entry in wanted) entries[entry.name] = texts[entry.path]?.toString(Charsets.UTF_8) ?: ""
    }
    val apps = entries.mapNotNull { (file, text) -> parseDesktopEntry(text, file.removeSuffix(".desktop")) }
    return withCliApps(apps, entries.keys.mapTo(HashSet()) { it.removeSuffix(".desktop") }, files)
        .distinctBy { it.name }
        .sortedBy { it.name.lowercase() }
}

internal fun parseDesktopEntry(
    text: String,
    id: String,
): LinuxApp? {
    var inEntry = false
    val fields = mutableMapOf<String, String>()
    for (raw in text.lineSequence()) {
        val line = raw.trim()
        if (line.startsWith("[")) {
            inEntry = line == "[Desktop Entry]"
        } else if (inEntry && '=' in line) {
            fields.putIfAbsent(line.substringBefore('='), line.substringAfter('='))
        }
    }
    if (fields["Type"] != "Application") return null
    if (fields["NoDisplay"] == "true" || fields["Hidden"] == "true") return null
    val name = fields["Name"] ?: return null
    val exec = fields["Exec"]?.let(::desktopExec) ?: return null
    return LinuxApp(name, exec, fields["Terminal"] == "true", id, fields["StartupWMClass"], fields["Icon"])
}

private val ICON_SIZES = listOf("256x256", "192x192", "128x128", "96x96", "72x72", "64x64", "48x48")

private val ICON_TYPES = setOf("png", "svg")

internal fun iconPaths(icon: String): List<String> =
    if (icon.startsWith("/")) {
        listOf(icon).filter { it.substringAfterLast('.', "") in ICON_TYPES }
    } else {
        ICON_SIZES.map { "/usr/share/icons/hicolor/$it/apps/$icon.png" } +
            "/usr/share/pixmaps/$icon.png" +
            "/root/.local/share/icons/hicolor/256x256/apps/$icon.png" +
            "/usr/share/icons/hicolor/scalable/apps/$icon.svg" +
            "/usr/share/pixmaps/$icon.svg" +
            "/root/.local/share/icons/hicolor/scalable/apps/$icon.svg"
    }

internal suspend fun resolveLinuxIcon(
    files: GuestFiles,
    icon: String,
): String? = files.firstExisting(iconPaths(icon))

internal suspend fun resolveLinuxIcon(
    files: GuestFiles,
    icons: List<String>,
): String? = files.firstExisting(icons.flatMap(::iconPaths))
