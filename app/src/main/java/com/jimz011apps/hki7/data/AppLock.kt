package com.jimz011apps.hki7.data

import android.content.Context
import android.os.SystemClock
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * App lock and page locks.
 *
 * Everything lives in its own on-device store, keyed by the active home login, and is never put in
 * the main settings store. That keeps it out of backups, out of Family Sharing pushes and off the
 * Home Assistant server: only the person signed in on this device can set or change it, from their
 * own Settings. The PIN itself is never stored — only a salted PBKDF2 hash of it.
 */
private val Context.appLockStore: DataStore<Preferences> by preferencesDataStore(name = "app_lock")

data class AppLockConfig(
    val pinSet: Boolean = false,
    val biometrics: Boolean = false,
    val appLock: Boolean = false,
    /** Seconds the app may be in the background before it locks again. */
    val delaySeconds: Int = 0,
    val lockedPages: Set<String> = emptySet(),
) {
    fun pageLocked(key: String?) = pinSet && key != null && key in lockedPages
}

val APP_LOCK_DELAYS = listOf(0, 30, 60, 300, 900)

object AppLockStore {
    private fun key(home: String, name: String) = stringPreferencesKey("$home/$name")
    private fun store(context: Context) = context.applicationContext.appLockStore

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun configFlow(context: Context): Flow<AppLockConfig> = activeHome(context).flatMapLatest { home ->
        store(context).data.map { p ->
            val pinSet = !p[key(home, "pin_hash")].isNullOrBlank()
            AppLockConfig(
                pinSet = pinSet,
                biometrics = pinSet && p[key(home, "biometrics")] == "1",
                appLock = pinSet && p[key(home, "app_lock")] == "1",
                delaySeconds = p[key(home, "delay")]?.toIntOrNull() ?: 0,
                lockedPages = p[key(home, "pages")].orEmpty().split('\n').filter { it.isNotBlank() }.toSet(),
            )
        }
    }

    suspend fun current(context: Context): AppLockConfig = configFlow(context).first()

    suspend fun setPin(context: Context, pin: String) {
        val home = activeHome(context).first()
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        store(context).edit { p ->
            p[key(home, "pin_salt")] = salt.toHex()
            p[key(home, "pin_hash")] = hashPin(pin, salt).toHex()
        }
    }

    suspend fun verifyPin(context: Context, pin: String): Boolean {
        val home = activeHome(context).first()
        val p = store(context).data.first()
        val salt = p[key(home, "pin_salt")]?.hexToBytes() ?: return false
        val expected = p[key(home, "pin_hash")]?.hexToBytes() ?: return false
        return MessageDigest.isEqual(expected, hashPin(pin, salt))
    }

    /** Removes the PIN and everything that depends on it. */
    suspend fun clear(context: Context) {
        val home = activeHome(context).first()
        store(context).edit { p ->
            listOf("pin_salt", "pin_hash", "biometrics", "app_lock", "delay", "pages").forEach { p.remove(key(home, it)) }
        }
    }

    suspend fun setBiometrics(context: Context, on: Boolean) = put(context, "biometrics", if (on) "1" else "0")
    suspend fun setAppLock(context: Context, on: Boolean) = put(context, "app_lock", if (on) "1" else "0")
    suspend fun setDelay(context: Context, seconds: Int) = put(context, "delay", seconds.toString())

    suspend fun setPageLocked(context: Context, page: String, locked: Boolean) {
        val home = activeHome(context).first()
        store(context).edit { p ->
            val pages = p[key(home, "pages")].orEmpty().split('\n').filter { it.isNotBlank() }.toMutableSet()
            if (locked) pages += page else pages -= page
            p[key(home, "pages")] = pages.sorted().joinToString("\n")
        }
    }

    private suspend fun put(context: Context, name: String, value: String) {
        val home = activeHome(context).first()
        store(context).edit { it[key(home, name)] = value }
    }

    internal fun hashPin(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 60_000, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

/**
 * What is unlocked right now. Held only in memory, so killing the app locks everything again; going
 * to the background for longer than the configured delay does too.
 */
object AppLockSession {
    private val _appUnlocked = MutableStateFlow(false)
    val appUnlocked: StateFlow<Boolean> = _appUnlocked
    private val _unlockedPages = MutableStateFlow<Set<String>>(emptySet())
    val unlockedPages: StateFlow<Set<String>> = _unlockedPages

    private var backgroundedAt = 0L
    private var failures = 0
    private var lockedOutUntil = 0L

    fun unlockApp() { _appUnlocked.value = true; failures = 0 }
    fun unlockPage(key: String) { _unlockedPages.update { it + key }; failures = 0 }

    fun onBackground() { backgroundedAt = SystemClock.elapsedRealtime() }

    fun onForeground(delaySeconds: Int) {
        if (backgroundedAt == 0L) return
        if (SystemClock.elapsedRealtime() - backgroundedAt >= delaySeconds * 1000L) {
            _appUnlocked.value = false
            _unlockedPages.value = emptySet()
        }
        backgroundedAt = 0L
    }

    /** Milliseconds left before another PIN may be tried, 0 when it may be tried now. */
    fun lockoutRemaining(): Long = (lockedOutUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0)

    /** Counts a wrong PIN; from the fifth in a row each one costs a growing wait. */
    fun recordFailure() {
        failures++
        if (failures >= 5) {
            val seconds = 30L shl (failures - 5).coerceAtMost(5)
            lockedOutUntil = SystemClock.elapsedRealtime() + seconds * 1000
        }
    }
}

private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
private fun String.hexToBytes(): ByteArray? = runCatching {
    ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}.getOrNull()
