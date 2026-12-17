package dev.omalauncher.terminal

import dev.omalauncher.HostNative
import dev.omalauncher.linux.UmlBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class BackendTerminalSessionTest {
    private fun frame(json: String): String =
        "@@" + Base64.getEncoder().encodeToString(json.toByteArray())

    private fun b64(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray())

    private fun decodeFrame(line: String): String {
        assertTrue(line.startsWith("@@"))
        return Base64.getDecoder().decode(line.substring(2).trim()).decodeToString()
    }

    @Test
    fun outputResizeAndExitReachTheScreen() {
        val sent = mutableListOf<String>()
        val backend = UmlBackend(sent::add)
        val exited = CountDownLatch(1)
        var exitCode: Int? = null
        val session = BackendTerminalSession(backend, null, 80, 24, onExit = {
            exitCode = it
            exited.countDown()
        })
        val openJson = decodeFrame(sent.single())
        assertTrue("\"t\":\"pty\"" in openJson)
        val id = Regex(""""id":"(p\d+)"""").find(openJson)!!.groupValues[1]
        assertTrue(backend.onLine(frame("""{"data":"${b64("hello-term\n")}","id":"$id","t":"out"}""")))
        assertTrue(session.hasOutput)
        assertTrue(session.vt.text().contains("hello-term"))
        session.resize(100, 30)
        val resizeJson = decodeFrame(sent.last())
        assertTrue("\"t\":\"pwin\"" in resizeJson)
        assertTrue("\"rows\":\"30\"" in resizeJson)
        assertTrue("\"cols\":\"100\"" in resizeJson)
        assertTrue(session.type("x"))
        assertTrue("\"t\":\"ptin\"" in decodeFrame(sent.last()))
        assertTrue(backend.onLine(frame("""{"exit":0,"id":"$id","t":"end"}""")))
        assertTrue(exited.await(5, TimeUnit.SECONDS))
        assertEquals(0, exitCode)
        assertEquals(0, session.exitCode)
        assertFalse(session.type("late"))
        session.close()
        assertFalse("\"t\":\"ptclose\"" in decodeFrame(sent.last()))
    }

    companion object {
        @BeforeClass
        @JvmStatic
        fun build() {
            HostNative.load("vt.c", extra = HostNative.ghosttyVt())
        }
    }
}
