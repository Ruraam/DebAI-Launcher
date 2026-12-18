package dev.omalauncher.linux

import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal class UmlBrowser(private val backend: UmlBackend, private val launch: (String) -> Boolean) : Closeable {
    private var listener: ServerSocket? = null

    @Synchronized
    override fun close() {
        listener?.close()
        listener = null
    }

    fun open(url: String) {
        val auth = URI(url)
        val query = params(auth)
        val target = query["redirect_uri"]?.singleOrNull()?.let { URI(it) }
        if (target == null || target.scheme != "http" || target.host !in setOf("127.0.0.1", "localhost")) {
            launch(url)
            return
        }
        val state = query["state"]?.singleOrNull() ?: return
        if (state.length < 16 || auth.scheme != "https" || target.port !in 1024..65535 ||
            target.rawUserInfo != null || target.rawFragment != null || target.rawQuery != null) return
        val server = synchronized(this) {
            if (!backend.accepting || listener != null) return
            ServerSocket(target.port, 2, InetAddress.getByName("127.0.0.1")).also { listener = it }
        }
        thread(name = "uml-browser", isDaemon = true) {
            try {
                if (!backend.accepting || !launch(url)) return@thread
                val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3)
                server.soTimeout = 1000
                while (backend.accepting && System.nanoTime() < deadline) {
                    val socket = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                    val handled = socket.use {
                        runCatching { handle(it, target, state) }.getOrDefault(false)
                    }
                    if (handled) break
                }
            } catch (_: Exception) {
                return@thread
            } finally {
                synchronized(this) { if (listener === server) close() }
            }
        }
    }

    private fun handle(socket: Socket, target: URI, state: String): Boolean {
        socket.soTimeout = 1500
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        val input = socket.getInputStream().buffered()
        val header = StringBuilder()
        while (!header.endsWith("\r\n\r\n")) {
            if (header.length >= 16384 || System.nanoTime() >= deadline) return false
            val b = input.read()
            if (b !in 32..126 && b != 10 && b != 13) return false
            header.append(b.toChar())
        }
        val lines = header.toString().split("\r\n")
        val host = lines.filter { it.startsWith("Host:", true) }.singleOrNull() ?: return false
        if (host.substringAfter(':').trim() != target.rawAuthority) return false
        val path = Regex("GET (/[^ ]*) HTTP/1\\.[01]").matchEntire(lines.first())?.groupValues?.get(1) ?: return false
        val request = URI(path)
        if (request.rawAuthority != null || request.rawFragment != null || request.rawPath != target.rawPath.ifEmpty { "/" }) return false
        val query = params(request)
        if (query["state"]?.singleOrNull() != state || query["code"]?.singleOrNull().isNullOrEmpty()) return false
        val job = backend.exec("exec /usr/lib/debai/uml-callback") { _, _ -> }
        backend.ptyInput(job.id, "${target.host} ${target.port} $path\n")
        val ok = job.future.get(12, TimeUnit.SECONDS).exit == 0
        val status = if (ok) "200 OK" else "502 Bad Gateway"
        socket.getOutputStream().write("HTTP/1.1 $status\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\nContent-Type: text/plain\r\n\r\n$status".toByteArray())
        return true
    }

    private fun params(uri: URI): Map<String, List<String>> =
        uri.rawQuery.orEmpty().split('&').groupBy(
            { URLDecoder.decode(it.substringBefore('='), "UTF-8") },
            { URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") },
        )
}
