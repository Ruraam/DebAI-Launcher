package dev.omalauncher.linux

import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

internal data class BackendExecResult(val stdout: String, val stderr: String, val exit: Int)

internal class BackendJob(val id: String, val future: CompletableFuture<BackendExecResult>)

internal class UmlBackend(
    private val sendFrame: (String) -> Unit,
    private val onOutput: (id: String, stream: String, text: String) -> Unit = { _, _, _ -> },
) {
    private val streams = ConcurrentHashMap<String, (ByteArray) -> Unit>()
    @Volatile var disconnected = false
        private set

    fun disconnect() {
        disconnected = true
        val error = java.io.IOException("UML disconnected")
        hello.completeExceptionally(error)
        quitFuture.completeExceptionally(error)
        pending.values.forEach { it.completeExceptionally(error) }
        pings.values.forEach { it.completeExceptionally(error) }
        streams.clear()
        pending.clear()
        outputs.clear()
        pings.clear()
    }

    private var seq = 0
    private val pending = ConcurrentHashMap<String, CompletableFuture<BackendExecResult>>()
    private val outputs = ConcurrentHashMap<String, Array<StringBuilder>>()
    private val pings = ConcurrentHashMap<String, CompletableFuture<Unit>>()
    private val quitFuture = CompletableFuture<Unit>()
    private val byteListeners = java.util.concurrent.CopyOnWriteArrayList<(String, ByteArray) -> Unit>()
    val hello = CompletableFuture<Unit>()

    fun addBytesListener(listener: (String, ByteArray) -> Unit) {
        byteListeners.add(listener)
    }

    @Synchronized
    private fun nextId(prefix: String): String {
        seq += 1
        return "$prefix$seq"
    }

    private fun b64(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

    private fun jsonEscape(value: String): String {
        val out = StringBuilder("\"")
        for (c in value) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (c.code < 0x20) out.append("\\u%04x".format(c.code)) else out.append(c)
            }
        }
        return out.append('"').toString()
    }

    private fun sendJson(fields: List<Pair<String, String>>): Unit =
        sendFrame("@@${b64(fields.joinToString(",", "{", "}") { (k, v) -> "${jsonEscape(k)}:${jsonEscape(v)}" })}\n")

    private fun startJob(id: String): BackendJob {
        outputs[id] = arrayOf(StringBuilder(), StringBuilder())
        val future = CompletableFuture<BackendExecResult>()
        pending[id] = future
        return BackendJob(id, future)
    }

    fun exec(script: String, env: Map<String, String> = emptyMap(), cwd: String? = null): BackendJob {
        val id = nextId("r")
        val job = startJob(id)
        val fields = mutableListOf("t" to "req", "id" to id, "script" to b64(script))
        if (cwd != null) fields.add("cwd" to b64(cwd))
        if (env.isNotEmpty()) {
            fields.add("env" to env.entries.joinToString(",", "{", "}") { (k, v) -> "${jsonEscape(k)}:${jsonEscape(b64(v))}" })
        }
        val json = fields.joinToString(",", "{", "}") { (k, v) ->
            if (k == "env") "${jsonEscape(k)}:$v" else "${jsonEscape(k)}:${jsonEscape(v)}"
        }
        sendFrame("@@${b64(json)}\n")
        return job
    }

    fun pty(script: String, rows: Int, cols: Int, stream: ((ByteArray) -> Unit)? = null): BackendJob {
        val id = nextId("p")
        val job = startJob(id)
        if (stream != null) streams[id] = stream
        if (disconnected) {
            disconnect()
            return job
        }
        sendJson(listOf("t" to "pty", "id" to id, "script" to b64(script), "rows" to rows.toString(), "cols" to cols.toString()))
        return job
    }

    fun ptyInput(id: String, text: String) {
        sendJson(listOf("t" to "ptin", "id" to id, "data" to b64(text)))
    }

    fun ptyInputBytes(id: String, bytes: ByteArray) {
        sendJson(listOf("t" to "ptin", "id" to id, "data" to Base64.getEncoder().encodeToString(bytes)))
    }

    fun resize(id: String, rows: Int, cols: Int) {
        sendJson(listOf("t" to "pwin", "id" to id, "rows" to rows.toString(), "cols" to cols.toString()))
    }

    fun ptclose(id: String) {
        sendJson(listOf("t" to "ptclose", "id" to id))
    }

    fun kill(id: String) {
        sendJson(listOf("t" to "kill", "id" to id))
    }

    fun ping(): CompletableFuture<Unit> {
        val id = nextId("q")
        val future = CompletableFuture<Unit>()
        pings[id] = future
        sendJson(listOf("t" to "ping", "id" to id))
        return future
    }

    fun quit(): CompletableFuture<Unit> {
        sendJson(listOf("t" to "quit", "id" to nextId("q")))
        return quitFuture
    }

    fun snapshot(id: String): Pair<String, String> {
        val buffers = outputs[id] ?: return "" to ""
        return synchronized(buffers) { buffers[0].toString() to buffers[1].toString() }
    }

    fun onLine(line: String): Boolean {
        if (!line.startsWith("@@")) return false
        val text = runCatching { Base64.getDecoder().decode(line.substring(2).trim()).decodeToString() }
            .getOrElse { return true }
        val frame = try {
            org.json.JSONObject(text)
        } catch (_: org.json.JSONException) {
            return true
        }
        fun field(key: String) = frame.opt(key) as? String
        val type = field("t") ?: return true
        val id = field("id") ?: ""
        when (type) {
            "hello" -> {
                if (frame.opt("v") == 1) hello.complete(Unit)
                else hello.completeExceptionally(IllegalStateException("Unsupported UML protocol"))
            }
            "pong" -> pings.remove(id)?.complete(Unit)
            "bye" -> quitFuture.complete(Unit)
            "out", "err" -> {
                val bytes = field("data")?.let {
                    runCatching { Base64.getDecoder().decode(it) }.getOrDefault(ByteArray(0))
                } ?: ByteArray(0)
                streams[id]?.let {
                    it(bytes)
                    return true
                }
                val data = bytes.decodeToString()
                val buffers = outputs[id]
                if (buffers != null && data.isNotEmpty()) {
                    synchronized(buffers) { buffers[if (type == "out") 0 else 1].append(data) }
                    byteListeners.forEach { it(id, bytes) }
                    onOutput(id, type, data)
                }
            }
            "end" -> {
                val exit = frame.opt("exit") as? Int ?: -1
                val (out, err) = snapshot(id)
                outputs.remove(id)
                streams.remove(id)
                pending.remove(id)?.complete(BackendExecResult(out, err, exit))
            }
        }
        return true
    }
}
