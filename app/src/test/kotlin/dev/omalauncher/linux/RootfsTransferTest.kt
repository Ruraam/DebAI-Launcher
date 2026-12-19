package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.HttpURLConnection
import java.net.URL

class RootfsTransferTest {
    @get:Rule val folder = TemporaryFolder()

    private class Response(
        val status: Int,
        val bytes: String,
        val range: String? = null,
    ) : HttpURLConnection(URL("https://example.invalid/rootfs")) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getInputStream() = bytes.byteInputStream()
        override fun getContentLengthLong() = bytes.length.toLong()
        override fun getHeaderField(name: String?) = when (name) {
            "Content-Range" -> range
            "ETag" -> "new"
            else -> null
        }
    }

    @Test
    fun tarballResumesWithValidatorAndRestartsWhenTheEntityChanges() {
        val partial = folder.newFile().apply { writeText("ab") }
        val tag = folder.newFile().apply { writeText("old") }
        val response = Response(206, "cd", "bytes 2-3/4")
        receiveRootfs(response, partial, tag) { done, total -> assertEquals(total, done) }
        assertEquals("abcd", partial.readText())
        assertEquals("bytes=2-", response.getRequestProperty("Range"))
        assertEquals("old", response.getRequestProperty("If-Range"))
        assertEquals("new", tag.readText())
        receiveRootfs(Response(200, "xyz"), partial, tag) { _, _ -> }
        assertEquals("xyz", partial.readText())
    }

    @Test
    fun signedDiskRejectsWrongRangeBeforeAppendingAndKeepsShortPrefix() {
        val partial = folder.newFile().apply { writeText("ab") }
        for (range in listOf("bytes 1-3/4", "bytes 2-4/5", null)) {
            assertTrue(runCatching { receiveRootfs(Response(206, "cd", range), partial, signedSize = 4) { _, _ -> } }.isFailure)
            assertEquals("ab", partial.readText())
        }
        assertTrue(runCatching { receiveRootfs(Response(200, "abc"), partial, signedSize = 4) { _, _ -> } }.isFailure)
        assertEquals("abc", partial.readText())
        receiveRootfs(Response(206, "d", "bytes 3-3/4"), partial, signedSize = 4) { _, _ -> }
        assertEquals("abcd", partial.readText())
    }

    @Test
    fun installedDiskSkipsNetworkOnEveryLaunch() {
        val legacy = folder.newFile("debian13.ext4").apply { writeText("user data") }
        var called = false
        repeat(3) {
            val disk = UmlDisk(folder.root) { _, _, _ -> }
            assertEquals(null, disk.ensureInstalled { called = true; null })
        }
        assertFalse(called)
        assertEquals("user data", legacy.readText())
    }
}
