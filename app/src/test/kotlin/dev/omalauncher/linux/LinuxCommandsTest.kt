package dev.omalauncher.linux

import java.util.Base64
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinuxCommandsTest {
    private fun encode(data: ByteArray) = Base64.getEncoder().encodeToString(data)
    private fun frame(json: String) = "@@" + encode(json.encodeToByteArray())

    @Test
    fun concurrentCommandsShareOneBootAndKeepOutputPrivate() = runBlocking {
        var starts = 0
        val runtime = UmlRuntime { starts++ }
        runtime.onDemand = true
        val commands = UmlCommands { checkNotNull(runtime.terminal()) }
        val frames = mutableListOf<String>()
        val log = mutableListOf<String>()
        val client = UmlBackend(frames::add) { _, _, data -> log.add(data) }
        val first = async(start = CoroutineStart.UNDISPATCHED) { commands.run("cat", stdin = "a'b") }
        val second = async(start = CoroutineStart.UNDISPATCHED) { commands.run("pwd", cwd = "/tmp") }
        assertEquals(1, starts)
        assertTrue(frames.isEmpty())
        client.hello.complete(Unit)
        assertTrue(runtime.publish(client))
        kotlinx.coroutines.yield()
        assertEquals(2, frames.size)
        val bytes = "é".encodeToByteArray()
        for (byte in bytes) client.onLine(frame("""{"t":"out","id":"r1","data":"${encode(byteArrayOf(byte))}"}"""))
        client.onLine(frame("""{"t":"err","id":"r2","data":"ZXJy"}"""))
        client.onLine(frame("""{"t":"end","id":"r2","exit":7}"""))
        client.onLine(frame("""{"t":"end","id":"r1","exit":0}"""))
        assertEquals(ShellResult("é", "", 0), first.await())
        assertEquals(ShellResult("", "err", 7), second.await())
        assertTrue(log.isEmpty())
        runtime.finish()
    }

    @Test
    fun cancellationTargetsOnlyTheRequestedJob() = runBlocking {
        val sent = mutableListOf<String>()
        val client = UmlBackend(sent::add)
        val commands = UmlCommands { client }
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { commands.run("sleep 100") }
        waiting.cancelAndJoin()
        assertEquals(2, sent.size)
        val kill = Base64.getDecoder().decode(sent.last().removePrefix("@@").trim()).decodeToString()
        assertTrue(kill.contains("\"kill\"") && kill.contains("\"r1\""))
        assertTrue(client.accepting)
        client.disconnect()
        assertEquals(1, commands.run("true").code)
    }

    @Test
    fun aRuntimeThatCannotStartFailsTheCommandInsteadOfThrowing() = runBlocking {
        val commands = UmlCommands { throw IllegalStateException("UML stopping") }
        val result = commands.run("true")
        assertEquals(1, result.code)
        assertEquals("UML stopping", result.err)
    }

    @Test
    fun unavailableUmlNeverRunsAHostCommand() = runBlocking {
        val runtime = UmlRuntime()
        val commands = UmlCommands { checkNotNull(runtime.terminal()) }
        val (ok, tail) = commands.runJob("true") {}
        assertFalse(ok)
        assertTrue(tail.toList().isNotEmpty())
        assertEquals(UmlRuntime.Phase.Idle, runtime.phase)
    }
}
