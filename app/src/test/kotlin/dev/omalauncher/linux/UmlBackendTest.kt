package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import java.util.concurrent.TimeUnit

class UmlBackendTest {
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
        backend.quit()
        assertTrue("\"t\":\"quit\"" in decodeFrame(sent.last()))
    }

    @Test
    fun bootstrapCarriesSupervisorAndExecsIt() {
        val script = umlBackendBootstrap("PERL_SRC_LINE")
        assertTrue("cat > /tmp/uml-supervisor.pl <<'UMLSVC_EOF'" in script)
        assertTrue("PERL_SRC_LINE" in script)
        assertTrue(script.trimEnd().endsWith("exec perl /tmp/uml-supervisor.pl"))
    }
}
