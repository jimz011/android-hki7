package com.jimz011apps.hki7.data

import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl

/** Called on OkHttp's worker thread, never the UI thread. Credentials stay scoped to one home. */
internal fun loadCameraImageCredentials(
    prefs: PreferencesManager,
    url: HttpUrl,
): CameraImageCredentials? = runBlocking {
    val instance = prefs.activeHomeAssistantInstance.first() ?: return@runBlocking null
    val serverUrl = listOfNotNull(instance.externalUrl, instance.internalUrl)
        .firstOrNull { isHomeAssistantCameraImage(url, it) } ?: return@runBlocking null
    val scoped = prefs.forInstance(instance.id)
    var token = instance.accessToken
    if (isKnownExpiredWithoutRefreshToken(
            token, instance.refreshToken, instance.accessTokenExpiry, System.currentTimeMillis()
        )
    ) throw IOException("Camera image requires a valid Home Assistant session")

    suspend fun refresh(expected: String?): String? = when (
        val result = HomeAssistantAuthRefreshCoordinator.refresh(serverUrl, scoped, expected)
    ) {
        is CoordinatedTokenRefreshResult.Success -> result.accessToken
        else -> null
    }
    if (shouldRefreshBeforeAuthenticatedWork(
            instance.refreshToken, instance.accessTokenExpiry, System.currentTimeMillis()
        )
    ) token = refresh(token)
    val current = token?.takeIf { it.isNotBlank() }
        ?: throw IOException("Camera image requires a valid Home Assistant session")
    CameraImageCredentials(serverUrl, current) {
        // Reuse the app's serialized refresh, including a token another image already renewed.
        runBlocking {
            if (scoped.refreshToken.first().isNullOrBlank()) null else refresh(current)
        }
    }
}
