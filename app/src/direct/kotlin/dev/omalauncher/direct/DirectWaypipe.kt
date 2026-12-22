package dev.omalauncher.direct

import android.content.Context
import android.net.LocalSocket
import android.net.LocalSocketAddress
import dev.omalauncher.linux.UmlBackend
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal class DirectWaypipe(
    private val context: Context,
    private val dir: File,
    private val backend: () -> UmlBackend?,
    private val log: (String) -> Unit,
) {
    private val hostfs = File(dir, "hostfs")
    private var client: Process? = null
    private var local: LocalSocket? = null
    private var tcp: ServerSocket? = null
    private var relayId: String? = null
    private var serverId: String? = null

    @Volatile
    private var running = false

    fun isRunning() = running

    fun start(compositor: File): Boolean {
        if (running) return true
        val waypipe = File(context.applicationInfo.nativeLibraryDir, "libwaypipe.so")
        if (!waypipe.isFile) {
            log("waypipe: missing libwaypipe.so")
            return false
        }
        val uml = backend() ?: run {
            log("waypipe: no UML session")
            return false
        }
        hostfs.mkdirs()
        File(hostfs, "relay.pl").writeText(RELAY)
        context.assets.open("waypipe/waypipe").use { input ->
            File(hostfs, "waypipe").outputStream().use { output -> input.copyTo(output) }
        }
        File(hostfs, "waypipe").setExecutable(true)

        val clientSocket = File(dir, "waypipe-client.sock").apply { delete() }
        log("waypipe: client socket=${clientSocket.path} display=${compositor.path}")
        val process = ProcessBuilder(waypipe.absolutePath, "--socket", clientSocket.absolutePath, "client")
            .directory(dir)
            .redirectErrorStream(true)
            .apply {
                environment().apply {
                    put("XDG_RUNTIME_DIR", dir.absolutePath)
                    put("WAYLAND_DISPLAY", compositor.absolutePath)
                }
            }
            .start()
        client = process
        thread(name = "waypipe-client") { runCatching { process.inputStream.bufferedReader().forEachLine { log("waypipe: $it") } } }
        repeat(50) {
            if (clientSocket.exists()) return@repeat
            Thread.sleep(100)
        }
        if (!clientSocket.exists()) {
            log("waypipe: client socket missing")
            stop()
            return false
        }
        val socket = LocalSocket()
        try {
            socket.connect(LocalSocketAddress(clientSocket.path, LocalSocketAddress.Namespace.FILESYSTEM))
        } catch (e: Exception) {
            log("waypipe: connect failed: ${e.message}")
            stop()
            return false
        }
        local = socket

        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        tcp = server
        val token = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val relay =
            uml.exec(
                "mkdir -p /mnt/host; mount -t hostfs none /mnt/host 2>/dev/null; " +
                    "exec perl /mnt/host/relay.pl ${server.localPort} $token /tmp/waypipe.sock",
                receive = { _, bytes -> log("relay: " + bytes.decodeToString().trim()) },
            )
        relayId = relay.id
        running = true
        thread(name = "waypipe-tcp") {
            try {
                val deadline = System.currentTimeMillis() + 30_000
                var accepted: java.net.Socket? = null
                while (accepted == null && System.currentTimeMillis() < deadline) {
                    val candidate = server.accept()
                    candidate.soTimeout = 5000
                    val input = candidate.getInputStream()
                    val tokenLine = StringBuilder()
                    try {
                        while (true) {
                            val b = input.read()
                            if (b < 0 || b == '\n'.code) break
                            tokenLine.append(b.toChar())
                        }
                    } catch (_: Exception) {
                    }
                    if (MessageDigest.isEqual(tokenLine.toString().toByteArray(), token.toByteArray())) {
                        candidate.soTimeout = 0
                        accepted = candidate
                        log("waypipe: guest authenticated on 127.0.0.1:${server.localPort}")
                        val uplink = thread(name = "waypipe-down") { runCatching { input.copyTo(socket.outputStream) } }
                        runCatching { socket.inputStream.copyTo(candidate.getOutputStream()) }
                        runCatching { candidate.close() }
                        runCatching { socket.close() }
                        uplink.join(1000)
                    } else {
                        log("waypipe: rejected a connection with a bad token")
                        runCatching { candidate.close() }
                    }
                }
                if (accepted == null) log("waypipe: no authenticated guest")
            } catch (e: Exception) {
                log("waypipe: tcp bridge ended: ${e.message}")
            }
        }

        Thread.sleep(1500)
        val guest =
            uml.exec(
                "mkdir -p /mnt/host; mount -t hostfs none /mnt/host 2>/dev/null; cd /root; " +
                    "exec env HOME=/root XDG_RUNTIME_DIR=/run/user/0 /mnt/host/waypipe --socket /tmp/waypipe.sock server -- foot",
                receive = { _, bytes -> log("foot: " + bytes.decodeToString().trim()) },
            )
        serverId = guest.id
        thread(name = "waypipe-server") {
            val result = runCatching { guest.future.get(24, TimeUnit.HOURS) }.getOrNull()
            log("waypipe server ended exit=${result?.exit}")
        }
        return true
    }

    fun stop() {
        running = false
        runCatching { tcp?.close() }
        runCatching { local?.close() }
        val uml = backend()
        relayId?.let { runCatching { uml?.kill(it) } }
        serverId?.let { runCatching { uml?.kill(it) } }
        client?.destroy()
        client = null
        local = null
        tcp = null
        relayId = null
        serverId = null
        listOf("relay.pl", "waypipe").forEach { runCatching { File(hostfs, it).delete() } }
    }

    private companion object {
        val RELAY =
            """
            use strict;
            use warnings;
            use IO::Socket::INET;
            use IO::Socket::UNIX;
            use IO::Select;
            my (${'$'}port, ${'$'}token, ${'$'}path) = @ARGV;
            my ${'$'}tcp = IO::Socket::INET->new(PeerAddr => "10.0.2.2", PeerPort => ${'$'}port, Proto => "tcp", Timeout => 15) or die "tcp: ${'$'}!\n";
            syswrite(${'$'}tcp, "${'$'}token\n") or die "token: ${'$'}!\n";
            unlink ${'$'}path;
            my ${'$'}listener = IO::Socket::UNIX->new(Type => SOCK_STREAM, Local => ${'$'}path, Listen => 1) or die "listen: ${'$'}!\n";
            my ${'$'}app = ${'$'}listener->accept or die "accept: ${'$'}!\n";
            close ${'$'}listener;
            unlink ${'$'}path;
            binmode ${'$'}tcp;
            binmode ${'$'}app;
            my ${'$'}select = IO::Select->new(${'$'}tcp, ${'$'}app);
            while (1) {
                for my ${'$'}fh (${'$'}select->can_read) {
                    my ${'$'}n = sysread(${'$'}fh, my ${'$'}buffer, 65536);
                    exit 0 if !defined(${'$'}n) || ${'$'}n == 0;
                    if (fileno(${'$'}fh) == fileno(${'$'}tcp)) { syswrite(${'$'}app, ${'$'}buffer) } else { syswrite(${'$'}tcp, ${'$'}buffer) }
                }
            }
            """.trimIndent() + "\n"
    }
}
