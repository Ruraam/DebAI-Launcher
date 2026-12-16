package dev.omalauncher.linux

internal fun normalizeArchitecture(raw: String): String =
    when (raw.trim().lowercase()) {
        "arm64-v8a", "aarch64", "arm64" -> "arm64"
        "x86_64", "amd64" -> "amd64"
        "armeabi-v7a", "armhf" -> "armhf"
        "x86", "i386" -> "i386"
        "all" -> "all"
        else -> raw.trim().lowercase()
    }

internal enum class CompatState {
    DeclaredCompatible,
    VerifiedCompatible,
    Unknown,
    DeclaredIncompatible,
}

internal fun compatStateOf(
    architectures: List<String>,
    deviceArch: String,
    verifiedArch: String?,
): CompatState {
    val device = normalizeArchitecture(deviceArch)
    val verified = verifiedArch?.takeIf { it.isNotBlank() }?.let { normalizeArchitecture(it) }
    if (verified != null) {
        return if (verified == device || verified == "all") {
            CompatState.VerifiedCompatible
        } else {
            CompatState.DeclaredIncompatible
        }
    }
    if (architectures.isEmpty()) return CompatState.Unknown
    val normalized = architectures.map { normalizeArchitecture(it) }
    return if (device in normalized || "all" in normalized) {
        CompatState.DeclaredCompatible
    } else {
        CompatState.DeclaredIncompatible
    }
}

internal fun Package.compatState(
    deviceArch: String,
    verifiedArch: String? = null,
): CompatState = compatStateOf(architectures, deviceArch, verifiedArch)
