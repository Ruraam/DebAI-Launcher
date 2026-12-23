package dev.omalauncher.linux

internal enum class UmlBootMode {
    Shell,
    Systemd,
    ;

    companion object {
        fun fromName(name: String?): UmlBootMode = entries.firstOrNull { it.name == name } ?: Shell
    }
}
