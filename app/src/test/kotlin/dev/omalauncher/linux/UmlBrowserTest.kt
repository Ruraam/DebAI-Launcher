package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class UmlBrowserTest {
    @Test
    fun onlyMatchingCallbackReachesGuest() {
        val port = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val opened = CountDownLatch(1)
        val frames = mutableListOf<String>()
        lateinit var backend: UmlBackend
        backend = UmlBackend({ line ->
            val json = Base64.getDecoder().decode(line.trim().removePrefix("@@")).decodeToString()
            frames.add(json)
            if (json.contains("\"ptin\"")) {
                val end = """{"t":"end","id":"r1","exit":0}"""
                backend.onLine("@@" + Base64.getEncoder().encodeToString(end.toByteArray()))
            }
        })
        UmlBrowser(backend) { opened.countDown(); true }.use { bridge ->
            bridge.open("https://example.org/?redirect_uri=http%3A%2F%2F127.0.0.1%3A$port%2Fcb&state=synthetic-state-18")
            assertTrue(opened.await(5, TimeUnit.SECONDS))
            fun request(path: String): String? = Socket("127.0.0.1", port).use { socket ->
                socket.soTimeout = 5000
                socket.getOutputStream().write("GET $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n".toByteArray())
                socket.getInputStream().bufferedReader().readLine()
            }
            assertEquals(null, request("/cb?state=wrong&code=fixture"))
            assertEquals(null, request("/other?state=synthetic-state-18&code=fixture"))
            assertEquals("HTTP/1.1 200 OK", request("/cb?state=synthetic-state-18&code=fixture"))
            assertEquals(2, frames.size)
        }
    }
}
