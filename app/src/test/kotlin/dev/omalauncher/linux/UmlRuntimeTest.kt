package dev.omalauncher.linux

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class UmlRuntimeTest {
    @Test
    fun restartAfterAnUncleanUmlStopSelectsProot() {
        assertFalse(umlSelectedAfterRestart(onDemand = true, cleanStop = false))
        assertTrue(umlSelectedAfterRestart(onDemand = true, cleanStop = true))
        assertFalse(umlSelectedAfterRestart(onDemand = false, cleanStop = false))
        assertFalse(umlSelectedAfterRestart(onDemand = false, cleanStop = true))
    }

    @Test
    fun phaseChangesAreReportedForTheCleanStopMarker() {
        val phases = mutableListOf<UmlRuntime.Phase>()
        val runtime = UmlRuntime(onPhase = phases::add)
        runtime.begin()
        runtime.stop()
        assertEquals(listOf(UmlRuntime.Phase.Starting, UmlRuntime.Phase.Stopping), phases)
        runtime.finish()
        assertEquals(UmlRuntime.Phase.Idle, phases.last())
    }

    @Test
    fun memoryChangesApplyOnlyToTheNextBoot() {
        val runtime = UmlRuntime()
        runtime.begin()
        runtime.bootMemoryMib = 2048
        assertEquals(256, runtime.activeMemoryMib)
        assertEquals(2048, runtime.configuredMemory.value)
        runtime.finish()
        runtime.begin()
        assertEquals(2048, runtime.activeMemoryMib)
        runtime.finish()
    }

    private fun ready() = UmlBackend({}).apply { hello.complete(Unit) }

    @Test
    fun requestsShareStartupAndCancellationIsLocal() = runBlocking {
        var starts = 0
        val runtime = UmlRuntime { starts++ }
        assertNull(runtime.terminal())
        assertEquals(0, starts)
        runtime.onDemand = true
        val windows = List(8) { async(start = CoroutineStart.UNDISPATCHED) { runtime.terminal() } }
        assertEquals(1, starts)
        assertTrue(windows.none { it.isCompleted })
        windows.first().cancel()
        val client = ready()
        assertTrue(runtime.publish(client))
        windows.drop(1).forEach { assertSame(client, it.await()) }
        assertSame(client, runtime.terminal())
        runtime.stop()
        assertTrue(runCatching { runtime.terminal() }.isFailure)
        assertEquals(1, starts)
        runtime.finish()
        assertTrue(client.disconnected)
        val again = async(start = CoroutineStart.UNDISPATCHED) { runtime.terminal() }
        assertEquals(2, starts)
        val replacement = ready()
        assertTrue(runtime.publish(replacement))
        assertSame(replacement, again.await())
        runtime.finish()
    }

    @Test
    fun failedBootReleasesWaitersAndAllowsRetry() = runBlocking {
        var attempts = 0
        val runtime = UmlRuntime { if (++attempts == 1) error("Disk busy") }
        runtime.onDemand = true
        assertTrue(runCatching { runtime.terminal() }.isFailure)
        assertEquals(UmlRuntime.Phase.Error, runtime.phase)
        val waiting = List(2) {
            async(start = CoroutineStart.UNDISPATCHED) { runCatching { runtime.terminal() }.isFailure }
        }
        runtime.finish(failed = true)
        waiting.forEach { assertTrue(it.await()) }
        assertEquals(2, attempts)
        val retry = async(start = CoroutineStart.UNDISPATCHED) { runtime.terminal() }
        val client = ready()
        assertTrue(runtime.publish(client))
        assertSame(client, retry.await())
        runtime.finish()
    }

    @Test
    fun timeoutRequiresCleanupBeforeAnotherBoot() = runBlocking {
        val runtime = UmlRuntime(timeoutMs = 30) {}
        runtime.onDemand = true
        assertTrue(runCatching { runtime.terminal() }.isFailure)
        assertEquals(UmlRuntime.Phase.Stopping, runtime.phase)
        assertTrue(!runtime.publish(ready()))
        assertTrue(runCatching { runtime.terminal() }.isFailure)
        runtime.finish()
        assertEquals(UmlRuntime.Phase.Idle, runtime.phase)
    }

    @Test
    fun ptraceUserspaceCapsTheActiveCpuCount() {
        assertEquals(4, effectiveUmlCpus(4, true))
        assertEquals(2, effectiveUmlCpus(2, true))
        assertEquals(1, effectiveUmlCpus(4, false))
        val runtime = UmlRuntime()
        runtime.bootCpus = 4
        runtime.bootSeccomp = true
        runtime.begin(terminal = false)
        assertEquals(4, runtime.activeCpus)
        assertTrue(runtime.activeSeccomp)
        runtime.finish()
        runtime.bootSeccomp = false
        runtime.begin(terminal = false)
        assertEquals(1, runtime.activeCpus)
        assertFalse(runtime.activeSeccomp)
        runtime.finish()
    }
}
