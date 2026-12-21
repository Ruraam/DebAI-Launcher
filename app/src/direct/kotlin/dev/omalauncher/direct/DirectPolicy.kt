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

internal data class DirectEffective(
    val cpus: Int? = null,
    val ramMib: Int? = null,
    val mode: String? = null,
    val uname: String? = null,
)

internal fun parseDirectEffective(stdout: String): DirectEffective =
    DirectEffective(
        cpus = Regex("DIRECT_CPUS (\\d+)").find(stdout)?.groupValues?.get(1)?.toIntOrNull(),
        ramMib = Regex("DIRECT_RAM_MIB (\\d+)").find(stdout)?.groupValues?.get(1)?.toIntOrNull(),
        mode = Regex("DIRECT_MODE (.*)").find(stdout)?.groupValues?.get(1)?.trim(),
        uname = Regex("DIRECT_UNAME (.*)").find(stdout)?.groupValues?.get(1)?.trim(),
    )

/** The reason to refuse a boot, or null when the guest really got the requested SMP, RAM and SECCOMP. */
internal fun directEffectiveProblem(
    effective: DirectEffective,
    requestedMemoryMib: Int,
    requestedCpus: Int,
): String? =
    when {
        effective.cpus != requestedCpus -> "Effective vCPU ${effective.cpus}, asked for $requestedCpus"
        effective.ramMib == null || !directRamSeen(requestedMemoryMib, effective.ramMib) ->
            "Guest sees ${effective.ramMib} MiB, asked for $requestedMemoryMib MiB"
        effective.mode != "Userspace mode: SECCOMP" -> "Effective userspace mode '${effective.mode}', not SECCOMP"
        else -> null
    }

internal fun directSystemState(cleanStop: Boolean, ext4Clean: Boolean): String =
    when {
        cleanStop && ext4Clean -> "propre"
        !cleanStop && !ext4Clean -> "arrêt non propre · journal ext4 à rejouer"
        !cleanStop -> "arrêt non propre"
        else -> "journal ext4 à rejouer"
    }
