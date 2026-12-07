package com.jimz011apps.hki7.data

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/** Only camera endpoints on this exact HA origin may receive the HA bearer token. */
internal fun isHomeAssistantCameraImage(url: HttpUrl, serverUrl: String): Boolean {
    val server = serverUrl.toHttpUrlOrNull() ?: return false
    if (url.scheme != server.scheme || url.host != server.host || url.port != server.port) return false
    val root = server.encodedPath.trimEnd('/') + "/api/"
    val endpoint = url.encodedPath.removePrefix(root)
    return url.encodedPath.startsWith(root) &&
        (Regex("camera_proxy(?:_stream)?/camera\\.[a-z0-9_]+").matches(endpoint) ||
            // UniFi Protect event snapshots from its media source: same origin, same session.
            Regex("unifiprotect/thumbnail/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+").matches(endpoint))
}

internal class CameraImageCredentials(
    val serverUrl: String,
    val accessToken: String,
    val refreshAfterUnauthorized: () -> String? = { null },
)

/** Applies to every Coil camera image, including vacuum maps and the last-frame fallback.
 * Cached entity_picture URLs contain short-lived camera tokens. Authenticate the image using
 * the current HA session instead, so an old URL cannot keep submitting an expired camera token.
 * OkHttp handles redirects and strips Authorization when the origin changes.
 */
internal class HomeAssistantCameraImageInterceptor(
    private val credentials: (HttpUrl) -> CameraImageCredentials?,
) : Interceptor {
    private val rejectedSessions = ConcurrentHashMap<String, String>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (original.method != "GET") return chain.proceed(original)
        val auth = credentials(original.url) ?: return chain.proceed(original)
        if (!isHomeAssistantCameraImage(original.url, auth.serverUrl)) return chain.proceed(original)
        val origin = original.url.resolve("/").toString()
        if (rejectedSessions[origin] == auth.accessToken) {
            throw IOException("Camera image session was rejected; waiting for a renewed login")
        }

        fun authenticated(token: String): Request = original.newBuilder()
            .url(original.url.newBuilder().removeAllQueryParameters("token").build())
            .header("Authorization", "Bearer $token")
            .build()

        val response = chain.proceed(authenticated(auth.accessToken))
        // A permission denial is not an expired session. Never refresh/retry on 403 or retry twice.
        if (response.code != 401 ||
            !isHomeAssistantCameraImage(response.request.url, auth.serverUrl)
        ) return response
        val renewed = try {
            auth.refreshAfterUnauthorized()
        } catch (error: Exception) {
            response.close()
            throw error
        }
        if (renewed.isNullOrBlank() || renewed == auth.accessToken) {
            rejectedSessions[origin] = auth.accessToken
            return response
        }
        response.close()
        return chain.proceed(authenticated(renewed)).also {
            if (it.code == 401 && isHomeAssistantCameraImage(it.request.url, auth.serverUrl)) {
                rejectedSessions[origin] = renewed
            }
        }
    }
}
