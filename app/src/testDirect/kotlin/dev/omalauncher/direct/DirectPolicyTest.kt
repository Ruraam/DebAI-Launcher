package dev.omalauncher.direct

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectPolicyTest {
    @Test
    fun defaultsAreTheQualifiedOnes() {
        assertEquals(4096, directMemoryChoice(null))
        assertEquals(4, directCpuChoice(null))
        assertEquals(listOf(2048, 4096), DIRECT_MEMORY_CHOICES)
        assertEquals(listOf(1, 2, 4), DIRECT_CPU_CHOICES)
        assertTrue(DIRECT_SECCOMP)
        assertEquals("K3-4", DIRECT_KERNEL_LABEL)
    }

    @Test
    fun savedChoicesOutsideTheMinimalPanelFallBackToDefaults() {
        assertEquals(2048, directMemoryChoice(2048))
        assertEquals(4096, directMemoryChoice(256))
        assertEquals(4096, directMemoryChoice(1024))
        assertEquals(2, directCpuChoice(2))
        assertEquals(4, directCpuChoice(8))
        assertEquals(4, directCpuChoice(0))
    }

    @Test
    fun anUncleanStopGoesToRecoveryInsteadOfBooting() {
        assertEquals(DirectLaunch.Boot, directLaunch(diskExists = true, diskValid = true, needsRecovery = false, uncleanStop = false))
        assertEquals(DirectLaunch.Recovery, directLaunch(diskExists = true, diskValid = true, needsRecovery = false, uncleanStop = true))
        assertEquals(DirectLaunch.Recovery, directLaunch(diskExists = true, diskValid = true, needsRecovery = true, uncleanStop = false))
        assertEquals(DirectLaunch.Recovery, directLaunch(diskExists = true, diskValid = true, needsRecovery = true, uncleanStop = true))
    }

    @Test
    fun aMissingDiskIsProvisionedAndACorruptOneIsAnError() {
        assertEquals(DirectLaunch.Provision, directLaunch(diskExists = false, diskValid = false, needsRecovery = false, uncleanStop = false))
        assertEquals(DirectLaunch.Error, directLaunch(diskExists = true, diskValid = false, needsRecovery = false, uncleanStop = false))
    }

    @Test
    fun theGuestMayReportALittleLessRamThanAsked() {
        assertTrue(directRamSeen(4096, 3800))
        assertTrue(directRamSeen(2048, 1900))
        assertFalse(directRamSeen(4096, 2048))
        assertFalse(directRamSeen(2048, 1024))
    }

    @Test
    fun aDegradedGuestIsRefusedInsteadOfPresentedAsSuccess() {
        val good =
            parseDirectEffective(
                "DIRECT_CPUS 4\nDIRECT_RAM_MIB 3900\nDIRECT_MODE Userspace mode: SECCOMP\nDIRECT_UNAME Linux 7.2.0 arm64\n",
            )
        assertEquals(null, directEffectiveProblem(good, 4096, 4))
        assertTrue(directEffectiveProblem(good.copy(mode = "Userspace mode: PTRACE"), 4096, 4)!!.contains("PTRACE"))
        assertTrue(directEffectiveProblem(good.copy(cpus = 1), 4096, 4)!!.contains("vCPU"))
        assertTrue(directEffectiveProblem(good.copy(ramMib = 2048), 4096, 4)!!.contains("MiB"))
        assertTrue(directEffectiveProblem(good.copy(ramMib = null), 4096, 4) != null)
    }

    @Test
    fun theStateLineSeparatesTheTwoUncleanCauses() {
        assertEquals("propre", directSystemState(cleanStop = true, ext4Clean = true))
        assertEquals("arrêt non propre", directSystemState(cleanStop = false, ext4Clean = true))
        assertEquals("journal ext4 à rejouer", directSystemState(cleanStop = true, ext4Clean = false))
        assertTrue(directSystemState(cleanStop = false, ext4Clean = false).contains("journal ext4"))
    }
}
