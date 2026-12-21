package dev.omalauncher.linux

import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

internal interface LinuxCommands {
    val id: LinuxEngineId

    suspend fun dpkgStatus(): String {
        val result = run("cat /var/lib/dpkg/status")
        check(result.code == 0 && result.out.isNotBlank()) { "dpkg status: ${result.code}" }
        return result.out
    }

    suspend fun runJob(script: String, report: (List<String>) -> Unit): Pair<Boolean, OutputTail> {
        val tail = OutputTail()
        val ok = try {
            val result = run(script, timeoutSeconds = 1800) { if (tail.add(it)) report(tail.toList()) }
            if (result.code != 0) tail.add("$id exit ${result.code}")
            result.code == 0
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            tail.add(e.message ?: "UML")
            false
        }
        return ok to tail
    }


    suspend fun run(
        command: String,
        timeoutSeconds: Int = 60,
        env: Map<String, String> = emptyMap(),
        cwd: String? = null,
        stdin: String? = null,
        line: ((String) -> Unit)? = null,
    ): ShellResult
}

private fun script(command: String, stdin: String?): String =
    if (stdin == null) "exec </dev/null\n$command" else "printf %s ${shellQuote(stdin)} | bash -c ${shellQuote(command)}"

internal class ProotCommands(private val engine: LinuxEngine) : LinuxCommands {
    private val shell = GuestShell(engine)
    override val id = engine.id

    override suspend fun dpkgStatus() = engine.readGuestText("/var/lib/dpkg/status")

    override suspend fun runJob(script: String, report: (List<String>) -> Unit) = engine.runJob(script, report = report)

    override suspend fun run(command: String, timeoutSeconds: Int, env: Map<String, String>, cwd: String?, stdin: String?, line: ((String) -> Unit)?): ShellResult {
        val text = buildString {
            cwd?.let { appendLine("cd -- ${shellQuote(it)} || exit 127") }
            for ((key, value) in env) {
                require(key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")))
                appendLine("export $key=${shellQuote(value)}")
            }
            append(script(command, stdin))
        }
        val result = shell.run(text, timeoutSeconds, retry = false)
        line?.let { report -> result.out.lineSequence().forEach(report) }
        return result
    }
}

internal class UmlCommands(private val connect: suspend () -> UmlBackend) : LinuxCommands {
    override val id = LinuxEngineId.UML

    override suspend fun run(command: String, timeoutSeconds: Int, env: Map<String, String>, cwd: String?, stdin: String?, line: ((String) -> Unit)?): ShellResult {
        require(timeoutSeconds > 0)
        val client = try {
            connect()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ShellResult("", e.message ?: "UML unavailable", 1)
        }
        val out = CommandOutput(line)
        val err = CommandOutput(line)
        val job = client.exec(script(command, stdin), env, cwd ?: "/root") { stream, bytes ->
            (if (stream == "out") out else err).accept(bytes)
        }
        val result = try {
            withTimeoutOrNull(timeoutSeconds * 1000L) {
                suspendCancellableCoroutine<BackendExecResult> { continuation ->
                    continuation.invokeOnCancellation { client.kill(job.id) }
                    job.future.whenComplete { value, error ->
                        if (error != null) continuation.resumeWithException(error)
                        else continuation.resume(value)
                    }
                }
            } ?: return ShellResult("", "UML timeout", 124)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ShellResult(out.text(), e.message ?: "UML stopped", 1)
        }
        return ShellResult(out.text(), err.text(), result.exit)
    }
}

private class CommandOutput(private val line: ((String) -> Unit)?) {
    private val data = ByteArrayOutputStream()
    private var overflow = false

    fun accept(bytes: ByteArray) {
        if (overflow) return
        if (line == null) {
            if (data.size() + bytes.size > 8 * 1024 * 1024) overflow = true else data.write(bytes)
            return
        }
        for (byte in bytes) {
            if (byte.toInt() == 10 || byte.toInt() == 13) {
                if (byte.toInt() == 13) data.write(13)
                emit()
            } else if (data.size() < 1024 * 1024) {
                data.write(byte.toInt())
            } else {
                overflow = true
                return
            }
        }
    }

    private fun emit() {
        if (data.size() > 0) line?.invoke(data.toString("UTF-8"))
        data.reset()
    }

    fun text(): String {
        check(!overflow) { "UML output limit exceeded" }
        if (line != null) emit()
        return data.toString("UTF-8").trimEnd()
    }
}
