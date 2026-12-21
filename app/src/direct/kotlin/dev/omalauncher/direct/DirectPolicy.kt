package dev.omalauncher.direct

internal const val DIRECT_KERNEL_LABEL = "K3-4"
internal const val DIRECT_MEMORY_DEFAULT = 4096
internal val DIRECT_MEMORY_CHOICES = listOf(2048, 4096)
internal const val DIRECT_CPU_DEFAULT = 4
internal val DIRECT_CPU_CHOICES = listOf(1, 2, 4)

internal const val DIRECT_SECCOMP = true

internal fun directMemoryChoice(saved: Int?): Int =
    saved?.takeIf { it in DIRECT_MEMORY_CHOICES } ?: DIRECT_MEMORY_DEFAULT

internal fun directCpuChoice(saved: Int?): Int =
    saved?.takeIf { it in DIRECT_CPU_CHOICES } ?: DIRECT_CPU_DEFAULT

internal enum class DirectLaunch { Provision, Boot, Recovery, Error }

internal fun directLaunch(
    diskExists: Boolean,
    diskValid: Boolean,
    needsRecovery: Boolean,
    uncleanStop: Boolean,
): DirectLaunch =
    when {
        !diskExists -> DirectLaunch.Provision
        !diskValid -> DirectLaunch.Error
        needsRecovery || uncleanStop -> DirectLaunch.Recovery
        else -> DirectLaunch.Boot
    }

internal fun directRamSeen(requestedMib: Int, seenMib: Int): Boolean = seenMib >= requestedMib * 9 / 10

internal fun directSystemState(cleanStop: Boolean, ext4Clean: Boolean): String =
    when {
        cleanStop && ext4Clean -> "propre"
        !cleanStop && !ext4Clean -> "arrêt non propre · journal ext4 à rejouer"
        !cleanStop -> "arrêt non propre"
        else -> "journal ext4 à rejouer"
    }
