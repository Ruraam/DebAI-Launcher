package dev.omalauncher.ui.settings

import dev.omalauncher.linux.umlDiagnostics
import dev.omalauncher.linux.validateUmlDisk
import dev.omalauncher.linux.ext4Usage
import dev.omalauncher.linux.UmlDisk
import dev.omalauncher.linux.UmlNetConfig
import dev.omalauncher.linux.probeSupervisorDisk
import dev.omalauncher.linux.umlGuestInitScript
import dev.omalauncher.linux.umlNetConfigScript
import dev.omalauncher.linux.umlOnlineScript
import dev.omalauncher.linux.UmlManifest
import dev.omalauncher.linux.verifyUmlManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

class UmlDiskTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun signedManifestRejectsChanges() {
        val bytes = "uml1-arm64-trixie 1 249887740 4225de8d2351bb69a1f1dc51c007bee0d19a3b4bf6b41a7244cdbe185ee39c4b 1073741824 3fc867da06fad98a50c7ff9d9a4cb10f6d1a591488b63e65e55c1a88350c23ed\n".toByteArray()
        val signature = Base64.getDecoder().decode("MEUCIBtKK/gZ2Coo2xzJAEUknWiYnp30K4haoWRs3bQRQD4wAiEAsmNxUKqpfEi932E8R/kcDJJxXk8+mPGVncyFrVivXeI=")
        assertEquals(1, verifyUmlManifest(bytes, signature).version)
        bytes[20] = (bytes[20].toInt() xor 1).toByte()
        assertTrue(runCatching { verifyUmlManifest(bytes, signature) }.isFailure)
    }

    @Test
    fun partialOrReplacedDiskNeverBecomesActive() {
        val disk = UmlDisk(folder.root) { _, _, _ -> }
        val bytes = image()
        assertTrue(runCatching { disk.install(bytes.copyOf(3000).inputStream()) }.isFailure)
        assertFalse(disk.target.exists())
        val bad = UmlManifest(1, 1, "", 4096, "bad")
        assertTrue(runCatching { disk.install(bytes.inputStream(), bad) }.isFailure)
        assertFalse(disk.target.exists())
        disk.install(bytes.inputStream())
        assertTrue(runCatching { disk.install(bytes.inputStream()) }.isFailure)
        assertTrue(disk.target.readBytes().contentEquals(bytes))
    }

    private fun image() = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(1028, 4).putShort(1080, 0xef53.toShort()).putInt(1120, 64).array()

    private fun reopen() = UmlDisk(folder.root) { _, _, _ -> }

    @Test
    fun usageCountsFreeAndReservedBlocks() {
        val file = folder.newFile("usage.ext4").apply {
            writeBytes(
                ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(1028, 4).putInt(1032, 1).putInt(1036, 2).putShort(1080, 0xef53.toShort()).putInt(1120, 64).array(),
            )
        }
        val usage = ext4Usage(file)
        assertEquals(4096L, usage.size)
        assertEquals(2048L, usage.used)
        assertEquals(1024L, usage.available)
    }

    @Test
    fun upgradesKeepLegacyGuestAndNeverRemoveImportResidue() {
        val legacy = folder.newFile("debian13.ext4").apply { writeBytes(image()) }
        val residue = folder.newFile("debian13.install").apply { writeText("interrupted import") }
        val version = folder.newFile("debian13.version").apply { writeText("1") }
        repeat(3) {
            legacy.appendText("guest data $it")
            val before = legacy.readBytes()
            val disk = reopen()
            assertEquals(legacy, disk.target)
            assertTrue(runCatching { disk.install(image().inputStream()) }.isFailure)
            assertTrue(before.contentEquals(disk.target.readBytes()))
            assertEquals("1", version.readText())
            assertEquals("interrupted import", residue.readText())
        }
    }

    @Test
    fun interruptedExtractionRetriesWithoutExposingPartialDiskOrStaleVersion() {
        val residue = folder.newFile("debian13.install").apply { writeText("legacy") }
        folder.newFile("debian13.version").writeText("1")
        val disk = UmlDisk(folder.root) { _, _, _ -> error("interrupted") }
        assertTrue(runCatching { disk.install(image().inputStream()) }.isFailure)
        assertFalse(disk.target.exists())
        assertFalse(disk.version.exists())
        reopen().install(image().inputStream())
        repeat(3) {
            val current = reopen()
            assertEquals("ext4", current.version.readText())
            assertTrue(image().contentEquals(current.target.readBytes()))
            assertTrue(runCatching { current.install(image().inputStream()) }.isFailure)
            assertEquals("legacy", residue.readText())
        }
    }

    @Test
    fun competingInstallAndDiskAppearingDuringExtractionAreRefused() {
        val current = reopen()
        current.exclusive {
            assertTrue(runCatching { reopen().install(image().inputStream()) }.isFailure)
        }
        val race = UmlDisk(folder.root) { _, _, _ ->
            current.target.parentFile!!.mkdirs()
            current.target.writeText("live guest")
        }
        assertTrue(runCatching { race.install(image().inputStream()) }.isFailure)
        assertEquals("live guest", current.target.readText())
        assertFalse(current.version.exists())
    }

    @Test
    fun completeArchiveSurvivesPublicationFailureAndResumesOffline() {
        val raw = image()
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(out).use { it.write(raw) }
        val gzip = out.toByteArray()
        fun hash(bytes: ByteArray) = java.security.MessageDigest.getInstance("SHA-256")
            .digest(bytes).joinToString("") { "%02x".format(it) }
        val manifest = UmlManifest(1, gzip.size.toLong(), hash(gzip), raw.size.toLong(), hash(raw))
        val part = folder.newFile("${manifest.hash}.part").apply { writeBytes(gzip) }
        val disk = UmlDisk(folder.root, { event ->
            if ("ATOMIC_MOVE" in event) throw java.nio.file.AccessDeniedException("publish")
        }) { _, _, _ -> }
        assertTrue(runCatching { disk.download(manifest) }.exceptionOrNull() is java.nio.file.AccessDeniedException)
        assertTrue(part.exists())
        assertFalse(disk.target.exists())
        assertFalse(disk.version.exists())
        assertEquals(manifest.rawHash, reopen().download(manifest))
        assertEquals("1", reopen().version.readText())
        assertTrue(raw.contentEquals(reopen().target.readBytes()))
        assertFalse(part.exists())
    }

    @Test
    fun diagnosticsAreOptInAndDoNotInstallPackages() {
        val checks = umlDiagnostics(true)
        assertFalse("UML_DIAGNOSTICS_BEGIN" in probeCommands(true))
        assertFalse("UML_DIAGNOSTICS_BEGIN" in probeCommands(false, checks))
        val commands = probeCommands(true, checks)
        assertTrue(commands.indexOf("UML_DIAGNOSTICS_END") in 1 until commands.indexOf("remount,ro"))
        assertTrue("apt-get -s --no-download install" in commands)
        assertTrue("sha256sum -c" in commands)
        assertFalse("apt-get update" in commands)
        assertFalse("/dev/ubdb" in umlDiagnostics(false))
    }

    @Test
    fun networkChecksAreOptInAndOnlineChecksInstallForReal() {
        val net = umlNetConfigScript(UmlNetConfig("192.0.2.1", "2001:db8::1"))
        val online = umlOnlineScript(true)
        assertFalse("UML_NET_BEGIN" in probeCommands(true, umlDiagnostics(true)))
        assertTrue("UML_NET_V4_CONFIG_OK" in net)
        assertTrue("UML_NET_V4_CONFIG_IP_OK" in net)
        assertTrue("UML_NET_V4_CONFIG_PERL_OK" in net)
        assertTrue("command -v ip" in net)
        assertTrue(net.split("pack_sockaddr_in").size - 1 >= 5)
        assertFalse("addr_req(\"vec0\", sockaddr_in(" in net)
        assertTrue("0x890b" in net)
        assertTrue("nameserver 192.0.2.1" in net)
        assertTrue("nameserver 2001:db8::1" in net)
        assertTrue("UML_IPV6_ADDR_OK" in net)
        assertTrue("UML_HTTPS6_OK" in net)
        assertFalse("UML_DNS_VIA_PASST" in net)
        assertTrue("UML_DNS_DIRECT_OK" in net)
        assertTrue("pack_sockaddr_in6(443," in net)
        assertFalse("pack_sockaddr_in6(Socket::inet_pton" in net)
        assertTrue("ip -6 route add default via fe80::1 dev vec0" in net)
        assertTrue("UML_GUEST_INIT_OK" in probeCommands(true))
        assertTrue("UML_STAGE_INIT_OK" in umlGuestInitScript("UML_STAGE_INIT_OK"))
        assertTrue("UML_IPV4_DIRECT_TCP_OK" in net)
        assertTrue("UML_IPV6_DIRECT_TCP_OK" in net)
        assertTrue("UML_IPV6_DAD_OK" in net)
        assertTrue("UML_IPV6_DAD_FAILED" in net)
        assertTrue("UML_IPV6_DAD_TIMEOUT" in net)
        assertTrue("UML_IPV6_ADDR_NODAD_OK" in net)
        assertTrue("(flags & 8)" in net)
        assertTrue("(flags & 64)" in net)
        assertTrue("ip -6 addr show dev vec0" in net)
        assertTrue("ip -6 route get 2606:4700:4700::1111" in net)
        assertTrue("Socket::inet_pton(AF_INET6, \"2606:4700:4700::1111\")" in net)
        assertFalse("pack_sockaddr_in6(\"2606" in net)
        val deb = byteArrayOf(1, 2, 3, 4, 5)
        val supervisorBlock = probeSupervisorDisk(folder.root, deb)
        assertEquals(512L, supervisorBlock.length())
        assertTrue(supervisorBlock.readBytes().copyOf(5).contentEquals(deb))
        assertTrue("stty -echo" in probeCommands(true))
        assertTrue("Error-Mode=any update" in online)
        assertTrue("UML_APT_UPDATE_SKIPPED" in online)
        assertTrue("UML_NET_READY_OK" in online)
        assertTrue("UML_IPROUTE2_OK" in online)
        assertTrue("UML_DEBUP_PERSISTED_OK" in online)
        assertTrue("UML_DEBUP_NETWORK_SKIPPED" in online)
        assertTrue("apt-get install -y iproute2 hello" in online)
        assertTrue("dbp --json search hello" in online)
        assertTrue("UML_DEBUP_ONLINE_SEARCH_OK" in online)
        assertTrue("UML_DEBUP_NO_MEDIA" in umlOnlineScript(false))
        assertTrue("UML_DEBUP_NETWORK_SKIPPED" in umlOnlineScript(false))
        val noDns = umlNetConfigScript(UmlNetConfig(null, null))
        assertFalse("nameserver" in noDns)
        assertTrue("UML_DNS6_NO_SERVER" in noDns)
    }

    @Test
    fun promptPrefixedMarkersMatchButEchoedCommandsDoNot() {
        assertTrue(markerEmitted(listOf("# UML_STAGE_INIT_OK"), "UML_STAGE_INIT_OK"))
        assertTrue(markerEmitted(listOf("UML_STAGE_INIT_OK"), "UML_STAGE_INIT_OK"))
        assertTrue(markerEmitted(listOf("# UML_STAGE_INIT_FAILED"), "UML_STAGE_INIT_FAILED"))
        assertFalse(markerEmitted(listOf("# UML_STAGE_INIT_FAILED"), "UML_STAGE_INIT_OK"))
        val echoed = "mount -t proc proc /proc && echo UML_STAGE_INIT_OK || echo UML_STAGE_INIT_FAILED"
        assertFalse(markerEmitted(listOf(echoed), "UML_STAGE_INIT_OK"))
        assertFalse(markerEmitted(listOf(echoed), "UML_STAGE_INIT_FAILED"))
        assertFalse(markerEmitted(listOf("some other output"), "UML_STAGE_INIT_OK"))
        val init = umlGuestInitScript("UML_STAGE_INIT_OK")
        assertTrue(init.indexOf("/usr/lib/debai/uml-init") in 1 until init.indexOf("UML_STAGE_INIT_OK"))
        assertTrue("debai-uml-init" in init)
        assertTrue("/dev/ubdd" in init)
        assertTrue("uml-check-dev" in umlDiagnostics(false))
        assertFalse("mount -t devpts" in umlDiagnostics(false))
        assertFalse("debai-uml-init" in probeCommands(false))
        assertTrue(init.trimEnd().endsWith("fi"))
    }

    @Test
    fun supervisorLaunchLineExecutesTheSupervisorWithTheDeviceAsArgument() {
        val line = supervisorLaunchLine("/dev/ttyS0")
        assertTrue(line.startsWith("/usr/lib/debai/uml-supervisor.pl /dev/ttyS0 "))
        assertTrue(line.contains("& echo $! > /tmp/sup.pid"))
        assertTrue(line.contains("kill -0 $(cat /tmp/sup.pid)"))
        assertTrue(line.contains("UML_STAGE_SUPERVISOR_STARTED"))
        assertTrue(line.contains("cat /tmp/supervisor.err"))
        assertFalse(line.startsWith("/dev/ttyS0 &"))
    }

    @Test
    fun onlyDebianRunsThePersistenceCheck() {
        assertTrue("UML_PERSIST_OK" in probeCommands(true))
        assertFalse("UML_PERSIST_OK" in probeCommands(false))
        assertTrue(probeCommands(false).endsWith("poweroff -f\n"))
    }

    @Test
    fun ext4RequiresValidStateAndNoJournalReplay() {
        val file = folder.newFile()
        val disk = ByteBuffer.allocate(2048).order(ByteOrder.LITTLE_ENDIAN)
        disk.putInt(1024 + 4, 2)
        disk.putShort(1024 + 56, 0xef53.toShort())
        for (state in 0..3) {
            for (flags in listOf(0x40, 0x44)) {
                disk.putShort(1024 + 58, state.toShort())
                disk.putInt(1024 + 96, flags)
                file.writeBytes(disk.array())
                assertEquals(state == 1 && flags == 0x40, validateUmlDisk(file).clean)
            }
        }
    }
}
