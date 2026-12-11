package com.jimz011apps.hki7.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Saves the clip at [url] in [dir], replacing whatever clip was there, and returns the file.
 *
 * Home Assistant streams Protect clips from start to end and ignores range requests, while
 * Android's player jumps about in an MP4 (to its index, or to wherever the user seeks) and gives
 * up when it can't. A local copy has neither problem. [onProgress] gets 0..1 when the size is known.
 */
suspend fun downloadClip(url: String, dir: File, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
    dir.deleteRecursively()
    dir.mkdirs()
    val file = File(dir, "clip-${System.nanoTime()}.mp4")
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        // Protect cuts the clip before it sends anything, which takes a while for a long one.
        readTimeout = 90_000
    }
    try {
        val code = connection.responseCode
        if (code !in 200..299) throw IOException("HTTP $code")
        val total = connection.contentLengthLong
        var done = 0L
        connection.inputStream.use { input ->
            file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    done += read
                    if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                }
            }
        }
        if (done == 0L || (total > 0 && done < total)) throw IOException("Incomplete clip ($done of $total bytes)")
        file
    } catch (e: Throwable) {
        file.delete()
        throw e
    } finally {
        connection.disconnect()
    }
}
