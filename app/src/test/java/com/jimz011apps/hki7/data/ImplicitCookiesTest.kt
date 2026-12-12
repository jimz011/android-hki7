package com.jimz011apps.hki7.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.CookieHandler
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.util.Collections
import kotlin.concurrent.thread

/** The media player's process-wide cookie jar must never carry cookies into the app's own calls. */
class ImplicitCookiesTest {
    private val before = CookieHandler.getDefault()

    @After fun restore() = CookieHandler.setDefault(before)

    /** Cookie headers the server saw, one entry per request; every answer sets an anonymous session. */
    private fun cookiesSent(requests: Int): List<String> {
        val seen = Collections.synchronizedList(mutableListOf<String>())
        ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).use { server ->
            thread(isDaemon = true) {
                while (!server.isClosed) { val _ = runCatching {
                    server.accept().use { socket ->
                        val lines = socket.getInputStream().bufferedReader().lineSequence().takeWhile { it.isNotEmpty() }.toList()
                        // A cookie handler adds its own Cookie line next to the one the app set.
                        seen += lines.filter { it.startsWith("Cookie:", true) }.joinToString("; ") { it.substringAfter(':').trim() }
                        socket.getOutputStream().write(
                            "HTTP/1.1 200 OK\r\nSet-Cookie: authentik_session=anonymous; Path=/\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()
                        )
                        socket.shutdownOutput()
                    }
                } }
            }
            repeat(requests) {
                val connection = URL("http://127.0.0.1:${server.localPort}/application/o/authorize/").openConnection() as HttpURLConnection
                connection.setRequestProperty("Cookie", "authentik_session=signed-in")
                connection.responseCode
                connection.disconnect()
            }
        }
        return seen
    }

    @Test
    fun aDefaultCookieManagerAddsTheAnonymousSession() {
        // What MediaHTTPService installs the first time a VideoView streams.
        CookieHandler.setDefault(java.net.CookieManager())
        val sent = cookiesSent(2)
        assertTrue(sent[1].contains("anonymous"))
    }

    @Test
    fun theRefusingJarLeavesOnlyTheAppsOwnCookies() {
        refuseImplicitCookies()
        assertEquals(listOf("authentik_session=signed-in", "authentik_session=signed-in"), cookiesSent(2))
    }
}
