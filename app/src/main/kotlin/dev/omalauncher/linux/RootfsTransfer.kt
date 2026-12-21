package dev.omalauncher.linux

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.security.MessageDigest

internal fun rootfsSha256(file: File, checkCancelled: () -> Unit = {}): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(131072)
        while (true) {
            checkCancelled()
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun receiveRootfs(
    conn: HttpURLConnection,
    partial: File,
    validator: File? = null,
    signedSize: Long? = null,
    checkCancelled: () -> Unit = {},
    httpError: (Int) -> String = { "HTTP $it" },
    incomplete: () -> String = { "Interrupted transfer" },
    progress: (Long, Long) -> Unit,
) {
    require(validator != null || signedSize != null)
    val tag = validator?.takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() }
    val have = if (tag != null || signedSize != null) partial.length() else 0L
    conn.setRequestProperty("Accept-Encoding", "identity")
    if (have > 0) {
        conn.setRequestProperty("Range", "bytes=$have-")
        if (tag != null) conn.setRequestProperty("If-Range", tag)
    }
    val resumed = conn.responseCode == HttpURLConnection.HTTP_PARTIAL
    check(resumed || conn.responseCode == HttpURLConnection.HTTP_OK) { httpError(conn.responseCode) }
    val start = if (resumed) have else 0L
    val total = signedSize ?: conn.contentLengthLong.let { if (it > 0) it + start else -1L }
    if (resumed) {
        val range = conn.getHeaderField("Content-Range").orEmpty()
        check(have > 0 && range.startsWith("bytes $have-")) { incomplete() }
        if (total > 0) check(range == "bytes $have-${total - 1}/$total") { incomplete() }
    }
    conn.inputStream.use { input ->
        FileOutputStream(partial, resumed).use { output ->
            if (validator != null) {
                val next = conn.getHeaderField("ETag") ?: conn.getHeaderField("Last-Modified")
                if (next != null) validator.writeText(next) else validator.delete()
            }
            val buffer = ByteArray(131072)
            var done = start
            while (true) {
                checkCancelled()
                val count = input.read(buffer)
                if (count < 0) break
                done += count
                check(total < 0 || done <= total) { incomplete() }
                output.write(buffer, 0, count)
                progress(done, total)
            }
            output.fd.sync()
            check(total < 0 || done == total) { incomplete() }
        }
    }
}
