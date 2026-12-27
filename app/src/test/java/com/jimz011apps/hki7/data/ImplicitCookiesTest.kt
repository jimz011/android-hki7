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

    /**
     * Cookie headers the server saw, in order; every answer sets an anonymous session. At least one
     * entry per request: HttpURLConnection sends a request again by itself when a connection drops.
     */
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
                        // Let the client close first: closing under it can reset the connection.
                        socket.shutdownOutput()
                        socket.soTimeout = 2_000
                        val _ = socket.getInputStream().readBytes()
                    }
                } }
            }
            repeat(requests) {
                // A dropped loopback connection says nothing about cookies, so it gets another try.
                val answered = (1..5).any { runCatching { request(server.localPort) }.isSuccess }
                assertTrue("the test server never answered", answered)
            }
        }
        return seen.toList()
    }

    private fun request(port: Int) {
        val connection = URL("http://127.0.0.1:$port/application/o/authorize/").openConnection() as HttpURLConnection
        connection.setRequestProperty("Cookie", "authentik_session=signed-in")
        connection.connectTimeout = 2_000
        connection.readTimeout = 2_000
        try {
            assertEquals(200, connection.responseCode)
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun aDefaultCookieManagerAddsTheAnonymousSession() {
        // What MediaHTTPService installs the first time a VideoView streams.
        CookieHandler.setDefault(java.net.CookieManager())
        assertTrue(cookiesSent(2).last().contains("anonymous"))
    }

    @Test
    fun theRefusingJarLeavesOnlyTheAppsOwnCookies() {
        refuseImplicitCookies()
        assertEquals(setOf("authentik_session=signed-in"), cookiesSent(2).toSet())
    }
}
