package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstalledPackagesTest {
    private fun installedFixture(): List<Package> {
        val aptPackages =
            (1..100).map { i ->
                Package(
                    name = "aptpkg$i",
                    version = "1.0",
                    description = "apt package $i",
                    repo = "APT",
                    installed = true,
                    installedVersion = "1.0",
                    installedSource = "APT",
                )
            }
        val debupPackages =
            listOf("uraam", "bottom-arm64", "termscp", "ulpm", "fastfetch", "hyperfine-musl", "debup").map { name ->
                Package(
                    name = name,
                    version = "2.0",
                    description = "tracked $name",
                    repo = "Debup",
                    installed = true,
                    debupRepo = "owner/$name",
                    installedVersion = "2.0",
                    installedSource = "owner/$name",
                )
            }
        return aptPackages + debupPackages
    }

    @Test fun centerInstalledTabSequenceToutAptDebupTout() {
        val installed = installedFixture()
        assertEquals(107, filterByProvenance(installed, SourceProvenance.All).size)
        assertEquals(100, filterByProvenance(installed, SourceProvenance.Apt).size)
        val debupOnly = filterByProvenance(installed, SourceProvenance.Debup)
        assertEquals(7, debupOnly.size)
        assertEquals(107, filterByProvenance(installed, SourceProvenance.All).size)
        assertTrue(debupOnly.all { it.debupRepo != null })
        assertTrue(debupOnly.all { it.installed })
        assertEquals(
            setOf("uraam", "bottom-arm64", "termscp", "ulpm", "fastfetch", "hyperfine-musl", "debup"),
            debupOnly.map { it.name }.toSet(),
        )
        assertTrue(filterByProvenance(installed, SourceProvenance.Apt).all { it.debupRepo == null })
    }

    @Test fun installedDestinationNeverBrowsesTheCatalog() {
        assertFalse(shouldBrowseCatalog(installedOnly = true, query = "", tabIsDebup = true))
        assertFalse(shouldBrowseCatalog(installedOnly = true, query = "", tabIsDebup = false))
        assertFalse(shouldBrowseCatalog(installedOnly = true, query = "fast", tabIsDebup = true))
        assertTrue(shouldBrowseCatalog(installedOnly = false, query = "", tabIsDebup = true))
        assertFalse(shouldBrowseCatalog(installedOnly = false, query = "fast", tabIsDebup = true))
        assertFalse(shouldBrowseCatalog(installedOnly = false, query = "", tabIsDebup = false))
    }

    @Test fun localSearchFiltersInstalledPackagesOnly() {
        val installed = installedFixture()
        val fast = installed.filter { matchesInstalledQuery(it, "fast") }
        assertEquals(listOf("fastfetch"), fast.map { it.name })
        val debupTab = filterByProvenance(fast, SourceProvenance.Debup)
        assertEquals(listOf("fastfetch"), debupTab.map { it.name })
        val aptTab = filterByProvenance(fast, SourceProvenance.Apt)
        assertEquals(0, aptTab.size)
        assertTrue(installed.all { matchesInstalledQuery(it, "") })
        assertTrue(matchesInstalledQuery(installed.first { it.name == "termscp" }, "OWNER/TERM"))
        assertFalse(matchesInstalledQuery(installed.first(), "no-such-package"))
    }

    @Test fun debupProvenanceComesFromTrackingNotTheRepoLabel() {
        val trackedButAptLabel =
            Package(
                name = "fastfetch",
                version = "2.72.0",
                description = "",
                repo = "APT",
                installed = true,
                debupRepo = "fastfetch-cli/fastfetch",
                installedVersion = "2.72.0",
                installedSource = "fastfetch-cli/fastfetch",
            )
        val list = listOf(trackedButAptLabel)
        assertEquals(1, filterByProvenance(list, SourceProvenance.Debup).size)
        assertEquals(0, filterByProvenance(list, SourceProvenance.Apt).size)
    }
}
