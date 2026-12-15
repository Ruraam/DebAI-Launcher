package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AptTest {
    private val status =
        """
        Package: bash
        Status: install ok installed
        Version: 5.2.37-2+b10
        Description: GNU Bourne Again SHell
         interactive shell

        Package: old-theme
        Status: deinstall ok config-files
        Version: 1.0-1
        Description: A removed theme

        Package: firefox-esr
        Status: install ok installed
        Version: 153.9.0esr-1~deb13u1
        Description: Mozilla Firefox web browser - Extended Support Release (ESR)
        """.trimIndent() + "\n"

    @Test fun readsInstalledPackagesFromDpkgStatus() {
        val packages = Apt.parseDpkgStatus(status)
        assertEquals(listOf("bash", "firefox-esr"), packages.map { it.name })
        assertEquals("5.2.37-2+b10", packages[0].version)
        assertEquals("GNU Bourne Again SHell", packages[0].description)
        assertEquals(setOf("bash", "firefox-esr"), Apt.installedNames(status))
    }

    @Test fun duplicateStatusStanzasListOnceWithTheLastVersion() {
        val dup =
            """
            Package: bash
            Status: install ok installed
            Version: 5.2.0-1
            Description: old

            Package: bash
            Status: install ok installed
            Version: 5.2.37-2+b10
            Description: GNU Bourne Again SHell
            """.trimIndent() + "\n"
        val packages = Apt.parseDpkgStatus(dup)
        assertEquals(listOf("bash"), packages.map { it.name })
        assertEquals("5.2.37-2+b10", packages[0].version)
    }

    @Test fun searchRanksExactAndPrefixNamesFirst() {
        val out =
            """
            activity-aware-firefox - wrapper to make Firefox aware of activities
            bleachbit - delete unnecessary files from the system
            firefox-trunk - Firefox trunk builds
            firefox-esr - Mozilla Firefox web browser - Extended Support Release (ESR)
            firefox - Transitional package for firefox-esr
            """.trimIndent()
        val ranked = Apt.rankSearch(Apt.parseSearch(out, setOf("firefox-esr")), "firefox")
        assertEquals(listOf("firefox", "firefox-esr", "firefox-trunk"), ranked.take(3).map { it.name })
        assertEquals("activity-aware-firefox", ranked[3].name)
        assertEquals("bleachbit", ranked[4].name)
        assertEquals(true, ranked[1].installed)
        assertEquals(false, ranked[0].installed)
        assertEquals("Mozilla Firefox web browser - Extended Support Release (ESR)", ranked[1].description)
    }

    @Test fun protectedCoversEssentialProtectedCriticalAndCoreExceptOptional() {
        val status =
            """
            Package: perl-base
            Essential: yes

            Package: custom-thing
            Protected: yes

            Package: htop
            Status: install ok installed
            """.trimIndent() + "\n"
        val prot = Apt.protectedFromStatus(status, setOf("htop", "btop"))
        assertTrue("perl-base" in prot)
        assertTrue("custom-thing" in prot)
        assertTrue("htop" in prot)
        assertTrue("apt" in prot)
        assertTrue("bash" in prot)
        assertFalse("btop" in prot)
    }

    @Test fun removalSetReadsTheSimulatedRemovalList() {
        val simulation =
            """
            The following packages will be REMOVED:
              bash debup uraam
            WARNING: The following essential packages will be removed.
            This should NOT be done unless you know exactly what you are doing!
              bash
            0 upgraded, 0 newly installed, 3 to remove and 0 not upgraded.
            """.trimIndent() + "\n"
        assertEquals(setOf("bash", "debup", "uraam"), Apt.removalSet(simulation))
        assertEquals(emptySet<String>(), Apt.removalSet("Reading package lists...\nDone\n"))
    }

    @Test fun readsCandidateVersionsFromPolicy() {
        val out =
            """
            firefox-esr:
              Installed: 153.9.0esr-1~deb13u1
              Candidate: 153.9.0esr-1~deb13u1

            bash:
              Installed: (none)
              Candidate: 5.2.37-2+b10
            """.trimIndent()
        assertEquals(
            mapOf("firefox-esr" to "153.9.0esr-1~deb13u1", "bash" to "5.2.37-2+b10"),
            Apt.parsePolicy(out),
        )
    }
}
