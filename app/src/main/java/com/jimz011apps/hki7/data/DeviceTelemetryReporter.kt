@file:Suppress("SpellCheckingInspection")

package com.jimz011apps.hki7.data

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.jimz011apps.hki7.BuildConfig
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * The name this device reports to Home Assistant: the user's own override, else Android's device
 * name, else the model. Shared by mobile_app telemetry and by family device reporting so one phone
 * never shows up under two different names.
 */
internal fun resolveHkiDeviceName(context: Context, configuredDeviceName: String?): String =
    configuredDeviceName?.takeIf { it.isNotBlank() }
        ?: Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        ?: Build.MODEL

/**
 * Reports device location + battery to Home Assistant via the mobile_app integration (webhook),
 * which creates persistent entities (device_tracker + sensors) that survive HA restarts.
 */
class DeviceTelemetryReporter(
    private val context: Context,
    private val prefs: PreferencesManager
) {
    private val reportingScopeKey: String get() = prefs.scopeId ?: "active"

    /**
     * Sends only the push part of the registration, for when the UnifiedPush endpoint changed.
     * False when Home Assistant could not be told. A device that isn't registered yet has nothing
     * to update: [report] registers it.
     */
    suspend fun syncPushRegistration(
        client: HomeAssistantClient,
        webhookBaseUrl: String,
        configuredDeviceName: String?
    ): Boolean {
        val webhookId = prefs.mobileAppWebhookId.first()?.takeIf { it.isNotBlank() } ?: return true
        val webhookUrl = prefs.mobileAppCloudhookUrl.first()?.takeIf { it.isNotBlank() }
            ?: "${webhookBaseUrl.removeSuffix("/")}/api/webhook/$webhookId"
        return updatePushRegistration(client, webhookUrl, webhookId, resolveDeviceName(configuredDeviceName)) {}
    }

    /**
     * Tells Home Assistant how this device takes notifications: the websocket push channel (which
     * also makes it create notify.mobile_app_<device> for registrations from before push support)
     * and the UnifiedPush backup, if any. `app_data` is replaced as a whole, so leaving the backup
     * out removes it. Once per process and change; harmless when already set.
     */
    private suspend fun updatePushRegistration(
        client: HomeAssistantClient,
        webhookUrl: String,
        webhookId: String,
        deviceName: String,
        log: (String) -> Unit
    ): Boolean {
        val home = prefs.scopeId ?: prefs.activeHomeAssistantInstance.first()?.id
        val appData = UnifiedPushFallback.appData(context, home)
        val key = "${home ?: "active"}:$webhookId"
        if (pushChannelEnsured[key] != appData) {
            val ok = post(client, webhookUrl, buildJsonObject {
                put("type", "update_registration")
                put("data", buildJsonObject {
                    put("app_version", BuildConfig.VERSION_NAME)
                    put("device_name", deviceName)
                    put("manufacturer", Build.MANUFACTURER)
                    put("model", Build.MODEL)
                    put("os_version", Build.VERSION.RELEASE)
                    put("app_data", appData)
                })
            }, "update_registration (push channel)", log)
            if (!ok) return false
            pushChannelEnsured[key] = appData
        }
        UnifiedPushFallback.onAccepted(context, home, appData)
        return true
    }

    /**
     * @param registrationUrl stable primary URL used as the registration identity (so switching
     *   between internal/external URLs does not re-register and create duplicate trackers).
     * @param webhookBaseUrl the URL to actually post telemetry to right now (internal on home Wi-Fi).
     * @param locationOnly official-app behavior for per-fix triggers (background location broadcasts,
     *   zone transitions, High Accuracy stream): post update_location only. Sensors — battery,
     *   charging, geocoded address — refresh solely on the periodic sensor cycle and explicit
     *   sensor events, never per fix.
     */
    suspend fun report(
        client: HomeAssistantClient,
        registrationUrl: String,
        webhookBaseUrl: String,
        configuredDeviceName: String? = null,
        providedLocation: Location? = null,
        freshLocation: Boolean = false,
        locationOnly: Boolean = false,
        lookupLocationIfMissing: Boolean = true,
        log: (String) -> Unit = {}
    ) {
        val now = System.currentTimeMillis()
        val forbiddenUntil = forbiddenTelemetryUntil[reportingScopeKey] ?: 0L
        if (forbiddenUntil > now) return
        if (forbiddenUntil != 0L) forbiddenTelemetryUntil.remove(reportingScopeKey, forbiddenUntil)
        if (webhookBaseUrl.isBlank()) {
            log("Telemetry skipped: no base URL")
            return
        }
        val deviceName = resolveDeviceName(configuredDeviceName)
        val slug = slugify(deviceName)

        val webhookId = ensureRegistered(client, registrationUrl, deviceName, log) ?: return
        val cloudhook = prefs.mobileAppCloudhookUrl.first()
        val webhookUrl = cloudhook?.takeIf { it.isNotBlank() }
            ?: "${webhookBaseUrl.removeSuffix("/")}/api/webhook/$webhookId"

        val batteryLevel = batteryLevel()
        val location = providedLocation ?: if (lookupLocationIfMissing) currentLocation(freshLocation) else null
        if (location == null) log("Telemetry: no location available (GPS/last-known both null)")

        if (locationOnly) {
            if (location != null) sendLocationUpdate(client, webhookUrl, location, batteryLevel, log)
            return
        }

        val charging = isCharging()
        val address = location?.let { geocodeThrottled(it) }
        val nextAlarmNow = nextAlarm()

        val _ = updatePushRegistration(client, webhookUrl, webhookId, deviceName, log)

        // Register sensors once per webhook (they persist in HA); plain state updates suffice after.
        // The marker carries SENSOR_SET_REVISION so a release that adds a sensor registers it on
        // devices that already registered the previous set, instead of never creating it at all.
        val panel = prefs.devicePanelSettings.first()
        val readings = readDevicePanel(context, panel)
        val sensorsMarker = sensorsRegistrationMarker(
            webhookId,
            panel.extraSensorsEnabled,
            panel.cameraStreamEnabled,
            SENSOR_SET_REVISION,
        )
        if (prefs.mobileAppSensorsWebhookId.first() != sensorsMarker) {
            val registered = registerSensors(
                client, webhookUrl, slug, deviceName, batteryLevel, charging, address, panel, readings, log,
            )
            if (registered) prefs.saveMobileAppSensorsRegistered(sensorsMarker)
            else log("Sensor registration incomplete; will retry on the next cycle")
        }

        // HA's update_sensor_states requires "type" on every entry (matching the registered type),
        // otherwise it rejects the whole payload with "required key not provided @ data[0]['type']".
        val sensorStates = buildJsonArray {
            add(buildJsonObject {
                put("unique_id", "${slug}_battery_level")
                put("type", "sensor")
                put("state", batteryLevel)
                put("icon", if (charging) "mdi:battery-charging" else "mdi:battery")
            })
            add(buildJsonObject {
                put("unique_id", "${slug}_charging")
                put("type", "binary_sensor")
                put("state", charging)
            })
            // Only when an address actually resolved — the official app never writes raw
            // coordinates here, and skipping the entry keeps HA's recorder free of churn from
            // GPS jitter (an omitted sensor simply keeps its previous state).
            add(buildJsonObject {
                put("unique_id", "${slug}_next_alarm")
                put("type", "sensor")
                put("state", nextAlarmNow?.timestamp ?: "unavailable")
                put("icon", "mdi:alarm")
                // Which app owns the alarm — the stock Clock, a third-party one, or a sleep
                // tracker. Useful for automations that should only act on the real wake-up alarm.
                nextAlarmNow?.packageName?.let {
                    put("attributes", buildJsonObject { put("package", it) })
                }
            })
            if (address != null) {
                add(buildJsonObject {
                    put("unique_id", "${slug}_geocoded_location")
                    put("type", "sensor")
                    put("state", address.take(255))
                    put("icon", "mdi:map-marker")
                })
            }
            if (panel.extraSensorsEnabled) {
                add(buildJsonObject {
                    put("unique_id", "${slug}_interactive")
                    put("type", "binary_sensor")
                    put("state", readings.interactive)
                    put("icon", "mdi:monitor")
                })
                add(buildJsonObject {
                    put("unique_id", "${slug}_screen_brightness")
                    put("type", "sensor")
                    put("state", readings.brightness)
                    put("icon", "mdi:brightness-6")
                })
                add(buildJsonObject {
                    put("unique_id", "${slug}_wifi_connection")
                    put("type", "sensor")
                    put("state", readings.wifiSsid)
                    put("icon", "mdi:wifi")
                })
                add(buildJsonObject {
                    put("unique_id", "${slug}_local_ip")
                    put("type", "sensor")
                    put("state", readings.localIp)
                    put("icon", "mdi:ip-network")
                })
            }
            if (panel.cameraStreamEnabled) {
                add(buildJsonObject {
                    put("unique_id", "${slug}_camera_stream_url")
                    put("type", "sensor")
                    put("state", readings.cameraUrl)
                    put("icon", "mdi:cctv")
                })
            }
        }
        val updatePayload = buildJsonObject {
            put("type", "update_sensor_states")
            put("data", sensorStates)
        }
        val (updateStatus, updateBody) = runCatching { client.postWebhook(webhookUrl, updatePayload) }
            .getOrElse { log("update_sensor_states failed: ${it.message}"); -1 to "" }
        if (updateStatus == 403) {
            pauseAfterForbidden("update_sensor_states", updateBody, log)
        }
        when {
            updateStatus !in 200..299 -> log("update_sensor_states -> HTTP $updateStatus")
            // HA returns 200 with a per-sensor body; an unrecognized sensor reports success=false.
            // Without re-registering here the entity stays frozen at its initial registered value.
            sensorsNeedReRegistration(updateBody) -> {
                log("HA doesn't recognize the sensors — re-registering and retrying")
                registerSensors(
                    client, webhookUrl, slug, deviceName, batteryLevel, charging, address, panel, readings, log,
                )
                prefs.saveMobileAppSensorsRegistered(sensorsMarker)
                val _ = runCatching { client.postWebhook(webhookUrl, updatePayload) }
            }
        }

        if (location != null) sendLocationUpdate(client, webhookUrl, location, batteryLevel, log)
    }

    /**
     * Posts update_location with the official app's gates:
     *  - fixes with accuracy worse than [MIN_ACCURACY_M] are disregarded entirely (a stationary
     *    device flip-flopping between Wi-Fi and cell fixes would otherwise wander in HA);
     *  - fixes not newer than the last one sent are skipped (fused's cached fix gets redelivered);
     *  - an identical repeat of the last sent coordinates isn't re-posted.
     */
    private suspend fun sendLocationUpdate(
        client: HomeAssistantClient,
        webhookUrl: String,
        location: Location,
        batteryLevel: Int,
        log: (String) -> Unit
    ) {
        if (!location.hasAccuracy() || location.accuracy > MIN_ACCURACY_M) {
            log("Location accuracy ${location.accuracy.toInt()}m exceeds ${MIN_ACCURACY_M}m, disregarding")
            return
        }
        val previous = lastSentLocations[reportingScopeKey]
        if (previous != null && location.time <= previous.time) return
        if (previous != null && location.latitude == previous.latitude && location.longitude == previous.longitude) {
            lastSentLocations[reportingScopeKey] = previous.copy(time = location.time)
            return
        }
        val sent = post(client, webhookUrl, buildJsonObject {
            put("type", "update_location")
            put("data", buildJsonObject {
                putJsonArray("gps") { add(location.latitude); add(location.longitude) }
                put("gps_accuracy", location.accuracy.toInt())
                put("battery", batteryLevel)
                if (location.hasSpeed()) put("speed", location.speed.toInt())
                if (location.hasAltitude()) put("altitude", location.altitude.toInt())
                if (location.hasBearing()) put("course", location.bearing.toInt())
            })
        }, "update_location", log)
        if (sent) {
            lastSentLocations[reportingScopeKey] = LastSentLocation(
                time = location.time,
                latitude = location.latitude,
                longitude = location.longitude
            )
        }
    }

    internal suspend fun resolveLocation(fresh: Boolean): Location? = currentLocation(fresh)

    // Serialized so two concurrent reports (e.g. several fire right after login) can't each POST a
    // fresh /registrations and create duplicate devices — the second waits and reuses the first's id.
    private suspend fun ensureRegistered(
        client: HomeAssistantClient,
        baseUrl: String,
        deviceName: String,
        log: (String) -> Unit
    ): String? = registrationMutex.withLock {
        val storedWebhook = prefs.mobileAppWebhookId.first()
        val storedUrl = prefs.mobileAppRegisteredUrl.first()
        if (!storedWebhook.isNullOrBlank() && storedUrl == baseUrl) return@withLock storedWebhook

        val deviceId = prefs.mobileAppDeviceId.first()
            ?: UUID.randomUUID().toString().also { prefs.saveMobileAppDeviceId(it) }
        val body = buildJsonObject {
            put("device_id", deviceId)
            put("app_id", "hki7")
            put("app_name", "HKI7")
            put("app_version", BuildConfig.VERSION_NAME)
            put("device_name", deviceName)
            put("manufacturer", Build.MANUFACTURER)
            put("model", Build.MODEL)
            put("os_name", "Android")
            put("os_version", Build.VERSION.RELEASE)
            put("supports_encryption", false)
            // Advertise the websocket push channel so HA creates notify.mobile_app_<device>.
            put("app_data", buildJsonObject { put("push_websocket_channel", true) })
        }
        val registration = try {
            client.registerMobileApp(body)
        } catch (error: Exception) {
            if (isHomeAssistantForbidden(error)) {
                pauseAfterForbidden("mobile_app registration", "403: Forbidden", log)
            }
            log("mobile_app registration failed: ${error.message}")
            return@withLock null
        }
        prefs.saveMobileAppRegistration(
            registration.webhook_id,
            registration.cloudhook_url,
            registration.remote_ui_url,
            baseUrl
        )
        log("mobile_app registered (device_tracker will appear in HA)")
        return@withLock registration.webhook_id
    }

    /** HA's update_sensor_states reply is `{ "<unique_id>": { "success": true|false, ... }, ... }`.
     *  Any success=false means HA doesn't know that sensor (restart, fresh webhook, etc.) and it must
     *  be re-registered — the official app does this; otherwise the entity is stuck at its initial value. */
    private fun sensorsNeedReRegistration(body: String): Boolean {
        return body.isNotBlank() && runCatching {
            json.parseToJsonElement(body).jsonObject.values.any { entry ->
                (entry as? JsonObject)?.get("success")?.jsonPrimitive?.booleanOrNull == false
            }
        }.getOrDefault(false)
    }

    private suspend fun registerSensors(
        client: HomeAssistantClient,
        webhookUrl: String,
        slug: String,
        deviceName: String,
        batteryLevel: Int,
        charging: Boolean,
        address: String?,
        panel: DevicePanelSettings,
        readings: DevicePanelReadings,
        log: (String) -> Unit
    ): Boolean {
        val batteryOk = post(client, webhookUrl, buildJsonObject {
            put("type", "register_sensor")
            put("data", buildJsonObject {
                put("unique_id", "${slug}_battery_level")
                put("name", "$deviceName Battery Level")
                put("state", batteryLevel)
                put("type", "sensor")
                put("device_class", "battery")
                put("unit_of_measurement", "%")
                put("entity_category", "diagnostic")
                put("icon", "mdi:battery")
            })
        }, "register battery", log)
        val chargingOk = post(client, webhookUrl, buildJsonObject {
            put("type", "register_sensor")
            put("data", buildJsonObject {
                put("unique_id", "${slug}_charging")
                put("name", "$deviceName Charging")
                put("state", charging)
                put("type", "binary_sensor")
                put("device_class", "battery_charging")
                put("entity_category", "diagnostic")
            })
        }, "register charging", log)
        val geocodedOk = post(client, webhookUrl, buildJsonObject {
            put("type", "register_sensor")
            put("data", buildJsonObject {
                put("unique_id", "${slug}_geocoded_location")
                put("name", "$deviceName Geocoded Location")
                put("state", (address ?: "unknown").take(255))
                put("type", "sensor")
                put("icon", "mdi:map-marker")
            })
        }, "register geocoded", log)
        val alarm = nextAlarm()
        post(client, webhookUrl, buildJsonObject {
            put("type", "register_sensor")
            put("data", buildJsonObject {
                put("unique_id", "${slug}_next_alarm")
                put("name", "$deviceName Next Alarm")
                // "unavailable" rather than a made-up time: a timestamp sensor with no alarm set
                // has no value, and inventing one would fire time-based automations.
                put("state", alarm?.timestamp ?: "unavailable")
                put("type", "sensor")
                put("device_class", "timestamp")
                put("entity_category", "diagnostic")
                put("icon", "mdi:alarm")
            })
        }, "register next alarm", log)
        var extrasOk = true
        if (panel.extraSensorsEnabled) {
            extrasOk = registerPanelSensors(client, webhookUrl, slug, deviceName, readings, log)
        }
        var cameraOk = true
        if (panel.cameraStreamEnabled) {
            cameraOk = post(client, webhookUrl, buildJsonObject {
                put("type", "register_sensor")
                put("data", buildJsonObject {
                    put("unique_id", "${slug}_camera_stream_url")
                    put("name", "$deviceName Camera Stream URL")
                    put("state", readings.cameraUrl)
                    put("type", "sensor")
                    put("entity_category", "diagnostic")
                    put("icon", "mdi:cctv")
                })
            }, "register camera stream url", log)
        }
        // Next alarm is deliberately not part of the return. Extra sensors and the camera URL are:
        // they are new in this revision, and a failed register must retry instead of saving the marker.
        return batteryOk && chargingOk && geocodedOk && extrasOk && cameraOk
    }

    private suspend fun registerPanelSensors(
        client: HomeAssistantClient,
        webhookUrl: String,
        slug: String,
        deviceName: String,
        readings: DevicePanelReadings,
        log: (String) -> Unit,
    ): Boolean {
        val interactiveOk = post(client, webhookUrl, buildJsonObject {
            put("type", "register_sensor")
            put("data", buildJsonObject {
                put("unique_id", "${slug}_interactive")
                put("name", "$deviceName Interactive")
                put("state", readings.interactive)
                put("type", "binary_sensor")
                put("entity_category", "diagnostic")
                put("icon", "mdi:monitor")
            })
        }, "register interactive", log)
        val brightnessOk = post(client, webhookUrl, buildJsonObject {
            put("type", "register_sensor")
            put("data", buildJsonObject {
                put("unique_id", "${slug}_screen_brightness")
                put("name", "$deviceName Screen Brightness")
                put("state", readings.brightness)
                put("type", "sensor")
                put("entity_category", "diagnostic")
                put("icon", "mdi:brightness-6")
            })
        }, "register screen brightness", log)
        val wifiOk = post(client, webhookUrl, buildJsonObject {
            put("type", "register_sensor")
            put("data", buildJsonObject {
                put("unique_id", "${slug}_wifi_connection")
                put("name", "$deviceName Wi-Fi Connection")
                put("state", readings.wifiSsid)
                put("type", "sensor")
                put("entity_category", "diagnostic")
                put("icon", "mdi:wifi")
            })
        }, "register wifi connection", log)
        val ipOk = post(client, webhookUrl, buildJsonObject {
            put("type", "register_sensor")
            put("data", buildJsonObject {
                put("unique_id", "${slug}_local_ip")
                put("name", "$deviceName Local IP")
                put("state", readings.localIp)
                put("type", "sensor")
                put("entity_category", "diagnostic")
                put("icon", "mdi:ip-network")
            })
        }, "register local ip", log)
        return interactiveOk && brightnessOk && wifiOk && ipOk
    }

    private suspend fun post(
        client: HomeAssistantClient,
        webhookUrl: String,
        payload: JsonObject,
        label: String,
        log: (String) -> Unit
    ): Boolean {
        val (status, body) = try {
            client.postWebhook(webhookUrl, payload)
        } catch (error: Exception) {
            log("$label failed: ${error.message}")
            return false
        }
        if (status == 403) pauseAfterForbidden(label, body, log)
        if (status !in 200..299) log("$label -> HTTP $status: ${body.take(200)}")
        return status in 200..299
    }

    private fun pauseAfterForbidden(
        label: String,
        body: String,
        log: (String) -> Unit
    ): Nothing {
        forbiddenTelemetryUntil[reportingScopeKey] =
            System.currentTimeMillis() + TELEMETRY_FORBIDDEN_PAUSE_MS
        log(
            "$label -> HTTP 403: ${body.take(200)}. Telemetry paused; " +
                "check Home Assistant's IP ban or reverse proxy."
        )
        throw HomeAssistantForbiddenException()
    }

    private fun resolveDeviceName(configuredDeviceName: String?): String =
        resolveHkiDeviceName(context, configuredDeviceName)

    private fun slugify(name: String): String =
        name.lowercase(Locale.getDefault()).replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "hki_device" }

    private fun batteryLevel(): Int {
        val battery = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }

    private fun isCharging(): Boolean {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }

    /**
     * The next alarm the device has scheduled, and the app that set it.
     *
     * Android exposes exactly one alarm — the next one due, across every app on the device —
     * through [AlarmManager.getNextAlarmClock]. There is no API to list alarms or to change them,
     * which is why this is a single instant rather than a schedule, and why the official companion
     * app's sensor is shaped the same way. Needs no permission.
     */
    private fun nextAlarm(): NextAlarm? {
        val info = runCatching {
            (context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.nextAlarmClock
        }.getOrNull() ?: return null
        return NextAlarm(
            // device_class "timestamp" requires ISO-8601 with an offset; Instant renders UTC with a
            // trailing Z, which HA parses and then displays in the user's own timezone.
            timestamp = Instant.ofEpochMilli(info.triggerTime).toString(),
            packageName = runCatching { info.showIntent?.creatorPackage }.getOrNull()
        )
    }

    private data class NextAlarm(val timestamp: String, val packageName: String?)

    /**
     * Reverse-geocodes with the official app's geocode-sensor gates. On API 33+ the Geocoder hits
     * the network, so every avoided lookup is an avoided radio wakeup:
     *  - fixes with accuracy worse than [MIN_ACCURACY_M] never geocode (a cell-tower fix can sit
     *    hundreds of meters off and would defeat the movement check below on every report);
     *  - within [GEOCODE_MIN_MOVE_M] of the last resolved address the cache is reused — and the
     *    cache is persisted, so a recycled process doesn't re-query for a device that hasn't moved;
     *  - actual Geocoder calls are spaced at least [GEOCODE_MIN_INTERVAL_MS] apart (the official
     *    app only refreshes this sensor on its ~15-minute sensor cycle), which also stops a failing
     *    Geocoder from being retried on every report.
     */
    private suspend fun geocodeThrottled(location: Location): String? {
        loadGeocodeCache()
        if (!location.hasAccuracy() || location.accuracy > MIN_ACCURACY_M) return lastGeocodeAddress

        val lat = lastGeocodeLat
        val lon = lastGeocodeLon
        if (lat != null && lon != null && lastGeocodeAddress != null) {
            val moved = FloatArray(1)
            Location.distanceBetween(lat, lon, location.latitude, location.longitude, moved)
            if (moved[0] < GEOCODE_MIN_MOVE_M) return lastGeocodeAddress
        }

        val now = System.currentTimeMillis()
        val lastAttempt = lastGeocodeAttemptMs
        if (lastAttempt != null && now - lastAttempt < GEOCODE_MIN_INTERVAL_MS) return lastGeocodeAddress
        lastGeocodeAttemptMs = now

        val resolved = geocode(location)
        if (resolved != null) {
            lastGeocodeLat = location.latitude
            lastGeocodeLon = location.longitude
            lastGeocodeAddress = resolved
            prefs.saveGeocodedAddress(resolved, location.latitude, location.longitude)
        }
        return resolved ?: lastGeocodeAddress
    }

    /** Seeds the in-memory geocode cache from the persisted copy once per process. */
    private suspend fun loadGeocodeCache() {
        if (geocodeCacheLoaded) return
        geocodeCacheLoaded = true
        if (lastGeocodeAddress == null) {
            lastGeocodeAddress = prefs.geocodedAddress.first()
            lastGeocodeLat = prefs.geocodedLat.first()
            lastGeocodeLon = prefs.geocodedLon.first()
        }
    }

    /** Resolves a street address from coordinates, async where the platform offers it (API 33+). */
    private suspend fun geocode(location: Location): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return blockingGeocode(geocoder, location)
        return withTimeoutOrNull(5.seconds) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    geocoder.getFromLocation(
                        location.latitude,
                        location.longitude,
                        1,
                        object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                if (cont.isActive) cont.resume(addresses.firstOrNull()?.getAddressLine(0))
                            }
                            override fun onError(errorMessage: String?) {
                                if (cont.isActive) cont.resume(null)
                            }
                        }
                    )
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
    }

    /** The listener overload above is API 33+; below it only the blocking call exists, so it runs
     *  on the IO dispatcher under the same timeout. */
    @Suppress("DEPRECATION")
    private suspend fun blockingGeocode(geocoder: Geocoder, location: Location): String? =
        withTimeoutOrNull(5.seconds) {
            withContext(Dispatchers.IO) {
                runCatching { geocoder.getFromLocation(location.latitude, location.longitude, 1) }
                    .getOrNull()?.firstOrNull()?.getAddressLine(0)
            }
        }

    /**
     * Gets a location for a report. Periodic/sensor reports ([fresh] = false) NEVER wake the radio:
     * like the official app they use only the Fused Location Provider's cached fix (kept reasonably
     * fresh by the standing background request in [BackgroundLocationReceiver]). Only a zone
     * transition ([fresh] = true) requests an accurate on-the-spot fix, so HA records the right
     * zone at the right moment — the cached fix is the main reason zone-change times were off.
     */
    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(fresh: Boolean = false): Location? {
        if (!hasLocationPermission()) return null
        val fused = LocationServices.getFusedLocationProviderClient(context)

        if (fresh) {
            val cts = CancellationTokenSource()
            val freshFix = try {
                withTimeoutOrNull(15.seconds) {
                    fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).awaitOrNull()
                }
            } finally {
                cts.cancel()
            }
            if (freshFix != null) return freshFix
        }

        withTimeoutOrNull(3.seconds) { fused.lastLocation.awaitOrNull() }?.let { return it }
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return lastKnownLocation(manager)
    }

    @SuppressLint("MissingPermission")
    private fun lastKnownLocation(manager: LocationManager): Location? {
        return manager.getProviders(true)
            .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    companion object {
        // Official app's DEFAULT_MINIMUM_ACCURACY: fixes worse than this are disregarded for both
        // location updates and reverse-geocoding.
        private const val MIN_ACCURACY_M = 200f

        // Cache the last reverse-geocode so reports within this radius reuse it instead of waking
        // the radio for a fresh lookup. Backed by prefs so it survives process death.
        private const val GEOCODE_MIN_MOVE_M = 100f
        // Floor between actual Geocoder queries — the official app refreshes this sensor only on
        // its ~15-minute sensor cycle. Also keeps a failing Geocoder from retrying every report.
        private const val GEOCODE_MIN_INTERVAL_MS = 15 * 60_000L
        @Volatile private var lastGeocodeLat: Double? = null
        @Volatile private var lastGeocodeLon: Double? = null
        @Volatile private var lastGeocodeAddress: String? = null
        @Volatile private var lastGeocodeAttemptMs: Long? = null
        @Volatile private var geocodeCacheLoaded = false

        private data class LastSentLocation(val time: Long, val latitude: Double, val longitude: Double)
        // One duplicate gate per HA server: the same physical fix must still be delivered to all.
        private val lastSentLocations = ConcurrentHashMap<String, LastSentLocation>()

        private val registrationMutex = Mutex()
        private val json = Json { ignoreUnknownKeys = true }
        /** The push `app_data` Home Assistant took in this process, by home and webhook. */
        private val pushChannelEnsured = ConcurrentHashMap<String, JsonObject>()
        private const val TELEMETRY_FORBIDDEN_PAUSE_MS = 5 * 60_000L
        private val forbiddenTelemetryUntil = ConcurrentHashMap<String, Long>()
        /** Bumped whenever the set of sensors registered below changes, so a device that already
         *  registered the previous set registers the difference once rather than never. */
        // Bumped to 4 for wall-tablet extras (screen, brightness, Wi-Fi, IP) and the camera URL.
        internal const val SENSOR_SET_REVISION = 4
    }
}

/**
 * Whether any authenticated instance is still registered against an older sensor set.
 *
 * True right after an update that added a sensor, and false again once a telemetry run has
 * re-registered. Lets the app trigger that run at launch instead of leaving the new entity missing
 * until the next fifteen-minute cycle — the alternative being to ask people to re-register their
 * device by hand, which they should never have to do for a sensor the app added itself.
 */
suspend fun sensorRegistrationStale(prefs: PreferencesManager): Boolean {
    prefs.ensureHomeAssistantInstanceStore()
    return prefs.homeAssistantInstances.first().any { instance ->
        if (!instance.isAuthenticated) return@any false
        val webhookId = instance.mobileAppWebhookId ?: return@any false
        val panel = prefs.devicePanelSettingsFor(instance.id)
        instance.mobileAppSensorsWebhookId != sensorsRegistrationMarker(
            webhookId,
            panel.extraSensorsEnabled,
            panel.cameraStreamEnabled,
            DeviceTelemetryReporter.SENSOR_SET_REVISION,
        )
    }
}
