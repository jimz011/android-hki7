package com.jimz011apps.hki7.data

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test

class HomeAssistantCameraImageInterceptorTest {
    private val camera = "/api/camera_proxy/camera.doorbell"

    private fun server(block: (HttpServer, String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        try { block(server, "http://127.0.0.1:${server.address.port}") }
        finally { server.stop(0) }
    }

    @Test
    fun `only exact HA camera origins and endpoints are authenticated`() {
        val base = "https://ha.example:8123/home"
        assertTrue(isHomeAssistantCameraImage("$base$camera?token=expired".toHttpUrl(), base))
        assertTrue(isHomeAssistantCameraImage("$base/api/camera_proxy_stream/camera.doorbell".toHttpUrl(), base))
        for (url in listOf(
            "http://ha.example:8123/home$camera", "https://ha.example/home$camera",
            "https://ha.example.attacker.test:8123/home$camera", "$base/api/states",
            "$base$camera/extra", "https://ha.example:8123/other$camera",
        )) assertFalse(url, isHomeAssistantCameraImage(url.toHttpUrl(), base))
    }

    @Test
    fun `expired signed URLs and vacuum map fallbacks use the latest session on each refresh`() = server { server, base ->
        val seen = CopyOnWriteArrayList<Pair<String?, String?>>()
        server.createContext("/api/camera_proxy/") { exchange ->
            seen += exchange.requestHeaders.getFirst("Authorization") to exchange.requestURI.rawQuery
            exchange.sendResponseHeaders(200, 1)
            exchange.responseBody.use { it.write(1) }
        }
        var token = "first-session"
        val client = OkHttpClient.Builder().addInterceptor(HomeAssistantCameraImageInterceptor {
            CameraImageCredentials(base, token)
        }).build()
        for (entity in listOf("camera.doorbell", "camera.vacuum_map")) {
            client.newCall(Request.Builder().url("$base/api/camera_proxy/$entity?token=expired&hki_refresh=1&token=older").build())
                .execute().use { assertEquals(200, it.code) }
            token = "renewed-session"
        }
        assertEquals(listOf("Bearer first-session", "Bearer renewed-session"), seen.map { it.first })
        assertEquals(listOf("hki_refresh=1", "hki_refresh=1"), seen.map { it.second })
    }

    @Test
    fun `external pictures remain unchanged and receive no HA credentials`() = server { server, base ->
        var authorization: String? = "not-called"
        var query: String? = null
        server.createContext(camera) { exchange ->
            authorization = exchange.requestHeaders.getFirst("Authorization")
            query = exchange.requestURI.rawQuery
            exchange.sendResponseHeaders(200, -1); exchange.close()
        }
        val client = OkHttpClient.Builder().addInterceptor(HomeAssistantCameraImageInterceptor {
            CameraImageCredentials("https://other.example", "secret")
        }).build()
        client.newCall(Request.Builder().url("$base$camera?token=external").build()).execute().close()
        assertNull(authorization)
        assertEquals("token=external", query)
    }

    @Test
    fun `unauthorized image renews once and retries with the new session`() = server { server, base ->
        val seen = CopyOnWriteArrayList<String?>()
        var refreshes = 0
        server.createContext(camera) { exchange ->
            seen += exchange.requestHeaders.getFirst("Authorization")
            exchange.sendResponseHeaders(if (seen.size == 1) 401 else 200, -1); exchange.close()
        }
        val client = OkHttpClient.Builder().addInterceptor(HomeAssistantCameraImageInterceptor {
            CameraImageCredentials(base, "old") { refreshes++; "new" }
        }).build()
        client.newCall(Request.Builder().url("$base$camera").build()).execute().use { assertEquals(200, it.code) }
        assertEquals(1, refreshes)
        assertEquals(listOf("Bearer old", "Bearer new"), seen)
    }

    @Test
    fun `forbidden or rejected sessions never cause a retry loop`() = server { server, base ->
        var count = 0
        var refreshes = 0
        var code = 403
        server.createContext(camera) { exchange ->
            count++; exchange.sendResponseHeaders(code, -1); exchange.close()
        }
        val client = OkHttpClient.Builder().addInterceptor(HomeAssistantCameraImageInterceptor {
            CameraImageCredentials(base, "old") { refreshes++; "new" }
        }).build()
        client.newCall(Request.Builder().url("$base$camera").build()).execute().use { assertEquals(403, it.code) }
        assertEquals(0, refreshes)
        assertEquals(1, count)
        code = 401
        client.newCall(Request.Builder().url("$base$camera").build()).execute().use { assertEquals(401, it.code) }
        assertEquals(1, refreshes)
        assertEquals(3, count)
    }

    @Test
    fun `redirecting a camera to another origin cannot forward its HA token`() = server { target, targetUrl ->
        var authorization: String? = "not-called"
        target.createContext(camera) { exchange ->
            authorization = exchange.requestHeaders.getFirst("Authorization")
            exchange.sendResponseHeaders(200, -1); exchange.close()
        }
        server { origin, originUrl ->
            origin.createContext(camera) { exchange ->
                exchange.responseHeaders.add("Location", "$targetUrl$camera")
                exchange.sendResponseHeaders(302, -1); exchange.close()
            }
            val client = OkHttpClient.Builder().addInterceptor(HomeAssistantCameraImageInterceptor {
                CameraImageCredentials(originUrl, "secret")
            }).build()
            client.newCall(Request.Builder().url("$originUrl$camera?token=expired").build()).execute().close()
            assertNull(authorization)
        }
    }

    @Test
    fun `a rejected session stops polling until a different login token is available`() = server { server, base ->
        var requests = 0
        var token = "rejected"
        server.createContext("/api/camera_proxy/") { exchange ->
            requests++
            exchange.sendResponseHeaders(if (token == "rejected") 401 else 200, -1)
            exchange.close()
        }
        val client = OkHttpClient.Builder().addInterceptor(HomeAssistantCameraImageInterceptor {
            CameraImageCredentials(base, token)
        }).build()
        val request = Request.Builder().url("$base$camera").build()
        client.newCall(request).execute().use { assertEquals(401, it.code) }
        try {
            client.newCall(request).execute().close()
            fail("A known rejected session must not keep polling HA")
        } catch (_: java.io.IOException) { /* Expected: no second network request. */ }
        assertEquals(1, requests)
        token = "new-login"
        client.newCall(request).execute().use { assertEquals(200, it.code) }
        assertEquals(2, requests)
    }
}
