package dev.omalauncher.ui.settings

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
        val bytes = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(1028, 4).putShort(1080, 0xef53.toShort()).putInt(1120, 64).array()
        assertTrue(runCatching { disk.install(bytes.copyOf(3000).inputStream()) }.isFailure)
        assertFalse(disk.target.exists())
        val bad = UmlManifest(1, 1, "", 4096, "bad")
        assertTrue(runCatching { disk.install(bytes.inputStream(), bad) }.isFailure)
        assertFalse(disk.target.exists())
        disk.install(bytes.inputStream())
        assertTrue(runCatching { disk.install(bytes.inputStream()) }.isFailure)
        assertTrue(disk.target.readBytes().contentEquals(bytes))
    }

    @Test
    fun onlyDebianRunsThePersistenceCheck() {
        assertTrue("UML_PERSIST_OK" in probeCommands(true))
        assertFalse("UML_PERSIST_OK" in probeCommands(false))
        assertTrue(probeCommands(false).endsWith("poweroff -f\n"))
    }
}
