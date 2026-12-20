package dev.omalauncher.linux

import java.io.IOException
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LinuxAppCatalogTest {
    @Test
    fun backendFailureFallsBackInsteadOfReachingTheUi() {
        val kept = listOf("previous")
        val outcome = runCatching<List<String>> { throw IOException("UML stopping") }
        assertSame(kept, outcome.getOrElseUnlessCancelled { kept })
        assertEquals(emptyMap<String, String>(), runCatching<Map<String, String>> { throw IOException("UML stopping") }.getOrElseUnlessCancelled { emptyMap() })
        assertEquals(null, runCatching<String?> { throw IOException("UML stopping") }.getOrElseUnlessCancelled { null })
    }

    @Test
    fun cancellationStillPropagates() {
        val outcome = runCatching<List<String>> { throw CancellationException("refresh cancelled") }
        val thrown = runCatching { outcome.getOrElseUnlessCancelled { emptyList() } }.exceptionOrNull()
        assertTrue(thrown is CancellationException)
        assertEquals("refresh cancelled", thrown?.message)
    }

    @Test
    fun successPassesThrough() {
        assertEquals(listOf("app"), runCatching { listOf("app") }.getOrElseUnlessCancelled { emptyList() })
    }
}
