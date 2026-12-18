package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AptTest {
    @Test
    fun localSourcesMatchDebupRepositoryNames() {
        assertEquals(mapOf("x" to "org/app"), Apt.parseLocalSources("# header\nx|https://github.com/org/app.git/\n"))
        assertEquals(emptyMap<String, String>(), Apt.parseLocalSources(""))
        assertEquals(null, Apt.parseLocalSources("unknown format"))
    }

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

    @Test fun searchRanksDescriptionMatchesBeforeUnrelatedNames() {
        val out =
            """
            zzz-unrelated - nothing relevant here
            mid-tool - a wonderful firefox helper
            firefox-esr - browser
            """.trimIndent()
        val ranked = Apt.rankSearch(Apt.parseSearch(out, emptySet()), "firefox")
        assertEquals(listOf("firefox-esr", "mid-tool", "zzz-unrelated"), ranked.map { it.name })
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

    @Test fun readsUpgradableAptPackages() {
        val out =
            """
            Listing...
            curl/stable 8.5.0-2+deb13u2 arm64 [upgradable from: 8.5.0-2]
            git/stable 1:2.47.3-0+deb13u3 arm64 [upgradable from: 1:2.47.3-0+deb13u2]
            """.trimIndent() + "\n"
        assertEquals(
            listOf(
                LinuxUpdate("curl", "8.5.0-2", "8.5.0-2+deb13u2", null),
                LinuxUpdate("git", "1:2.47.3-0+deb13u2", "1:2.47.3-0+deb13u3", null),
            ),
            Apt.parseUpgradable(out),
        )
        assertEquals(emptyList<LinuxUpdate>(), Apt.parseUpgradable("Listing...\n"))
    }

    @Test fun readsOutdatedDebupPackagesFromDryUpgrade() {
        val out =
            "\u001B[0;34m=::= \u001B[1mUpgrading APT packages...\u001B[0m\n" +
                "Package information\n" +
                "debup =\u001B[0;36m4.2.2\u001B[0m= =\u001B[0;90m(Ruraam/debup)\u001B[0m=\n" +
                "Latest version: 4.2.2\n" +
                "Already up to date.\n" +
                "Package information\n" +
                "termscp =\u001B[0;36m1.2.3-1\u001B[0m= =\u001B[0;90m(veeso/termscp)\u001B[0m=\n" +
                "Latest version: 1.2.4\n" +
                "Update available.\n"
        assertEquals(
            listOf(LinuxUpdate("termscp", "1.2.3-1", "1.2.4", "veeso/termscp")),
            Apt.parseDebupDryUpgrade(out),
        )
    }

    @Test fun policyPrefersRepositoryVersionOverInstalledStatusVersion() {
        val out =
            """
            fastfetch:
              Installed: 2.72.0
              Candidate: 2.72.0
              Version table:
             *** 2.72.0 100
                    100 /var/lib/dpkg/status
                 2.40.4+dfsg-1 500
                    500 https://deb.debian.org/debian trixie/main arm64 Packages
            """.trimIndent()
        assertEquals(mapOf("fastfetch" to "2.40.4+dfsg-1"), Apt.parsePolicy(out))
    }

    @Test fun readsQuotaAndHistoryTextFallbacks() {
        assertEquals(4999 to 5000, Apt.parseQuotaText(" Remaining GitHub quota         : 4999/5000"))
        assertEquals(null, Apt.parseQuotaText("no numbers here"))
        val entries =
            Apt.parseHistoryText(
                "#4 2026-12-15T11:00:00Z update termscp 1.2.3-1 -> 1.2.4-1 [ok]\n" +
                    "#5 2026-12-15T12:00:00Z remove extras 1.0 -> - [FAILED]",
            )
        assertEquals(2, entries.size)
        assertEquals("termscp", entries[0].packageName)
        assertEquals("1.2.4-1", entries[0].newVersion)
        assertTrue(entries[0].success)
        assertTrue(!entries[1].success)
        assertEquals(null, entries[1].newVersion)
    }

    @Test fun installedSourceNamesTheRealOrigin() {
        assertEquals(null, Apt.installedSourceOf(null, null))
        assertEquals("APT", Apt.installedSourceOf("1.0", null))
        assertEquals("Debup · fastfetch-cli/fastfetch", Apt.installedSourceOf("2.72.0", "fastfetch-cli/fastfetch"))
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

    @Test fun readsTrackedDebupPackagesFromCleanAndDecoratedListOutput() {
        val clean =
            "debup                    Ruraam/debup                        active\n" +
                "termscp                  veeso/termscp                       active\n"
        val decorated =
            "=\u001B[0;36mdebup =\u001B[0m =Ruraam/debup =\u001B[0;32mactive=\u001B[0m\n" +
                "=\u001B[0;36mtermscp =\u001B[0m =veeso/termscp =\u001B[0;32mactive=\u001B[0m\n"
        val expected = mapOf("debup" to "Ruraam/debup", "termscp" to "veeso/termscp")
        assertEquals(expected, Apt.parseDebupList(clean))
        assertEquals(expected, Apt.parseDebupList(decorated))
    }

    @Test fun readsCleanDryUpgradeWithOutdatedPackage() {
        val out =
            "debup \u001B[0;36m4.2.2\u001B[0m (\u001B[0;90mRuraam/debup\u001B[0m)\n" +
                "Latest version: 4.2.2\n" +
                "Already up to date.\n" +
                "termscp \u001B[0;36m1.2.3-1\u001B[0m (\u001B[0;90mveeso/termscp\u001B[0m)\n" +
                "Latest version: \u001B[0;32m1.2.4\u001B[0m\n"
        assertEquals(2, Apt.debupBlocks(out))
        assertEquals(
            listOf(LinuxUpdate("termscp", "1.2.3-1", "1.2.4", "veeso/termscp")),
            Apt.parseDebupDryUpgrade(out),
        )
    }

    @Test fun readsCuratedAndStarredSearchCandidatesFromCleanOutput() {
        val fastfetch =
            " [1] fastfetch (APT)\n" +
                "     neofetch-like tool for fetching system information\n" +
                " \u001B[1;33m[3]\u001B[0m \u001B[1mfastfetch-cli/fastfetch            \u001B[0m \u001B[0;36m(curated)\u001B[0m\n" +
                "     \u001B[0;90mCurated package: fastfetch\u001B[0m\n" +
                "     \u001B[0;36mRelease 2.72.0 — fastfetch-linux-aarch64-polyfilled.deb\u001B[0m\n"
        assertEquals(
            listOf(Package("fastfetch", "2.72.0", "", "fastfetch-cli/fastfetch", false, "fastfetch-cli/fastfetch")),
            Apt.parseDebupSearch(fastfetch),
        )
        val ulpm =
            " \u001B[1;33m[1]\u001B[0m \u001B[1mRuraam/ulpm                        \u001B[0m \u001B[1;33m★ 2     \u001B[0m\n" +
                "     \u001B[0;90mLightweight, rootless, zero-daemon, sandboxed applications/read-only O\u001B[0m\n" +
                "     \u001B[0;36mRelease v6.0.0 — ulpm_6.0.0-1_all.deb\u001B[0m\n"
        assertEquals(
            listOf(Package("ulpm", "6.0.0", "Lightweight, rootless, zero-daemon, sandboxed applications/read-only O", "Ruraam/ulpm", false, "Ruraam/ulpm")),
            Apt.parseDebupSearch(ulpm),
        )
    }

    @Test fun readsDecoratedSearchCandidatesFromLegacyOutput() {
        val fastfetch =
            " =\u001B[1;33m[3]=\u001B[0m =\u001B[1mfastfetch-cli/fastfetch =\u001B[0m =\u001B[0;36m(curated)=\u001B[0m\n" +
                "     =\u001B[0;90mCurated package: fastfetch=\u001B[0m\n" +
                "     =\u001B[0;36mRelease 2.72.0 — fastfetch-linux-aarch64-polyfilled.deb=\u001B[0m\n"
        assertEquals(
            listOf(Package("fastfetch", "2.72.0", "", "fastfetch-cli/fastfetch", false, "fastfetch-cli/fastfetch")),
            Apt.parseDebupSearch(fastfetch),
        )
        val ulpm =
            " =\u001B[1;33m[1]=\u001B[0m =\u001B[1mRuraam/ulpm =\u001B[0m =\u001B[1;33m★ 2 =\u001B[0m\n" +
                "     =\u001B[0;36mRelease v6.0.0 — ulpm_6.0.0-1_all.deb=\u001B[0m\n"
        assertEquals(
            listOf(Package("ulpm", "6.0.0", "", "Ruraam/ulpm", false, "Ruraam/ulpm")),
            Apt.parseDebupSearch(ulpm),
        )
    }
}
