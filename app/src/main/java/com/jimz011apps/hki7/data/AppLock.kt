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
    /** Pages with a PIN of their own instead of the app PIN. */
    val pagePins: Set<String> = emptySet(),
    /** Seconds a page may be left before it locks again; [PAGE_LOCK_WITH_APP] follows the app. */
    val pageDelays: Map<String, Int> = emptyMap(),
) {
    fun pageLocked(key: String?) = key != null && key in lockedPages && (pinSet || key in pagePins)
    fun pageDelay(key: String) = pageDelays[key] ?: 0
}

val APP_LOCK_DELAYS = listOf(0, 30, 60, 300, 900)
private const val BACKGROUND_GRACE_MS = 5_000L

/** A page lock that only locks again together with the app (after the app lock delay). */
const val PAGE_LOCK_WITH_APP = -1
val PAGE_LOCK_DELAYS = listOf(0, 30, 60, 300, 900, PAGE_LOCK_WITH_APP)

object AppLockStore {
    private fun key(home: String, name: String) = stringPreferencesKey("$home/$name")
    private fun store(context: Context) = context.applicationContext.appLockStore

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun configFlow(context: Context): Flow<AppLockConfig> = activeHome(context).flatMapLatest { home ->
        store(context).data.map { p ->
            val pinSet = !p[key(home, "pin_hash")].isNullOrBlank()
            val pinPrefix = "$home/page_pin_hash:"
            val delayPrefix = "$home/page_delay:"
            val all = p.asMap()
            AppLockConfig(
                pagePins = all.keys.mapNotNull { k -> k.name.takeIf { it.startsWith(pinPrefix) }?.removePrefix(pinPrefix) }.toSet(),
                pageDelays = all.entries.mapNotNull { (k, v) ->
                    k.name.takeIf { it.startsWith(delayPrefix) }?.removePrefix(delayPrefix)?.let { page -> (v as? String)?.toIntOrNull()?.let { page to it } }
                }.toMap(),
                pinSet = pinSet,
                biometrics = pinSet && p[key(home, "biometrics")] == "1",
                appLock = pinSet && p[key(home, "app_lock")] == "1",
                delaySeconds = p[key(home, "delay")]?.toIntOrNull() ?: 0,
                lockedPages = p[key(home, "pages")].orEmpty().split('\n').filter { it.isNotBlank() }.toSet(),
            )
        }
    }

    suspend fun current(context: Context): AppLockConfig = configFlow(context).first()

    /** Sets the app PIN, or with [page] that page's own PIN. */
    suspend fun setPin(context: Context, pin: String, page: String? = null) {
        val home = activeHome(context).first()
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val suffix = page?.let { ":$it" }.orEmpty()
        val prefix = if (page != null) "page_" else ""
        store(context).edit { p ->
            p[key(home, "${prefix}pin_salt$suffix")] = salt.toHex()
            p[key(home, "${prefix}pin_hash$suffix")] = hashPin(pin, salt).toHex()
        }
    }

    /** Checks [pin] against [page]'s own PIN when it has one, otherwise against the app PIN. */
    suspend fun verifyPin(context: Context, pin: String, page: String? = null): Boolean {
        val home = activeHome(context).first()
        val p = store(context).data.first()
        val own = page?.takeIf { p[key(home, "page_pin_hash:$it")] != null }
        val salt = p[key(home, if (own != null) "page_pin_salt:$own" else "pin_salt")]?.hexToBytes() ?: return false
        val expected = p[key(home, if (own != null) "page_pin_hash:$own" else "pin_hash")]?.hexToBytes() ?: return false
        return MessageDigest.isEqual(expected, hashPin(pin, salt))
    }

    /** Drops a page's own PIN, so it uses the app PIN again. */
    suspend fun clearPagePin(context: Context, page: String) {
        val home = activeHome(context).first()
        store(context).edit { p ->
            p.remove(key(home, "page_pin_salt:$page"))
            p.remove(key(home, "page_pin_hash:$page"))
        }
    }

    suspend fun setPageDelay(context: Context, page: String, seconds: Int) = put(context, "page_delay:$page", seconds.toString())

    /** Removes the app PIN and everything that depends on it; pages with a PIN of their own stay locked. */
    suspend fun clear(context: Context) {
        val home = activeHome(context).first()
        store(context).edit { p ->
            listOf("pin_salt", "pin_hash", "biometrics", "app_lock", "delay").forEach { p.remove(key(home, it)) }
            val own = p.asMap().keys.mapNotNull { k -> k.name.takeIf { it.startsWith("$home/page_pin_hash:") }?.removePrefix("$home/page_pin_hash:") }.toSet()
            val pages = p[key(home, "pages")].orEmpty().split('\n').filter { it.isNotBlank() && it in own }
            if (pages.isEmpty()) p.remove(key(home, "pages")) else p[key(home, "pages")] = pages.joinToString("\n")
        }
    }

    /** Turns a page lock off and forgets its own PIN and timer. */
    suspend fun removePageLock(context: Context, page: String) {
        setPageLocked(context, page, false)
        val home = activeHome(context).first()
        store(context).edit { p ->
            listOf("page_pin_salt:$page", "page_pin_hash:$page", "page_delay:$page").forEach { p.remove(key(home, it)) }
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
    /** When each unlocked page was last left (swiped away, closed or the app backgrounded). */
    private val leftAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Pages that were on screen when the app went to the background. */
    private val leftByBackground = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun unlockApp() { _appUnlocked.value = true; failures = 0 }
    fun unlockPage(key: String) { _unlockedPages.update { it + key }; leftAt.remove(key); failures = 0 }

    /**
     * A page went off screen. One that locks immediately is locked right now: the pagers keep it
     * composed, so leaving that until it comes back let its contents slide in before the lock.
     * Any other delay starts counting.
     */
    fun pageLeft(key: String, delaySeconds: Int) {
        if (key !in _unlockedPages.value) return
        if (delaySeconds == 0) {
            leftAt.remove(key)
            _unlockedPages.update { it - key }
        } else leftAt.putIfAbsent(key, SystemClock.elapsedRealtime())
    }

    /** Locks a page that is still off screen once its timer has run out. */
    fun relockIfDue(key: String, delaySeconds: Int) {
        if (!relockDue(key, delaySeconds)) return
        leftAt.remove(key)
        _unlockedPages.update { it - key }
    }

    /** A page came back on screen: lock it again if it was away for longer than its timer. */
    fun pageEntered(key: String, delaySeconds: Int) {
        val left = leftAt.remove(key) ?: return
        if (delaySeconds != PAGE_LOCK_WITH_APP && SystemClock.elapsedRealtime() - left >= delaySeconds * 1000L) {
            _unlockedPages.update { it - key }
        }
    }

    /**
     * Whether [key] was away longer than its timer, so it must show its lock on the way back. Read
     * during composition so the page never draws its contents for a frame before [pageEntered]
     * relocks it in an effect.
     */
    fun relockDue(key: String, delaySeconds: Int): Boolean {
        if (key !in _unlockedPages.value) return false
        val left = leftAt[key] ?: return false
        return delaySeconds != PAGE_LOCK_WITH_APP && SystemClock.elapsedRealtime() - left >= delaySeconds * 1000L
    }

    fun onBackground() {
        val now = SystemClock.elapsedRealtime()
        backgroundedAt = now
        _unlockedPages.value.forEach { page -> if (leftAt.putIfAbsent(page, now) == null) leftByBackground += page }
    }

    @Volatile private var authStartedAt = 0L

    /** The system auth prompt is opening; its device-credential screen backgrounds the app. */
    fun authStarting() { authStartedAt = SystemClock.elapsedRealtime() }

    fun onForeground(config: AppLockConfig) {
        if (backgroundedAt == 0L) return
        val now = SystemClock.elapsedRealtime()
        // Away because of our own unlock prompt: nothing to lock again.
        if (authStartedAt != 0L && authStartedAt >= backgroundedAt - 2_000) {
            synchronized(leftByBackground) { leftByBackground.forEach { leftAt.remove(it) }; leftByBackground.clear() }
            backgroundedAt = 0L
            return
        }
        // A few seconds of grace even for "immediately", so a glance at a notification or a
        // share sheet does not cost a PIN.
        val away = now - backgroundedAt
        val appRelocks = away >= maxOf(config.delaySeconds * 1000L, BACKGROUND_GRACE_MS)
        if (appRelocks) _appUnlocked.value = false
        val relock = _unlockedPages.value.filter { page ->
            val delay = config.pageDelay(page)
            if (delay == PAGE_LOCK_WITH_APP) appRelocks
            else if (page in leftByBackground) away >= maxOf(delay * 1000L, BACKGROUND_GRACE_MS)
            else now - (leftAt[page] ?: now) >= delay * 1000L
        }.toSet()
        _unlockedPages.update { it - relock }
        relock.forEach { leftAt.remove(it) }
        // The page that was open picks up where it was: its timer only ran while the app was away.
        synchronized(leftByBackground) {
            leftByBackground.forEach { leftAt.remove(it) }
            leftByBackground.clear()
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
