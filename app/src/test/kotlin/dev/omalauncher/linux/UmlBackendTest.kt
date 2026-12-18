package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import java.util.concurrent.TimeUnit

class UmlBackendTest {
    @Test
    fun browserFramesRequireHelloAndWebUrls() {
        val opened = mutableListOf<String>()
        val backend = UmlBackend({})
        backend.onBrowser = { opened.add(it) }
        fun request(url: String) {
            val encoded = Base64.getEncoder().encodeToString(url.toByteArray())
            backend.onLine(frame("""{"t":"browser","data":"$encoded"}"""))
        }
        request("https://example.org/before")
        backend.onLine(frame("""{"t":"hello","v":1}"""))
        request("file:///etc/hosts")
        request("https://user@example.org/")
        request("intent://example.org/")
        request("https://example.org/")
        assertEquals(listOf("https://example.org/"), opened)
    }


    private fun decodeFrame(line: String): String {
        assertTrue(line.startsWith("@@"))
        return Base64.getDecoder().decode(line.substring(2).trim()).decodeToString()
    }

    private fun frame(json: String): String =
        "@@" + Base64.getEncoder().encodeToString(json.toByteArray())

    @Test
    fun execEncodesScriptEnvAndCwdAndCompletesOnEnd() {
        val sent = mutableListOf<String>()
        val backend = UmlBackend(sent::add)
        val job = backend.exec("echo hi", env = mapOf("UMLTESTVAR" to "backend-ok"), cwd = "/tmp")
        val json = decodeFrame(sent.single())
        assertTrue("\"t\":\"req\"" in json)
        assertTrue("\"script\":\"${Base64.getEncoder().encodeToString("echo hi".toByteArray())}\"" in json)
        assertTrue("\"cwd\":\"${Base64.getEncoder().encodeToString("/tmp".toByteArray())}\"" in json)
        assertTrue("\"UMLTESTVAR\":\"${Base64.getEncoder().encodeToString("backend-ok".toByteArray())}\"" in json)
        val out = Base64.getEncoder().encodeToString("hi\n".toByteArray())
        assertTrue(backend.onLine(frame("""{"data":"$out","id":"${job.id}","t":"out"}""")))
        assertTrue(backend.onLine(frame("""{"exit":0,"id":"${job.id}","t":"end"}""")))
        val result = job.future.get(5, TimeUnit.SECONDS)
        assertEquals(0, result.exit)
        assertEquals("hi\n", result.stdout)
        assertFalse(backend.onLine("printk ordinary console line"))
    }

    @Test
    fun resizePtcloseAndByteListeners() {
        val sent = mutableListOf<String>()
        val backend = UmlBackend(sent::add)
        val seenBytes = mutableListOf<ByteArray>()
        backend.addBytesListener { _, bytes -> seenBytes.add(bytes) }
        val pty = backend.pty("cat", 31, 91)
        backend.resize(pty.id, 24, 80)
        val resizeJson = decodeFrame(sent.last())
        assertTrue("\"t\":\"pwin\"" in resizeJson)
        assertTrue("\"rows\":\"24\"" in resizeJson)
        assertTrue("\"cols\":\"80\"" in resizeJson)
        backend.ptyInputBytes(pty.id, byteArrayOf(0x61, 0x62))
        assertTrue("\"t\":\"ptin\"" in decodeFrame(sent.last()))
        backend.ptclose(pty.id)
        assertTrue("\"t\":\"ptclose\"" in decodeFrame(sent.last()))
        val data = Base64.getEncoder().encodeToString("xy".toByteArray())
        assertTrue(backend.onLine(frame("""{"data":"$data","id":"${pty.id}","t":"out"}""")))
        assertEquals(1, seenBytes.size)
        assertTrue(seenBytes.single().contentEquals("xy".toByteArray()))
    }

    @Test
    fun helloRequiresTopLevelIntegerVersion() {
        for (json in listOf("""{"v":1,"t":"hello"}""", """{"t":"hello", "v": 1}""")) {
            val backend = UmlBackend({})
            backend.onLine(frame(json))
            backend.hello.get(1, TimeUnit.SECONDS)
        }
        for (fields in listOf(""""v":"1"""", """"v":1.5""", """"nested":{"v":1}""")) {
            val backend = UmlBackend({})
            backend.onLine(frame("""{"t":"hello",$fields}"""))
            assertTrue(backend.hello.isCompletedExceptionally)
        }
    }

    @Test
    fun helloPtyKillAndQuitFrames() {
        val sent = mutableListOf<String>()
        val backend = UmlBackend(sent::add)
        assertTrue(backend.onLine(frame("""{"t":"hello","v":1}""")))
        assertTrue(backend.hello.isDone)
        val pty = backend.pty("cat", 31, 91)
        val ptyJson = decodeFrame(sent.last())
        assertTrue("\"t\":\"pty\"" in ptyJson)
        assertTrue("\"rows\":\"31\"" in ptyJson)
        backend.ptyInput(pty.id, "hello-pty\n")
        assertTrue("\"t\":\"ptin\"" in decodeFrame(sent.last()))
        backend.kill(pty.id)
        assertTrue("\"t\":\"kill\"" in decodeFrame(sent.last()))
        val stopped = backend.quit()
        assertFalse(stopped.isDone)
        backend.onLine(frame("""{"t":"bye","id":"q2"}"""))
        assertTrue(stopped.isDone)
        assertTrue("\"t\":\"quit\"" in decodeFrame(sent.last()))
    }

    @Test
    fun rejectsUnknownProtocol() {
        val backend = UmlBackend({})
        backend.onLine(frame("""{"t":"hello","v":10}"""))
        assertTrue(backend.hello.isCompletedExceptionally)
    }

    @Test
    fun isolatedTerminalStreamsNeverReachLogsOrAccumulateInSnapshots() {
        val backend = UmlBackend({}, { _, _, _ -> error("interactive output logged") })
        val bytes = mutableListOf<Byte>()
        val first = backend.pty("bash", 24, 80) { bytes.addAll(it.toList()) }
        val other = backend.pty("bash", 24, 80) { error("wrong terminal") }
        val data = Base64.getEncoder().encodeToString(ByteArray(8192) { 42 })
        backend.onLine(frame("""{"data":"$data","id":"${first.id}","t":"out"}"""))
        assertEquals(8192, bytes.size)
        assertEquals("" to "", backend.snapshot(first.id))
        backend.disconnect()
        assertTrue(first.future.isCompletedExceptionally)
        assertTrue(other.future.isCompletedExceptionally)
    }

    @Test
    fun oneBootSurvivesTerminalExitAndRefusesLateRequests() {
        val runtime = UmlRuntime()
        val sent = mutableListOf<String>()
        val backend = UmlBackend(sent::add)
        runtime.begin()
        assertTrue(runCatching { runtime.begin() }.isFailure)
        assertFalse(runtime.publish(backend))
        backend.onLine(frame("""{"t":"hello","v":1}"""))
        assertTrue(runtime.publish(backend))
        assertFalse(runtime.publish(backend))
        val one = checkNotNull(runtime.shell()).pty("bash", 24, 80)
        val two = checkNotNull(runtime.shell()).pty("bash", 24, 80)
        backend.onLine(frame("""{"t":"end","id":"${one.id}","exit":0}"""))
        assertEquals(0, one.future.get().exit)
        assertFalse(two.future.isDone)
        assertTrue(runtime.shell() === backend)
        val three = backend.pty("bash", 24, 80)
        runtime.stop()
        assertEquals(null, runtime.shell())
        val bye = backend.quit()
        val count = sent.size
        assertTrue(bye === backend.quit())
        assertTrue(backend.exec("true").future.isCompletedExceptionally)
        assertTrue(backend.pty("bash", 24, 80).future.isCompletedExceptionally)
        assertTrue(backend.ping().isCompletedExceptionally)
        backend.ptyInput(three.id, "late")
        assertEquals(count, sent.size)
        backend.onLine(frame("""{"t":"bye","id":"q4"}"""))
        assertTrue(two.future.isCompletedExceptionally && three.future.isCompletedExceptionally)
        runtime.finish()
        runtime.begin()
        runtime.stop()
        assertFalse(runtime.publish(backend))
        runtime.finish()
        assertEquals(UmlRuntime.Phase.Idle, runtime.phase)
    }
}
