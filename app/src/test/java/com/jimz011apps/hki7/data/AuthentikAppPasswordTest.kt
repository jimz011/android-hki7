package com.jimz011apps.hki7.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Base64
import java.util.Collections
import kotlin.concurrent.thread

class AuthentikAppPasswordTest {
    private val login = AppPassword("hki7", "pa:ss")

    /** Answers each request with what [answer] returns for its Authorization header. */
    private fun <T> withServer(answer: (String?) -> String, block: (url: String, seen: List<String?>) -> T): T {
        val seen = Collections.synchronizedList(mutableListOf<String?>())
        ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).use { server ->
            thread(isDaemon = true) {
                while (!server.isClosed) { val _ = runCatching {
                    server.accept().use { socket ->
                        val lines = socket.getInputStream().bufferedReader().lineSequence().takeWhile { it.isNotEmpty() }.toList()
                        val auth = lines.firstOrNull { it.startsWith("Authorization:", true) }?.substringAfter(':')?.trim()
                        seen += auth
                        socket.getOutputStream().write((answer(auth) + "Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray())
                        // Let the client close first: closing under it can reset the connection.
                        socket.shutdownOutput()
                        socket.soTimeout = 2_000
                        val _ = socket.getInputStream().readBytes()
                    } }
                }
            }
            return block("http://127.0.0.1:${server.localPort}/some/path", seen)
        }
    }

    private val loginPage = "HTTP/1.1 302 Found\r\nLocation: https://x/outpost.goauthentik.io/start?rd=1\r\n"

    @Test
    fun `stores the session Authentik answers with`() {
        val cookies = mutableListOf<String>()
        withServer({ auth -> if (auth == null) loginPage else "HTTP/1.1 200 OK\r\nSet-Cookie: other=1\r\nSet-Cookie: authentik_proxy_ab12=sid; Path=/; HttpOnly\r\n" }) { url, seen ->
            assertEquals(AppPasswordResult.SIGNED_IN, appPasswordSignIn(url, login) { _, cookie -> cookies += cookie })
            assertNull(seen.first())
            val (scheme, value) = seen.last()!!.split(' ')
            assertTrue(scheme.equals("Basic", ignoreCase = true))
            assertEquals("hki7:pa:ss", String(Base64.getDecoder().decode(value)))
        }
        assertEquals(listOf("authentik_proxy_ab12=sid; Path=/; HttpOnly"), cookies)
    }

    @Test
    fun `a cached answer without a session is asked again`() {
        var calls = 0
        withServer({ auth -> if (auth == null) loginPage else if (calls++ == 0) "HTTP/1.1 200 OK\r\n" else "HTTP/1.1 200 OK\r\nSet-Cookie: authentik_proxy_a=b\r\n" }) { url, _ ->
            assertEquals(AppPasswordResult.SIGNED_IN, appPasswordSignIn(url, login) { _, _ -> })
        }
    }

    @Test
    fun `a wrong password stores nothing`() = withServer({ loginPage }) { url, seen ->
        var stored = false
        assertEquals(AppPasswordResult.REFUSED, appPasswordSignIn(url, login) { _, _ -> stored = true })
        assertFalse(stored)
        assertTrue(seen.any { it != null })
    }

    @Test
    fun `the password is not sent to anything but Authentik`() {
        for (answer in listOf("HTTP/1.1 200 OK\r\n", "HTTP/1.1 302 Found\r\nLocation: /login\r\n")) withServer({ answer }) { url, seen ->
            assertEquals(AppPasswordResult.NOT_AUTHENTIK, appPasswordSignIn(url, login) { _, _ -> })
            // The JDK may repeat a failed GET by itself, so only what was sent matters.
            assertTrue(seen.isNotEmpty() && seen.all { it == null })
        }
    }

    @Test
    fun `only chosen https addresses get the password`() {
        assertNull(appPasswordOrigin("http://nas:5076"))
        assertEquals("https://metube.example.com:443", appPasswordOrigin("https://MeTube.example.com/sub/"))
        AppPasswordAuth.set(login.copy(origins = setOf("https://metube.example.com:443")))
        try {
            assertEquals("hki7", AppPasswordAuth.forUrl("https://metube.example.com/history")?.username)
            assertNull(AppPasswordAuth.forUrl("https://other.example.com/"))
            assertNull(AppPasswordAuth.forUrl("https://metube.example.com:8443/"))
            assertNull(AppPasswordAuth.forUrl("http://metube.example.com/"))
        } finally {
            AppPasswordAuth.set(AppPassword())
        }
    }
}
