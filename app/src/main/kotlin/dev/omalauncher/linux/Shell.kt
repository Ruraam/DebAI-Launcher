package dev.omalauncher.linux

import androidx.annotation.StringRes
import dev.omalauncher.R
import dev.omalauncher.widgets.lang.shQuote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** [s] as one single-quoted shell word; the owl language's `sh()` quotes the same way. */
fun shellQuote(s: String) = shQuote(s)

fun aptInstall(
    packages: Collection<String>,
    refresh: Boolean = false,
) = "${if (refresh) "apt-get update && " else ""}DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends ${packages.joinToString(" ") { shellQuote(it) }} && rm -rf /var/cache/apt/archives/*.deb"

sealed interface JobState {
    data object Idle : JobState

    data class Working(
        @StringRes val action: Int,
        val log: List<String>,
    ) : JobState

    data class Failed(
        val log: List<String>,
    ) : JobState
}

/**
 * The last [max] lines of a command's output, with progress bars kept at their latest state. A terminal's
 * bar redraws with carriage returns. Without a terminal, mise prints a whole new frame every few seconds: a
 * bar line and an indented line per tool under it; each frame replaces the one before.
 */
class OutputTail(
    private val max: Int = 200,
) {
    private val lines = ArrayDeque<String>()

    private var dropped = 0

    private var frame: IntRange? = null

    private var inFrame = false

    private var redrawing = false

    fun add(raw: String): Boolean {
        val redraw = raw.endsWith('\r')
        val drawn = raw.trimEnd('\r').substringAfterLast('\r')
        val text = drawn.trim()
        if (text.isEmpty()) {
            if (!redraw) redrawing = false
            return false
        }
        if (redrawing) {
            lines.removeLastOrNull()
            frame = frame?.let { it.first..minOf(it.last, end - 1) }?.takeUnless { it.isEmpty() }
        }
        redrawing = redraw
        when {
            PROGRESS_BAR.containsMatchIn(text) -> {
                frame?.let { removeRange(it) }
                frame = end..end
                inFrame = true
            }
            inFrame && drawn.first().isWhitespace() -> frame = frame?.let { it.first..end }
            else -> inFrame = false
        }
        lines.addLast(text)
        while (lines.size > max) {
            lines.removeFirst()
            dropped++
        }
        return true
    }

    private val end get() = dropped + lines.size

    private fun removeRange(range: IntRange) {
        val from = (range.first - dropped).coerceAtLeast(0)
        val to = (range.last - dropped).coerceAtMost(lines.size - 1)
        for (i in to downTo from) lines.removeAt(i)
    }

    fun toList() = lines.toList()

    fun clear() {
        lines.clear()
        dropped = 0
        frame = null
        inFrame = false
        redrawing = false
    }

    override fun toString() = lines.joinToString("\n")

    private companion object {
        val PROGRESS_BAR = Regex("[░▒▓█▏▎▍▌▋▊▉━]{4,}")
    }
}

fun LinuxEngine.run(
    script: String,
    keepChildren: Boolean = false,
    onLine: (String) -> Unit = {},
): Int {
    val process = process(script, keepChildren).start()
    process.inputStream.bufferedReader().use { forEachOutputLine(it, onLine) }
    return process.waitFor()
}

internal fun forEachOutputLine(
    reader: java.io.Reader,
    onLine: (String) -> Unit,
) {
    val line = StringBuilder()
    while (true) {
        val c = reader.read()
        if (c < 0) break
        when (c.toChar()) {
            '\n' -> onLine(line.toString())
            '\r' -> onLine(line.append('\r').toString())
            else -> {
                line.append(c.toChar())
                continue
            }
        }
        line.clear()
    }
    if (line.isNotEmpty()) onLine(line.toString())
}

fun LinuxEngine.runJob(
    script: String,
    tail: OutputTail = OutputTail(),
    report: (List<String>) -> Unit = {},
): Pair<Boolean, OutputTail> {
    val ok =
        runCatching { run(script) { if (tail.add(it)) report(tail.toList()) } == 0 }
            .getOrElse {
                tail.add(it.message ?: it.toString())
                false
            }
    return ok to tail
}

suspend fun LinuxEngine.trackedJob(
    @StringRes action: Int,
    script: String,
    lock: Mutex? = null,
    publish: (JobState) -> Unit,
): Pair<Boolean, OutputTail> =
    trackLinuxJob(action, lock, publish) { report -> runJob(script, report = report) }

internal suspend fun trackLinuxJob(
    @StringRes action: Int,
    lock: Mutex?,
    publish: (JobState) -> Unit,
    execute: suspend ((List<String>) -> Unit) -> Pair<Boolean, OutputTail>,
): Pair<Boolean, OutputTail> {
    if (lock != null) publish(JobState.Working(R.string.linux_job_waiting, emptyList()))
    val job: suspend () -> Pair<Boolean, OutputTail> = {
        withContext(Dispatchers.IO) {
            publish(JobState.Working(action, emptyList()))
            execute { publish(JobState.Working(action, it)) }.also { (ok, tail) ->
                publish(if (ok) JobState.Idle else JobState.Failed(tail.toList()))
            }
        }
    }
    return if (lock != null) lock.withLock { job() } else job()
}
