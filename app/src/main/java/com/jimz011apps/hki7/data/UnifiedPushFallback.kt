package com.jimz011apps.hki7.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jimz011apps.hki7.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

/*
 * Optional backup delivery without Google: UnifiedPush, with a push app the user installs
 * (ntfy, for example) holding the connection instead of HKI 7.
 *
 * Home Assistant's mobile_app integration POSTs a notification as JSON to the registration's
 * `push_url` whenever the local push channel is absent, or doesn't confirm within ten seconds. A
 * UnifiedPush endpoint takes any POST body and hands it to the app, so the endpoint itself is
 * registered as `push_url` and no gateway is needed. The body is Home Assistant's own JSON, not
 * Web Push encrypted: the push server can read it.
 *
 * A push that was received locally but whose confirmation got lost is sent again here with the same
 * `hass_confirm_id`, which [PushInbox] refuses as a duplicate.
 */

/** What the settings page shows for one home. */
data class PushFallbackHome(
    val endpoint: String? = null,
    /** Home Assistant has accepted [endpoint] as this device's `push_url`. */
    val accepted: Boolean = false,
    val failed: Boolean = false
) {
    val host: String? get() = endpoint?.let { runCatching { URI(it).host }.getOrNull() }
}

/**
 * The address to give Home Assistant for [endpoint]. ntfy marks its endpoints with `?up=1`, and a
 * server with subscriber based rate limiting (ntfy.sh) answers 507 to such a request when it comes
 * from the subscriber's own IP address, which is what Home Assistant and a phone on the same home
 * network share. ntfy delivers the message the same without the mark; `firebase=no` then keeps it
 * from also being passed on through Google, as the mark did.
 */
internal fun homeAssistantPushUrl(endpoint: String): String =
    if (endpoint.substringAfter('?', "") == "up=1") endpoint.substringBefore('?') + "?firebase=no" else endpoint

/** The registration's `app_data`: always the local channel, and the backup when there is one. */
internal fun pushAppData(endpoint: String?, token: String?): JsonObject = buildJsonObject {
    put("push_websocket_channel", true)
    if (endpoint != null && token != null) {
        put("push_url", homeAssistantPushUrl(endpoint))
        put("push_token", token)
    }
}

/**
 * The notification in a backup push, as the local channel would have delivered it, or null when
 * it isn't one. [token] is the `push_token` only Home Assistant (and the push server) knows: an
 * endpoint accepts a POST from anyone, so a body without it is not from this home.
 */
internal fun parseFallbackPush(body: ByteArray, token: String?): JsonObject? {
    if (token.isNullOrBlank()) return null
    val event = runCatching { appJson.parseToJsonElement(body.decodeToString()) as? JsonObject }.getOrNull() ?: return null
    if ((event["push_token"] as? JsonPrimitive)?.contentOrNull != token) return null
    return JsonObject(event - "push_token" - "registration_info")
}

object UnifiedPushFallback {
    private const val UNREGISTERED = "UNREGISTERED"
    private val mutex = Mutex()
    private val _homes = MutableStateFlow<Map<String, PushFallbackHome>>(emptyMap())

    /** By home id. Filled by [refresh]. */
    val homes: StateFlow<Map<String, PushFallbackHome>> = _homes

    /** Kept apart from the settings: an endpoint belongs to this installation, never to a backup. */
    private fun store(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences("push_fallback", Context.MODE_PRIVATE)

    private fun SharedPreferences.endpoint(home: String) = getString("endpoint_$home", null)
    private fun SharedPreferences.accepted(home: String) = getString("accepted_$home", null)
    private fun SharedPreferences.token(home: String) = getString("token_$home", null)
    private fun SharedPreferences.failure(home: String) = getString("failure_$home", null)

    /** Every home ever registered with the push app and not removed since. */
    private fun SharedPreferences.registeredHomes(): Set<String> =
        all.keys.filter { it.startsWith("token_") }.map { it.removePrefix("token_") }.toSet()

    fun refresh(context: Context) {
        val store = store(context)
        _homes.value = store.registeredHomes().associateWith { home ->
            val endpoint = store.endpoint(home)
            PushFallbackHome(
                endpoint = endpoint,
                accepted = endpoint != null && store.accepted(home) == endpoint,
                failed = store.failure(home) != null
            )
        }
    }

    /** The push apps installed on this device, by package name. */
    fun distributors(context: Context): List<String> =
        UnifiedPush.getDistributors(context).filter { it != context.packageName }

    fun savedDistributor(context: Context): String? = UnifiedPush.getSavedDistributor(context)

    /** What to register with Home Assistant for [home] right now. */
    internal fun appData(context: Context, home: String?): JsonObject {
        val store = store(context)
        return if (home == null) pushAppData(null, null) else pushAppData(store.endpoint(home), store.token(home))
    }

    /** Home Assistant took [appData] for [home]. */
    internal fun onAccepted(context: Context, home: String?, appData: JsonObject) {
        if (home == null) return
        val store = store(context)
        val endpoint = store.endpoint(home)
        store.edit {
            if ("push_url" !in appData) {
                remove("accepted_$home")
            } else if (endpoint != null && pushAppData(endpoint, store.token(home)) == appData) {
                // Only when it is still the current one: it may have changed while the request ran.
                putString("accepted_$home", endpoint)
            }
        }
        refresh(context)
    }

    suspend fun enable(context: Context, distributor: String) {
        mutex.withLock {
            val store = store(context)
            store.edit {
                store.all.keys.filter { it.startsWith("failure_") || it.startsWith("endpoint_") }.forEach { remove(it) }
            }
            UnifiedPush.saveDistributor(context, distributor)
            PreferencesManager(context.applicationContext).saveUnifiedPushEnabled(true)
            PushDiagnostics.record("unifiedpush.enabled", detail = "app=$distributor")
        }
        val _ = reconcile(context, registerAgain = true)
    }

    suspend fun disable(context: Context) {
        PreferencesManager(context.applicationContext).saveUnifiedPushEnabled(false)
        PushDiagnostics.record("unifiedpush.disabled")
        if (!reconcile(context)) requestSync(context)
    }

    /**
     * Brings the push app's registrations and Home Assistant's `push_url` in line with the
     * settings: one endpoint per home that wants notifications, none for any other. Safe to call
     * at any time. Returns false when a home could not be told and it should be tried again.
     */
    suspend fun reconcile(context: Context, registerAgain: Boolean = false): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val prefs = PreferencesManager(context.applicationContext)
            val store = store(context)
            val instances = prefs.homeAssistantInstances.first()
            val wanted = if (!prefs.unifiedPushEnabled.first()) emptyList()
                else instances.filter { it.isAuthenticated && it.notificationsEnabled }

            (store.registeredHomes() - wanted.map { it.id }.toSet()).forEach { home ->
                // Forgotten here first, so the push app's reply isn't taken for its own decision.
                store.edit { remove("endpoint_$home"); remove("failure_$home"); remove("token_$home") }
                UnifiedPush.unregister(context, home)
            }
            if (wanted.isNotEmpty() && UnifiedPush.getSavedDistributor(context) != null) {
                wanted.forEach { home ->
                    // Removed in the push app itself: left alone until it is switched on again here.
                    if (store.failure(home.id) == UNREGISTERED) return@forEach
                    if (registerAgain || store.endpoint(home.id) == null) {
                        if (store.token(home.id) == null) {
                            store.edit { putString("token_${home.id}", UUID.randomUUID().toString()) }
                        }
                        UnifiedPush.register(context, home.id, "HKI 7 · ${home.name}")
                    }
                }
            }
            refresh(context)

            instances.filter { it.isAuthenticated && !it.mobileAppWebhookId.isNullOrBlank() }
                .filter { store.endpoint(it.id) != store.accepted(it.id) }
                .map { tellHomeAssistant(context, prefs, it) }
                .all { it }
        }
    }

    private suspend fun tellHomeAssistant(
        context: Context,
        prefs: PreferencesManager,
        home: HomeAssistantInstance
    ): Boolean {
        val url = resolveHomeAssistantUrl(
            home.externalUrl, home.internalUrl, home.homeSsids, currentWifiSsid(context)
        ) ?: return true
        val client = HomeAssistantClient(url, home.accessToken.orEmpty())
        val ok = try {
            DeviceTelemetryReporter(context.applicationContext, prefs.forInstance(home.id))
                .syncPushRegistration(client, url, prefs.mobileDeviceName.first())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PushDiagnostics.record("unifiedpush.registration", home.id, detail = PushDiagnostics.describe(e))
            false
        } finally {
            client.dispose()
        }
        PushDiagnostics.record("unifiedpush.registration", home.id, detail = if (ok) "accepted by Home Assistant" else "failed, will retry")
        return ok
    }

    internal fun onEndpoint(context: Context, home: String, endpoint: String) {
        val store = store(context)
        // Switched off while the push app was still answering.
        if (store.token(home) == null) return
        PushDiagnostics.record("unifiedpush.endpoint", home, detail = "received")
        store.edit { putString("endpoint_$home", endpoint); remove("failure_$home") }
        refresh(context)
        requestSync(context)
    }

    internal fun onFailed(context: Context, home: String, reason: String) {
        PushDiagnostics.record("unifiedpush.failed", home, detail = "reason=$reason")
        store(context).edit { putString("failure_$home", reason) }
        refresh(context)
    }

    internal fun onUnregistered(context: Context, home: String) {
        val store = store(context)
        if (store.endpoint(home) == null) return
        store.edit { remove("endpoint_$home") }
        onFailed(context, home, UNREGISTERED)
        requestSync(context)
    }

    /** Stores a push from the push app; the pipeline shows it, like one from the local channel. */
    internal suspend fun receive(context: Context, home: String, body: ByteArray) {
        val prefs = PreferencesManager(context.applicationContext)
        val instance = prefs.homeAssistantInstances.first().firstOrNull { it.id == home }
        if (instance == null || !instance.notificationsEnabled || !prefs.unifiedPushEnabled.first()) {
            PushDiagnostics.record("unifiedpush.ignored", home, detail = "notifications off for this home")
            return
        }
        val event = parseFallbackPush(body, store(context).token(home))
        if (event == null) {
            PushDiagnostics.record("unifiedpush.ignored", home, detail = "not from this Home Assistant, or cut off (${body.size} bytes)")
            return
        }
        val delivery = PushDelivery.from(event, home, instance.name)
        PushDiagnostics.record("unifiedpush.received", home, delivery.id)
        PushPipeline.get(context).intake(delivery)
        PushFlushWorker.enqueue(context)
    }

    /**
     * Posts a labelled test notification to [home]'s endpoint the way Home Assistant does. Returns
     * null when the push server took it, else a short reason. It doesn't involve Home Assistant.
     */
    suspend fun sendTest(context: Context, home: String): String? = withContext(Dispatchers.IO) {
        val store = store(context)
        val endpoint = store.endpoint(home) ?: return@withContext "—"
        val body = buildJsonObject {
            put("title", "HKI 7")
            put("message", context.getString(R.string.push_fallback_test_message))
            put("push_token", store.token(home))
        }
        try {
            val connection = URL(homeAssistantPushUrl(endpoint)).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
                val status = connection.responseCode
                PushDiagnostics.record("unifiedpush.test", home, detail = "HTTP $status")
                if (status in 200..299) null else "HTTP $status"
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            PushDiagnostics.record("unifiedpush.test", home, detail = PushDiagnostics.describe(e))
            PushDiagnostics.describe(e)
        }
    }

    /** [reconcile] as soon as there is a network, retried with backoff. */
    fun requestSync(context: Context) {
        val request = OneTimeWorkRequestBuilder<PushFallbackSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        val _ = WorkManager.getInstance(context)
            .enqueueUniqueWork("hki7_push_fallback_sync", ExistingWorkPolicy.REPLACE, request)
    }
}

/** Keeps Home Assistant's registration in step with the push app's endpoint. */
class PushFallbackSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when {
        UnifiedPushFallback.reconcile(applicationContext) -> Result.success()
        // The periodic telemetry job keeps trying after this.
        runAttemptCount >= 6 -> Result.failure()
        else -> Result.retry()
    }
}

/**
 * Keeps the process alive until the pushes in the inbox are shown, pictures included. A push app
 * only wakes HKI 7 for a moment, and the persistent connection need not be running.
 */
class PushFlushWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val pipeline = PushPipeline.get(applicationContext)
        pipeline.start()
        val _ = withTimeoutOrNull(60.seconds) { pipeline.awaitIdle() }
        return Result.success()
    }

    companion object {
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<PushFlushWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            val _ = WorkManager.getInstance(context)
                .enqueueUniqueWork("hki7_push_flush", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}

/** Receives the push app's events, through the UnifiedPush connector library. */
class UnifiedPushService : PushService() {
    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        // A temporary endpoint is a stand-in while the push app is unavailable; Home Assistant
        // keeps the real one.
        if (!endpoint.temporary) UnifiedPushFallback.onEndpoint(applicationContext, instance, endpoint.url)
    }

    override fun onMessage(message: PushMessage, instance: String) {
        // Blocking on purpose: nothing keeps the process alive after this returns, so the push has
        // to be on disk by then. It is one small file.
        val stored = runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(5.seconds) { UnifiedPushFallback.receive(applicationContext, instance, message.content) }
        }
        if (stored == null) PushDiagnostics.record("unifiedpush.timeout", instance)
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) =
        UnifiedPushFallback.onFailed(applicationContext, instance, reason.name)

    override fun onUnregistered(instance: String) = UnifiedPushFallback.onUnregistered(applicationContext, instance)

    override fun onTempUnavailable(instance: String) =
        PushDiagnostics.record("unifiedpush.unavailable", instance, detail = "push app reports a temporary outage")
}
