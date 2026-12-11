package com.jimz011apps.hki7.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.concurrent.thread

class ClipDownloadTest {
    /** One plain HTTP answer, like Home Assistant's: a length, and no support for ranges. */
    private fun serve(head: String, body: ByteArray): Pair<ServerSocket, String> {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            server.accept().use { socket ->
                val reader = socket.getInputStream().bufferedReader()
                while (reader.readLine().orEmpty().isNotEmpty()) { /* request headers */ }
                socket.getOutputStream().run { write(head.toByteArray()); write(body); flush() }
                socket.shutdownOutput()
                // Closing while the client still reads can reset the connection under it.
                val _ = runCatching { socket.getInputStream().read() }
            }
        }
        return server to "http://127.0.0.1:${server.localPort}/2026-12-09T10:53:43+00:00?authSig=x"
    }

    private fun dir(): File = Files.createTempDirectory("clip").toFile()

    @Test
    fun savesTheWholeClipAndReplacesTheLastOne() = runBlocking {
        val dir = dir()
        File(dir, "old.mp4").writeText("old")
        val body = ByteArray(20_000) { it.toByte() }
        val (server, url) = serve("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\n\r\n", body)
        var progress = 0f
        val file = server.use { downloadClip(url, dir) { progress = it } }
        assertArrayEquals(body, file.readBytes())
        assertEquals(1f, progress)
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test
    fun aClipCutShortFailsAndLeavesNothing() {
        val dir = dir()
        val (server, url) = serve("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\n", ByteArray(10))
        val result = server.use { runCatching { runBlocking { downloadClip(url, dir) {} } } }
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals(0, dir.listFiles()!!.size)
    }
}
