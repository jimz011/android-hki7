package com.jimz011apps.hki7.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.random.Random

/**
 * An Authentik app password: it signs HKI 7 in to the services behind Authentik without anyone
 * having to visit the login page when a session runs out.
 *
 * Authentik's proxy accepts the app password as HTTP Basic and answers with the same session
 * cookie a browser login gets. So the password is only sent when a session has to be renewed, and
 * everything else (widgets, pictures, video, sockets, in-app pages) keeps using the cookie, which
 * also leaves the Authorization header free for services with a login of their own.
 */
data class AppPassword(
    val username: String = "",
    val password: String = "",
    /** Addresses ([appPasswordOrigin]) the password may be sent to. */
    val origins: Set<String> = emptySet(),
) {
    val isConfigured: Boolean get() = username.isNotBlank() && password.isNotBlank()
}

/** "https://host:port" of a service the password may go to; null without https, which would expose it. */
fun appPasswordOrigin(url: String): String? =
    normalizeServiceUrl(url).toHttpUrlOrNull()?.takeIf { it.isHttps }?.let { "https://${it.host}:${it.port}" }

private val Context.appPasswordStore: DataStore<Preferences> by preferencesDataStore(name = "authentik_app_password")

/** Kept per home on this device only, like the other connected apps; the password is encrypted. */
object AppPasswordStore {
    private fun key(home: String, name: String) = stringPreferencesKey("$home/$name")
    private fun store(context: Context) = context.applicationContext.appPasswordStore

    @OptIn(ExperimentalCoroutinesApi::class)
    fun configFlow(context: Context): Flow<AppPassword> = activeHome(context).flatMapLatest { home ->
        store(context).data.map { p ->
            AppPassword(
                username = p[key(home, "username")].orEmpty(),
                password = p[key(home, "password")]?.let { runCatching { AppPasswordCipher.decrypt(it) }.getOrNull() }.orEmpty(),
                origins = p[key(home, "origins")].orEmpty().split('\n').filter { it.isNotBlank() }.toSet(),
            )
        }
    }

    suspend fun save(context: Context, config: AppPassword) {
        val home = activeHome(context).first()
        val encrypted = AppPasswordCipher.encrypt(config.password)
        store(context).edit { p ->
            p[key(home, "username")] = config.username
            p[key(home, "password")] = encrypted
            p[key(home, "origins")] = config.origins.joinToString("\n")
        }
        AppPasswordAuth.set(config)
    }

    suspend fun clear(context: Context) {
        val home = activeHome(context).first()
        store(context).edit { p -> listOf("username", "password", "origins").forEach { p.remove(key(home, it)) } }
        AppPasswordAuth.set(AppPassword())
    }
}

/** AES-GCM with a key that never leaves the Android Keystore. */
private object AppPasswordCipher {
    private const val ALIAS = "hki7-authentik-app-password"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val IV_BYTES = 12

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }
    }

    fun encrypt(text: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()))
    }

    fun decrypt(text: String): String {
        val bytes = Base64.getDecoder().decode(text)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        }
        return String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES))
    }
}

/** The active home's app password, where the (blocking) session renewals can reach it. */
internal object AppPasswordAuth {
    @Volatile private var current = AppPassword()
    private val loaded = CountDownLatch(1)
    @Volatile private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            AppPasswordStore.configFlow(context).catch { loaded.countDown() }.collect { set(it) }
        }
    }

    fun set(config: AppPassword) {
        current = config
        loaded.countDown()
    }

    /** The app password when it may be sent to [url]; waits for it to be read just after app start. */
    fun forUrl(url: String): AppPassword? {
        val origin = appPasswordOrigin(url) ?: return null
        if (started) loaded.await(3, TimeUnit.SECONDS)
        return current.takeIf { it.isConfigured && origin in it.origins }
    }
}

internal enum class AppPasswordResult {
    SIGNED_IN,
    /** Authentik is there, but does not accept the password for this service. */
    REFUSED,
    /** Something other than Authentik's proxy answered, so the password was not sent. */
    NOT_AUTHENTIK,
}

/**
 * Signs in to the service at [url] with [credentials] and hands Authentik's session cookie to
 * [store]. First asks without the password, and only sends it to an address that turns out to be
 * Authentik's proxy. Throws when the network fails.
 */
internal fun appPasswordSignIn(
    url: String,
    credentials: AppPassword,
    store: (url: String, cookie: String) -> Unit = { at, cookie ->
        val manager = android.webkit.CookieManager.getInstance()
        manager.setCookie(at, cookie)
        manager.flush()
    },
): AppPasswordResult {
    val root = URL(URL(url), "/")
    val isAuthentik = request(root, null) { connection ->
        connection.responseCode in 300..399 && connection.getHeaderField("Location").orEmpty().let {
            "outpost.goauthentik.io" in it || "/application/o/authorize" in it
        }
    }
    if (!isAuthentik) return AppPasswordResult.NOT_AUTHENTIK
    val login = Base64.getEncoder().encodeToString("${credentials.username}:${credentials.password}".toByteArray())
    // For a minute, Authentik answers a login it has just seen from a cache: without a new session,
    // and passing the header on to the service. The scheme's case is free to choose, so vary it.
    repeat(3) {
        val scheme = "basic".map { c -> if (Random.nextBoolean()) c.uppercaseChar() else c }.joinToString("")
        val cookie = request(root, "$scheme $login") { connection ->
            if (connection.responseCode in 300..399 && "goauthentik.io" in connection.getHeaderField("Location").orEmpty()) {
                return AppPasswordResult.REFUSED
            }
            connection.headerFields.entries.filter { it.key?.equals("Set-Cookie", true) == true }
                .flatMap { it.value }.firstOrNull { it.startsWith("authentik_proxy_") }
        }
        if (cookie != null) {
            store(root.toString(), cookie)
            return AppPasswordResult.SIGNED_IN
        }
    }
    return AppPasswordResult.REFUSED
}

private inline fun <T> request(url: URL, authorization: String?, read: (HttpURLConnection) -> T): T {
    val connection = (url.openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 10_000
        readTimeout = 15_000
        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) HKI7")
        setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*")
        if (authorization != null) setRequestProperty("Authorization", authorization)
    }
    try {
        return read(connection)
    } finally {
        connection.disconnect()
    }
}
