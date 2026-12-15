package dev.omalauncher.linux

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DebupInstallTest {
    private val root = File("..").canonicalFile
    private val bootstrap = File(root, "app/src/main/kotlin/dev/omalauncher/linux/Bootstrap.kt").readText()
    private val installDebup = bootstrap.substringAfter("private fun installDebup()").substringBefore("private fun installCliamp()")

    @Test
    fun debupIsDownloadedToWhereTheGuestSeesTmp() {
        assertTrue("the .deb is downloaded through the guest /tmp bind", "proot.hostFile(\"/tmp/" in installDebup)
        assertTrue("the .deb is not written into the shadowed rootfs/tmp", "File(proot.rootfs, \"tmp/" !in installDebup)
        assertTrue("apt installs the file from the guest /tmp", "apt-get install -y /tmp/" in installDebup)
    }

    @Test
    fun debupChecksumIsVerifiedBeforeInstalling() {
        val sha = Regex("""private const val DEBUP_SHA256 = "([0-9a-f]{64})"""").find(bootstrap)
        assertTrue("DEBUP_SHA256 is a pinned SHA-256", sha != null)
        val check = installDebup.indexOf("digest.digest().hex() != DEBUP_SHA256")
        val install = installDebup.indexOf("apt-get install")
        assertTrue("the checksum is verified before apt runs", check >= 0 && install > check)
    }

    @Test
    fun debupFileNameAndUrlShareThePinnedVersion() {
        val url = bootstrap.lineSequence().first { it.contains("val DEBUP_URL") }
        val deb = bootstrap.lineSequence().first { it.contains("val DEBUP_DEB") }
        assertTrue(url.contains("releases/download/v") && url.contains("DEBUP_VERSION"))
        assertTrue(deb.startsWith("private const val DEBUP_DEB") && deb.contains("debup_") && deb.contains("DEBUP_VERSION") && deb.endsWith("_all.deb\""))
    }

    @Test
    fun setupResumesAtTheFailedStepWithoutRedoingDoneOnes() {
        val setup = bootstrap.substringAfter("private suspend fun setup()").substringBefore("private suspend fun update()")
        assertTrue("done steps are skipped", "if (step.done()) continue" in setup)
        assertTrue("a step is marked only after it ran", setup.indexOf("step.attempt()") in 0 until setup.indexOf("journal.mark(step.id)"))
        assertTrue("the Debian steps have their own journal", "\"rootfs-steps-debian.json\"" in bootstrap)
        assertTrue("the debup step has its current id", "Step(\"deb-debup-2\"" in bootstrap)
    }
}
