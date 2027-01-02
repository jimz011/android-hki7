@file:Suppress("unused", "SpellCheckingInspection")

package com.jimz011apps.hki7.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.content.Context
import com.jimz011apps.hki7.data.*
import com.jimz011apps.hki7.ui.screens.AUTO_SECURITY_GROUP_KEYS
import com.jimz011apps.hki7.ui.screens.isAutoSecurityEntityFor
import com.jimz011apps.hki7.ui.screens.isAutoClimateSensorFor
import com.jimz011apps.hki7.ui.screens.coverSecurityType
import com.jimz011apps.hki7.ui.screens.isOutsideClimateSensor
import com.jimz011apps.hki7.ui.screens.isRaceWeatherSensor
import com.jimz011apps.hki7.ui.screens.OUTSIDE_CLIMATE_CLASSES
import com.jimz011apps.hki7.ui.screens.aqiScale
import com.jimz011apps.hki7.ui.screens.preferredAqiScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import android.os.SystemClock
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalTime
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

enum class ConnectionStatus {
    IDLE, CONNECTING, CONNECTED, ERROR
}

internal const val HOME_ASSISTANT_FORBIDDEN_LABEL =
    "Access forbidden · Check Home Assistant IP ban or proxy"

/** Detailed progress for a restart requested by HKI7. This deliberately remains separate from
 * [ConnectionStatus]: a temporarily unavailable Core is expected during a restart, not an error. */
enum class HomeAssistantRestartPhase {
    NONE,
    RESTARTING,
    STOPPING,
    STARTING,
    RESTORING
}

internal fun homeAssistantConnectionStatusLabel(
    status: ConnectionStatus,
    restartPhase: HomeAssistantRestartPhase,
    isAutoGenerating: Boolean,
    connectionError: String? = null
): String = when {
    restartPhase == HomeAssistantRestartPhase.STOPPING -> "Stopping for restart…"
    restartPhase == HomeAssistantRestartPhase.STARTING -> "Home Assistant is starting…"
    restartPhase == HomeAssistantRestartPhase.RESTORING -> "Restoring your dashboard…"
    restartPhase == HomeAssistantRestartPhase.RESTARTING -> "Home Assistant is restarting…"
    status != ConnectionStatus.CONNECTED && !connectionError.isNullOrBlank() -> connectionError
    isAutoGenerating -> "Auto-generating rooms and widgets…"
    status == ConnectionStatus.CONNECTING -> "Reconnecting to Home Assistant…"
    status == ConnectionStatus.ERROR -> "Unavailable · Retrying…"
    status == ConnectionStatus.IDLE -> "Connection paused"
    else -> "Connected"
}

/** Converts network-stack exceptions into concise text suitable for the connection banner. */
internal fun homeAssistantConnectionErrorLabel(error: Throwable): String {
    val causes = generateSequence(error) { it.cause }.take(8).toList()
    val message = causes.asSequence()
        .mapNotNull { it.message?.trim()?.takeIf(String::isNotBlank) }
        .firstOrNull()
        .orEmpty()
    return when {
        isHomeAssistantForbidden(error) ->
            HOME_ASSISTANT_FORBIDDEN_LABEL
        causes.any { it is UnknownHostException } ->
            "Server address could not be found"
        causes.any { it is SocketTimeoutException } ||
            message.contains("timed out", ignoreCase = true) ||
            message.contains("timeout", ignoreCase = true) ->
            "Connection timed out"
        causes.any { it is NoRouteToHostException } ->
            "No network route to Home Assistant"
        causes.any { it is ConnectException } ->
            "Could not connect to Home Assistant"
        causes.any { it is SSLException } ->
            "Secure connection failed"
        message == "AUTH_EXPIRED" ->
            "Session expired · Refreshing login…"
        message.contains("channel", ignoreCase = true) &&
            message.contains("clos", ignoreCase = true) ->
            "Connection was interrupted"
        message.isNotBlank() ->
            message.replace(Regex("\\s+"), " ").take(140)
        else ->
            "Connection was interrupted"
    }
}

/** Delay before a temporary connection problem becomes a blocking reconnect screen. Dashboard
 * generation performs several expensive registry calls, so it gets a longer, generation-only
 * grace period while the non-blocking "Building your dashboard" banner remains visible. */
internal fun connectionIssueGraceMillis(
    isAutoGenerating: Boolean,
    hasConnectedOnce: Boolean
): Long = when {
    isAutoGenerating -> 10_000L
    hasConnectedOnce -> 3_000L
    else -> 0L
}

/** A route change often produces one or two failures while Android's new transport settles. Keep
 * those failures in the non-blocking banner state; the actionable error overlay is reserved for a
 * connection that failed three consecutive attempts. */
internal const val CONNECTION_FAILURES_BEFORE_ERROR = 3

/** A live dashboard is kept on screen through short-lived refresh failures, but a connection that is
 * really gone must not stay masked forever. After this many consecutive silent failures while still
 * nominally CONNECTED, the actionable error overlay is shown instead. */
internal const val SILENT_REFRESH_FAILURES_BEFORE_ERROR = 2

internal fun connectionStatusAfterFailures(failedAttempts: Int): ConnectionStatus =
    if (failedAttempts < CONNECTION_FAILURES_BEFORE_ERROR) {
        ConnectionStatus.CONNECTING
    } else {
        ConnectionStatus.ERROR
    }

internal fun preserveConnectedUiAfterRefreshFailure(
    isSilent: Boolean,
    currentStatus: ConnectionStatus
): Boolean = isSilent && currentStatus == ConnectionStatus.CONNECTED

/** Result of running an [HKIAction]. Side-effecting actions execute in the view model and report
 *  [Handled]; UI-routing actions hand back an outcome the composable resolves. */
sealed interface ActionOutcome {
    /** The action ran to completion in the view model (toggle / service call). */
    data object Handled : ActionOutcome
    /** Nothing to do (type "none" or an incompletely configured action). */
    data object None : ActionOutcome
    data class OpenMoreInfo(val entityId: String) : ActionOutcome
    /** Navigate within the app. Target: "home"|"rooms"|"energy"|"climate"|"security"|"battery"|"room:<areaId>". */
    data class Navigate(val target: String) : ActionOutcome
    data class OpenUrl(val url: String) : ActionOutcome
}

/** A custom popup opened by an action, hosted at the app root. [startInEditMode] opens it straight
 *  into its own edit mode, used by the action editor's "Edit contents" shortcut. */
data class ActivePopup(val popupId: String, val startInEditMode: Boolean = false)

/** How often the expensive dashboard rebuild (areas/floors/registries/autopopulate) runs. */
private const val DASHBOARD_REFRESH_INTERVAL_MS = 5 * 60 * 1000L

/** Safety re-seed of full entity state. Live updates arrive via the websocket subscription (which
 *  also re-seeds on every reconnect and on foreground return), so this full re-download only needs to
 *  run rarely to self-heal any silently-missed events — not every minute. */
private const val STATE_RESEED_INTERVAL_MS = 15 * 60 * 1000L

/** Ceiling on how many timeline events are held in memory. A day of a busy household can be
 *  thousands, and nobody scrolls that far — past this the oldest are dropped, which is also what
 *  keeps the list a bounded amount of work to render. */
private const val MAX_TIMELINE_EVENTS = 500

/** Lines kept in the in-app connection log. Enough to cover a reconnect loop or a failed startup
 *  sequence, which is what anyone reading it is trying to diagnose. */
private const val MAX_LOG_LINES = 300

/** Fast recovery probes after LAN fallback. Failed checks back off and then cap at ten seconds. */
private val INTERNAL_URL_RETRY_DELAYS_MS = longArrayOf(1_000L, 3_000L, 5_000L, 10_000L)
private const val INTERNAL_URL_PROBE_TIMEOUT_MS = 4_000L

/** Delays between the two automatic retries that precede the full connection-error overlay. */
private val CONNECTION_RETRY_DELAYS_MS = longArrayOf(1_000L, 3_000L)

/** Restart monitoring is intentionally finite. After this, the normal connection/error UI takes
 * over so a failed restart cannot leave HKI7 saying "restarting" forever. */
private const val HOME_ASSISTANT_RESTART_TIMEOUT_MS = 2 * 60 * 1000L

/** Longest a pager swipe may hold state updates back. Comfortably longer than a swipe and its
 *  settle, short enough that a missed "scroll ended" signal is never noticeable. */
private const val MAX_UI_UPDATE_PAUSE_MS = 1_500L

/** The states an alarm only passes through. */
private val CHANGING_ALARM_STATES = setOf("arming", "pending", "disarming")

private const val HOME_ASSISTANT_RESTART_FALLBACK_CONNECTED_MS = 8_000L

/** How long a fetched weather forecast is served from cache before re-fetching. */
private const val WEATHER_FORECAST_TTL_MS = 10 * 60 * 1000L

/** Calendar widgets refresh often enough to feel current without refetching on every recomposition. */
private const val CALENDAR_EVENTS_TTL_MS = 2 * 60 * 1000L
/** Calendar windows kept in memory: enough for every calendar on screen plus some paging back and
 *  forth, without holding every week anyone ever looked at for the rest of the session. */
private const val MAX_CALENDAR_CACHE_WINDOWS = 24

/** Home Assistant floors do not own HKI's card layout; new imports always start from HKI defaults. */
internal fun HAFloor.withDefaultRoomLayout() = copy(
    columns = 1,
    isSquare = false,
    compactTiles = true,
    width = "full"
)

/** Domains that participate in automatic room discovery. Sensor and binary-sensor metadata also
 * drives each room's environmental readings and active-state summary. */
private val AUTO_ROOM_IMPORT_DOMAINS = setOf(
    "light",
    "switch",
    "lock",
    "camera",
    "vacuum",
    "cover",
    "climate",
    "humidifier",
    "fan",
    "binary_sensor",
    "sensor",
    "media_player"
)

private val AUTO_ROOM_STACK_DOMAINS = listOf("light", "switch")

/** Camera integrations often expose floodlights, privacy switches, and device controls that are
 * not useful as separate room controls. Keep the camera itself and status sensors, but omit its
 * light/switch siblings and every non-camera domain currently generated in the room badge bar. */
private val CAMERA_DEVICE_AUTO_CONTROL_DOMAINS = setOf(
    "light",
    "switch",
    "fan",
    "humidifier",
    "cover",
    "lock",
    "climate"
)

/** For each "appliance" primary domain, the sibling control domains it exposes purely as features of
 * that device rather than standalone room controls: a panel/status light, a sleep/display switch, and
 * a child lock. When a device already owns one of these primaries, its listed siblings are dropped
 * from auto import (mirrors [CAMERA_DEVICE_AUTO_CONTROL_DOMAINS] for non-camera appliances).
 *
 * `fan` deliberately does NOT suppress `light`, so a ceiling fan's separate light stays a room
 * control; only appliances whose light is a panel indicator (climate, cover) suppress lights. */
private val DEVICE_PRIMARY_SIBLING_SUPPRESSION: Map<String, Set<String>> = mapOf(
    "climate" to setOf("light", "switch", "lock"),
    "cover" to setOf("light", "switch", "lock"),
    "fan" to setOf("switch", "lock"),
    "humidifier" to setOf("switch", "lock"),
    "vacuum" to setOf("switch", "lock"),
    "light" to setOf("switch")
)

/** Sensor-backed room counters whose owning device may also expose configuration controls that
 * should not become regular room lights or switches. LIGHTS and DEVICES are deliberately excluded: those
 * roles are the controls themselves, rather than a separate sensor describing the device. */
private val ROOM_SENSOR_COUNTER_ROLES = setOf(
    RoomStatusRoles.DOORS,
    RoomStatusRoles.WINDOWS,
    RoomStatusRoles.MOTION,
    RoomStatusRoles.PRESENCE,
    RoomStatusRoles.SMOKE,
    RoomStatusRoles.GAS,
    RoomStatusRoles.FIRE
)

/** Returns only present stack domains in their stable room-import display order. */
internal fun orderedAutoRoomStackDomains(domains: Iterable<String>): List<String> {
    val present = domains.toSet()
    return AUTO_ROOM_STACK_DOMAINS.filter { it in present }
}

/** ESPresence nodes expose setup switches which are implementation controls, not room controls. */
internal fun espresenceSwitchEntityIdsToExclude(
    entities: Collection<HAEntity>,
    registry: List<HAEntityRegistryEntry>,
    devices: List<HADeviceRegistryEntry>
): Set<String> {
    val registryById = registry.associateBy(HAEntityRegistryEntry::entity_id)
    val devicesById = devices.associateBy(HADeviceRegistryEntry::id)
    fun String?.mentionsEspresence(): Boolean = this?.let { value ->
        value.contains("espresence", ignoreCase = true) ||
            value.contains("espresense", ignoreCase = true)
    } == true

    return entities.asSequence()
        .filter { it.entity_id.startsWith("switch.") }
        .filter { entity ->
            val registryEntry = registryById[entity.entity_id]
            val device = registryEntry?.device_id?.let(devicesById::get)
            entity.entity_id.mentionsEspresence() ||
                entity.friendlyName.mentionsEspresence() ||
                registryEntry?.platform.mentionsEspresence() ||
                device?.name.mentionsEspresence() ||
                device?.name_by_user.mentionsEspresence() ||
                device?.manufacturer.mentionsEspresence() ||
                device?.model.mentionsEspresence()
        }
        .map(HAEntity::entity_id)
        .toSet()
}

/** Auto-generated Adaptive Lighting is grouped in a normal container so its room heading and
 * layout behave like other room sections without duplicating the child's own name. */
internal fun buildAutoAdaptiveLightingRoomStack(
    profileIds: List<String>,
    existingWidgets: List<HKIRoomWidget>,
    newId: () -> String = { UUID.randomUUID().toString() }
): HKIEmptyStack? {
    if (profileIds.isEmpty()) return null

    val existingContainer = existingWidgets.filterIsInstance<HKIEmptyStack>().firstOrNull { stack ->
        stack.title == "Adaptive Lighting" || stack.widgets.any { child ->
            child is HKIButtonStack && child.stackType == "adaptive_lighting"
        }
    }
    val existingAdaptiveWidget = existingContainer
        ?.widgets
        ?.filterIsInstance<HKIButtonStack>()
        ?.firstOrNull { it.stackType == "adaptive_lighting" }
        ?: existingWidgets.filterIsInstance<HKIButtonStack>()
            .firstOrNull { it.stackType == "adaptive_lighting" }

    val adaptiveWidget = HKIButtonStack(
        id = existingAdaptiveWidget?.id ?: newId(),
        width = "full",
        title = existingAdaptiveWidget?.title ?: "Adaptive Lighting",
        icon = existingAdaptiveWidget?.icon ?: "auto-awesome",
        columns = existingAdaptiveWidget?.columns ?: 2,
        showBadge = existingAdaptiveWidget?.showBadge ?: true,
        showName = false,
        isSquare = existingAdaptiveWidget?.isSquare ?: false,
        cornerRadius = existingAdaptiveWidget?.cornerRadius ?: 28,
        isHidden = false,
        collapsible = false,
        defaultCollapsed = false,
        isCollapsed = false,
        stackType = "adaptive_lighting",
        buttonStyle = existingAdaptiveWidget?.buttonStyle ?: "tile",
        adaptiveLightingProfileIds = profileIds.distinct(),
        adaptiveLightingRoomScoped = true,
        adaptiveLightingLayout = existingAdaptiveWidget?.adaptiveLightingLayout ?: "double_row",
        adaptiveLightingCenterActions = existingAdaptiveWidget?.adaptiveLightingCenterActions ?: false
    )

    return HKIEmptyStack(
        id = existingContainer?.id ?: newId(),
        width = existingContainer?.width ?: "full",
        title = "Adaptive Lighting",
        icon = existingContainer?.icon ?: "auto-awesome",
        widgets = listOf(adaptiveWidget),
        columns = 1,
        showBadge = existingContainer?.showBadge ?: true,
        isSquare = false,
        cornerRadius = existingContainer?.cornerRadius ?: 28,
        isHidden = false,
        collapsible = existingContainer?.collapsible ?: true,
        defaultCollapsed = existingContainer?.defaultCollapsed ?: false,
        isCollapsed = existingContainer?.isCollapsed
    )
}

/** Returns room entity IDs that should not become auto-generated controls because their HA device
 * also owns a camera in this room. Registry device IDs are required: names and entity prefixes are
 * deliberately ignored because users can rename either independently. */
internal fun cameraDeviceSiblingEntityIdsToExclude(
    areaEntityIds: Collection<String>,
    registry: List<HAEntityRegistryEntry>
): Set<String> {
    if (areaEntityIds.isEmpty()) return emptySet()
    val areaIds = areaEntityIds.toHashSet()
    val registryById = registry.associateBy(HAEntityRegistryEntry::entity_id)
    val cameraDeviceIds = areaIds.asSequence()
        .filter { it.substringBefore('.') == "camera" }
        .mapNotNull { registryById[it]?.device_id }
        .toHashSet()
    if (cameraDeviceIds.isEmpty()) return emptySet()

    return areaIds.asSequence()
        .filter { it.substringBefore('.') in CAMERA_DEVICE_AUTO_CONTROL_DOMAINS }
        .filter { registryById[it]?.device_id in cameraDeviceIds }
        .toSet()
}

/** Returns control entities that are features of an appliance device rather than standalone room
 * controls: a climate/cover panel light, an appliance's sleep/display switch, or a child lock on an
 * air conditioner, valve, purifier, or blind. For every device in the room, each primary it owns
 * ([DEVICE_PRIMARY_SIBLING_SUPPRESSION]) contributes the sibling domains to suppress on that same
 * device; a sibling is excluded when its domain falls in that set.
 *
 * Registry device ownership is the only association used, so a standalone door lock (a device that
 * owns only a lock) or an independent switch is never hidden — it has no appliance primary suppressing
 * its own domain. A ceiling fan's light is likewise kept, since `fan` does not suppress `light`. */
internal fun applianceDeviceSiblingControlEntityIdsToExclude(
    areaEntityIds: Collection<String>,
    registry: List<HAEntityRegistryEntry>
): Set<String> {
    if (areaEntityIds.isEmpty()) return emptySet()
    val areaIds = areaEntityIds.toList()
    val registryById = registry.associateBy(HAEntityRegistryEntry::entity_id)
    val deviceIdByEntity = areaIds.associateWith { registryById[it]?.device_id }

    // Per device, the union of sibling domains its appliance primaries want suppressed.
    val suppressedDomainsByDevice = HashMap<String, MutableSet<String>>()
    for (id in areaIds) {
        val deviceId = deviceIdByEntity[id] ?: continue
        val suppression = DEVICE_PRIMARY_SIBLING_SUPPRESSION[id.substringBefore('.')] ?: continue
        suppressedDomainsByDevice.getOrPut(deviceId) { mutableSetOf() }.addAll(suppression)
    }
    if (suppressedDomainsByDevice.isEmpty()) return emptySet()

    return areaIds.asSequence()
        .filter { id ->
            val deviceId = deviceIdByEntity[id] ?: return@filter false
            id.substringBefore('.') in suppressedDomainsByDevice[deviceId].orEmpty()
        }
        .toSet()
}

/** Child locks are appliance safety toggles (an AC/valve/washer keypad lock), never useful as a
 * standalone room control — so they are never auto-imported. Matched by name/entity id on switch and
 * lock entities, independent of any device link, since some integrations expose a child lock without
 * a shared device. */
internal fun isChildLockEntity(entityId: String, friendlyName: String?): Boolean {
    val domain = entityId.substringBefore('.')
    if (domain != "switch" && domain != "lock") return false
    val haystack = "$entityId ${friendlyName.orEmpty()}".lowercase()
    return haystack.contains("child lock") ||
        haystack.contains("child_lock") ||
        haystack.contains("childlock")
}

/** Fans carry no device_class, so air purifiers are recognized heuristically from the fan entity's
 * name or its device's model/name. Used only to choose the air-purifier icon over the generic fan
 * icon; it never changes what is imported. */
internal fun isLikelyAirPurifierFan(
    entityId: String,
    friendlyName: String?,
    registry: List<HAEntityRegistryEntry>,
    devices: List<HADeviceRegistryEntry>
): Boolean {
    if (entityId.substringBefore('.') != "fan") return false
    fun String?.mentionsPurifier() = this?.contains("purifier", ignoreCase = true) == true
    if (entityId.mentionsPurifier() || friendlyName.mentionsPurifier()) return true
    val device = registry.firstOrNull { it.entity_id == entityId }?.device_id
        ?.let { deviceId -> devices.firstOrNull { it.id == deviceId } }
    return device?.model.mentionsPurifier() ||
        device?.name.mentionsPurifier() ||
        device?.name_by_user.mentionsPurifier()
}

/** Returns lights and switches owned by devices that already contribute a sensor to a room counter.
 *
 * Registry device ownership is the only association used. This avoids hiding unrelated controls
 * merely because their entity IDs or display names resemble a motion or presence sensor. */
internal fun roomCounterDeviceControlEntityIdsToExclude(
    areaEntityIds: Collection<String>,
    roomStatusEntityIds: Map<String, List<String>>,
    registry: List<HAEntityRegistryEntry>
): Set<String> {
    if (areaEntityIds.isEmpty() || roomStatusEntityIds.isEmpty()) return emptySet()
    val areaIds = areaEntityIds.toHashSet()
    val registryById = registry.associateBy(HAEntityRegistryEntry::entity_id)
    val counterDeviceIds = ROOM_SENSOR_COUNTER_ROLES.asSequence()
        .flatMap { role -> roomStatusEntityIds[role].orEmpty().asSequence() }
        .filter { it in areaIds }
        .mapNotNull { registryById[it]?.device_id }
        .toHashSet()
    if (counterDeviceIds.isEmpty()) return emptySet()

    return areaIds.asSequence()
        .filter { it.substringBefore('.') in AUTO_ROOM_STACK_DOMAINS }
        .filter { registryById[it]?.device_id in counterDeviceIds }
        .toSet()
}

/** Whether a fetched registry snapshot is trustworthy enough to become the dashboard.
 *
 * A live server always exposes states, entity-registry entries, and devices — this app's own
 * mobile_app registration during onboarding guarantees at least one of each — and floors exist
 * only to group areas. Floors without any areas therefore means the area list was dropped.
 * Importing such a snapshot yields floors without rooms or rooms without entities. During the
 * onboarding takeover, the result would even be frozen permanently. Callers should skip the import,
 * keep the previous rooms and pending takeover, and let the next refresh retry instead. */
internal fun isCompleteDashboardRegistrySnapshot(
    entities: List<HAEntity>,
    areas: List<HAArea>,
    floors: List<HAFloor>,
    registry: List<HAEntityRegistryEntry>,
    devices: List<HADeviceRegistryEntry>
): Boolean {
    if (entities.isEmpty() || registry.isEmpty() || devices.isEmpty()) return false
    if (floors.isNotEmpty() && areas.isEmpty()) return false

    // Immediately after mobile-app registration HA can briefly return only the new phone states
    // while its websocket registries already contain the rest of the installation. Treating that
    // as complete creates every room but freezes it without widgets or status entities at the end
    // of onboarding. If the registry proves that importable entities belong to imported rooms,
    // wait until at least one of those entities is also present in the live-state snapshot.
    val areaIds = areas.mapTo(hashSetOf()) { it.area_id }
    if (areaIds.isEmpty()) return true
    val areaByDevice = devices.associate { it.id to it.area_id }
    val roomRegistryEntityIds = registry.asSequence()
        .filter { it.entity_id.substringBefore('.') in AUTO_ROOM_IMPORT_DOMAINS }
        .filter { entry ->
            val resolvedAreaId = entry.area_id ?: entry.device_id?.let(areaByDevice::get)
            resolvedAreaId in areaIds
        }
        .mapTo(hashSetOf()) { it.entity_id }
    return roomRegistryEntityIds.isEmpty() || entities.any { it.entity_id in roomRegistryEntityIds }
}

/** Accept a supporting Energy entity only when it belongs to the resolved source device. */
internal fun supportingEnergyEntityForDevice(
    candidateEntityId: String?,
    sourceDeviceId: String?,
    registry: List<HAEntityRegistryEntry>
): String? {
    if (candidateEntityId == null) return null
    if (sourceDeviceId == null) return candidateEntityId
    return candidateEntityId.takeIf { candidate ->
        registry.firstOrNull { it.entity_id == candidate }?.device_id == sourceDeviceId
    }
}

/** Resolve the fossil-fuel percentage entity configured by Home Assistant's Energy Settings.
 *
 * The carbon provider is not included in `energy/get_prefs`: Energy Settings stores it as an
 * Electricity Maps config entry whose internal domain remains `co2signal`. Prefer stable registry
 * metadata tied to an enabled config entry, then retain compatibility with older registry payloads
 * using unique-id, entity-id, registry-unit, and live-state-unit fallbacks. */
internal fun resolveHomeAssistantEnergyCarbonEntity(
    configEntries: List<HAConfigEntry>,
    registry: List<HAEntityRegistryEntry>,
    liveEntities: List<HAEntity>
): String? {
    val hasCarbonConfigMetadata = configEntries.any { it.domain == "co2signal" }
    val enabledEntries = configEntries
        .asSequence()
        .filter { it.domain == "co2signal" && it.disabled_by == null }
        .sortedByDescending { it.state == "loaded" }
        .toList()
    if (hasCarbonConfigMetadata && enabledEntries.isEmpty()) return null
    val enabledEntryIds = enabledEntries.mapTo(linkedSetOf()) { it.entry_id }
    val entryPriority = enabledEntries.mapIndexed { index, entry -> entry.entry_id to index }.toMap()
    val liveById = liveEntities.associateBy { it.entity_id }

    val platformCandidates = registry.asSequence()
        .filter { it.platform == "co2signal" && it.disabled_by == null }
        // If HA returned config entries and registry ownership metadata, never select an entity
        // belonging to a disabled/different Electricity Maps entry.
        .filter { entry ->
            enabledEntryIds.isEmpty() || entry.config_entry_id == null || entry.config_entry_id in enabledEntryIds
        }
        .sortedWith(
            compareBy<HAEntityRegistryEntry> {
                entryPriority[it.config_entry_id] ?: Int.MAX_VALUE
            }.thenBy { it.entity_id }
        )
        .toList()

    fun registryUnit(entry: HAEntityRegistryEntry): String? =
        entry.unit_of_measurement?.trim()
            ?: liveById[entry.entity_id]?.attributes
                ?.get("unit_of_measurement")?.jsonPrimitive?.contentOrNull?.trim()

    return platformCandidates.firstOrNull {
        it.translation_key == "fossil_fuel_percentage"
    }?.entity_id
        ?: platformCandidates.firstOrNull {
            it.unique_id?.lowercase()?.contains("fossilfuelpercentage") == true
        }?.entity_id
        ?: platformCandidates.firstOrNull {
            it.entity_id.lowercase().contains("fossil_fuel_percentage")
        }?.entity_id
        ?: platformCandidates.firstOrNull { registryUnit(it) == "%" }?.entity_id
}

/** Energy sensors that reset every day (inverters name them "today", "daily", "day"). */
internal fun isDailyEnergyName(name: String): Boolean =
    !isCumulativeEnergyName(name) &&
        listOf("today", "daily", "vandaag", "heute", "aujourd", "oggi", "hoy", "idag", "i dag").any(name::contains) ||
        Regex("""(day|dag|tag|jour)""").containsMatchIn(name) && !isCumulativeEnergyName(name)

/** Energy sensors that never reset (lifetime/total) or cover a longer period. */
internal fun isCumulativeEnergyName(name: String): Boolean =
    listOf("lifetime", "total", "totaal", "gesamt", "year", "month", "week", "7 days", "seven", "jaar", "maand").any(name::contains)

/** Enrich an Energy preferences import with useful entities belonging to the same HA devices.
 * `energy/get_prefs` only names the statistics selected by the user; the live power, phase,
 * current, voltage, and supporting source sensors remain discoverable through the registries. */
internal fun importRelatedHomeAssistantEnergyEntities(
    config: HKIEnergyConfig,
    sourceEntityIds: Map<String, List<String>>,
    registry: List<HAEntityRegistryEntry>,
    liveEntities: List<HAEntity>
): HKIEnergyConfig {
    val registryByEntity = registry.associateBy { it.entity_id }

    fun related(category: String): Pair<String?, List<HAEntity>>? {
        // The first explicit HA Energy source is the anchor. Guesses must stay on its owning
        // device. MQTT integrations such as DSMR Reader deliberately create registry entities
        // without a device, so use their integration config entry as the equivalent boundary.
        val anchor = sourceEntityIds[category].orEmpty()
            .firstNotNullOfOrNull(registryByEntity::get)
            ?: return null
        val deviceId = anchor.device_id
        val configEntryId = anchor.config_entry_id
        if (deviceId == null && configEntryId == null) return null
        val relatedEntityIds = registry.asSequence()
            .filter {
                it.disabled_by == null && if (deviceId != null) {
                    it.device_id == deviceId
                } else {
                    it.device_id == null && it.config_entry_id == configEntryId &&
                        (anchor.platform == null || it.platform == anchor.platform)
                }
            }
            .mapTo(hashSetOf()) { it.entity_id }
        return deviceId to liveEntities.filter { it.entity_id in relatedEntityIds }
    }

    fun unit(entity: HAEntity) =
        entity.attributes?.get("unit_of_measurement")?.jsonPrimitive?.contentOrNull.orEmpty()
    fun HAEntity.normalizedName() = (friendlyName ?: entity_id).lowercase()
    fun List<HAEntity>.pick(predicate: (HAEntity) -> Boolean): String? = firstOrNull(predicate)?.entity_id
    fun List<HAEntity>.pickUnique(predicate: (HAEntity) -> Boolean): String? =
        singleOrNull(predicate)?.entity_id
    fun isPower(entity: HAEntity) =
        entity.deviceClass == "power" || unit(entity) in setOf("W", "kW")
    fun isEnergy(entity: HAEntity) =
        entity.deviceClass == "energy" || unit(entity).contains("Wh", ignoreCase = true)
    fun HAEntity.hasAny(vararg terms: String) = terms.any(normalizedName()::contains)
    fun isDsmr(entity: HAEntity) = entity.entity_id.startsWith("sensor.dsmr_reading_")
    fun isImport(entity: HAEntity) = entity.hasAny("import", "consumption", "consumed", "used", "afname") ||
        (isDsmr(entity) && entity.hasAny("delivered"))
    fun isExport(entity: HAEntity) = entity.hasAny("export", "production", "produced", "returned", "teruglever") ||
        (!isDsmr(entity) && entity.hasAny("delivered"))
    fun isTariff(entity: HAEntity, tariff: Int) =
        entity.hasAny("tariff $tariff", "tariff_$tariff", "tarif $tariff", "tarif_$tariff", "t$tariff") ||
            (isDsmr(entity) && entity.entity_id.endsWith("_$tariff"))
    fun isCost(entity: HAEntity) =
        entity.deviceClass == "monetary" || entity.normalizedName().contains("cost")
    fun HAEntity.matchesPhase(phase: Int): Boolean {
        val name = normalizedName()
        return name.contains("phase $phase") || name.contains(" l$phase")
    }
    fun fill(role: String, current: String?, guessed: String?): String? =
        if (role in config.customizedEntityRoles) current else guessed ?: current

    var result = config
    related("electricity")?.let { (deviceId, entities) ->
        fun phasePower(phase: Int) = entities.pick { isPower(it) && it.matchesPhase(phase) }
        fun phaseClass(deviceClass: String, unit: String, phase: Int) = entities.pick {
            (it.deviceClass == deviceClass || unit(it) == unit) && it.matchesPhase(phase)
        }
        result = result.copy(
            electricityDeviceId = result.electricityDeviceId ?: deviceId,
            gridPowerEntityId = fill("grid_power", result.gridPowerEntityId, entities.pick {
                isPower(it) && !it.normalizedName().contains("phase") &&
                    listOf("grid", "current power", "active power", "power consumption", "power import", "net power")
                        .any(it.normalizedName()::contains)
            } ?: entities.pickUnique {
                isPower(it) && !it.normalizedName().contains("phase") &&
                    listOf("home", "consumption", "load").none(it.normalizedName()::contains)
            }),
            homePowerEntityId = fill("home_power", result.homePowerEntityId, entities.pick {
                isPower(it) && listOf("home", "house", "load").any(it.normalizedName()::contains)
            }),
            gridImportEntityId = fill("import_kwh", result.gridImportEntityId, entities.pick {
                isEnergy(it) && isImport(it) && !isTariff(it, 1) && !isTariff(it, 2)
            }),
            gridExportEntityId = fill("export_kwh", result.gridExportEntityId, entities.pick {
                isEnergy(it) && isExport(it) && !isTariff(it, 1) && !isTariff(it, 2)
            }),
            energyCostEntityId = fill("cost", result.energyCostEntityId, entities.pick { isCost(it) }),
            powerPhase1EntityId = fill("phase1", result.powerPhase1EntityId, phasePower(1)),
            powerPhase2EntityId = fill("phase2", result.powerPhase2EntityId, phasePower(2)),
            powerPhase3EntityId = fill("phase3", result.powerPhase3EntityId, phasePower(3)),
            currentPhase1EntityId = fill("current1", result.currentPhase1EntityId, phaseClass("current", "A", 1)),
            currentPhase2EntityId = fill("current2", result.currentPhase2EntityId, phaseClass("current", "A", 2)),
            currentPhase3EntityId = fill("current3", result.currentPhase3EntityId, phaseClass("current", "A", 3)),
            voltagePhase1EntityId = fill("voltage1", result.voltagePhase1EntityId, phaseClass("voltage", "V", 1)),
            voltagePhase2EntityId = fill("voltage2", result.voltagePhase2EntityId, phaseClass("voltage", "V", 2)),
            voltagePhase3EntityId = fill("voltage3", result.voltagePhase3EntityId, phaseClass("voltage", "V", 3)),
            gridImportTariff1EntityId = fill("import_t1", result.gridImportTariff1EntityId, entities.pick {
                isEnergy(it) && isImport(it) && isTariff(it, 1)
            }),
            gridImportTariff2EntityId = fill("import_t2", result.gridImportTariff2EntityId, entities.pick {
                isEnergy(it) && isImport(it) && isTariff(it, 2)
            }),
            gridExportTariff1EntityId = fill("export_t1", result.gridExportTariff1EntityId, entities.pick {
                isEnergy(it) && isExport(it) && isTariff(it, 1)
            }),
            gridExportTariff2EntityId = fill("export_t2", result.gridExportTariff2EntityId, entities.pick {
                isEnergy(it) && isExport(it) && isTariff(it, 2)
            })
        )
    }
    related("solar")?.let { (deviceId, entities) ->
        result = result.copy(
            solarDeviceId = result.solarDeviceId ?: deviceId,
            solarPowerEntityId = fill("solar_power", result.solarPowerEntityId, entities.pick {
                isPower(it) && listOf("solar", "production", "current").any(it.normalizedName()::contains)
            } ?: entities.pick { isPower(it) }),
            // Only a sensor that resets daily: the catch-all fallback used to land on the
            // inverter's lifetime counter whenever no name said "today".
            solarEnergyEntityId = fill("solar_kwh", result.solarEnergyEntityId, entities.pick {
                isEnergy(it) && isDailyEnergyName(it.normalizedName())
            } ?: entities.singleOrNull { isEnergy(it) && !isCumulativeEnergyName(it.normalizedName()) }?.entity_id),
            solarLast7DaysEntityId = fill("solar_7d", result.solarLast7DaysEntityId, entities.pick {
                isEnergy(it) && (it.normalizedName().contains("7 days") || it.normalizedName().contains("seven"))
            }),
            solarLifetimeEntityId = fill("solar_lifetime", result.solarLifetimeEntityId, entities.pick {
                isEnergy(it) && it.normalizedName().contains("lifetime")
            })
        )
    }
    related("battery")?.let { (deviceId, entities) ->
        result = result.copy(
            batteryDeviceId = result.batteryDeviceId ?: deviceId,
            batteryPowerEntityId = fill("battery_power", result.batteryPowerEntityId, entities.pick { isPower(it) }),
            batteryEntityId = fill("battery_pct", result.batteryEntityId, entities.pick {
                it.deviceClass == "battery" || (unit(it) == "%" && it.normalizedName().contains("batter"))
            })
        )
    }
    related("gas")?.let { (deviceId, entities) ->
        result = result.copy(
            gasDeviceId = result.gasDeviceId ?: deviceId,
            gasEntityId = fill("gas", result.gasEntityId, entities.pick {
                it.deviceClass == "gas" || (unit(it).contains("m\u00B3") && !unit(it).contains("/"))
            }),
            gasCurrentEntityId = fill("gas_current", result.gasCurrentEntityId, entities.pick { unit(it).contains("m\u00B3/h") }),
            gasCostEntityId = fill("gas_cost", result.gasCostEntityId, entities.pick { isCost(it) })
        )
    }
    related("water")?.let { (deviceId, entities) ->
        result = result.copy(
            waterDeviceId = result.waterDeviceId ?: deviceId,
            waterEntityId = fill("water", result.waterEntityId, entities.pick {
                it.deviceClass == "water" || unit(it) == "L" ||
                    (unit(it).contains("m\u00B3") && !unit(it).contains("/"))
            }),
            waterCurrentEntityId = fill("water_current", result.waterCurrentEntityId, entities.pick {
                unit(it).contains("/min") || unit(it).contains("m\u00B3/h")
            }),
            waterCostEntityId = fill("water_cost", result.waterCostEntityId, entities.pick { isCost(it) })
        )
    }
    related("carbon")?.let { (deviceId, _) ->
        result = result.copy(carbonDeviceId = result.carbonDeviceId ?: deviceId)
    }
    return result
}

/** Import the standard entities exposed by SmartGateways' MQTT feed through DSMR Reader.
 *
 * These entities need not be selected in HA's Energy dashboard and DSMR Reader does not attach
 * them to a device. Match the integration's stable translation keys and MQTT topic-derived ids,
 * rather than localized friendly names. In DSMR terminology `delivered` means supplied by the
 * grid (import), while `returned` means sent back to the grid (export). */
internal fun importMqttP1EnergyEntities(
    config: HKIEnergyConfig,
    registry: List<HAEntityRegistryEntry>,
    liveEntities: List<HAEntity>
): HKIEnergyConfig {
    val liveById = liveEntities.associateBy { it.entity_id }
    val candidates = registry.asSequence()
        .filter { it.disabled_by == null }
        .filter { entry ->
            val identity = listOfNotNull(
                entry.entity_id,
                entry.unique_id,
                entry.translation_key
            ).joinToString(" ").lowercase()
            entry.platform == "dsmr_reader" ||
                identity.contains("dsmr_reading_") ||
                identity.contains("dsmr/reading/") ||
                identity.contains("smart_gateways") ||
                identity.contains("smartgateways")
        }
        .mapNotNull { entry -> liveById[entry.entity_id]?.let { entry to it } }
        .toList()
    if (candidates.isEmpty()) return config

    fun find(vararg identifiers: String): String? = candidates.firstNotNullOfOrNull { (entry, entity) ->
        val identities = listOfNotNull(entry.entity_id, entry.unique_id, entry.translation_key)
            .map { it.lowercase().replace('/', '_') }
        entity.entity_id.takeIf {
            identifiers.any { identifier -> identities.any { identity -> identity.endsWith(identifier) } }
        }
    }
    fun fill(role: String, current: String?, guessed: String?): String? =
        if (role in config.customizedEntityRoles) current else guessed ?: current

    val gasCurrent = candidates.firstNotNullOfOrNull { (entry, entity) ->
        val identities = listOfNotNull(entry.entity_id, entry.unique_id, entry.translation_key)
            .map { it.lowercase().replace('/', '_') }
        val unit = entity.attributes?.get("unit_of_measurement")?.jsonPrimitive?.contentOrNull.orEmpty()
        entity.entity_id.takeIf {
            identities.any { identity ->
                identity.endsWith("current_gas_usage") || identity.endsWith("gas_currently_delivered")
            } &&
                unit.contains("/")
        }
    }
    val gridPower = find("current_power_usage", "electricity_currently_delivered")
    val importTariff1 = find("low_tariff_usage", "electricity_delivered_1")
    val importTariff2 = find("high_tariff_usage", "electricity_delivered_2")
    val exportTariff1 = find("low_tariff_returned", "electricity_returned_1")
    val exportTariff2 = find("high_tariff_returned", "electricity_returned_2")
    val phasePower1 = find("current_power_usage_l1", "phase_currently_delivered_l1")
    val phasePower2 = find("current_power_usage_l2", "phase_currently_delivered_l2")
    val phasePower3 = find("current_power_usage_l3", "phase_currently_delivered_l3")
    val current1 = find("current_l1", "phase_power_current_l1")
    val current2 = find("current_l2", "phase_power_current_l2")
    val current3 = find("current_l3", "phase_power_current_l3")
    val voltage1 = find("current_voltage_l1", "phase_voltage_l1")
    val voltage2 = find("current_voltage_l2", "phase_voltage_l2")
    val voltage3 = find("current_voltage_l3", "phase_voltage_l3")
    val gas = find("gas_meter_usage", "extra_device_delivered")
    if (listOfNotNull(
            gridPower, importTariff1, importTariff2, exportTariff1, exportTariff2,
            phasePower1, phasePower2, phasePower3, current1, current2, current3,
            voltage1, voltage2, voltage3, gas, gasCurrent
        ).isEmpty()
    ) return config
    return config.copy(
        usesHomeAssistantEnergyPreferences = true,
        hasImportedRelatedEntities = true,
        gridPowerEntityId = fill(
            "grid_power", config.gridPowerEntityId,
            gridPower
        ),
        gridImportTariff1EntityId = fill(
            "import_t1", config.gridImportTariff1EntityId,
            importTariff1
        ),
        gridImportTariff2EntityId = fill(
            "import_t2", config.gridImportTariff2EntityId,
            importTariff2
        ),
        gridExportTariff1EntityId = fill(
            "export_t1", config.gridExportTariff1EntityId,
            exportTariff1
        ),
        gridExportTariff2EntityId = fill(
            "export_t2", config.gridExportTariff2EntityId,
            exportTariff2
        ),
        powerPhase1EntityId = fill("phase1", config.powerPhase1EntityId, phasePower1),
        powerPhase2EntityId = fill("phase2", config.powerPhase2EntityId, phasePower2),
        powerPhase3EntityId = fill("phase3", config.powerPhase3EntityId, phasePower3),
        currentPhase1EntityId = fill("current1", config.currentPhase1EntityId, current1),
        currentPhase2EntityId = fill("current2", config.currentPhase2EntityId, current2),
        currentPhase3EntityId = fill("current3", config.currentPhase3EntityId, current3),
        voltagePhase1EntityId = fill("voltage1", config.voltagePhase1EntityId, voltage1),
        voltagePhase2EntityId = fill("voltage2", config.voltagePhase2EntityId, voltage2),
        voltagePhase3EntityId = fill("voltage3", config.voltagePhase3EntityId, voltage3),
        gasEntityId = fill("gas", config.gasEntityId, gas),
        gasCurrentEntityId = fill("gas_current", config.gasCurrentEntityId, gasCurrent)
    )
}


/** How long a "newer HKI 7 / Home Assistant" answer is kept before Settings asks again. */
private const val UPDATE_INFO_INTERVAL_MS = 6 * 60 * 60 * 1000L

/** Outcome of the most recent NFC tag read, shown as a one-shot snackbar. */
data class NfcScanResult(val tagId: String, val success: Boolean)

class MainViewModel(val prefs: PreferencesManager, appCtx: Context? = null) : ViewModel() {
    private val networkMonitor = appCtx?.let { NetworkMonitor(it) }
    val currentSsid: StateFlow<String?> = networkMonitor?.currentSsid ?: MutableStateFlow(null)

    private data class InternalUrlFallback(val networkGeneration: Long, val failedUrl: String)
    private val internalUrlFallback = MutableStateFlow<InternalUrlFallback?>(null)

    /** The HA base URL to use right now: the internal URL when on a configured home Wi-Fi, else external. */
    private val preferredBaseUrl: Flow<String?> = combine(
        prefs.serverUrl,
        prefs.internalUrl,
        prefs.homeSsids,
        networkMonitor?.currentSsid ?: MutableStateFlow(null)
    ) { external, internal, homeSsids, ssid ->
        resolveBaseUrl(external, internal, homeSsids, ssid)
    }
    private val activeBaseUrl: Flow<String?> = combine(
        preferredBaseUrl,
        prefs.serverUrl,
        networkMonitor?.networkGeneration ?: MutableStateFlow(0L),
        internalUrlFallback
    ) { preferred, external, networkGeneration, fallback ->
        if (fallback?.networkGeneration == networkGeneration &&
            urlsEqual(fallback.failedUrl, preferred) &&
            !external.isNullOrBlank()
        ) external else preferred
    }

    private fun resolveBaseUrl(external: String?, internal: String?, homeSsids: List<String>, ssid: String?): String? =
        resolveHomeAssistantUrl(external, internal, homeSsids, ssid)

    private fun urlsEqual(first: String?, second: String?): Boolean =
        first?.trim()?.trimEnd('/')?.equals(second?.trim()?.trimEnd('/'), ignoreCase = true) == true

    private val _entities = MutableStateFlow<List<HAEntity>>(emptyList())
    val entities: StateFlow<List<HAEntity>> = _entities
    private val _displayName = MutableStateFlow("User")
    val displayName: StateFlow<String> = _displayName
    private val _profileAvatar = MutableStateFlow<String?>(null)
    val profileAvatar: StateFlow<String?> = _profileAvatar
    private val _profileBirthday = MutableStateFlow<String?>(null)
    val profileBirthday: StateFlow<String?> = _profileBirthday
    private val _profilePersonEntityId = MutableStateFlow<String?>(null)
    val profilePersonEntityId: StateFlow<String?> = _profilePersonEntityId
    private val originalProfilePictures = mutableMapOf<String, String?>()
    private val originalProfileBirthdays = mutableMapOf<String, String?>()

    // Keyed mirror used by UI selectors. Screens/widgets should observe the smallest set of
    // entity ids they render instead of collecting [entities], which invalidates them for every
    // Home Assistant state_changed event.
    private val _entitiesById = MutableStateFlow<Map<String, HAEntity>>(emptyMap())
    val entitiesById: StateFlow<Map<String, HAEntity>> = _entitiesById
    private val entityStateFlows = ConcurrentHashMap<String, MutableStateFlow<HAEntity?>>()
    private val matchingEntitySelectors = ConcurrentHashMap<String, StateFlow<List<HAEntity>>>()
    private var discoveredHeaderAlarmIds: List<String> = emptyList()

    private fun entityState(entityId: String): StateFlow<HAEntity?> =
        entityStateFlows.computeIfAbsent(entityId) {
            MutableStateFlow(_entitiesById.value[entityId])
        }

    fun entitiesFor(entityIds: Collection<String>): StateFlow<List<HAEntity>> {
        val ids = entityIds.distinct()
        if (ids.isEmpty()) return MutableStateFlow(emptyList())
        // Derived rather than stateIn: see DerivedStateFlow for why a per-call stateIn leaked.
        return DerivedStateFlow(
            current = { entitiesForNow(ids) },
            updates = combine(ids.map(::entityState)) { states -> states.filterNotNull() }
        )
    }

    private fun matchingUpdates(predicate: (HAEntity) -> Boolean): Flow<List<HAEntity>> =
        _entitiesById
            .map { byId -> byId.values.filter(predicate) }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)

    fun entitiesMatching(predicate: (HAEntity) -> Boolean): StateFlow<List<HAEntity>> =
        DerivedStateFlow(
            current = { _entitiesById.value.values.filter(predicate) },
            updates = matchingUpdates(predicate)
        )

    /** Shares broad/domain selectors used by multiple widgets so the global entity map is filtered
     * once per update rather than once per widget instance. The key must uniquely describe the
     * predicate and any values it captures. These keep a shared coroutine on purpose — one per
     * key, and keys come from configuration, so their number is bounded. */
    fun entitiesMatching(selectorKey: String, predicate: (HAEntity) -> Boolean): StateFlow<List<HAEntity>> =
        matchingEntitySelectors.computeIfAbsent(selectorKey) {
            matchingUpdates(predicate).stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                _entitiesById.value.values.filter(predicate)
            )
        }

    /** A full live entity list for pickers/dialogs, or a frozen current snapshot for dashboard
     * containers whose children own narrower entity subscriptions. */
    fun entityList(live: Boolean): StateFlow<List<HAEntity>> =
        if (live) entities else MutableStateFlow(_entities.value)

    fun entitiesForNow(entityIds: Collection<String>): List<HAEntity> {
        val byId = _entitiesById.value
        return entityIds.distinct().mapNotNull(byId::get)
    }

    /** A non-updating dependency snapshot for edit-mode previews. Recreated when edit mode opens,
     * while the underlying socket remains connected and current for the eventual return to runtime. */
    fun entitySnapshotFor(entityIds: Collection<String>): StateFlow<List<HAEntity>> =
        MutableStateFlow(entitiesForNow(entityIds))

    fun entitySnapshotMatching(predicate: (HAEntity) -> Boolean): StateFlow<List<HAEntity>> =
        MutableStateFlow(_entitiesById.value.values.filter(predicate))

    /** Guards read-change-publish of the entity list, so two of them at once can't undo each other. */
    private val publishLock = Any()

    /**
     * [downloaded] or what the app already has, whichever Home Assistant updated last. The full
     * list takes seconds to arrive on mobile data, and by then the live connection may have
     * brought something newer (an alarm going from arming to armed) that it must not undo.
     */
    private fun newerOf(downloaded: HAEntity): HAEntity {
        val known = _entitiesById.value[downloaded.entity_id] ?: return downloaded
        val knownAt = known.last_updated ?: return downloaded
        val downloadedAt = downloaded.last_updated ?: return downloaded
        return if (knownAt > downloadedAt) known else downloaded
    }

    private var alarmWatchJob: Job? = null

    /**
     * Follows an alarm through arming, pending and disarming by asking for its state every couple
     * of seconds, next to the live connection: an alarm stuck on "arming" because one event went
     * missing is not acceptable. Runs only during those states.
     */
    private fun watchChangingAlarms() {
        if (alarmWatchJob?.isActive == true) return
        fun changing() = _entitiesById.value.values.filter {
            it.entity_id.startsWith("alarm_control_panel.") && it.state in CHANGING_ALARM_STATES
        }
        if (changing().isEmpty()) return
        alarmWatchJob = viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                delay(2.seconds)
                val alarms = changing().ifEmpty { break }
                val currentClient = client?.takeIf { appVisible } ?: continue
                alarms.forEach { alarm ->
                    val now = runCatching { currentClient.getEntityState(alarm.entity_id) }.getOrNull()
                    if (now != null && now.state != alarm.state) realtimeBuffer[alarm.entity_id] = HAStateChange(alarm.entity_id, now)
                }
                flushRealtimeBuffer()
            }
        }
    }

    private fun publishEntities(value: List<HAEntity>) = synchronized(publishLock) {
        val profiled = value.map(::applyProfileOverride).map(::applyRegistryIcon)
        val alarmIds = profiled.asSequence()
            .map { it.entity_id }
            .filter { it.startsWith("alarm_control_panel.") }
            .sorted()
            .toList()
        if (alarmIds.isNotEmpty() && alarmIds != discoveredHeaderAlarmIds) {
            discoveredHeaderAlarmIds = alarmIds
            viewModelScope.launch { prefs.seedHeaderLeftAlarmEntitiesIfUnset(alarmIds) }
        }
        val previousById = _entitiesById.value
        val nextById = profiled.associateBy { it.entity_id }
        _entities.value = profiled
        _entitiesById.value = nextById
        if (_entityRegistry.value.isNotEmpty()) {
            client?.let { currentClient ->
                prefetchWeatherRoleEntities(currentClient, _entityRegistry.value)
            }
        }
        // Only selectors for entities whose value actually changed are notified. This avoids every
        // button/widget selector waking up for every unrelated Home Assistant event.
        entityStateFlows.forEach { (entityId, stateFlow) ->
            val next = nextById[entityId]
            if (previousById[entityId] != next) stateFlow.value = next
        }
        watchChangingAlarms()
    }

    private fun applyProfileOverride(entity: HAEntity): HAEntity {
        if (entity.entity_id != _profilePersonEntityId.value) return entity
        if (!originalProfilePictures.containsKey(entity.entity_id)) originalProfilePictures[entity.entity_id] = entity.entityPicture
        if (!originalProfileBirthdays.containsKey(entity.entity_id)) {
            originalProfileBirthdays[entity.entity_id] = entity.attributes?.get("birthday")?.jsonPrimitive?.contentOrNull
        }
        val attributes = buildJsonObject {
            entity.attributes?.forEach { (key, value) ->
                if (key !in setOf("friendly_name", "entity_picture", "birthday")) put(key, value)
            }
            put("friendly_name", JsonPrimitive(_displayName.value))
            (_profileAvatar.value?.takeIf(String::isNotBlank) ?: originalProfilePictures[entity.entity_id])
                ?.let { put("entity_picture", JsonPrimitive(it)) }
            (_profileBirthday.value?.takeIf(String::isNotBlank) ?: originalProfileBirthdays[entity.entity_id])
                ?.let { put("birthday", JsonPrimitive(it)) }
        }
        return entity.copy(attributes = attributes)
    }

    /** Surfaces the entity registry's icon override (which HA does not put in state attributes) as the
     * `icon` attribute, so `defaultEntityIconSlug` and every badge/button honour the icon set in Home
     * Assistant for all domains. A customize:-based `icon` attribute, when present, is left untouched. */
    private fun applyRegistryIcon(entity: HAEntity): HAEntity {
        if (registryIconById.isEmpty()) return entity
        val existing = entity.attributes?.get("icon")?.jsonPrimitive?.contentOrNull
        if (!existing.isNullOrBlank()) return entity
        val regIcon = registryIconById[entity.entity_id] ?: return entity
        val merged = buildJsonObject {
            entity.attributes?.forEach { (key, value) -> put(key, value) }
            put("icon", JsonPrimitive(regIcon))
        }
        return entity.copy(attributes = merged)
    }

    /** Rebuilds the entity-registry icon lookup and re-publishes entities so the override is applied
     * even when the registry loads after the first state batch. */
    private fun refreshRegistryIcons() {
        registryIconById = _entityRegistry.value
            .mapNotNull { e -> e.icon?.takeIf { it.isNotBlank() }?.let { e.entity_id to it } }
            .toMap()
        if (_entities.value.isNotEmpty()) publishEntities(_entities.value)
    }

    private val _areas = MutableStateFlow<List<HAArea>>(emptyList())
    val areas: StateFlow<List<HAArea>> = _areas

    private val _floors = MutableStateFlow<List<HAFloor>>(emptyList())
    val floors: StateFlow<List<HAFloor>> = _floors

    // ── Room following (ESPresense and friends) ──────────────────────────
    // The sensors publish the room name as their state, so everything below is ordinary entity
    // reading — no MQTT client anywhere in the app.

    /** This device owner's room-following settings, as configured by an admin in Family Sharing. */
    val roomFollow: StateFlow<Hki7RoomFollow> =
        prefs.roomFollow.stateIn(viewModelScope, SharingStarted.Eagerly, Hki7RoomFollow())

    /** The household's tracked room-presence sensors, for the people-per-room counters. */
    private val roomFollowRoster: StateFlow<List<String>> =
        prefs.roomFollowRoster.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** How many tracked people are in each area right now, keyed by area id. */
    val peopleByAreaId: StateFlow<Map<String, Int>> =
        combine(roomFollowRoster, _entities, _areas, roomFollow) { roster, entities, areas, follow ->
            peopleCountByArea(roster, entities.associateBy { it.entity_id }, areas, follow)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Which tracked people are in each area right now, so a counter can name them instead of
     *  only totalling them. Keyed by area id; values are roster sensor entity ids. */
    val peopleEntityIdsByAreaId: StateFlow<Map<String, List<String>>> =
        combine(roomFollowRoster, _entities, _areas, roomFollow) { roster, entities, areas, follow ->
            peopleByArea(roster, entities.associateBy { it.entity_id }, areas, follow)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** The area this device's owner is in right now, or null when following is off, the sensor
     *  says they are away, or the state matches no area. Unlike `confirmedRoomMove` this tracks
     *  the raw sensor with no dwell window — it is what the launch navigation reads. */
    val followedAreaId: StateFlow<String?> =
        combine(roomFollow, _entities, _areas) { follow, entities, areas ->
            if (!follow.isActive) return@combine null
            val state = entities.firstOrNull { it.entity_id == follow.sensorEntityId }?.state
            resolveFollowedArea(state, areas, follow)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Areas whose room the user has been asked about and declined, so a room they chose to stay
     *  out of doesn't ask again until they genuinely leave and come back. */
    private var lastDeclinedAreaId: String? = null
    private var dwellTracker: RoomDwellTracker? = null
    private var dwellTrackerSeconds: Int = -1

    /**
     * "Don't ask again for now", chosen from the prompt itself. Deliberately in-memory only: it is
     * meant to last until the app is started again, and a ViewModel field already has exactly that
     * lifetime. Persisting it would be wrong, and putting it in the policy would make a passing
     * per-device mood into an admin decision for the whole family.
     */
    private var promptSilencedUntilRestart = false

    private val _pendingRoomMove = MutableStateFlow<String?>(null)

    /** An area the user has demonstrably settled into, waiting on a switch-or-stay answer. */
    val pendingRoomMove: StateFlow<String?> = _pendingRoomMove

    private val _autoRoomMove = MutableStateFlow<String?>(null)

    /** A confirmed move to open straight away, used when the user turned prompting off. */
    val autoRoomMove: StateFlow<String?> = _autoRoomMove

    /**
     * Feeds the latest resolved room into the dwell tracker. Called on a timer rather than on
     * every state change, because confirming a move depends on elapsed time, not on the sensor
     * saying the same thing again.
     *
     * [currentAreaId] is the room already on screen: arriving where the user is already looking
     * is not a move worth interrupting them for.
     */
    fun observeRoomPresence(currentAreaId: String?, nowMillis: Long = System.currentTimeMillis()) {
        val follow = roomFollow.value
        // "Ask before switching rooms" being off means switch *without asking* — not stop following.
        // Treating it as a master off-switch left room following doing nothing at all after launch.
        // "Don't ask again until I restart" is different: that is the user asking to be left alone,
        // so it suppresses the silent switch too rather than trading a prompt for a surprise jump.
        if (!follow.isActive || promptSilencedUntilRestart) {
            _pendingRoomMove.value = null
            _autoRoomMove.value = null
            return
        }
        // The room may have been reached in the meantime — by tapping Switch, by navigating there
        // manually, or by the launch navigation — which makes a waiting prompt pointless.
        if (_pendingRoomMove.value == currentAreaId) _pendingRoomMove.value = null
        val dwell = follow.dwellSeconds.coerceAtLeast(Hki7RoomFollow.MIN_DWELL_SECONDS)
        if (dwellTrackerSeconds != dwell) {
            dwellTracker = RoomDwellTracker(dwell)
            dwellTrackerSeconds = dwell
        }
        val areaId = followedAreaId.value
        if (areaId != lastDeclinedAreaId) lastDeclinedAreaId = null
        val confirmed = dwellTracker?.update(areaId, nowMillis) ?: return
        if (confirmed == currentAreaId || confirmed == lastDeclinedAreaId) return
        if (follow.promptOnMove) {
            if (_pendingRoomMove.value == null) _pendingRoomMove.value = confirmed
        } else {
            _autoRoomMove.value = confirmed
        }
    }

    /** Consumed by the navigation host once it has actually opened the room. */
    fun consumeAutoRoomMove(areaId: String) {
        if (_autoRoomMove.value == areaId) _autoRoomMove.value = null
    }

    /** The user answered the move prompt. [accepted] false means they chose to stay put. */
    fun resolveRoomMove(accepted: Boolean) {
        if (!accepted) lastDeclinedAreaId = _pendingRoomMove.value
        _pendingRoomMove.value = null
    }

    /** "Don't ask again" from the prompt: no more move prompts until the app is started again. */
    fun silenceRoomMovePromptUntilRestart() {
        promptSilencedUntilRestart = true
        _pendingRoomMove.value = null
    }

    /** Retires a move that is no longer wanted — the toggle went off, or edit mode began. Clears
     *  the silent move as well as the prompt: a confirmed move left sitting in [autoRoomMove] would
     *  otherwise still be waiting to navigate after following had been switched off. */
    fun cancelRoomMovePrompt() {
        _pendingRoomMove.value = null
        _autoRoomMove.value = null
    }

    private val _collapsedFloorIds = MutableStateFlow<Set<String>>(emptySet())
    val collapsedFloorIds: StateFlow<Set<String>> = _collapsedFloorIds

    private val _areaWidgetsMapping = MutableStateFlow<Map<String, List<HKIRoomWidget>>>(emptyMap())
    val areaWidgetsMapping: StateFlow<Map<String, List<HKIRoomWidget>>> = _areaWidgetsMapping

    private val _areaConfigsMapping = MutableStateFlow<Map<String, HKIAreaConfig>>(emptyMap())
    val areaConfigsMapping: StateFlow<Map<String, HKIAreaConfig>> = _areaConfigsMapping

    private val _pageConfigsMapping = MutableStateFlow<Map<String, HKIPageConfig>>(emptyMap())
    val pageConfigsMapping: StateFlow<Map<String, HKIPageConfig>> = _pageConfigsMapping

    val dashboards: StateFlow<List<HKIDashboard>> = prefs.dashboards.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList()
    )
    val activeDashboardId: StateFlow<String?> = prefs.activeDashboardId.stateIn(
        viewModelScope, SharingStarted.Eagerly, null
    )
    val defaultDashboardId: StateFlow<String?> = prefs.defaultDashboardId.stateIn(
        viewModelScope, SharingStarted.Eagerly, null
    )
    val familyDashboardSubscribed: StateFlow<Boolean> = prefs.familyDashboardSubscribed.stateIn(
        viewModelScope, SharingStarted.Eagerly, false
    )
    val allowDashboardSwitch: StateFlow<Boolean> = prefs.enforcedAllowDashboardSwitch.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )
    val allowDashboardCreate: StateFlow<Boolean> = prefs.enforcedAllowDashboardCreate.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )
    val allowReimport: StateFlow<Boolean> = prefs.enforcedAllowReimport.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )

    /** Popup dialogs available to `custom_popup` actions on this dashboard. */
    val customPopups: StateFlow<List<HKICustomPopup>> = prefs.customPopups.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList()
    )
    private val _activePopup = MutableStateFlow<ActivePopup?>(null)
    /** The popup currently open, hosted once at the app root so any surface can trigger one. */
    val activePopup: StateFlow<ActivePopup?> = _activePopup

    private val _people = MutableStateFlow<List<HAEntity>>(emptyList())
    val people: StateFlow<List<HAEntity>> = _people

    private val _weather = MutableStateFlow<HAEntity?>(null)
    val weather: StateFlow<HAEntity?> = _weather

    private val _weatherForecast = MutableStateFlow<List<HAWeatherForecast>>(emptyList())
    val weatherForecast: StateFlow<List<HAWeatherForecast>> = _weatherForecast

    // On-demand forecast cache for weather widgets that reference a non-default weather entity,
    // keyed "$entityId:$type" (type = "daily" | "hourly").
    private val _weatherForecastCache = MutableStateFlow<Map<String, List<HAWeatherForecast>>>(emptyMap())
    val weatherForecastCache: StateFlow<Map<String, List<HAWeatherForecast>>> = _weatherForecastCache
    private val weatherForecastFetchedAt = mutableMapOf<String, Long>()

    fun weatherForecastFor(cacheKey: String): StateFlow<List<HAWeatherForecast>> =
        DerivedStateFlow(
            current = { weatherForecastForNow(cacheKey) },
            updates = _weatherForecastCache.map { it[cacheKey].orEmpty() }
        )

    fun weatherForecastForNow(cacheKey: String): List<HAWeatherForecast> =
        _weatherForecastCache.value[cacheKey].orEmpty()

    private val _calendarEvents = MutableStateFlow<Map<String, List<HACalendarEvent>>>(emptyMap())
    val calendarEvents: StateFlow<Map<String, List<HACalendarEvent>>> = _calendarEvents
    private val calendarEventsFetchedAt = mutableMapOf<String, Long>()

    fun calendarEventsFor(cacheKey: String): StateFlow<List<HACalendarEvent>> =
        DerivedStateFlow(
            current = { calendarEventsForNow(cacheKey) },
            updates = _calendarEvents.map { it[cacheKey].orEmpty() }
        )

    fun calendarEventsForNow(cacheKey: String): List<HACalendarEvent> =
        _calendarEvents.value[cacheKey].orEmpty()

    fun calendarEventsCacheKey(entityIds: List<String>, startMillis: Long, endMillis: Long): String =
        "${entityIds.distinct().sorted().joinToString(",")}|$startMillis|$endMillis"

    fun fetchWeatherForecastFor(entityId: String, type: String, force: Boolean = false) {
        val currentClient = client ?: return
        // Widgets and the weather dialog call this on every (re)composition; forecasts change
        // slowly, so serve the cache for a while instead of hitting HA on each open (the fetch
        // round-trip was what made the weather dialog feel sluggish).
        val key = "$entityId:$type"
        val fetchedAt = weatherForecastFetchedAt[key]
        val fresh = fetchedAt != null && System.currentTimeMillis() - fetchedAt < WEATHER_FORECAST_TTL_MS
        if (fresh && !force && _weatherForecastCache.value.containsKey(key)) return
        weatherForecastFetchedAt[key] = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching { currentClient.getWeatherForecast(entityId, type) }.getOrDefault(emptyList())
            if (result.isEmpty()) weatherForecastFetchedAt.remove(key)
            val current = _weatherForecastCache.value.toMutableMap()
            current[key] = result
            _weatherForecastCache.value = current
        }
    }

    fun fetchCalendarEvents(
        entityIds: List<String>,
        startMillis: Long,
        endMillis: Long,
        force: Boolean = false
    ) {
        val currentClient = client ?: return
        val ids = entityIds.distinct().filter { it.startsWith("calendar.") }
        if (ids.isEmpty()) return
        val key = calendarEventsCacheKey(ids, startMillis, endMillis)
        val fetchedAt = calendarEventsFetchedAt[key]
        val fresh = fetchedAt != null && System.currentTimeMillis() - fetchedAt < CALENDAR_EVENTS_TTL_MS
        if (fresh && !force && _calendarEvents.value.containsKey(key)) return
        calendarEventsFetchedAt[key] = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                currentClient.getCalendarEvents(ids, startMillis, endMillis)
                    .values
                    .flatten()
            }.onSuccess { events ->
                // Keys carry their time window, so every day, week or month a calendar shows adds
                // one and the old ones never come back. Keep the most recently fetched few.
                _calendarEvents.update { cache ->
                    val next = cache + (key to events)
                    if (next.size <= MAX_CALENDAR_CACHE_WINDOWS) next
                    else {
                        val keep = next.keys
                            .sortedByDescending { calendarEventsFetchedAt[it] ?: 0L }
                            .take(MAX_CALENDAR_CACHE_WINDOWS)
                            .toSet()
                        calendarEventsFetchedAt.keys.retainAll(keep)
                        next.filterKeys { it in keep }
                    }
                }
            }.onFailure {
                calendarEventsFetchedAt.remove(key)
                addLog("Calendar fetch failed: ${it.message}")
            }
        }
    }

    private val _status = MutableStateFlow(ConnectionStatus.IDLE)
    val status: StateFlow<ConnectionStatus> = _status
    private val _connectionError = MutableStateFlow<String?>(null)
    val connectionError: StateFlow<String?> = _connectionError

    private val _homeAssistantRestartPhase = MutableStateFlow(HomeAssistantRestartPhase.NONE)
    val homeAssistantRestartPhase: StateFlow<HomeAssistantRestartPhase> =
        _homeAssistantRestartPhase.asStateFlow()

    private val _connectionRoute = MutableStateFlow<HomeAssistantConnectionRoute?>(null)
    val connectionRoute: StateFlow<HomeAssistantConnectionRoute?> = _connectionRoute
    private val _connectionRouteSwitches = MutableSharedFlow<HomeAssistantConnectionRoute>(extraBufferCapacity = 1)
    val connectionRouteSwitches: SharedFlow<HomeAssistantConnectionRoute> = _connectionRouteSwitches.asSharedFlow()

    private val _currentUrl = MutableStateFlow("")
    val currentUrl: StateFlow<String> = _currentUrl

    /** Home Assistant's version per server address, read from get_config once connected. */
    private val _haVersions = MutableStateFlow<Map<String, String>>(emptyMap())

    /** The current home's Home Assistant version; null until it is known, and in demo mode. */
    val haVersion: StateFlow<String?> = combine(_haVersions, _currentUrl) { versions, url -> versions[url] }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _accessToken = MutableStateFlow<String?>(null)
    val accessToken: StateFlow<String?> = _accessToken

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs

    private val _historyMapping = MutableStateFlow<Map<String, List<HAHistoryEntry>>>(emptyMap())
    val historyMapping: StateFlow<Map<String, List<HAHistoryEntry>>> = _historyMapping

    // Entity/device registries, fetched on demand (used by the energy view's inverter device picker).
    private val _entityRegistry = MutableStateFlow<List<HAEntityRegistryEntry>>(emptyList())
    val entityRegistry: StateFlow<List<HAEntityRegistryEntry>> = _entityRegistry
    // entity_id -> HA-configured icon override from the entity registry (e.g. "mdi:washing-machine").
    // Merged into entity state attributes in publishEntities so every button/badge honours the icon
    // set in Home Assistant, for all domains — not just the ones with a name-based default.
    @Volatile private var registryIconById: Map<String, String> = emptyMap()
    private val _deviceRegistry = MutableStateFlow<List<HADeviceRegistryEntry>>(emptyList())
    val deviceRegistry: StateFlow<List<HADeviceRegistryEntry>> = _deviceRegistry

    /**
     * Power sensors indexed for buttons whose power sensor was never chosen (they show the guess
     * their settings offer). Rebuilt only when the set of power sensors, their source entities or
     * the registry change, not on every state change; one shared instance, so no per-button scan.
     */
    internal val powerSensorIndex: StateFlow<com.jimz011apps.hki7.ui.PowerSensorIndex> =
        combine(
            _entities.map(com.jimz011apps.hki7.ui.PowerSensorIndex::signature).distinctUntilChanged(),
            _entityRegistry
        ) { signature, registry -> com.jimz011apps.hki7.ui.PowerSensorIndex.fromSignature(signature, registry) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.jimz011apps.hki7.ui.PowerSensorIndex.EMPTY)

    /** Versions home-assistant.io publishes per channel, read only for a home without Version sensors. */
    private val _haPublishedVersions = MutableStateFlow<Map<HaReleaseChannel, String>>(emptyMap())
    private val haPublishedCheckedAt = mutableMapOf<HaReleaseChannel, Long>()

    /**
     * A newer Home Assistant than the current home runs, for Settings and About; null when it is
     * current or nothing is known. Declared after the registry it reads. Only computed while
     * something shows it, since it scans every entity on each state change.
     */
    val haUpdate: StateFlow<String?> =
        combine(haVersion, _entities, _entityRegistry, _haPublishedVersions) { installed, entities, registry, published ->
            installed?.let {
                haUpdateVersion(it, haVersionSensorReadings(entities, registry), haCoreUpdateLatest(entities), published)
            }
        }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _hkiUpdate = MutableStateFlow<GithubReleaseChecker.Latest?>(null)

    /** A newer HKI 7 (a release, or develop's version for a build past the release), or null. */
    val hkiUpdate: StateFlow<GithubReleaseChecker.Latest?> = _hkiUpdate
    private var hkiUpdateCheckedAt = 0L

    /**
     * Refreshes what [hkiUpdate] and [haUpdate] need from the internet, at most every few hours.
     * Settings calls it when it opens and when the Home Assistant version becomes known. HKI 7's
     * check honours "Watch releases"; Home Assistant's own version files are read only when no
     * Version sensor answers the question already.
     */
    fun refreshUpdateChecks() {
        fetchRegistries()
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val context = appContext
            if (!prefs.updateChecksEnabled.first()) {
                _hkiUpdate.value = null
            } else if (context != null && now - hkiUpdateCheckedAt >= UPDATE_INFO_INTERVAL_MS) {
                hkiUpdateCheckedAt = now
                val latest = GithubReleaseChecker.latest()
                if (latest == null) hkiUpdateCheckedAt = 0L // unreachable: try again next time
                else _hkiUpdate.value = GithubReleaseChecker.announceable(context, latest)
            }

            val installed = haVersion.value ?: return@launch
            if (haVersionSensorReadings(_entities.value, _entityRegistry.value).isNotEmpty()) return@launch
            val channel = haOwnChannel(installed, haCoreUpdateLatest(_entities.value))
            if (now - (haPublishedCheckedAt[channel] ?: 0L) < UPDATE_INFO_INTERVAL_MS) return@launch
            haPublishedCheckedAt[channel] = now
            val latest = HaPublishedVersions.latest(channel)
            if (latest == null) haPublishedCheckedAt.remove(channel)
            else _haPublishedVersions.update { it + (channel to latest) }
        }
    }
    private val _adaptiveLightingOptionsForms = MutableStateFlow<Map<String, JsonObject>>(emptyMap())
    val adaptiveLightingOptionsForms: StateFlow<Map<String, JsonObject>> = _adaptiveLightingOptionsForms

    // Energy statistics (recorder aggregates), keyed "entityId|period" so ranges don't mix.
    private val _energyStats = MutableStateFlow<Map<String, List<HAStatPoint>>>(emptyMap())
    val energyStats: StateFlow<Map<String, List<HAStatPoint>>> = _energyStats

    /** HA solar forecast provider id -> epoch millis -> forecast Wh for that hour. */
    private val _energySolarForecasts = MutableStateFlow<Map<String, Map<Long, Float>>>(emptyMap())
    val energySolarForecasts: StateFlow<Map<String, Map<Long, Float>>> = _energySolarForecasts

    private fun applyEnergySolarForecasts(raw: JsonObject?) {
        _energySolarForecasts.value = raw.orEmpty().mapNotNull provider@{ (providerId, value) ->
            val providerJson = runCatching { value.jsonObject }.getOrNull() ?: return@provider null
            val hours = runCatching { providerJson["wh_hours"]?.jsonObject }.getOrNull().orEmpty()
                .mapNotNull hour@{ (timestamp, amount) ->
                    val millis = runCatching { Instant.parse(timestamp).toEpochMilli() }.getOrNull()
                        ?: runCatching { OffsetDateTime.parse(timestamp).toInstant().toEpochMilli() }.getOrNull()
                        ?: return@hour null
                    val wh = amount.jsonPrimitive.doubleOrNull?.toFloat() ?: return@hour null
                    millis to wh
                }.toMap()
            providerId to hours
        }.toMap()
    }

    fun fetchHomeAssistantEnergySolarForecasts() {
        val currentClient = client ?: return
        viewModelScope.launch {
            runCatching { currentClient.getEnergySolarForecasts() }
                .onSuccess(::applyEnergySolarForecasts)
                .onFailure { addLog("Energy solar forecast unavailable: ${it.message}") }
        }
    }

    fun fetchEnergyStatistics(
        ids: List<String>, startMillis: Long, period: String, keySuffix: String,
        endMillis: Long? = null
    ) {
        val currentClient = client ?: return
        if (ids.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                val stats = currentClient.getStatistics(ids, startMillis, period, endMillis)
                _energyStats.value += stats.mapKeys { (id, _) -> "$id|$keySuffix" }
            }.onFailure { addLog("Statistics fetch failed: ${it.message}") }
        }
    }

    private var registriesLoaded = false
    private var adaptiveLightingOptionsRefreshJob: Job? = null
    private var adaptiveLightingOptionsEntryIds: Set<String> = emptySet()
    private var weatherRoleRefreshJob: Job? = null
    private var weatherRoleRegistrySignature: Int? = null

    /** Reads Adaptive Lighting membership once during the normal registry refresh. Dialogs can
     * then render from memory instead of starting an HA options flow while they are already open. */
    private fun prefetchAdaptiveLightingOptions(registry: List<HAEntityRegistryEntry>) {
        val entryIds = registry.asSequence()
            .filter { it.platform == "adaptive_lighting" }
            .mapNotNull(HAEntityRegistryEntry::config_entry_id)
            .filter(String::isNotBlank)
            .toSet()
        if (entryIds.isEmpty()) {
            adaptiveLightingOptionsRefreshJob?.cancel()
            adaptiveLightingOptionsEntryIds = emptySet()
            if (_adaptiveLightingOptionsForms.value.isNotEmpty()) {
                _adaptiveLightingOptionsForms.value = emptyMap()
                viewModelScope.launch { prefs.saveAdaptiveLightingOptionsForms(emptyMap()) }
            }
            return
        }
        if (adaptiveLightingOptionsRefreshJob?.isActive == true && entryIds == adaptiveLightingOptionsEntryIds) return
        adaptiveLightingOptionsEntryIds = entryIds
        adaptiveLightingOptionsRefreshJob?.cancel()
        adaptiveLightingOptionsRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            val fetched = fetchAdaptiveLightingLightForms(entryIds).mapValues { (_, form) ->
                // flow_id identifies the temporary options-flow session that was already aborted.
                JsonObject(form.filterKeys { it !in setOf("flow_id", "handler") })
            }
            val updated = _adaptiveLightingOptionsForms.value
                .filterKeys { it in entryIds }
                .toMutableMap()
                .apply { putAll(fetched) }
            if (updated != _adaptiveLightingOptionsForms.value) {
                prefs.saveAdaptiveLightingOptionsForms(updated)
                _adaptiveLightingOptionsForms.value = updated
            }
        }
    }

    /** Fill HA-wide weather roles from integration metadata while preserving valid user choices.
     * Astronomical Season is the one deliberate preference over an existing meteorological role. */
    private fun prefetchWeatherRoleEntities(
        currentClient: HomeAssistantClient,
        registry: List<HAEntityRegistryEntry>
    ) {
        val relevant = registry.filter { it.platform in setOf("moon", "season", "airvisual") }
        val liveRelevantIds = relevant.map(HAEntityRegistryEntry::entity_id)
            .filter { it in _entitiesById.value }
        val signature = 31 * relevant.hashCode() + liveRelevantIds.hashCode()
        if (weatherRoleRefreshJob != null && weatherRoleRegistrySignature == signature) return
        weatherRoleRegistrySignature = signature
        weatherRoleRefreshJob?.cancel()
        weatherRoleRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            val seasonEntries = if (relevant.any { it.platform == "season" }) {
                runCatching { currentClient.getConfigEntries("season") }.getOrDefault(emptyList())
            } else emptyList()
            val discovered = discoverWeatherRoleEntities(_entities.value, registry, seasonEntries)
            val liveIds = _entities.value.mapTo(hashSetOf(), HAEntity::entity_id)
            val registryByEntity = registry.associateBy(HAEntityRegistryEntry::entity_id)
            val entitiesById = _entities.value.associateBy(HAEntity::entity_id)
            val seasonEntriesById = seasonEntries.associateBy(HAConfigEntry::entry_id)

            val currentMoon = prefs.moonEntityId.first()
            if (discovered.moonEntityId != null && currentMoon !in liveIds) {
                prefs.saveWeatherExtraEntity("moon", discovered.moonEntityId)
            }

            val currentSeason = prefs.seasonEntityId.first()
            val currentIsExplicitlyAstronomical = isExplicitAstronomicalSeason(
                currentSeason,
                entitiesById,
                registryByEntity,
                seasonEntriesById
            )
            if (
                discovered.seasonEntityId != null &&
                (currentSeason !in liveIds ||
                    (discovered.seasonIsExplicitlyAstronomical && !currentIsExplicitlyAstronomical))
            ) {
                prefs.saveWeatherExtraEntity("season", discovered.seasonEntityId)
            }

            val currentAqi = prefs.aqiEntityId.first()
            if (discovered.aqiEntityId != null && currentAqi !in liveIds) {
                prefs.saveWeatherExtraEntity("aqi", discovered.aqiEntityId)
            }
        }
    }

    private val _configEntryDomains = MutableStateFlow<Set<String>>(emptySet())
    /** Domains of the integrations set up (and enabled) in Home Assistant, from `config_entries/get`. */
    val configEntryDomains: StateFlow<Set<String>> = _configEntryDomains

    fun fetchRegistries(force: Boolean = false) {
        val currentClient = client ?: return
        // Registries barely change at runtime; dialogs call this on open, so serve the cache.
        if (
            registriesLoaded &&
            _entityRegistry.value.isNotEmpty() &&
            _deviceRegistry.value.isNotEmpty() &&
            !force
        ) return
        registriesLoaded = true
        viewModelScope.launch {
            runCatching {
                // Integrations without entities of their own (Radio Browser is only a media
                // source) are only visible as config entries. Before the registry, so whatever
                // recomposes on the registry already sees them.
                runCatching { currentClient.getConfigEntries() }.getOrNull()?.let { entries ->
                    _configEntryDomains.value = entries.filter { it.disabled_by == null }.mapTo(HashSet()) { it.domain }
                }
                _entityRegistry.value = currentClient.getEntityRegistry()
                prefetchAdaptiveLightingOptions(_entityRegistry.value)
                prefetchWeatherRoleEntities(currentClient, _entityRegistry.value)
                _deviceRegistry.value = currentClient.getDeviceRegistry()
                publishWearConfig()
            }.onFailure {
                registriesLoaded = false
                addLog("Registry fetch failed: ${it.message}")
            }
        }
    }

    /**
     * Recomputes the room list a paired watch sees and hands the watch its whole configuration.
     *
     * Driven from here because the areas and both registries only exist once the view model has
     * loaded them, and the Data Layer push runs from a background service with no view model to
     * ask. Cheap and idempotent: with no watch paired the push resolves to nothing.
     */
    fun publishWearConfig() {
        viewModelScope.launch {
            runCatching {
                // Quick actions saved before they recorded their home are assigned to this one
                // now that its entities are known, so the car can reach them after a switch.
                prefs.activeHomeAssistantInstanceId.first()?.let { activeId ->
                    prefs.claimUnassignedQuickActions(
                        activeId,
                        _entitiesById.value.keys + _entityRegistry.value.map { it.entity_id }
                    )
                }
                val policy = prefs.enforcedSearchPolicyNow()
                val rooms = buildWearRooms(
                    areas = _areas.value,
                    // The dashboard as rendered, not the registry: this is what makes the watch
                    // show exactly what the phone shows, hidden buttons and thermostats included.
                    areaWidgets = _areaWidgetsMapping.value,
                    areaConfigs = _areaConfigsMapping.value,
                    knownEntityIds = _entitiesById.value.keys,
                    isAllowed = policy::canSearchEntity,
                )
                prefs.saveWearRooms(rooms)
                appContext?.let { WearSync.push(it) }
            }.onFailure { addLog("Watch sync failed: ${it.message}") }
        }
    }

    private val _isEditMode = MutableStateFlow(false)
    val isEditMode: StateFlow<Boolean> = _isEditMode

    // When an admin restricts this user to aesthetics-only editing (Family Sharing permission),
    // structural changes — adding/removing widgets, buttons, and rooms — are blocked while visual
    // edits (icon, name, theme, wallpaper) stay available. Mirrors prefs.enforcedAestheticsOnly.
    private val _aestheticsOnlyEditing = MutableStateFlow(false)
    val aestheticsOnlyEditing: StateFlow<Boolean> = _aestheticsOnlyEditing

    private val _dashboardMode = MutableStateFlow("auto")
    val dashboardMode: StateFlow<String> = _dashboardMode

    private val _uiRevision = MutableStateFlow(0)
    val uiRevision: StateFlow<Int> = _uiRevision

    private val _forcedLogoutReason = MutableStateFlow<String?>(null)
    val forcedLogoutReason: StateFlow<String?> = _forcedLogoutReason

    // Result of the most recent NFC tag tap, for a one-shot snackbar. Same set-observe-clear
    // idiom as [forcedLogoutReason] above: MainApp reacts once, then clears it back to null.
    private val _nfcScanResult = MutableStateFlow<NfcScanResult?>(null)
    val nfcScanResult: StateFlow<NfcScanResult?> = _nfcScanResult
    fun clearNfcScanResult() { _nfcScanResult.value = null }

    // Notification history (persisted; written by the push channel and the foreground service).
    // Non-archived entries expire after the chosen retention (purged on read here and on every
    // append). Changing the setting re-filters straight away.
    val notifications: StateFlow<List<HKINotification>> =
        combine(prefs.notificationHistory, prefs.notificationRetentionHours) { list, hours ->
            val cutoff = notificationRetentionCutoff(hours)
            list.filter { it.survivesHistoryPurge(cutoff) }
        }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private fun updateNotifications(transform: (List<HKINotification>) -> List<HKINotification>) {
        val context = appContext ?: return
        viewModelScope.launch {
            // Under the history lock, so a push appended meanwhile isn't written over with the
            // list read before it. Also drops the stored pictures of entries deleted or cleared.
            val _ = editNotificationHistory(context, prefs, transform)
        }
    }

    // Deleting, reading or archiving an alarm stream push that is still ringing silences it.
    fun deleteNotification(id: String) {
        NotificationAlarmSound.stop(id)
        updateNotifications { list -> list.filterNot { it.id == id } }
    }

    /** Clears all non-archived notifications; the archive is untouched. */
    fun clearNotifications() = updateNotifications { list -> list.filter { it.archived } }

    fun setNotificationRead(id: String, read: Boolean) {
        if (read) NotificationAlarmSound.stop(id)
        updateNotifications { list -> list.map { if (it.id == id) it.copy(read = read) else it } }
    }

    fun markAllNotificationsRead() =
        updateNotifications { list -> list.map { if (it.archived) it else it.copy(read = true) } }

    fun markAllNotificationsUnread() =
        updateNotifications { list -> list.map { if (it.archived) it else it.copy(read = false) } }

    fun clearArchivedNotifications() = updateNotifications { list -> list.filterNot { it.archived } }

    fun archiveNotification(id: String) {
        NotificationAlarmSound.stop(id)
        updateNotifications { list -> list.map { if (it.id == id) it.copy(archived = true, read = true) else it } }
    }

    fun unarchiveNotification(id: String) =
        updateNotifications { list -> list.map { if (it.id == id) it.copy(archived = false) else it } }

    private val _cameraPopupSettings = MutableStateFlow(CameraPopupSettings())
    val cameraPopupSettings: StateFlow<CameraPopupSettings> = _cameraPopupSettings

    private val _activeCameraPopup = MutableStateFlow<CameraPopupRequest?>(null)
    val activeCameraPopup: StateFlow<CameraPopupRequest?> = _activeCameraPopup

    private var cameraPopupSettingsPersistJob: Job? = null

    fun saveCameraPopupSettings(settings: CameraPopupSettings) {
        _cameraPopupSettings.value = settings
        cameraPopupSettingsPersistJob?.cancel()
        cameraPopupSettingsPersistJob = viewModelScope.launch {
            delay(300.milliseconds)
            prefs.saveCameraPopupSettings(_cameraPopupSettings.value)
        }
    }

    fun dismissCameraPopup(nonce: String? = null) {
        val current = _activeCameraPopup.value ?: return
        if (nonce != null && current.nonce != nonce) return
        _activeCameraPopup.value = null
        lastUserActivityAt = SystemClock.elapsedRealtime()
    }

    private val _screensaverSettings = MutableStateFlow(ScreensaverSettings())
    val screensaverSettings: StateFlow<ScreensaverSettings> = _screensaverSettings

    private val _screensaverVisible = MutableStateFlow(false)
    val screensaverVisible: StateFlow<Boolean> = _screensaverVisible

    @Volatile private var lastUserActivityAt = SystemClock.elapsedRealtime()

    private var screensaverSettingsPersistJob: Job? = null

    fun saveScreensaverSettings(settings: ScreensaverSettings) {
        _screensaverSettings.value = settings
        screensaverSettingsPersistJob?.cancel()
        screensaverSettingsPersistJob = viewModelScope.launch {
            delay(300.milliseconds)
            prefs.saveScreensaverSettings(_screensaverSettings.value)
        }
    }

    private val _devicePanelSettings = MutableStateFlow(DevicePanelSettings())
    val devicePanelSettings: StateFlow<DevicePanelSettings> = _devicePanelSettings

    private var devicePanelSettingsPersistJob: Job? = null

    fun saveDevicePanelSettings(settings: DevicePanelSettings) {
        val previous = _devicePanelSettings.value
        _devicePanelSettings.value = settings
        devicePanelSettingsPersistJob?.cancel()
        devicePanelSettingsPersistJob = viewModelScope.launch {
            delay(300.milliseconds)
            prefs.saveDevicePanelSettings(_devicePanelSettings.value)
            if (previous.extraSensorsEnabled != settings.extraSensorsEnabled ||
                previous.cameraStreamEnabled != settings.cameraStreamEnabled
            ) {
                appContext?.let { LocationWork.syncNow(it) }
            }
        }
    }

    fun noteUserActivity() {
        lastUserActivityAt = SystemClock.elapsedRealtime()
    }

    fun tickScreensaver() {
        val settings = _screensaverSettings.value
        if (!settings.enabled || !appVisible || _activeCameraPopup.value != null) {
            if (_screensaverVisible.value) _screensaverVisible.value = false
            return
        }
        val idleMs = SystemClock.elapsedRealtime() - lastUserActivityAt
        if (idleMs >= settings.clampedTimeoutSeconds() * 1000L) {
            _screensaverVisible.value = true
        }
    }

    fun hideScreensaver() {
        lastUserActivityAt = SystemClock.elapsedRealtime()
        _screensaverVisible.value = false
    }

    /** Evaluated on every websocket state change, before the 120ms UI debounce, so short motion
     *  pulses still open the popup. */
    private fun evaluateCameraPopupTriggers(change: HAStateChange) {
        val settings = _cameraPopupSettings.value
        if (!settings.enabled) return
        if (settings.rules.none { it.enabled && it.triggerEntityId == change.entityId }) return
        val previous = change.oldState
            ?: _entities.value.firstOrNull { it.entity_id == change.entityId }
        val next = change.newState
        val entityStates = _entities.value.associateBy { it.entity_id }
        val now = LocalTime.now()
        val matches = matchingCameraPopupRules(
            settings = settings,
            changedEntityId = change.entityId,
            previousState = previous?.state,
            nextState = next?.state,
            enableStateFor = { id ->
                if (id == change.entityId) next?.state else entityStates[id]?.state
            },
            nowMinutes = now.hour * 60 + now.minute,
        )
        val rule = matches.lastOrNull() ?: return
        _screensaverVisible.value = false
        _activeCameraPopup.value = CameraPopupRequest(
            nonce = UUID.randomUUID().toString(),
            ruleId = rule.id,
            title = rule.displayName(),
            cameraEntityId = rule.cameraEntityId,
            timeoutMs = rule.clampedTimeoutSeconds() * 1000L,
            fullscreen = rule.fullscreen,
        )
    }


    /**
     * Fires a notification action tapped in the in-app panel or banner. Goes through the same
     * [NotificationActions] dispatcher as the system-shade buttons, so HA receives an identical
     * `mobile_app_notification_action` event either way. The entry is marked spent right away —
     * HA has no notion of a used action and would accept the same one again.
     */
    fun fireNotificationAction(
        notification: HKINotification,
        action: HKINotificationAction,
        replyText: String? = null
    ) {
        val context = appContext ?: return
        val requestedAtMillis = System.currentTimeMillis()
        // A message that arrived while HKI was in the background also sits in the notification
        // shade with the same buttons. Answering it here clears that copy, as answering it from
        // the shade does. A tagged one is only cleared while it is still the newest with its tag,
        // since a later message with the same tag replaced it there.
        val newestWithTag = notification.tag == null || notifications.value
            .filter { it.tag == notification.tag && it.instanceId == notification.instanceId }
            .maxByOrNull { it.timestamp }?.id == notification.id
        if (newestWithTag) {
            val _ = runCatching {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager)
                    .cancel(systemNotificationId(notification.instanceId, notification.tag, notification.id))
            }
        }
        updateNotifications { list ->
            list.map {
                if (it.id == notification.id) it.copy(firedAction = action.action, read = true) else it
            }
        }
        viewModelScope.launch {
            val result = runCatching {
                NotificationActions.fire(
                    context, notification.instanceId, action.action, action.actionData, replyText,
                    requestedAtMillis = requestedAtMillis,
                )
            }.getOrDefault(ActionDispatchResult.RETRY)
            // Offline or mid-restart: hand off to the same retry worker the shade buttons use.
            if (result == ActionDispatchResult.RETRY) {
                NotificationActionWorker.enqueue(
                    context, notification.instanceId, action.action,
                    NotificationActions.encodeActionData(action.actionData), replyText,
                    requestedAtMillis = requestedAtMillis,
                )
            }
        }
    }

    // ── Event timeline ──────────────────────────────────────────────────
    // Which entities are on the household roster, and the events themselves. Nothing here is
    // persisted: Home Assistant's recorder is already the store, so re-reading on open is both
    // cheaper than maintaining a local copy and always correct.

    private val _eventRoster = MutableStateFlow<Hki7EventsRoster?>(null)
    /** Null until the roster has been fetched, or when the component can't answer at all. */
    val eventRoster: StateFlow<Hki7EventsRoster?> = _eventRoster

    private val _eventTimeline = MutableStateFlow<List<HALogbookEvent>>(emptyList())
    val eventTimeline: StateFlow<List<HALogbookEvent>> = _eventTimeline

    private val _eventTimelineLoading = MutableStateFlow(false)
    val eventTimelineLoading: StateFlow<Boolean> = _eventTimelineLoading

    /**
     * Starts streaming the household event timeline for the last [hours] hours.
     *
     * Called when the Events tab becomes visible and cancelled when it stops being — an extra
     * websocket subscription held for the whole session would work against the event-driven,
     * battery-conscious posture the rest of the app is built on, and nothing off-screen reads it.
     */
    fun startEventTimeline(hours: Long) {
        eventTimelineJob?.cancel()
        _eventTimelineLoading.value = true
        _eventTimeline.value = emptyList()
        eventTimelineJob = viewModelScope.launch(Dispatchers.IO) {
            val context = appContext
            val roster = if (context == null) null else {
                runCatching { HaParentalControls.eventsRoster(context) }.getOrNull()
            }
            _eventRoster.value = roster
            // Domains are stored unexpanded so they keep covering entities added after an admin
            // picked them, which means resolving them here against the live entity list rather
            // than trusting a snapshot the component took at save time.
            val entityIds = roster?.resolve(_entities.value).orEmpty()
            if (entityIds.isEmpty()) {
                _eventTimelineLoading.value = false
                return@launch
            }
            val since = System.currentTimeMillis() - hours.coerceAtLeast(1) * 60 * 60 * 1000
            // The backfill for a day of a busy household is thousands of events, and it arrives as
            // a burst. Publishing each one straight to the StateFlow would copy the whole list per
            // event — the same quadratic shape that made opening a busy entity's history ANR — so
            // events accumulate here and are published in batches instead.
            val buffer = ArrayDeque<HALogbookEvent>()
            val flushSignal = Channel<Unit>(Channel.CONFLATED)
            fun publish() {
                _eventTimeline.value = buffer.toList()
                _eventTimelineLoading.value = false
            }
            while (currentCoroutineContext().isActive) {
                val currentClient = client
                if (currentClient == null) {
                    delay(2.seconds)
                    continue
                }
                val flusher = launch {
                    for (signal in flushSignal) {
                        delay(150.milliseconds)
                        publish()
                    }
                }
                addLog("Event timeline: subscribing to ${entityIds.size} entities over ${hours}h")
                try {
                    currentClient.subscribeLogbook(entityIds, since).collect { event ->
                        // Newest first, matching the notification list above it. History streams
                        // oldest-first and live events follow, so adding at the front puts both in
                        // the right place without ever re-sorting.
                        buffer.addFirst(event)
                        while (buffer.size > MAX_TIMELINE_EVENTS) buffer.removeLast()
                        flushSignal.trySend(Unit)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e.message != "AUTH_EXPIRED") {
                        addLog("Event timeline interrupted: ${e.message}")
                    }
                } finally {
                    flusher.cancel()
                }
                publish()
                // A reconnect re-runs the same window, so start clean rather than showing every
                // backfilled event twice.
                buffer.clear()
                delay(3.seconds)
            }
        }
    }

    /** Stops the timeline subscription. Safe to call when it was never started. */
    fun stopEventTimeline() {
        // Logged so "did the subscription actually stop when I closed the drawer?" is answerable
        // from Settings › Connection rather than only from Home Assistant's own websocket log.
        if (eventTimelineJob != null) addLog("Event timeline: unsubscribed")
        eventTimelineJob?.cancel()
        eventTimelineJob = null
        _eventTimelineLoading.value = false
    }

    private val undoStack = mutableListOf<Snapshot>()
    private val redoStack = mutableListOf<Snapshot>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo

    private data class Snapshot(
        val widgets: Map<String, List<HKIRoomWidget>>,
        val areaOrder: List<String>,
        val areaConfigs: Map<String, HKIAreaConfig>,
        val pageConfigs: Map<String, HKIPageConfig>,
        val floors: List<HAFloor>
    )

    private fun takeSnapshot() {
        undoStack.add(Snapshot(_areaWidgetsMapping.value, _areas.value.map { it.area_id }, _areaConfigsMapping.value, _pageConfigsMapping.value, _floors.value))
        redoStack.clear()
        if (undoStack.size > 20) undoStack.removeAt(0)
        updateHistoryState()
    }

    fun undo() {
        if (undoStack.isNotEmpty()) {
            val currentSnapshot = Snapshot(_areaWidgetsMapping.value, _areas.value.map { it.area_id }, _areaConfigsMapping.value, _pageConfigsMapping.value, _floors.value)
            redoStack.add(currentSnapshot)
            restoreSnapshot(undoStack.removeAt(undoStack.size - 1))
            updateHistoryState()
        }
    }

    fun redo() {
        if (redoStack.isNotEmpty()) {
            val currentSnapshot = Snapshot(_areaWidgetsMapping.value, _areas.value.map { it.area_id }, _areaConfigsMapping.value, _pageConfigsMapping.value, _floors.value)
            undoStack.add(currentSnapshot)
            restoreSnapshot(redoStack.removeAt(redoStack.size - 1))
            updateHistoryState()
        }
    }

    private fun updateHistoryState() {
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
    }

    private fun restoreSnapshot(snapshot: Snapshot) {
        _areaWidgetsMapping.value = snapshot.widgets
        _areaConfigsMapping.value = snapshot.areaConfigs
        _pageConfigsMapping.value = snapshot.pageConfigs
        _floors.value = snapshot.floors
        sortAreas(snapshot.areaOrder)
        // Force UI that caches an optimistic local order (ReorderableGrid) to rebuild against the
        // restored state. Without this an undo/redo made while editing a reorderable list (e.g. the
        // Climate tabs) isn't reflected until edit mode is toggled off. Discrete user action, so the
        // resulting rebuild/scroll-reset is acceptable here (unlike per-edit, which we never bump).
        _uiRevision.value += 1
        viewModelScope.launch {
            prefs.saveAreaWidgets(snapshot.widgets)
            prefs.saveAreaConfigs(snapshot.areaConfigs)
            prefs.savePageConfigs(snapshot.pageConfigs)
            prefs.saveAreaOrder(snapshot.areaOrder)
            prefs.saveFloors(snapshot.floors)
        }
    }

    private val _weatherDisplayType = MutableStateFlow("Weather")
    val weatherDisplayType: StateFlow<String> = _weatherDisplayType

    private val _headerLeftDisplayType = MutableStateFlow("None")
    val headerLeftDisplayType: StateFlow<String> = _headerLeftDisplayType

    private val _use24hFormat = MutableStateFlow(true)
    val use24hFormat: StateFlow<Boolean> = _use24hFormat

    private val _useFullDayName = MutableStateFlow(false)
    val useFullDayName: StateFlow<Boolean> = _useFullDayName

    private val _weatherExtraEntities = MutableStateFlow<Map<String, String?>>(emptyMap())
    val weatherExtraEntities: StateFlow<Map<String, String?>> = _weatherExtraEntities

    private val _weatherCardWidths = MutableStateFlow<Map<String, String>>(emptyMap())
    val weatherCardWidths: StateFlow<Map<String, String>> = _weatherCardWidths

    private val _headerAlarmEntityIds = MutableStateFlow<List<String>>(emptyList())
    val headerAlarmEntityIds: StateFlow<List<String>> = _headerAlarmEntityIds

    private val _headerLeftAlarmEntityIds = MutableStateFlow<List<String>>(emptyList())
    val headerLeftAlarmEntityIds: StateFlow<List<String>> = _headerLeftAlarmEntityIds

    private val _alarmPendingSeconds = MutableStateFlow(0)
    val alarmPendingSeconds: StateFlow<Int> = _alarmPendingSeconds

    private var client: HomeAssistantClient? = null
    private var pollJob: Job? = null
    private var realtimeJob: Job? = null
    private var eventTimelineJob: Job? = null
    private var sharedDashboardEventsJob: Job? = null
    private var pushJob: Job? = null
    private val realtimeBuffer = ConcurrentHashMap<String, HAStateChange>()
    @Volatile private var uiUpdatesPaused = false
    @Volatile private var uiUpdatesPausedAt = 0L
    private var refreshJob: Job? = null
    private var internalUrlRetryJob: Job? = null
    private var initialAutoGenerationJob: Job? = null
    private var tokenRefreshJob: Job? = null
    private var highAccuracyJob: Job? = null
    private var homeAssistantRestartMonitorJob: Job? = null
    private val refreshMutex = Mutex()
    private val automationActionsMutex = Mutex()
    private var cachedAutomationActions: List<HAActionDefinition> = emptyList()
    private var lastTokenRefreshAt = 0L
    private var appVisible = true.also { AppVisibilityTracker.isVisible = true }
    private var lastDashboardRefreshAt = 0L
    // Available from construction for family sync even when location reporting is disabled. The
    // previous lazy assignment in startLocationReporting accidentally made dashboard sync depend
    // on the user granting/enabling location.
    private var appContext: Context? = appCtx?.applicationContext
    private var batteryReceiver: android.content.BroadcastReceiver? = null
    private var lastReportedBatteryPct = -1
    private var lastReportedCharging: Boolean? = null
    private var ignoreWidgetPrefsUntil = 0L
    private var ignoreConfigPrefsUntil = 0L
    private var activeConnectionKey: String? = null
    /** Instance whose client completed the authentication probe. Kept separate from the selected
     * preference because those values briefly differ during an instance switch. */
    private val connectedInstanceId = MutableStateFlow<String?>(null)
    /** Every writer of [activeConnectionKey] must go through this so the format can never drift
     *  between writers — a mismatch there previously made `observeSettings()` treat the client a
     *  reconnect had just rebuilt as "stale" and tear the whole sync stack down a second time,
     *  racing its own rebuild on literally every reconnect. */
    private fun connectionKeyFor(url: String, token: String): String =
        "$url|$token|${networkMonitor?.networkGeneration?.value ?: 0L}"
    private var observedHomeAssistantInstanceId: String? = null
    private var startupRefreshAttemptedFor: String? = null
    // Consecutive silent-refresh failures while the UI still shows CONNECTED. Brief websocket blips
    // are kept invisible, but a sustained outage (e.g. trusted-network login taken off Wi-Fi, where
    // the socket can stall without throwing) must eventually surface the connection-error overlay.
    private var consecutiveSilentRefreshFailures = 0
    private var protectExistingRoomsOnNextImport = false
    // Touched from both the background poll (Dispatchers.Default) and main-thread optimistic
    // setters, so these must be concurrency-safe.
    private val pendingEntityStates = ConcurrentHashMap<String, PendingEntityState>()
    private val pendingBrightness = ConcurrentHashMap<String, PendingBrightness>()
    private val pendingCoverPosition = ConcurrentHashMap<String, PendingCoverPosition>()
    private val pendingCoverTilt = ConcurrentHashMap<String, PendingCoverPosition>()

    private data class PendingEntityState(val state: String, val expiresAt: Long, val requestedAt: Long)
    private data class PendingBrightness(val brightness: Int, val expiresAt: Long, val requestedAt: Long)
    private data class PendingCoverPosition(val position: Int, val expiresAt: Long, val requestedAt: Long)

    init {
        viewModelScope.launch {
            _entityRegistry.collect { entries ->
                com.jimz011apps.hki7.ui.screens.EntityRegistryHints.byId = entries.associateBy { it.entity_id }
            }
        }
        // Connected apps are independent of the Home Assistant connection — a TidyShop widget must
        // keep working while HA is unreachable — so this is wired up here rather than in the
        // connect path, and follows the app's own foreground transitions from setAppVisible.
        TidyShopSync.initialize(prefs)
        viewModelScope.launch {
            prefs.adaptiveLightingOptionsForms.collect { cached ->
                if (cached != _adaptiveLightingOptionsForms.value) {
                    _adaptiveLightingOptionsForms.value = cached
                }
            }
        }
        viewModelScope.launch {
            prefs.cameraPopupSettings.collect { _cameraPopupSettings.value = it }
        }
        viewModelScope.launch {
            prefs.screensaverSettings.collect { _screensaverSettings.value = it }
        }
        viewModelScope.launch {
            prefs.devicePanelSettings.collect { _devicePanelSettings.value = it }
        }
        viewModelScope.launch {
            prefs.enforcedAestheticsOnly.collect { _aestheticsOnlyEditing.value = it }
        }
        viewModelScope.launch {
            _entityRegistry.collect { refreshRegistryIcons() }
        }
        networkMonitor?.let { monitor ->
            viewModelScope.launch {
                monitor.networkChangeGeneration.drop(1).collect {
                    internalUrlFallback.value?.let { fallback ->
                        if (appVisible) scheduleInternalUrlRetry(fallback, retryImmediately = true)
                    }
                }
            }
        }
        viewModelScope.launch {
            prefs.ensureDashboardStore()
            val defaultId = prefs.defaultDashboardId.first()
            val activeId = prefs.activeDashboardId.first()
            if (defaultId != null && activeId != defaultId) prefs.switchDashboard(defaultId)
        }
        observeSettings()
        observeAreaWidgets()
        observeAreaConfigs()
        observePageConfigs()
        observeDashboard()
        observeWeatherPrefs()
        // Auto generation is a persisted command, not merely a UI state. Observing it here makes
        // the first import start as soon as onboarding commits the choice, even if the composable
        // handoff or activity lifecycle does not deliver another callback.
        viewModelScope.launch {
            prefs.pendingAutoTakeover.distinctUntilChanged().collect { pending ->
                if (pending) completeInitialDashboardSetup()
            }
        }
    }

    private fun observeWeatherPrefs() {
        viewModelScope.launch { prefs.weatherDisplayType.collect { _weatherDisplayType.value = it } }
        viewModelScope.launch { prefs.headerLeftDisplayType.collect { _headerLeftDisplayType.value = it } }
        viewModelScope.launch { prefs.use24hFormat.collect { _use24hFormat.value = it } }
        viewModelScope.launch { prefs.useFullDayName.collect { _useFullDayName.value = it } }
        viewModelScope.launch { prefs.alarmEntityIds.collect { _headerAlarmEntityIds.value = it } }
        viewModelScope.launch { prefs.headerLeftAlarmEntityIds.collect { _headerLeftAlarmEntityIds.value = it } }
        viewModelScope.launch { prefs.alarmPendingSeconds.collect { _alarmPendingSeconds.value = it } }
        viewModelScope.launch { prefs.weatherCardWidths.collect { _weatherCardWidths.value = it } }
        viewModelScope.launch {
            combine(prefs.sunEntityId, prefs.moonEntityId, prefs.aqiEntityId, prefs.seasonEntityId, prefs.rainEntityId, prefs.weatherDeviceId, prefs.rainMapEntityId, prefs.rainMapUrl, prefs.rainMapAspect) { args: Array<String?> ->
                mapOf("sun" to args[0], "moon" to args[1], "aqi" to args[2], "season" to args[3], "rain" to args[4], "device" to args[5], "rainmap" to args[6], "rainmap_url" to args[7], "rainmap_aspect" to args[8])
            }.collect { _weatherExtraEntities.value = it }
        }
    }

    private fun observeAreaWidgets() {
        viewModelScope.launch {
            prefs.areaWidgets.collect { saved ->
                if (SystemClock.elapsedRealtime() < ignoreWidgetPrefsUntil && saved != _areaWidgetsMapping.value) return@collect
                _areaWidgetsMapping.value = saved
            }
        }
    }

    private fun observeAreaConfigs() {
        viewModelScope.launch {
            prefs.areaConfigs.collect { saved ->
                if (SystemClock.elapsedRealtime() < ignoreConfigPrefsUntil && saved != _areaConfigsMapping.value) return@collect
                _areaConfigsMapping.value = saved
            }
        }
    }
    private fun observePageConfigs() {
        viewModelScope.launch {
            prefs.pageConfigs.collect { saved -> _pageConfigsMapping.value = saved }
        }
    }
    private fun observeDashboard() {
        viewModelScope.launch { prefs.dashboardMode.collect { _dashboardMode.value = it } }
        // Include the persisted mode so clearing a dashboard and switching to manual is observed
        // atomically; an empty saved list must also clear any rooms left in memory by an in-flight
        // onboarding refresh.
        // When moveArea() updates _areas.value AND writes areaOrder to DataStore, the combine
        // fires with BOTH new values simultaneously — no race condition.
        viewModelScope.launch {
            combine(prefs.savedAreas, prefs.areaOrder, prefs.dashboardMode) { saved, order, mode -> Triple(saved, order, mode) }
                .collect { (saved, order, mode) ->
                    if (mode != "auto") {
                        val sorted = if (order.isNotEmpty()) {
                            saved.sortedBy { a -> order.indexOf(a.area_id).let { if (it == -1) Int.MAX_VALUE else it } }
                        } else saved
                        // Only update _areas if the sorted IDs differ from what's already in memory.
                        // This prevents overwriting a moveArea() update with stale prefs data.
                        val targetIds = sorted.map { it.area_id }
                        if (_areas.value.map { it.area_id } != targetIds) {
                            _areas.value = sorted
                        }
                    }
                }
        }
        viewModelScope.launch {
            combine(prefs.savedFloors, prefs.dashboardMode) { saved, mode -> saved to mode }.collect { (saved, mode) ->
                // Seed auto dashboards from the last successful registry refresh as well.
                // A fresh HA response will replace this shortly, but the Rooms screen should
                // not temporarily lose its floor grouping (and floor layout settings) at startup.
                if (mode != "auto" || _floors.value.isEmpty()) {
                    _floors.value = saved
                }
            }
        }
    }

    private fun sortAreas(order: List<String>) {
        val currentAreas = _areas.value
        if (currentAreas.isEmpty()) return
        val sorted = currentAreas.sortedBy { area ->
            val index = order.indexOf(area.area_id)
            if (index == -1) Int.MAX_VALUE else index
        }
        if (sorted != currentAreas) _areas.value = sorted
    }

    private fun addLog(message: String, atMillis: Long? = null) {
        val time = atMillis?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalTime() }
            ?: LocalTime.now()
        val timestamp = time.format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        _logs.update { (listOf("[$timestamp] $message") + it).take(MAX_LOG_LINES) }
    }

    /**
     * Push and alarm sound diagnostics (already redacted) in the connection log, so they can be
     * read and copied from Settings › Connection without adb. Includes what the background
     * service recorded before the app was opened, as long as the process kept running.
     */
    private val pushDiagnosticsListener: (Long, String) -> Unit = { at, line -> addLog("Push · $line", at) }

    init {
        PushDiagnostics.addListener(pushDiagnosticsListener).forEach { (at, line) -> addLog("Push · $line", at) }
    }

    /** Empties the connection log shown in Settings › Connection. */
    /** Home Assistant's grouped core log (`system_log/list`); fails for non-admin users. */
    suspend fun loadHaSystemLog(): List<com.jimz011apps.hki7.data.HaSystemLogEntry> = withContext(Dispatchers.IO) {
        (client ?: throw IllegalStateException("Not connected")).getSystemLog()
    }

    /** The raw `home-assistant.log` (null when HA doesn't serve one); fails for non-admin users. */
    suspend fun loadHaRawLog(): String? = withContext(Dispatchers.IO) {
        (client ?: throw IllegalStateException("Not connected")).getRawErrorLog()
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private fun observeSettings() {
        viewModelScope.launch {
            combine(prefs.profileAvatar, prefs.profileBirthday, prefs.profilePersonEntityId) { avatar, birthday, personId ->
                Triple(avatar, birthday, personId)
            }.collect { (avatar, birthday, personId) ->
                _profileAvatar.value = avatar
                _profileBirthday.value = birthday
                _profilePersonEntityId.value = personId
                if (_entities.value.isNotEmpty()) {
                    publishEntities(_entities.value)
                    _people.value = _entities.value.filter { it.entity_id.startsWith("person.") }
                }
            }
        }
        viewModelScope.launch {
            val connectionSettings = combine(
                activeBaseUrl,
                prefs.accessToken,
                prefs.refreshToken,
                prefs.accessTokenExpiry
            ) { url, token, refresh, expiry ->
                HKIConnectionSettings(url, token, refresh, expiry)
            }
            val identitySettings = combine(
                prefs.displayName,
                networkMonitor?.networkGeneration ?: MutableStateFlow(0L),
                prefs.activeHomeAssistantInstanceId
            ) { name, networkGeneration, instanceId -> Triple(name, networkGeneration, instanceId) }
            combine(connectionSettings, identitySettings) { connection, identity ->
                HKIAuthSettings(
                    url = connection.url,
                    token = connection.token,
                    refresh = connection.refresh,
                    tokenExpiry = connection.tokenExpiry,
                    name = identity.first,
                    networkGeneration = identity.second,
                    instanceId = identity.third
                )
            }.collectLatest { settings ->
              try {
                // A single DataStore transaction fans out through several mapped flows. Let those
                // emissions settle so an instance switch can never pair the new id with the old
                // home's token/URL for one intermediate reconnect attempt.
                delay(40.milliseconds)
                if (settings.instanceId != prefs.activeHomeAssistantInstanceId.first()) return@collectLatest
                val previousInstanceId = observedHomeAssistantInstanceId
                if (previousInstanceId != null && settings.instanceId != previousInstanceId) {
                    clearForHomeAssistantInstanceTransition()
                }
                observedHomeAssistantInstanceId = settings.instanceId
                internalUrlFallback.value?.let { fallback ->
                    val configuredInternalUrl = prefs.internalUrl.first()
                    if (fallback.networkGeneration != settings.networkGeneration ||
                        !urlsEqual(fallback.failedUrl, configuredInternalUrl)
                    ) {
                        clearInternalUrlFallback()
                    }
                }
                _displayName.value = settings.name ?: "User"
                if (_entities.value.isNotEmpty() && _profilePersonEntityId.value != null) {
                    publishEntities(_entities.value)
                    _people.value = _entities.value.filter { it.entity_id.startsWith("person.") }
                }
                _currentUrl.value = settings.url ?: ""
                _accessToken.value = settings.token
                val connectionKey = "${settings.url}|${settings.token}|${settings.networkGeneration}"
                when {
                    settings.url.isNullOrBlank() -> {
                        addLog("Logged out or settings cleared.")
                        _connectionError.value = null
                        clearInternalUrlFallback()
                        stopSync()
                        tokenRefreshJob?.cancel()
                        tokenRefreshJob = null
                        appContext?.let {
                            val anyLocationInstance = prefs.homeAssistantInstances.first()
                                .any { instance -> instance.locationEnabled && instance.isAuthenticated }
                            if (!anyLocationInstance) {
                                highAccuracyJob?.cancel()
                                highAccuracyJob = null
                                LocationForegroundService.stop(it)
                                LocationWork.cancel(it)
                                BackgroundLocationReceiver.unregister(it)
                            }
                        }
                        client?.dispose()
                        client = null
                        activeConnectionKey = null
                        _connectionRoute.value = null
                        _status.value = ConnectionStatus.IDLE
                        publishEntities(emptyList())
                        pendingEntityStates.clear()
                        pendingBrightness.clear()
                        pendingCoverPosition.clear()
                        pendingCoverTilt.clear()
                        _people.value = emptyList()
                        _weather.value = null
                        _weatherForecast.value = emptyList()
                        _areas.value = emptyList()
                    }
                    !settings.token.isNullOrBlank() -> {
                        val now = System.currentTimeMillis()
                        if (isKnownExpiredWithoutRefreshToken(
                                settings.token, settings.refresh, settings.tokenExpiry, now
                            )
                        ) {
                            stopSync()
                            client?.dispose()
                            client = null
                            activeConnectionKey = null
                            _forcedLogoutReason.value = "Session expired. Please log in again."
                            prefs.clearAuth()
                            return@collectLatest
                        }
                        if (shouldRefreshBeforeAuthenticatedWork(
                                settings.refresh, settings.tokenExpiry, now
                            )
                        ) {
                            // Never let polling or WebSockets submit a token we already know is
                            // expired. Home Assistant counts each rejection toward its IP ban.
                            stopSync()
                            client?.dispose()
                            client = null
                            activeConnectionKey = null
                            _status.value = ConnectionStatus.CONNECTING
                            addLog("Refreshing Home Assistant session before connecting...")
                            if (tryTokenRefresh() && appVisible) startSync()
                            return@collectLatest
                        }
                        if (activeConnectionKey != connectionKey) {
                            // A different URL/token or a reconnected Wi-Fi transport invalidates
                            // requests and WebSockets held by the old client. Close it first so a
                            // half-open socket cannot leave the UI permanently stale.
                            stopSync()
                            client?.dispose()
                            activeConnectionKey = connectionKey
                            addLog("Connecting to ${settings.url}")
                            _status.value = ConnectionStatus.CONNECTING
                            client = createHomeAssistantClient(settings.url, settings.token)
                            if (appVisible) startSyncAfterAuthProbe()
                            scheduleProactiveRefreshFromStoredExpiry()
                        }
                    }
                    !settings.refresh.isNullOrBlank() && startupRefreshAttemptedFor != settings.refresh -> {
                        startupRefreshAttemptedFor = settings.refresh
                        _status.value = ConnectionStatus.CONNECTING
                        addLog("Restoring Home Assistant session...")
                        if (tryTokenRefresh()) {
                            if (appVisible) startSync()
                        } else {
                            _status.value = ConnectionStatus.ERROR
                            addLog("Session restore failed. Login is required.")
                        }
                    }
                    else -> {
                        // Logout (Keep Config) deliberately leaves the server URL in place but
                        // removes both tokens. Do not let the previous authenticated client keep
                        // polling behind the re-login WebView.
                        stopSync()
                        clearInternalUrlFallback()
                        client?.dispose()
                        client = null
                        activeConnectionKey = null
                        _connectionRoute.value = null
                        _connectionError.value = null
                        _status.value = ConnectionStatus.IDLE
                    }
                }
              } catch (e: CancellationException) {
                  throw e
              } catch (e: Exception) {
                  // This is the one coroutine that runs unconditionally on every app open (not a
                  // retry loop like the four already-guarded ones) -- an uncaught throw here used
                  // to crash the app outright before the UI could even show a connection error.
                  _connectionError.value = homeAssistantConnectionErrorLabel(e)
                  addLog("Connection setup failed: ${e.message}")
                  _status.value = ConnectionStatus.ERROR
              }
            }
        }
    }

    private data class HKIAuthSettings(
        val url: String?,
        val token: String?,
        val refresh: String?,
        val tokenExpiry: Long?,
        val name: String?,
        val networkGeneration: Long,
        val instanceId: String?
    )

    private data class HKIConnectionSettings(
        val url: String?,
        val token: String?,
        val refresh: String?,
        val tokenExpiry: Long?
    )

    private fun startSync() {
        startPolling()
        startRealtimeSync()
        startSharedDashboardEvents()
        startPersistentNotifications()
        startPushChannel()
        // Covers cold start and components too old to broadcast dashboard invalidations.
        syncSharedDashboards()
    }

    /**
     * Validate one stored-token request before the REST/WebSocket startup fan-out. A token can be
     * revoked even while its persisted expiry still looks healthy; without this gate, several
     * parallel 401s can reach Home Assistant before the first caller starts a refresh.
     */
    private suspend fun startSyncAfterAuthProbe() {
        val currentClient = client ?: return
        if (isDemoServerUrl(_currentUrl.value)) {
            startSync()
            return
        }
        try {
            withTimeout(10.seconds) { currentClient.checkConnection() }
            startSync()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isHomeAssistantForbidden(e)) {
                pauseSyncAfterForbidden("Connection check")
            } else if (e.message == "AUTH_EXPIRED") {
                stopSync()
                currentClient.dispose()
                client = null
                activeConnectionKey = null
                addLog("Stored session was rejected. Refreshing before synchronization...")
                if (tryTokenRefresh() && appVisible) startSync()
            } else {
                // Routing/fallback and user-facing network handling live in the normal sync path.
                // The probe exists only to serialize authentication failures.
                startSync()
            }
        }
    }

    /** Foreground return can happen long after Android froze the process and the token expired. */
    private suspend fun resumeSyncAfterTokenGate() {
        if (client == null || realtimeJob?.isActive == true) return
        val token = prefs.accessToken.first()
        val refresh = prefs.refreshToken.first()
        val expiry = prefs.accessTokenExpiry.first()
        val now = System.currentTimeMillis()
        if (isKnownExpiredWithoutRefreshToken(token, refresh, expiry, now)) {
            stopSync()
            client?.dispose()
            client = null
            activeConnectionKey = null
            _forcedLogoutReason.value = "Session expired. Please log in again."
            prefs.clearAuth()
            return
        }
        if (shouldRefreshBeforeAuthenticatedWork(refresh, expiry, now)) {
            stopSync()
            if (tryTokenRefresh() && appVisible) startSync()
            return
        }
        startSyncAfterAuthProbe()
    }

    private fun stopSync() {
        stopPolling()
        stopRealtimeSync()
        stopSharedDashboardEvents()
        stopPersistentNotifications()
        stopPushChannel()
        refreshJob?.cancel()
        refreshJob = null
        client?.closeSession()
    }

    /** HTTP 403 usually happens before HA reaches either bearer-token or webhook handling (for
     * example its built-in IP ban or a reverse proxy rule). Keep the saved login, stop every
     * foreground reconnect loop, and let a manual refresh/app resume probe again after unblocking. */
    private fun pauseSyncAfterForbidden(source: String) {
        val alreadyPaused = _connectionError.value == HOME_ASSISTANT_FORBIDDEN_LABEL
        _connectionError.value = HOME_ASSISTANT_FORBIDDEN_LABEL
        _status.value = ConnectionStatus.ERROR
        stopPolling()
        stopRealtimeSync()
        stopSharedDashboardEvents()
        stopPersistentNotifications()
        stopPushChannel()
        client?.closeSession()
        if (!alreadyPaused) {
            addLog(
                "$source -> HTTP 403 Forbidden. Connection retries paused; " +
                    "check Home Assistant's IP ban or reverse proxy."
            )
        }
    }

    /** Subscribes to the mobile_app websocket push channel while the app is visible, so calls to
     *  notify.mobile_app_<device> arrive instantly. When the background-notifications toggle is on,
     *  [PushForegroundService] owns the subscription instead (it also covers the foreground). */
    private fun startPushChannel() {
        pushJob?.cancel()
        val pipeline = appContext?.let { PushPipeline.get(it) } ?: return
        pushJob = viewModelScope.launch(Dispatchers.IO) {
            while (currentCoroutineContext().isActive) {
                // Stand aside only while the service is genuinely holding the channel. Deferring
                // on the setting alone left nobody subscribed whenever Android refused to start
                // the service, and Home Assistant then reports the device as "not connected to
                // local push notifications" even with the app open.
                if (prefs.shouldUsePushService.first() && PushForegroundService.isRunning) {
                    delay(10.seconds)
                    continue
                }
                if (prefs.activeHomeAssistantInstance.first()?.notificationsEnabled == false) {
                    delay(30.seconds)
                    continue
                }
                val webhookId = prefs.mobileAppWebhookId.first()
                val currentClient = client
                if (webhookId.isNullOrBlank() || currentClient == null) { delay(10.seconds); continue }
                try {
                    addLog("Push channel subscribing (webhook ${webhookId.take(8)}…)")
                    // async, not launch: a plain launch's exception propagates through the job
                    // hierarchy instead of being retrievable here, so a dropped connection used to
                    // skip this catch entirely and crash the app uncaught — on exactly the
                    // "subscription fails, needs to reconnect" path. join() (unlike await()) still
                    // doesn't throw on the watcher's own cancel() below, so that intentional
                    // hand-off isn't mistaken for a failure either.
                    val subscription = async {
                        PushDiagnostics.record("app.subscribing", prefs.activeHomeAssistantInstance.first()?.id)
                        currentClient.runPushChannel(
                            webhookId,
                            onEvent = { event ->
                                // Durable intake only; the pipeline shows it. Attributed to the home
                                // this connection belongs to, read now rather than when processed.
                                val source = prefs.activeHomeAssistantInstance.first()
                                pipeline.intake(PushDelivery.from(event, source?.id, source?.name))
                            },
                            log = { stage, eventId, detail -> PushDiagnostics.record(stage, null, eventId, detail) }
                        )
                    }
                    // Hand the channel back the moment the service actually comes up, so the same
                    // webhook is never subscribed twice and delivering duplicates.
                    val watcher = launch {
                        while (isActive) {
                            delay(5.seconds)
                            if (PushForegroundService.isRunning) {
                                addLog("Push channel handed to the background service")
                                PushDiagnostics.record("app.handover", detail = "to background service")
                                subscription.cancel()
                                break
                            }
                        }
                    }
                    subscription.join()
                    watcher.cancel()
                    val failure = try {
                        subscription.await()
                        null
                    } catch (e: CancellationException) {
                        // The watcher's hand-off cancels the subscription on purpose. Only this
                        // coroutine's own cancellation should end the loop.
                        currentCoroutineContext().ensureActive()
                        null
                    } catch (e: Exception) {
                        e
                    }
                    failure?.let { throw it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (isHomeAssistantForbidden(e)) {
                        pauseSyncAfterForbidden("Push channel")
                        return@launch
                    }
                    PushDiagnostics.record("app.disconnected", detail = PushDiagnostics.describe(e))
                    if (e.message != "AUTH_EXPIRED") addLog("Push channel interrupted: ${e.message}")
                }
                delay(5.seconds) // backoff before resubscribing
            }
        }
    }

    private fun stopPushChannel() {
        if (pushJob?.isActive == true) PushDiagnostics.record("app.cancelled", detail = "sync stopped")
        pushJob?.cancel()
        pushJob = null
    }

    /** Live updates come from the websocket subscription; this REST loop is now only a slow safety
     *  re-seed (in case events are missed) plus the periodic dashboard/registry rebuild. */
    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            var firstRun = true
            while (true) {
                val needsDashboard = firstRun ||
                    (SystemClock.elapsedRealtime() - lastDashboardRefreshAt > DASHBOARD_REFRESH_INTERVAL_MS)
                refreshEntities(
                    isSilent = !firstRun,
                    includeDashboardRefresh = needsDashboard
                )
                firstRun = false
                delay(STATE_RESEED_INTERVAL_MS.milliseconds)
            }
        }
    }

    private fun stopPolling() { pollJob?.cancel(); pollJob = null }

    /** Holds one persistent websocket and applies only entity *changes* (like the official HA app),
     *  instead of re-downloading the full state list every couple of seconds. Re-seeds and
     *  re-subscribes whenever the socket drops. */
    private fun startRealtimeSync() {
        realtimeJob?.cancel()
        realtimeJob = viewModelScope.launch(Dispatchers.Default) {
            var hasAttemptedSubscription = false
            while (currentCoroutineContext().isActive) {
                val currentClient = client
                if (currentClient == null) {
                    delay(2.seconds)
                    continue
                }
                try {
                    // The polling job owns the initial/foreground seed. Only re-seed here after an
                    // actual socket interruption; otherwise startup downloads and parses all states twice.
                    if (hasAttemptedSubscription) {
                        refreshEntities(isSilent = true, includeDashboardRefresh = false)
                        refreshJob?.join()
                    }
                    hasAttemptedSubscription = true
                    // Event-driven flush: idle until a change arrives (no 8x/sec wakeups), then debounce
                    // ~120ms to coalesce a burst into a single UI update. CONFLATED so a flurry of
                    // events collapses to one pending signal.
                    val flushSignal = Channel<Unit>(Channel.CONFLATED)
                    val flusher = launch {
                        for (signal in flushSignal) {
                            delay(120.milliseconds)
                            flushRealtimeBuffer()
                            // Held back by a swipe: the next event may be a while, so come back for it.
                            if (realtimeBuffer.isNotEmpty()) {
                                delay(MAX_UI_UPDATE_PAUSE_MS.milliseconds)
                                flushRealtimeBuffer()
                            }
                        }
                    }
                    try {
                        currentClient.subscribeStateChanges().collect { change ->
                            evaluateCameraPopupTriggers(change)
                            realtimeBuffer[change.entityId] = change
                            flushSignal.trySend(Unit)
                        }
                    } finally {
                        flusher.cancel()
                        flushSignal.close()
                        flushRealtimeBuffer()
                    }
                    if (appVisible && _status.value != ConnectionStatus.ERROR) {
                        _status.value = ConnectionStatus.CONNECTING
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _connectionError.value = homeAssistantConnectionErrorLabel(e)
                    if (isHomeAssistantForbidden(e)) {
                        pauseSyncAfterForbidden("Realtime sync")
                        return@launch
                    } else if (e.message == "AUTH_EXPIRED") tryTokenRefresh()
                    else {
                        if (appVisible && _status.value != ConnectionStatus.ERROR) {
                            _status.value = ConnectionStatus.CONNECTING
                        }
                        addLog("Realtime sync interrupted: ${e.message}")
                    }
                }
                delay(3.seconds) // backoff before reconnecting
            }
        }
    }

    private fun stopRealtimeSync() {
        realtimeJob?.cancel()
        realtimeJob = null
        realtimeBuffer.clear()
    }

    /** Keeps foreground family dashboards current without polling. Backgrounded clients reconcile
     * on their next startup/foreground transition. */
    private fun startSharedDashboardEvents() {
        sharedDashboardEventsJob?.cancel()
        sharedDashboardEventsJob = viewModelScope.launch(Dispatchers.IO) {
            while (currentCoroutineContext().isActive) {
                val currentClient = client
                if (currentClient == null) {
                    delay(2.seconds)
                    continue
                }
                try {
                    currentClient.subscribeHki7DashboardUpdates().collect {
                        syncSharedDashboards()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (isHomeAssistantForbidden(e)) {
                        pauseSyncAfterForbidden("Family dashboard channel")
                        return@launch
                    } else if (e.message != "AUTH_EXPIRED") {
                        addLog("Family dashboard channel interrupted: ${e.message}")
                    }
                }
                delay(3.seconds)
            }
        }
    }

    private fun stopSharedDashboardEvents() {
        sharedDashboardEventsJob?.cancel()
        sharedDashboardEventsJob = null
    }

    private var persistentNotificationsJob: Job? = null
    private val _haPersistentNotifications = MutableStateFlow<List<com.jimz011apps.hki7.data.HaPersistentNotification>>(emptyList())
    /** Home Assistant's persistent notifications (failed logins, integrations needing attention),
     *  live from `persistent_notification/subscribe` while the app is in the foreground. */
    val haPersistentNotifications: StateFlow<List<com.jimz011apps.hki7.data.HaPersistentNotification>> = _haPersistentNotifications

    private fun startPersistentNotifications() {
        persistentNotificationsJob?.cancel()
        persistentNotificationsJob = viewModelScope.launch(Dispatchers.IO) {
            while (currentCoroutineContext().isActive) {
                val currentClient = client
                if (currentClient == null) {
                    delay(2.seconds)
                    continue
                }
                try {
                    currentClient.subscribePersistentNotifications().collect { event ->
                        _haPersistentNotifications.value = _haPersistentNotifications.value.applying(event)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (isHomeAssistantForbidden(e)) return@launch
                    if (e.message != "AUTH_EXPIRED") addLog("Persistent notifications interrupted: ${e.message}")
                }
                delay(3.seconds)
            }
        }
    }

    private fun stopPersistentNotifications() {
        persistentNotificationsJob?.cancel()
        persistentNotificationsJob = null
    }

    /** Dismisses a Home Assistant persistent notification there too (for every user and device). */
    fun dismissHaPersistentNotification(notificationId: String) {
        // Gone at once here; the subscription's `removed` event confirms it.
        _haPersistentNotifications.value = _haPersistentNotifications.value.filterNot { it.id == notificationId }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { client?.dismissPersistentNotification(notificationId) }
                .onFailure { addLog("Dismissing persistent notification failed: ${it.message}") }
        }
    }

    fun dismissAllHaPersistentNotifications() {
        _haPersistentNotifications.value.map { it.id }.forEach(::dismissHaPersistentNotification)
    }

    /** Holds buffered state updates back while a pager is mid-swipe. A pager keeps several pages
     *  composed at once, so every flush during a drag recomposes all of them — and a room page is
     *  expensive enough that a couple of those cost visible frames. A swipe lasts 300-400ms and
     *  nobody is reading a sensor while the page is moving, so the updates simply wait: the buffer
     *  is keyed by entity id and coalesces, and unpausing flushes immediately. */
    fun setUiUpdatesPaused(paused: Boolean) {
        uiUpdatesPaused = paused
        if (paused) {
            uiUpdatesPausedAt = SystemClock.elapsedRealtime()
        } else {
            viewModelScope.launch { flushRealtimeBuffer() }
        }
    }

    /** Applies all buffered state changes in one batch so a burst of events causes a single UI
     *  update rather than one recomposition per event. */
    private fun flushRealtimeBuffer(): Unit = synchronized(publishLock) {
        if (realtimeBuffer.isEmpty()) return
        // Bounded, so a pause flag left set by a scroll that never reported its end can delay the
        // dashboard briefly but can never freeze it.
        if (uiUpdatesPaused &&
            SystemClock.elapsedRealtime() - uiUpdatesPausedAt < MAX_UI_UPDATE_PAUSE_MS
        ) return
        val snapshot = HashMap(realtimeBuffer)
        snapshot.forEach { (k, v) -> realtimeBuffer.remove(k, v) }
        val ordered = LinkedHashMap<String, HAEntity>(_entities.value.size + snapshot.size)
        _entities.value.forEach { ordered[it.entity_id] = it }
        var changed = false
        snapshot.values.forEach { change ->
            val newState = change.newState
            if (newState == null) {
                if (ordered.remove(change.entityId) != null) changed = true
            } else {
                if (ordered[change.entityId] != newState) {
                    ordered[change.entityId] = newState
                    changed = true
                }
            }
        }
        if (!changed) return
        val merged = applyPendingEntityStates(ordered.values.toList())
        publishEntities(merged)
        if (snapshot.keys.any { it.startsWith("person.") }) {
            _people.value = _entities.value.filter { it.entity_id.startsWith("person.") }
        }
        _weather.value?.entity_id?.let { weatherId ->
            if (snapshot.containsKey(weatherId)) {
                merged.find { it.entity_id == weatherId }?.let { _weather.value = it }
            }
        }
    }

    /** Called from the UI lifecycle: hold the websocket only while the app is visible to avoid
     *  pointless background work, and re-seed immediately on return so the user sees fresh state. */
    fun setAppVisible(visible: Boolean) {
        AppVisibilityTracker.isVisible = visible
        if (appVisible == visible) return
        appVisible = visible
        // Holds the TidyShop event stream only while the app is on screen: one idle socket in the
        // foreground, and nothing at all behind it.
        TidyShopSync.setAppVisible(visible)
        if (visible) {
            viewModelScope.launch { resumeSyncAfterTokenGate() }
            internalUrlFallback.value?.let { scheduleInternalUrlRetry(it, retryImmediately = true) }
            viewModelScope.launch {
                if (prefs.pendingAutoTakeover.first()) completeInitialDashboardSetup()
            }
            // Re-arm the proactive token refresh: while backgrounded the scheduled refresh may
            // have fired and failed (Doze blocks network) or drifted past expiry while the
            // process was frozen. This refreshes immediately when the stored token is already stale.
            if (client != null) scheduleProactiveRefreshFromStoredExpiry()
            setBatteryMonitoring(true)
            appContext?.let { reportDeviceTelemetry(it) }
            // Pull any updates the owner pushed to shared dashboards this user is using.
            syncSharedDashboards()
        } else {
            internalUrlRetryJob?.cancel()
            internalUrlRetryJob = null
            setBatteryMonitoring(false)
            stopSync()
            _screensaverVisible.value = false
            // Battery parity with the official app: never refresh tokens on a background timer
            // (with a dead network it would retry every minute for nothing). The stored token is
            // refreshed lazily on return to foreground instead — see the re-arm above.
            tokenRefreshJob?.cancel()
            tokenRefreshJob = null
        }
    }

    /** Starts the dashboard import selected at the end of first-run onboarding.
     *
     * Authentication normally starts the entity poll before the dashboard choice is made. That
     * first poll therefore runs in manual mode and cannot perform auto generation. Explicitly run
     * the pending import now, after the dashboard-mode transaction has completed, and retry brief
     * startup races without requiring the user to open the Rooms re-import dialog. */
    fun completeInitialDashboardSetup() {
        if (initialAutoGenerationJob?.isActive == true) return
        initialAutoGenerationJob = viewModelScope.launch {
            if (!prefs.pendingAutoTakeover.first()) return@launch
            // The authentication poll usually started while onboarding deliberately held the
            // dashboard in manual mode. Supersede it; waiting for that stale refresh can defer the
            // auto import until the 15-minute reseed or the next process start.
            refreshJob?.cancelAndJoin()
            repeat(3) {
                if (!prefs.pendingAutoTakeover.first()) return@launch
                refreshEntities(
                    isSilent = false,
                    allowReconnectRetry = true,
                    includeDashboardRefresh = true
                )
                // A failed refresh can chain a reconnect retry that reassigns refreshJob. Follow
                // the chain until it settles so attempts never overlap an in-flight import.
                var generationRefresh = refreshJob
                while (generationRefresh != null) {
                    generationRefresh.join()
                    val successor = refreshJob
                    generationRefresh = successor?.takeIf { it !== generationRefresh && it.isActive }
                }
                if (!prefs.pendingAutoTakeover.first()) return@launch
                delay(1_500.milliseconds)
            }
            addLog("Initial dashboard generation is still pending; it will retry on the next sync.")
        }
    }

    private suspend fun <T> withHaRequestTimeout(
        label: String,
        timeoutMs: Long = 10_000L,
        block: suspend () -> T
    ): T = withTimeoutOrNull(timeoutMs.milliseconds) { block() }
            ?: throw SocketTimeoutException("$label timed out")

    private suspend fun markConnectionEstablished(url: String, connectedClient: HomeAssistantClient) {
        val route = classifyHomeAssistantConnectionRoute(
            activeUrl = url,
            internalUrl = prefs.internalUrl.first(),
            connectedViaLocalAddress = connectedClient.isConnectedViaLocalAddress() == true
        )
        val previous = _connectionRoute.value
        _connectionRoute.value = route
        consecutiveSilentRefreshFailures = 0
        _connectionError.value = null
        connectedInstanceId.value = prefs.activeHomeAssistantInstanceId.first()
        _status.value = ConnectionStatus.CONNECTED
        // Manual dashboards do not otherwise need registries during startup. Fetch them here too
        // so entity-registry automations and Adaptive Lighting membership are warm before a dialog
        // is opened; auto dashboards have already populated this cache and return immediately.
        fetchRegistries()
        if (previous != null && previous != route) _connectionRouteSwitches.tryEmit(route)
    }

    /** If the selected LAN address cannot answer, use the external/Nabu Casa URL for the rest of
     *  this Wi-Fi connection. A separate probe periodically switches back once LAN works again. */
    private suspend fun activateExternalFallback(failedUrl: String): Boolean {
        val internal = prefs.internalUrl.first()?.takeIf { it.isNotBlank() } ?: return false
        val external = prefs.serverUrl.first()?.takeIf { it.isNotBlank() } ?: return false
        if (!urlsEqual(failedUrl, internal) || urlsEqual(internal, external)) return false

        val networkGeneration = networkMonitor?.networkGeneration?.value ?: 0L
        val fallback = InternalUrlFallback(networkGeneration, failedUrl.trim().trimEnd('/'))
        if (internalUrlFallback.value != fallback) {
            addLog("Internal connection failed; falling back to $external")
            internalUrlFallback.value = fallback
            scheduleInternalUrlRetry(fallback)
        } else if (internalUrlRetryJob?.isActive != true) {
            scheduleInternalUrlRetry(fallback)
        }
        return true
    }

    private fun clearInternalUrlFallback() {
        internalUrlFallback.value = null
        internalUrlRetryJob?.cancel()
        internalUrlRetryJob = null
    }

    private fun scheduleInternalUrlRetry(
        fallback: InternalUrlFallback,
        retryImmediately: Boolean = false
    ) {
        internalUrlRetryJob?.cancel()
        internalUrlRetryJob = viewModelScope.launch(Dispatchers.IO) {
            var retryIndex = if (retryImmediately) -1 else 0
            while (currentCoroutineContext().isActive && internalUrlFallback.value == fallback) {
                val retryDelay = if (retryIndex < 0) 0L else {
                    INTERNAL_URL_RETRY_DELAYS_MS[retryIndex.coerceAtMost(INTERNAL_URL_RETRY_DELAYS_MS.lastIndex)]
                }
                if (retryDelay > 0) delay(retryDelay.milliseconds)
                retryIndex += 1
                if (!appVisible || internalUrlFallback.value != fallback) break

                val generation = networkMonitor?.networkGeneration?.value ?: 0L
                val internal = prefs.internalUrl.first()?.takeIf { it.isNotBlank() }
                val token = prefs.accessToken.first()?.takeIf { it.isNotBlank() }
                if (generation != fallback.networkGeneration ||
                    !urlsEqual(internal, fallback.failedUrl) || token == null
                ) {
                    if (internalUrlFallback.value == fallback) internalUrlFallback.value = null
                    break
                }

                val probe = HomeAssistantClient(internal!!, token)
                val reachable = try {
                    withHaRequestTimeout("Internal connection check", INTERNAL_URL_PROBE_TIMEOUT_MS) {
                        probe.checkConnection()
                    }
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                } finally {
                    probe.dispose()
                }

                if (reachable && internalUrlFallback.value == fallback) {
                    addLog("Internal connection restored; switching back to $internal")
                    internalUrlFallback.value = null
                    break
                }
            }
        }
    }

    fun refreshEntities(
        isSilent: Boolean = false,
        allowReconnectRetry: Boolean = true,
        includeDashboardRefresh: Boolean = true,
        failedConnectionAttempts: Int = 0
    ) {
        if (isSilent && failedConnectionAttempts == 0 && refreshJob?.isActive == true) return
        // Run network + JSON parsing + dashboard computation off the UI thread to avoid
        // startup/scroll jank. All state writes below go through thread-safe StateFlow/DataStore.
        refreshJob = viewModelScope.launch(Dispatchers.Default) {
            val attemptedUrl = _currentUrl.value
            var baseConnectionEstablished = false
            val currentClient = client ?: rebuildClientFromPrefs() ?: run {
                if (!isSilent) _status.value = ConnectionStatus.ERROR
                return@launch
            }
            if (!isSilent) _status.value = ConnectionStatus.CONNECTING
            try {
                val allEntities = withHaRequestTimeout("Loading Home Assistant states") {
                    currentClient.getEntities()
                }
                baseConnectionEstablished = true
                val displayEntities = synchronized(publishLock) {
                    applyPendingEntityStates(allEntities.map(::newerOf)).also(::publishEntities)
                }
                _people.value = _entities.value.filter { it.entity_id.startsWith("person.") }
                // On every connection, whatever the dashboard mode: inside the auto-dashboard import
                // it was never read once the dashboard had been edited (mode "manual"). One small
                // command over the live socket, and it notices an HA update after a reconnect.
                viewModelScope.launch {
                    val config = runCatching { currentClient.getConfigSummary() }.getOrNull()
                    config?.country?.let { com.jimz011apps.hki7.ui.screens.HaLocationHints.country = it }
                    config?.version?.let { version -> _haVersions.update { it + (attemptedUrl to version) } }
                }

                val weatherId = prefs.weatherEntityId.first() ?: "weather.home"

                if (_displayName.value == "User") {
                    currentClient.getCurrentUserName()?.let { realName ->
                        _displayName.value = realName
                        prefs.saveDisplayName(realName)
                    }
                }

                _weather.value = displayEntities.find { it.entity_id == weatherId } ?: displayEntities.find { it.entity_id.startsWith("weather.") }
                _weatherForecast.value = _weather.value?.let { weather ->
                    weather.forecast.takeUnless { it.isNullOrEmpty() }
                        ?: runCatching {
                            withHaRequestTimeout("Loading weather forecast") {
                                currentClient.getWeatherForecast(weather.entity_id)
                            }
                        }.getOrDefault(emptyList())
                }.orEmpty()
                if (includeDashboardRefresh && prefs.dashboardMode.first() == "auto") {
                    val (allAreas, allFloors, entityRegistry, deviceRegistry) = coroutineScope {
                        val areas = async { withHaRequestTimeout("Loading areas") { currentClient.getAreas() } }
                        val floors = async { withHaRequestTimeout("Loading floors") { currentClient.getFloors() } }
                        val entitiesRegistry = async { withHaRequestTimeout("Loading entity registry") { currentClient.getEntityRegistry() } }
                        val devicesRegistry = async { withHaRequestTimeout("Loading device registry") { currentClient.getDeviceRegistry() } }
                        DashboardRegistrySnapshot(
                            areas.await(), floors.await(), entitiesRegistry.await(), devicesRegistry.await()
                        )
                    }
                    // The user may have selected Start Empty while registry requests were in
                    // flight. Never apply or persist their results after that atomic mode change.
                    if (prefs.dashboardMode.first() != "auto") {
                        markConnectionEstablished(attemptedUrl, currentClient)
                        return@launch
                    }
                    if (!isCompleteDashboardRegistrySnapshot(allEntities, allAreas, allFloors, entityRegistry, deviceRegistry)) {
                        // Keep the previous dashboard and leave any pending takeover set;
                        // completeInitialDashboardSetup's retry loop or the next sync re-imports.
                        // lastDashboardRefreshAt is deliberately not advanced.
                        addLog(
                            "Dashboard import skipped: incomplete Home Assistant snapshot " +
                                "(${allAreas.size} areas, ${allFloors.size} floors, " +
                                "${entityRegistry.size} registry entries, ${deviceRegistry.size} devices)"
                        )
                        markConnectionEstablished(attemptedUrl, currentClient)
                        return@launch
                    }
                    val savedOrder = prefs.areaOrder.first()
                    _entityRegistry.value = entityRegistry
                    prefetchAdaptiveLightingOptions(entityRegistry)
                    prefetchWeatherRoleEntities(currentClient, entityRegistry)
                    _deviceRegistry.value = deviceRegistry
                    registriesLoaded = true
                    _areas.value = if (savedOrder.isNotEmpty()) {
                        allAreas.sortedBy { a -> savedOrder.indexOf(a.area_id).let { if (it == -1) Int.MAX_VALUE else it } }
                    } else allAreas
                    val savedFloorsById = prefs.savedFloors.first().associateBy { it.floor_id }
                    val floorsWithLocalLayout = allFloors.map { imported ->
                        savedFloorsById[imported.floor_id]?.let { saved ->
                            imported.copy(
                                columns = saved.columns,
                                isSquare = saved.isSquare,
                                cornerRadius = saved.cornerRadius,
                                compactTiles = saved.compactTiles,
                                width = saved.width
                            )
                        } ?: imported.withDefaultRoomLayout()
                    } + listOfNotNull(savedFloorsById["__rooms__"])
                    _floors.value = floorsWithLocalLayout
                    autoPopulateDashboard(allAreas, floorsWithLocalLayout, allEntities, entityRegistry, deviceRegistry)
                    if (prefs.pendingAutoTakeover.first()) {
                        freezeAutoGeneratedEntityViews(allEntities)
                        prefs.finishAutoGeneration()
                        _dashboardMode.value = "manual"
                    }
                    lastDashboardRefreshAt = SystemClock.elapsedRealtime()
                }
                markConnectionEstablished(attemptedUrl, currentClient)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _connectionError.value = homeAssistantConnectionErrorLabel(e)
                if (isHomeAssistantForbidden(e)) {
                    pauseSyncAfterForbidden("Home Assistant request")
                    return@launch
                }
                if (!baseConnectionEstablished && e.message != "AUTH_EXPIRED" && activateExternalFallback(attemptedUrl)) {
                    _status.value = ConnectionStatus.CONNECTING
                    return@launch
                }
                if (e.message == "AUTH_EXPIRED") {
                    addLog("Session expired. Attempting refresh...")
                    if (tryTokenRefresh()) {
                        refreshEntities(isSilent = isSilent, includeDashboardRefresh = includeDashboardRefresh)
                        return@launch
                    }
                    // tryTokenRefresh either forced logout (auth error) or hit network issues.
                    // Status is already set to ERROR in tryTokenRefresh for network issues.
                    if (!isSilent) _status.value = ConnectionStatus.ERROR
                    return@launch
                }
                if (preserveConnectedUiAfterRefreshFailure(isSilent, _status.value)) {
                    consecutiveSilentRefreshFailures += 1
                    if (consecutiveSilentRefreshFailures < SILENT_REFRESH_FAILURES_BEFORE_ERROR) {
                        addLog(
                            "Silent Home Assistant refresh failed: ${e.message}. " +
                                "Keeping the live dashboard connected " +
                                "(attempt $consecutiveSilentRefreshFailures)."
                        )
                        return@launch
                    }
                    // The connection has stayed unreachable across repeated silent refreshes; stop
                    // masking it so the user gets the refresh/re-login overlay.
                    addLog("Home Assistant unreachable after $consecutiveSilentRefreshFailures silent refreshes; showing connection error.")
                    _status.value = ConnectionStatus.ERROR
                    return@launch
                }
                val failureCount = failedConnectionAttempts + 1
                val failureStatus = connectionStatusAfterFailures(failureCount)
                _status.value = failureStatus
                if (allowReconnectRetry && failureStatus == ConnectionStatus.CONNECTING) {
                    val retryDelay = CONNECTION_RETRY_DELAYS_MS[
                        (failureCount - 1).coerceIn(0, CONNECTION_RETRY_DELAYS_MS.lastIndex)
                    ]
                    addLog(
                        "Connection attempt $failureCount failed: ${e.message}. " +
                            "Retrying in ${retryDelay / 1_000}s..."
                    )
                    delay(retryDelay.milliseconds)
                    val recoveredClient = rebuildClientFromPrefs()
                    if (recoveredClient != null) {
                        refreshEntities(
                            isSilent = isSilent,
                            allowReconnectRetry = true,
                            includeDashboardRefresh = includeDashboardRefresh,
                            failedConnectionAttempts = failureCount
                        )
                    } else {
                        _status.value = ConnectionStatus.ERROR
                        addLog("Unable to rebuild the Home Assistant connection.")
                    }
                } else {
                    _status.value = ConnectionStatus.ERROR
                    addLog("Refresh failed after $failureCount attempts: ${e.message}")
                }
            }
        }
    }

    private data class DashboardRegistrySnapshot(
        val areas: List<HAArea>,
        val floors: List<HAFloor>,
        val entities: List<HAEntityRegistryEntry>,
        val devices: List<HADeviceRegistryEntry>
    )

    /** Demo sessions get the offline in-memory client; everything else talks to the network. */
    private fun createHomeAssistantClient(url: String, token: String): HomeAssistantClient =
        if (isDemoServerUrl(url)) DemoHomeAssistantClient() else HomeAssistantClient(url, token)

    private suspend fun rebuildClientFromPrefs(): HomeAssistantClient? {
        val url = resolveBaseUrl(
            prefs.serverUrl.first(),
            prefs.internalUrl.first(),
            prefs.homeSsids.first(),
            networkMonitor?.currentSsid?.value
        )?.takeIf { it.isNotBlank() } ?: return null
        val token = prefs.accessToken.first()?.takeIf { it.isNotBlank() }
        val refresh = prefs.refreshToken.first()?.takeIf { it.isNotBlank() }
        // A stored token past its persisted expiry can only 401; fall through to a refresh
        // instead of rebuilding a client that is doomed to fail.
        val expiry = prefs.accessTokenExpiry.first()
        val tokenUsable = expiry == null || expiry - System.currentTimeMillis() > 60_000L
        if (token != null && tokenUsable) {
            val rebuilt = createHomeAssistantClient(url, token)
            client?.dispose()
            client = rebuilt
            activeConnectionKey = connectionKeyFor(url, token)
            return rebuilt
        }
        if (refresh != null && tryTokenRefresh()) {
            return client
        }
        return null
    }

    private suspend fun tryTokenRefresh(): Boolean = refreshMutex.withLock {
        // Demo sessions have no real tokens and can never expire.
        if (isDemoServerUrl(_currentUrl.value)) return@withLock true
        // If another caller refreshed moments ago, reuse that result instead of refreshing again.
        if (SystemClock.elapsedRealtime() - lastTokenRefreshAt < 5_000 && !_accessToken.value.isNullOrBlank()) {
            return@withLock true
        }
        val url = _currentUrl.value
        // tryTokenRefresh() is invoked from inside other functions' own catch blocks (on
        // AUTH_EXPIRED), so nothing downstream is positioned to catch a throw from here — a
        // DataStore read hiccup escaping this call used to propagate all the way to the process's
        // default (uncaught) exception handler and crash the app, deterministically on the exact
        // "reconnect after a dropped/expired session" path users hit most.
        if (url.isNotEmpty()) {
            val delays = listOf(0L, 1000L, 4000L, 10000L)
            for ((attempt, delayMs) in delays.withIndex()) {
                try {
                    if (attempt > 0) delay(delayMs.milliseconds)
                    when (val result = HomeAssistantAuthRefreshCoordinator.refresh(
                        serverUrl = url,
                        prefs = prefs,
                        expectedAccessToken = _accessToken.value
                    )) {
                        is CoordinatedTokenRefreshResult.Success -> {
                            client?.dispose()
                            client = HomeAssistantClient(url, result.accessToken)
                            activeConnectionKey = connectionKeyFor(url, result.accessToken)
                            lastTokenRefreshAt = SystemClock.elapsedRealtime()
                            result.expiresInSeconds?.let(::scheduleProactiveRefresh)
                            addLog(if (result.performedRefresh) "Token refreshed successfully" else "Using freshly updated token")
                            return@withLock true
                        }
                        is CoordinatedTokenRefreshResult.LoginRequired -> {
                            val detail = if ((result.cause as? TokenRefreshException)?.invalidGrant == true) {
                                "invalid_grant"
                            } else {
                                "refresh rejected"
                            }
                            addLog("Server rejected token refresh ($detail); re-login required.")
                            _forcedLogoutReason.value = "Session expired. Please log in again."
                            return@withLock false
                        }
                        is CoordinatedTokenRefreshResult.AccessForbidden -> {
                            pauseSyncAfterForbidden("Session refresh")
                            return@withLock false
                        }
                        is CoordinatedTokenRefreshResult.RetryableFailure -> throw result.cause
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _connectionError.value = homeAssistantConnectionErrorLabel(e)
                    addLog("Token refresh attempt ${attempt + 1} failed: ${e.message}")
                    // Home Assistant counts every non-successful /auth/token response as a failed
                    // login. Never submit a burst of retries after the server did answer.
                    if (e is TokenRefreshException) break
                }
            }
            // The refresh failed without a terminal client rejection — keep auth and retry later.
            // Without this reschedule nothing re-triggers a refresh until a request happens to 401.
            addLog("Token refresh failed (transient). Will retry later.")
            _status.value = ConnectionStatus.ERROR
            tokenRefreshJob = viewModelScope.launch {
                delay(60.seconds)
                tryTokenRefresh()
            }
        } else {
            addLog("No refresh token available; login may be required.")
        }
        return@withLock false
    }

    /** Schedules a single token refresh shortly before the current access token expires, so the
     *  app keeps a valid token proactively rather than only reacting to 401s. */
    private fun scheduleProactiveRefresh(expiresInSeconds: Int) {
        tokenRefreshJob?.cancel()
        val leadSeconds = 60L
        val delaySeconds = (expiresInSeconds - leadSeconds).coerceAtLeast(30L)
        tokenRefreshJob = viewModelScope.launch {
            delay(delaySeconds.seconds)
            addLog("Proactively refreshing access token before expiry")
            tryTokenRefresh()
        }
    }

    /** On startup, we may hold a stored token of unknown freshness; schedule a proactive refresh
     *  from the persisted expiry (or refresh immediately if it is already expired / unknown). */
    private fun scheduleProactiveRefreshFromStoredExpiry() {
        tokenRefreshJob?.cancel()
        tokenRefreshJob = viewModelScope.launch {
            val expiry = prefs.accessTokenExpiry.first()
            val remainingSeconds = if (expiry == null) 0L
                else ((expiry - System.currentTimeMillis()) / 1000L)
            val leadSeconds = 60L
            val delaySeconds = (remainingSeconds - leadSeconds).coerceAtLeast(0L)
            if (delaySeconds > 0L) delay(delaySeconds.seconds)
            addLog("Proactively refreshing access token before expiry")
            tryTokenRefresh()
        }
    }

    /** One entity's history, for screens that hold it themselves (UniFi Protect's event list). */
    suspend fun entityHistoryNow(entityId: String, hours: Long = 24): List<HAHistoryEntry> {
        val currentClient = client ?: return emptyList()
        return withContext(Dispatchers.Default) { currentClient.getEntityHistory(entityId, hours, true) }
    }

    fun fetchEntityHistory(entityId: String, hours: Long = 24, significantChangesOnly: Boolean = true) {
        val currentClient = client ?: return
        // Decoding a large history/logbook payload and matching actors across them is real CPU work,
        // not just network I/O — on the default (main) dispatcher a busy entity's history has ANR'd
        // the app outright. See the complexity fix in HAHistoryEntry.withActor() too.
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val history = currentClient.getEntityHistory(entityId, hours, significantChangesOnly)
                val current = _historyMapping.value.toMutableMap()
                current[entityId] = history
                _historyMapping.value = current
            } catch (e: Exception) {
                addLog("History fetch failed for $entityId: ${e.message}")
            }
        }
    }

    private suspend fun refreshAfterServiceCall() {
        delay(150.milliseconds)
        refreshEntities(isSilent = true, includeDashboardRefresh = false)
        delay(850.milliseconds)
        refreshEntities(isSilent = true, includeDashboardRefresh = false)
    }

    fun toggleEntity(entityId: String) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                // A press or a scene has no on/off state to show ahead of Home Assistant.
                if (entityToggleService(entityId)?.endsWith(".toggle") == true) optimisticallyToggleEntity(entityId)
                currentClient.toggleEntity(entityId)
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Toggle failed: ${e.message}")
                refreshEntities(isSilent = true)
            }
        }
    }

    private fun optimisticallyToggleEntity(entityId: String) {
        val now = SystemClock.elapsedRealtime()
        publishEntities(_entities.value.map { entity ->
            if (entity.entity_id != entityId) {
                entity
            } else {
                val desiredState = when (entity.state.lowercase()) {
                    "on", "open", "unlocked" -> "off"
                    "off", "closed", "locked" -> "on"
                    else -> entity.state
                }
                pendingEntityStates[entityId] = PendingEntityState(desiredState, now + 8_000, now)
                entity.copy(
                    state = desiredState
                )
            }
        })
    }

    private fun applyPendingEntityStates(entities: List<HAEntity>): List<HAEntity> {
        val now = SystemClock.elapsedRealtime()
        val byId = entities.associateBy { it.entity_id }
        val confirmDelay = 500L
        pendingEntityStates.entries.removeAll { (entityId, pending) ->
            pending.expiresAt <= now || (byId[entityId]?.state?.equals(pending.state, ignoreCase = true) == true && now >= pending.requestedAt + confirmDelay)
        }
        pendingBrightness.entries.removeAll { (entityId, pending) ->
            pending.expiresAt <= now || (
                byId[entityId]?.brightness == pending.brightness &&
                    byId[entityId]?.state.equals("on", ignoreCase = true) &&
                    now >= pending.requestedAt + confirmDelay
                )
        }
        pendingCoverPosition.entries.removeAll { (entityId, pending) ->
            pending.expiresAt <= now || (byId[entityId]?.coverPosition == pending.position && now >= pending.requestedAt + confirmDelay)
        }
        pendingCoverTilt.entries.removeAll { (entityId, pending) ->
            pending.expiresAt <= now || (byId[entityId]?.tiltPosition == pending.position && now >= pending.requestedAt + confirmDelay)
        }
        if (pendingEntityStates.isEmpty() && pendingBrightness.isEmpty() && pendingCoverPosition.isEmpty() && pendingCoverTilt.isEmpty()) return entities
        return entities.map { entity ->
            var modified = pendingEntityStates[entity.entity_id]?.let { pending -> entity.copy(state = pending.state) } ?: entity
            pendingBrightness[entity.entity_id]?.let { pending ->
                val newAttrs = buildJsonObject {
                    // copy existing attributes
                    entity.attributes?.forEach { (k, v) -> put(k, v) }
                    put("brightness", JsonPrimitive(pending.brightness))
                }
                // Brightness is committed through light.turn_on. Mirroring that state keeps the
                // interactive tile fill visible while Home Assistant confirms an initially-off light.
                val optimisticState = if (pendingEntityStates.containsKey(entity.entity_id)) modified.state else "on"
                modified = modified.copy(state = optimisticState, attributes = newAttrs)
            }
            pendingCoverPosition[entity.entity_id]?.let { pending ->
                val newAttrs = buildJsonObject {
                    // copy existing attributes (from any prior modification)
                    (modified.attributes ?: entity.attributes)?.forEach { (k, v) -> put(k, v) }
                    put("current_position", JsonPrimitive(pending.position))
                }
                modified = modified.copy(attributes = newAttrs)
            }
            pendingCoverTilt[entity.entity_id]?.let { pending ->
                val newAttrs = buildJsonObject {
                    (modified.attributes ?: entity.attributes)?.forEach { (k, v) -> put(k, v) }
                    put("current_tilt_position", JsonPrimitive(pending.position))
                }
                modified = modified.copy(attributes = newAttrs)
            }
            modified
        }
    }

    fun setBrightness(entityId: String, brightness: Float) {
        val haBrightness = (brightness * 255).toInt().coerceIn(0, 255)
        val now = SystemClock.elapsedRealtime()
        pendingBrightness[entityId] = PendingBrightness(haBrightness, now + 8_000, now)
        // update UI optimistically
        publishEntities(applyPendingEntityStates(_entities.value))
        callLightService(entityId, HAServiceCall(entity_id = entityId, brightness = haBrightness))
    }

    fun setOptimisticBrightness(entityId: String, brightness: Float) {
        val haBrightness = (brightness * 255).toInt().coerceIn(0, 255)
        val now = SystemClock.elapsedRealtime()
        pendingBrightness[entityId] = PendingBrightness(haBrightness, now + 8_000, now)
        publishEntities(applyPendingEntityStates(_entities.value))
    }

    fun setColorTemp(entityId: String, kelvin: Int) {
        callLightService(entityId, HAServiceCall(entity_id = entityId, color_temp_kelvin = kelvin))
    }

    fun setRgbColor(entityId: String, rgb: List<Int>) {
        callLightService(entityId, HAServiceCall(entity_id = entityId, rgb_color = rgb))
    }

    /** Light favourites per light entity (see [com.jimz011apps.hki7.data.HKILightPreset]). */
    val lightPresets: StateFlow<Map<String, List<com.jimz011apps.hki7.data.HKILightPreset>>> =
        prefs.lightPresets.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Adds the colour or colour temperature as a favourite of [light] unless it is already one. */
    fun addLightPreset(light: HAEntity, rgb: List<Int>?, kelvin: Int?): Boolean {
        val current = lightPresets.value.presetsFor(light)
        val preset = when {
            rgb != null && rgb.size >= 3 -> com.jimz011apps.hki7.data.HKILightPreset(
                id = java.util.UUID.randomUUID().toString(), rgb = rgb.take(3).map { it.coerceIn(0, 255) })
            kelvin != null -> com.jimz011apps.hki7.data.HKILightPreset(id = java.util.UUID.randomUUID().toString(), kelvin = kelvin)
            else -> return false
        }
        if (current.any { it.rgb == preset.rgb && it.kelvin == preset.kelvin }) return false
        viewModelScope.launch { prefs.saveLightPresets(light.entity_id, current + preset) }
        return true
    }

    /** Saves the light's own favourites; null goes back to the defaults. */
    fun saveLightPresets(entityId: String, presets: List<com.jimz011apps.hki7.data.HKILightPreset>?) {
        viewModelScope.launch { prefs.saveLightPresets(entityId, presets) }
    }

    fun applyLightPreset(entityId: String, preset: com.jimz011apps.hki7.data.HKILightPreset) {
        when {
            preset.isColor -> setRgbColor(entityId, preset.rgb!!.take(3))
            preset.kelvin != null -> setColorTemp(entityId, preset.kelvin)
        }
    }

    fun setLightEffect(entityId: String, effect: String) {
        callLightService(entityId, HAServiceCall(entity_id = entityId, effect = effect))
    }

    fun saveWeatherEntity(entityId: String) {
        if (_aestheticsOnlyEditing.value) return
        viewModelScope.launch {
            prefs.saveWeatherEntity(entityId)
            refreshEntities(isSilent = true)
        }
    }

    fun setWeatherDisplayType(type: String) {
        if (_aestheticsOnlyEditing.value) return
        viewModelScope.launch { prefs.saveWeatherDisplayType(type) }
    }
    fun setHeaderLeftDisplayType(type: String) {
        if (_aestheticsOnlyEditing.value) return
        viewModelScope.launch { prefs.saveHeaderLeftDisplayType(type) }
    }
    fun setUse24hFormat(use24h: Boolean) { viewModelScope.launch { prefs.saveUse24hFormat(use24h) } }
    fun setUseFullDayName(useFullDayName: Boolean) { viewModelScope.launch { prefs.saveUseFullDayName(useFullDayName) } }
    fun setWeatherExtraEntity(role: String, entityId: String?) {
        if (_aestheticsOnlyEditing.value) return
        viewModelScope.launch { prefs.saveWeatherExtraEntity(role, entityId) }
    }
    fun setWeatherCardWidth(card: String, width: String) { viewModelScope.launch { prefs.saveWeatherCardWidth(card, width) } }
    fun setHeaderAlarmEntities(entityIds: List<String>) {
        if (_aestheticsOnlyEditing.value) return
        viewModelScope.launch { prefs.saveHeaderAlarmEntities(entityIds) }
    }
    fun setHeaderLeftAlarmEntities(entityIds: List<String>) {
        if (_aestheticsOnlyEditing.value) return
        viewModelScope.launch { prefs.saveHeaderLeftAlarmEntities(entityIds) }
    }
    fun setAlarmPendingSeconds(seconds: Int) { viewModelScope.launch { prefs.saveAlarmPendingSeconds(seconds) } }

    fun toggleLock(entityId: String) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                val state = _entities.value.find { it.entity_id == entityId }?.state
                val service = if (state == "locked") "unlock" else "lock"
                currentClient.callService("lock", service, HAServiceCall(entity_id = entityId))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Lock toggle failed: ${e.message}")
            }
        }
    }

    fun openLock(entityId: String) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("lock", "open", HAServiceCall(entity_id = entityId))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Lock open failed: ${e.message}")
            }
        }
    }

    fun vacuumCommand(entityId: String, service: String) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("vacuum", service, HAServiceCall(entity_id = entityId))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Vacuum $service failed: ${e.message}")
            }
        }
    }

    fun vacuumSetFanSpeed(entityId: String, fanSpeed: String) {
        callService("vacuum", "set_fan_speed", HAServiceCall(entity_id = entityId, fan_speed = fanSpeed))
    }

    fun vacuumCleanSegments(entityId: String, segments: List<Int>) {
        callService("vacuum", "clean_segment", HAServiceCall(entity_id = entityId, segments = segments))
    }

    /**
     * Fetches the Valetudo map camera's PNG and decodes the map JSON hidden in its `zTXt` chunk.
     * Both the network read and the inflate+parse run off the main thread — a full map is a few
     * hundred KB of JSON and would jank the dialog if decoded on it.
     *
     * Returns a failed [Result] when the image could not be fetched, versus a successful `null` when
     * the fetch worked but the PNG carries no Valetudo payload. Callers need that distinction: the
     * second answer is final (an ordinary camera never becomes a map camera), the first is not.
     */
    suspend fun loadValetudoMap(cameraEntityId: String): Result<ValetudoMap?> {
        val currentClient = client ?: return Result.failure(IllegalStateException("Not connected"))
        return withContext(Dispatchers.Default) {
            try {
                val bytes = currentClient.getCameraImageBytes(cameraEntityId)
                Result.success(ValetudoMapDecoder.decode(bytes))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                addLog("Valetudo map fetch failed: ${e.message}")
                Result.failure(e)
            }
        }
    }

    /**
     * Home Assistant's segment-to-area mapping for a vacuum, inverted to `segment_id -> area_id`,
     * which is the direction a map tap needs: the map knows the Valetudo segment, `vacuum.clean_area`
     * wants the Home Assistant area. Empty when the user has not run HA's segment mapping dialog.
     */
    suspend fun vacuumSegmentAreas(entityId: String): Map<String, String> {
        val currentClient = client ?: return emptyMap()
        return try {
            val byArea = currentClient.getVacuumAreaMapping(entityId)
            buildMap {
                byArea.forEach { (areaId, segments) ->
                    segments.forEach { segmentId -> putIfAbsent(segmentId, areaId) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            addLog("Vacuum area mapping fetch failed: ${e.message}")
            emptyMap()
        }
    }

    /**
     * Home Assistant's segment-to-area mapping for a vacuum as stored (`area_id -> [segment_id]`),
     * for the dialog's room picker on any `CLEAN_AREA` vacuum (Matter, Roborock, Ecovacs, …), map
     * or no map. Empty when the user has not mapped segments yet; null when it could not be read.
     */
    suspend fun vacuumAreaMapping(entityId: String): Map<String, List<String>>? {
        val currentClient = client ?: return null
        return try {
            currentClient.getVacuumAreaMapping(entityId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            addLog("Vacuum area mapping fetch failed: ${e.message}")
            null
        }
    }

    /**
     * Starts a room clean. Note this is `vacuum.clean_area` with Home Assistant **area** ids, not
     * `vacuum.send_command`: Valetudo's MQTT autodiscovery never declares `send_command` in
     * `supported_features`, so that call is rejected outright. HA translates the areas to Valetudo
     * segment ids itself and publishes them to the robot's `MapSegmentationCapability/clean/set`.
     */
    fun vacuumCleanAreas(entityId: String, areaIds: List<String>) {
        if (areaIds.isEmpty()) return
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callServiceRaw(
                    "vacuum", "clean_area",
                    buildJsonObject {
                        put("entity_id", JsonPrimitive(entityId))
                        put("cleaning_area_id", JsonArray(areaIds.map { JsonPrimitive(it) }))
                    }
                )
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Vacuum clean_area failed: ${e.message}")
            }
        }
    }

    fun updateHouse3dConfig(config: HKIHouse3dConfig) {
        val current = _pageConfigsMapping.value[HOUSE_3D_PAGE_KEY] ?: HKIPageConfig()
        updatePageConfig(HOUSE_3D_PAGE_KEY, current.copy(house3dConfig = config))
    }

    fun updateEnergyConfig(pageKey: String, config: HKIEnergyConfig) {
        val current = _pageConfigsMapping.value[pageKey] ?: HKIPageConfig()
        updatePageConfig(pageKey, current.copy(energyConfig = config.normalizedRemovals(current.energyConfig)))
    }

    /** Imports the read-only Energy dashboard preferences maintained by Home Assistant. */
    fun importHomeAssistantEnergyPreferences(pageKey: String = "energy", force: Boolean = false) {
        val current = (_pageConfigsMapping.value[pageKey] ?: HKIPageConfig()).energyConfig ?: HKIEnergyConfig()
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                // MQTT P1 discovery must still run when the user has not configured HA's Energy
                // dashboard yet (in that case energy/get_prefs can be absent or empty).
                val prefsResult = runCatching { currentClient.getEnergyPreferences() }.getOrNull()
                val sources = prefsResult?.get("energy_sources")?.jsonArray.orEmpty().mapNotNull { runCatching { it.jsonObject }.getOrNull() }
                val devices = prefsResult?.get("device_consumption")?.jsonArray.orEmpty().mapNotNull { runCatching { it.jsonObject }.getOrNull() }
                val waterDevices = prefsResult?.get("device_consumption_water")?.jsonArray.orEmpty().mapNotNull { runCatching { it.jsonObject }.getOrNull() }

                fun JsonObject.text(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                fun source(type: String): JsonObject? = sources.firstOrNull { it.text("type") == type }
                fun JsonObject.powerRate(): String? = text("stat_rate")
                    ?: this["power_config"]?.let { runCatching { it.jsonObject }.getOrNull() }?.let { power ->
                        power.text("stat_rate") ?: power.text("stat_rate_from") ?: power.text("stat_rate_to")
                    }

                val grid = source("grid")
                val solar = source("solar")
                val battery = source("battery")
                val gas = source("gas")
                val water = source("water")
                val energyIds = devices.mapNotNull { it.text("stat_consumption") }.distinct()
                val waterDeviceIds = waterDevices.mapNotNull { it.text("stat_consumption") }.distinct()
                val solarForecastConfigEntryIds = sources.asSequence()
                    .filter { it.text("type") == "solar" }
                    .flatMap { solarSource ->
                        runCatching { solarSource["config_entry_solar_forecast"]?.jsonArray }
                            .getOrNull().orEmpty().asSequence()
                    }
                    .mapNotNull { it.jsonPrimitive.contentOrNull }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .toList()
                val registry = _entityRegistry.value.ifEmpty {
                    currentClient.getEntityRegistry().also { _entityRegistry.value = it }
                }
                // Keep the device selector usable even when Energy preferences are imported before
                // the normal dashboard registry refresh has run.
                if (_deviceRegistry.value.isEmpty()) {
                    runCatching { currentClient.getDeviceRegistry() }
                        .onSuccess { _deviceRegistry.value = it }
                }
                val registryByEntity = registry.associateBy { it.entity_id }
                val liveById = _entities.value.associateBy { it.entity_id }
                val carbonConfigEntries = runCatching {
                    currentClient.getConfigEntries("co2signal")
                }.getOrElse {
                    // Older HA versions or restricted users may not expose config entries. The
                    // resolver still supports the same registry/live-state fallback HA uses.
                    emptyList()
                }
                val carbonEntityId = resolveHomeAssistantEnergyCarbonEntity(
                    configEntries = carbonConfigEntries,
                    registry = registry,
                    liveEntities = _entities.value
                )
                val mqttP1Config = importMqttP1EnergyEntities(
                    config = current,
                    registry = registry,
                    liveEntities = _entities.value
                )
                if (
                    sources.isEmpty() && devices.isEmpty() && waterDevices.isEmpty() &&
                    carbonEntityId == null && mqttP1Config == current
                ) {
                    return@launch
                }
                val powerIds = devices.mapNotNull { device ->
                    device.text("stat_rate") ?: device.text("stat_consumption")?.let { consumptionId ->
                        val deviceId = registryByEntity[consumptionId]?.device_id ?: return@let null
                        registry.firstNotNullOfOrNull { entry ->
                            entry.entity_id.takeIf { id ->
                                entry.device_id == deviceId && liveById[id]?.deviceClass == "power"
                            }
                        }
                    }
                }.distinct()
                val importedNames = buildMap {
                    devices.forEach { device ->
                        val name = device.text("name") ?: return@forEach
                        device.text("stat_consumption")?.let { put(it, name) }
                        device.text("stat_rate")?.let { put(it, name) }
                    }
                    waterDevices.forEach { device ->
                        val name = device.text("name") ?: return@forEach
                        device.text("stat_consumption")?.let { put(it, name) }
                        device.text("stat_rate")?.let { put(it, name) }
                    }
                }

                val relatedSourceEntityIds = mapOf(
                        "electricity" to sources.filter { it.text("type") == "grid" }.flatMap { source ->
                            listOfNotNull(source.text("stat_energy_from"), source.text("stat_energy_to"), source.powerRate())
                        },
                        "solar" to sources.filter { it.text("type") == "solar" }.flatMap { source ->
                            listOfNotNull(source.text("stat_energy_from"), source.powerRate())
                        },
                        "battery" to sources.filter { it.text("type") == "battery" }.flatMap { source ->
                            listOfNotNull(
                                source.text("stat_soc"), source.text("stat_energy_from"),
                                source.text("stat_energy_to"), source.powerRate()
                            )
                        },
                        "gas" to sources.filter { it.text("type") == "gas" }.flatMap { source ->
                            listOfNotNull(source.text("stat_energy_from"), source.text("stat_rate"))
                        },
                        "water" to sources.filter { it.text("type") == "water" }.flatMap { source ->
                            listOfNotNull(source.text("stat_energy_from"), source.text("stat_rate"))
                        },
                        "carbon" to listOfNotNull(carbonEntityId)
                    )
                val related = importRelatedHomeAssistantEnergyEntities(
                    config = mqttP1Config,
                    sourceEntityIds = relatedSourceEntityIds,
                    registry = registry,
                    liveEntities = _entities.value
                )
                fun sourceDevice(category: String): String? = relatedSourceEntityIds[category].orEmpty()
                    .firstNotNullOfOrNull { registryByEntity[it]?.device_id }
                val gridPowerRate = supportingEnergyEntityForDevice(
                    grid?.powerRate(), sourceDevice("electricity"), registry
                )
                val solarPowerRate = supportingEnergyEntityForDevice(
                    solar?.powerRate(), sourceDevice("solar"), registry
                )
                val batteryPowerRate = supportingEnergyEntityForDevice(
                    battery?.powerRate(), sourceDevice("battery"), registry
                )
                val gasRate = supportingEnergyEntityForDevice(
                    gas?.text("stat_rate"), sourceDevice("gas"), registry
                )
                val waterRate = supportingEnergyEntityForDevice(
                    water?.text("stat_rate"), sourceDevice("water"), registry
                )
                // Values explicitly selected in HA's Energy settings take precedence over the
                // related device entities inferred above. Individual app overrides remain final.
                fun roleValue(role: String, currentValue: String?, haValue: String?, inferredValue: String?): String? =
                    if (role in current.customizedEntityRoles) currentValue else haValue ?: inferredValue
                val haSolarEnergyId = solar?.text("stat_energy_from")
                val solarTodayId = related.solarEnergyEntityId?.takeIf { id ->
                    id != haSolarEnergyId && _entities.value.firstOrNull { it.entity_id == id }
                        ?.let { isDailyEnergyName((it.friendlyName ?: it.entity_id).lowercase()) } == true
                }.takeIf {
                    haSolarEnergyId == null || _entities.value.firstOrNull { it.entity_id == haSolarEnergyId }
                        ?.let { isDailyEnergyName((it.friendlyName ?: it.entity_id).lowercase()) } != true
                }
                val imported = related.copy(
                    usesHomeAssistantEnergyPreferences = true,
                    hasImportedRelatedEntities = true,
                    gridImportEntityId = roleValue("import_kwh", current.gridImportEntityId, grid?.text("stat_energy_from"), related.gridImportEntityId),
                    gridExportEntityId = roleValue("export_kwh", current.gridExportEntityId, grid?.text("stat_energy_to"), related.gridExportEntityId),
                    gridPowerEntityId = roleValue("grid_power", current.gridPowerEntityId, gridPowerRate, related.gridPowerEntityId),
                    energyCostEntityId = roleValue("cost", current.energyCostEntityId, grid?.text("stat_cost"), related.energyCostEntityId),
                    // HA's Energy dashboard wants an ever-growing counter, so its solar source is
                    // usually the lifetime sensor. The app shows this role as "today", so a daily
                    // sensor on the same device wins and HA's counter fills the lifetime slot.
                    solarEnergyEntityId = roleValue("solar_kwh", current.solarEnergyEntityId, solarTodayId ?: haSolarEnergyId, related.solarEnergyEntityId),
                    solarLifetimeEntityId = roleValue(
                        "solar_lifetime", current.solarLifetimeEntityId,
                        haSolarEnergyId?.takeIf { solarTodayId != null && related.solarLifetimeEntityId == null },
                        related.solarLifetimeEntityId
                    ),
                    solarPowerEntityId = roleValue("solar_power", current.solarPowerEntityId, solarPowerRate, related.solarPowerEntityId),
                    batteryPowerEntityId = roleValue("battery_power", current.batteryPowerEntityId, batteryPowerRate, related.batteryPowerEntityId),
                    batteryEntityId = roleValue("battery_pct", current.batteryEntityId, battery?.text("stat_soc"), related.batteryEntityId),
                    gasEntityId = roleValue("gas", current.gasEntityId, gas?.text("stat_energy_from"), related.gasEntityId),
                    gasCurrentEntityId = roleValue("gas_current", current.gasCurrentEntityId, gasRate, related.gasCurrentEntityId),
                    gasCostEntityId = roleValue("gas_cost", current.gasCostEntityId, gas?.text("stat_cost"), related.gasCostEntityId),
                    waterEntityId = roleValue("water", current.waterEntityId, water?.text("stat_energy_from"), related.waterEntityId),
                    waterCurrentEntityId = roleValue("water_current", current.waterCurrentEntityId, waterRate, related.waterCurrentEntityId),
                    waterCostEntityId = roleValue("water_cost", current.waterCostEntityId, water?.text("stat_cost"), related.waterCostEntityId),
                    gridCarbonFootprintEntityId = roleValue("carbon", current.gridCarbonFootprintEntityId, null, carbonEntityId ?: related.gridCarbonFootprintEntityId),
                    deviceEntityIds = if (devices.isNotEmpty()) powerIds else current.deviceEntityIds,
                    energyDeviceEntityIds = if (devices.isNotEmpty()) energyIds else current.energyDeviceEntityIds,
                    waterDeviceEntityIds = if (waterDevices.isNotEmpty()) waterDeviceIds else current.waterDeviceEntityIds,
                    solarForecastConfigEntryIds = solarForecastConfigEntryIds,
                    hiddenPowerDeviceEntityIds = if (devices.isNotEmpty()) emptyList() else current.hiddenPowerDeviceEntityIds,
                    hiddenEnergyDeviceEntityIds = if (devices.isNotEmpty()) emptyList() else current.hiddenEnergyDeviceEntityIds,
                    hiddenWaterDeviceEntityIds = if (waterDevices.isNotEmpty()) emptyList() else current.hiddenWaterDeviceEntityIds,
                    customNames = current.customNames + importedNames
                )
                val page = _pageConfigsMapping.value[pageKey] ?: HKIPageConfig()
                val updated = _pageConfigsMapping.value + (pageKey to page.copy(energyConfig = imported))
                _pageConfigsMapping.value = updated
                prefs.savePageConfigs(updated)
                runCatching { currentClient.getEnergySolarForecasts() }
                    .onSuccess(::applyEnergySolarForecasts)
                    .onFailure { addLog("Energy solar forecast unavailable: ${it.message}") }
                addLog("Imported ${energyIds.size} energy and ${waterDeviceIds.size} water devices from Home Assistant")
            } catch (e: Exception) {
                addLog("Energy dashboard import unavailable: ${e.message}")
            }
        }
    }

    /**
     * The dialog settings of one thermostat, the same whichever surface opens it. Settings saved
     * since 1.4.3 live once per entity in the Climate config; before that each button and header
     * pill kept its own copy, so the first of those that set anything is used until the thermostat
     * is saved once from any editor.
     */
    fun climateDialogSettingsFor(entityId: String): HKIClimateDialogSettings {
        _pageConfigsMapping.value["climate"]?.climateConfig?.dialogSettings?.get(entityId)?.let { return it }
        val fromButtons = _areaWidgetsMapping.value.values.asSequence().flatten()
            .flatMap { it.buttonConfigsFor(entityId) }
            .map { cfg ->
                HKIClimateDialogSettings(
                    dialogControl = cfg.climateDialogControl.takeIf { it == "dial" },
                    stepSize = cfg.climateStepSize,
                    temperatureSensorEntityId = cfg.climateTempSensorEntityId?.takeIf { it.isNotBlank() },
                    humiditySensorEntityId = cfg.climateHumiditySensorEntityId?.takeIf { it.isNotBlank() }
                )
            }
            .firstOrNull { !it.isEmpty }
        if (fromButtons != null) return fromButtons
        val badges = (_pageConfigsMapping.value.values.mapNotNull { it.badgeBar } +
            _areaConfigsMapping.value.values.mapNotNull { it.badgeBar }).flatMap { it.badges }
        return badges.asSequence()
            .filter { entityId in it.effectiveEntityIds }
            .map { HKIClimateDialogSettings(dialogControl = it.climateDialogControl.takeIf { c -> c == "dial" }, stepSize = it.climateStepSize) }
            .firstOrNull { !it.isEmpty } ?: HKIClimateDialogSettings()
    }

    /** A humidifier's linked speed entity and helper entities, from whichever button, header pill
     *  or Climate view set them up, so a surface without its own setup shows the same dialog. */
    fun humidifierLinksFor(entityId: String): Pair<String?, Map<String, String>> {
        val buttons = _areaWidgetsMapping.value.values.asSequence().flatten()
            .filterIsInstance<HKIButtonStack>()
            .mapNotNull { it.buttonConfigs[entityId] }
            .map { it.humidifierFanEntityId to it.humidifierAuxEntityIds }
        val badges = (_pageConfigsMapping.value.values.mapNotNull { it.badgeBar } +
            _areaConfigsMapping.value.values.mapNotNull { it.badgeBar }).asSequence()
            .flatMap { it.badges }
            .filter { entityId in it.effectiveEntityIds }
            .map { it.humidifierFanEntityId to it.humidifierAuxEntityIds }
        val all = (buttons + badges).toList()
        val fan = all.firstNotNullOfOrNull { it.first?.takeIf(String::isNotBlank) }
            ?: _pageConfigsMapping.value["climate"]?.climateConfig?.humidifierFanEntityIds?.get(entityId)
        val aux = all.firstOrNull { it.second.isNotEmpty() }?.second.orEmpty()
        return fan to aux
    }

    /**
     * The user's own buttons in one thermostat's dialog, the same whichever surface opens it. Until
     * they are saved once from any editor, this is every button set up for it on a dashboard button
     * or header pill, which each kept their own before 1.4.3.
     */
    fun climateDialogButtonsFor(entityId: String): List<HKIActionButton> {
        _pageConfigsMapping.value["climate"]?.climateConfig?.dialogButtons?.get(entityId)?.let { return it }
        val fromButtons = _areaWidgetsMapping.value.values.flatten().flatMap { it.buttonConfigsFor(entityId) }.map { it.customButtons }
        val fromBadges = (_pageConfigsMapping.value.values.mapNotNull { it.badgeBar } +
            _areaConfigsMapping.value.values.mapNotNull { it.badgeBar })
            .flatMap { it.badges }
            .filter { entityId in it.effectiveEntityIds }
            .map { it.customButtons }
        return mergedDialogButtons(fromButtons + fromBadges)
    }

    /** Saves [settings] and [buttons] for [entityId] for every surface (see [climateDialogSettingsFor]
     *  and [climateDialogButtonsFor]). An empty entry is kept rather than removed, so clearing a
     *  setting doesn't bring back an older copy. */
    fun saveClimateDialog(entityId: String, settings: HKIClimateDialogSettings, buttons: List<HKIActionButton>) {
        val page = _pageConfigsMapping.value["climate"] ?: HKIPageConfig()
        val climate = page.climateConfig ?: HKIClimateConfig()
        if (climate.dialogSettings[entityId] == settings && climate.dialogButtons[entityId] == buttons) return
        updatePageConfig("climate", page.copy(climateConfig = climate.copy(
            dialogSettings = climate.dialogSettings + (entityId to settings),
            dialogButtons = climate.dialogButtons + (entityId to buttons)
        )))
    }

    fun updateClimateConfig(pageKey: String, config: HKIClimateConfig) {
        val current = _pageConfigsMapping.value[pageKey] ?: HKIPageConfig()
        updatePageConfig(pageKey, current.copy(climateConfig = config.normalizedRemovals()))
    }

    /**
     * Removes the entity from the Climate view. A view still on live discovery first turns what it
     * shows into an explicit list, so the removal is a real removal and picking the entity again
     * later shows it again.
     */
    fun hideClimateEntity(pageKey: String, entityId: String) {
        val current = _pageConfigsMapping.value[pageKey] ?: HKIPageConfig()
        val climateConfig = current.climateConfig ?: HKIClimateConfig()
        val listed = if (climateConfig.manualOnly) climateConfig else importedClimateConfig(climateConfig)
        updatePageConfig(pageKey, current.copy(climateConfig = listed.normalizedRemovals().withoutEntity(entityId)))
    }

    fun updateSecurityConfig(pageKey: String, config: HKISecurityConfig) {
        val current = _pageConfigsMapping.value[pageKey] ?: HKIPageConfig()
        updatePageConfig(pageKey, current.copy(securityConfig = config.normalizedRemovals()))
    }

    /** Removes the entity from every Security group; see [hideClimateEntity]. */
    fun hideSecurityEntity(pageKey: String, entityId: String) {
        val current = _pageConfigsMapping.value[pageKey] ?: HKIPageConfig()
        val securityConfig = current.securityConfig ?: HKISecurityConfig()
        val listed = if (securityConfig.manualOnly) securityConfig else importedSecurityConfig(securityConfig)
        updatePageConfig(pageKey, current.copy(securityConfig = listed.normalizedRemovals().withoutEntity(entityId)))
    }

    fun updateBatteryConfig(pageKey: String, config: HKIBatteryConfig) {
        val current = _pageConfigsMapping.value[pageKey] ?: HKIPageConfig()
        updatePageConfig(pageKey, current.copy(batteryConfig = config.normalizedRemovals(current.batteryConfig)))
    }

    fun updateCustomPage(page: HKICustomPage) {
        viewModelScope.launch {
            val pages = prefs.customPages.first()
            prefs.saveCustomPages(pages.map { existing -> if (existing.id == page.id) page else existing })
        }
    }

    /** Creates a popup and returns it immediately, so the caller can point an action at it without
     *  waiting for the DataStore write to land. */
    fun createCustomPopup(name: String, icon: String? = null): HKICustomPopup {
        val popup = HKICustomPopup(id = UUID.randomUUID().toString(), name = name, icon = icon)
        viewModelScope.launch { prefs.saveCustomPopups(prefs.customPopups.first() + popup) }
        return popup
    }

    fun updateCustomPopup(popup: HKICustomPopup) {
        viewModelScope.launch {
            val popups = prefs.customPopups.first()
            prefs.saveCustomPopups(popups.map { existing -> if (existing.id == popup.id) popup else existing })
        }
    }

    /** Removes the popup and the widgets it owns. Actions still pointing at it fall back to doing
     *  nothing, the same as any other incompletely configured action. */
    fun deleteCustomPopup(popupId: String) {
        if (_activePopup.value?.popupId == popupId) _activePopup.value = null
        viewModelScope.launch {
            prefs.saveCustomPopups(prefs.customPopups.first().filterNot { it.id == popupId })
            val areaId = customPopupWidgetAreaId(popupId)
            if (_areaWidgetsMapping.value.containsKey(areaId)) {
                val updated = _areaWidgetsMapping.value.toMutableMap().apply { remove(areaId) }
                _areaWidgetsMapping.value = updated
                prefs.saveAreaWidgets(updated)
            }
        }
    }

    fun openCustomPopup(popupId: String, startInEditMode: Boolean = false) {
        _activePopup.value = ActivePopup(popupId, startInEditMode)
    }

    fun closeCustomPopup() { _activePopup.value = null }

    fun hideBatteryEntity(pageKey: String, entityId: String) {
        val current = _pageConfigsMapping.value[pageKey] ?: HKIPageConfig()
        val batteryConfig = current.batteryConfig ?: HKIBatteryConfig()
        updatePageConfig(
            pageKey,
            current.copy(
                // A listed entity is simply taken off the list. One that comes from a listed device
                // (or from live discovery) can only be left out, so it goes on the hidden list;
                // picking it again later takes it off that list.
                batteryConfig = if (entityId in batteryConfig.extraEntityIds) {
                    batteryConfig.copy(extraEntityIds = batteryConfig.extraEntityIds - entityId)
                } else {
                    batteryConfig.copy(hiddenEntityIds = (batteryConfig.hiddenEntityIds + entityId).distinct())
                }
            )
        )
    }

    fun updateVacuumConfig(pageKey: String, entityId: String?, mapEntityId: String?) {
        val current = _pageConfigsMapping.value[pageKey] ?: HKIPageConfig()
        updatePageConfig(pageKey, current.copy(vacuumEntityId = entityId, vacuumMapEntityId = mapEntityId))
    }

    fun controlCover(entityId: String, service: String) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("cover", service, HAServiceCall(entity_id = entityId))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Cover control failed: ${e.message}")
            }
        }
    }

    fun setOptimisticCoverPosition(entityId: String, position: Int) {
        val pos = position.coerceIn(0, 100)
        val now = SystemClock.elapsedRealtime()
        pendingCoverPosition[entityId] = PendingCoverPosition(pos, now + 8_000, now)
        publishEntities(applyPendingEntityStates(_entities.value))
    }

    fun setCoverPosition(entityId: String, position: Int) {
        val currentClient = client ?: return
        val pos = position.coerceIn(0, 100)
        val now = SystemClock.elapsedRealtime()
        // hold the target optimistically while the blind physically moves (mirrors light brightness)
        pendingCoverPosition[entityId] = PendingCoverPosition(pos, now + 8_000, now)
        publishEntities(applyPendingEntityStates(_entities.value))
        viewModelScope.launch {
            try {
                currentClient.callService("cover", "set_cover_position", HAServiceCall(entity_id = entityId, position = pos))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Cover position failed: ${e.message}")
            }
        }
    }

    fun setClimateTemp(entityId: String, temp: Float) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("climate", "set_temperature", HAServiceCall(entity_id = entityId, temperature = temp))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Climate set failed: ${e.message}")
            }
        }
    }

    fun setHvacMode(entityId: String, mode: String) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("climate", "set_hvac_mode", HAServiceCall(entity_id = entityId, hvac_mode = mode))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("HVAC mode failed: ${e.message}")
            }
        }
    }

    fun setClimateFanMode(entityId: String, mode: String) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("climate", "set_fan_mode", HAServiceCall(entity_id = entityId, fan_mode = mode))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Fan mode failed: ${e.message}")
            }
        }
    }

    fun setClimateSwingMode(entityId: String, mode: String) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("climate", "set_swing_mode", HAServiceCall(entity_id = entityId, swing_mode = mode))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Swing mode failed: ${e.message}")
            }
        }
    }

    fun setClimateSwingHorizontalMode(entityId: String, mode: String) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("climate", "set_swing_horizontal_mode", HAServiceCall(entity_id = entityId, swing_horizontal_mode = mode))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Swing horizontal mode failed: ${e.message}")
            }
        }
    }

    fun setOptimisticCoverTilt(entityId: String, tilt: Int) {
        val pos = tilt.coerceIn(0, 100)
        val now = SystemClock.elapsedRealtime()
        pendingCoverTilt[entityId] = PendingCoverPosition(pos, now + 8_000, now)
        publishEntities(applyPendingEntityStates(_entities.value))
    }

    fun setCoverTiltPosition(entityId: String, tilt: Int) {
        val currentClient = client ?: return
        val pos = tilt.coerceIn(0, 100)
        val now = SystemClock.elapsedRealtime()
        pendingCoverTilt[entityId] = PendingCoverPosition(pos, now + 8_000, now)
        publishEntities(applyPendingEntityStates(_entities.value))
        viewModelScope.launch {
            try {
                currentClient.callService("cover", "set_cover_tilt_position", HAServiceCall(entity_id = entityId, tilt_position = pos))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Cover tilt failed: ${e.message}")
            }
        }
    }

    fun setFanPercentage(entityId: String, percentage: Int) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("fan", "set_percentage", HAServiceCall(entity_id = entityId, percentage = percentage.coerceIn(0, 100)))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Fan speed failed: ${e.message}")
            }
        }
    }

    fun setFanPresetMode(entityId: String, mode: String) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("fan", "set_preset_mode", HAServiceCall(entity_id = entityId, preset_mode = mode))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Fan preset failed: ${e.message}")
            }
        }
    }

    fun setFanOscillating(entityId: String, oscillating: Boolean) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("fan", "oscillate", HAServiceCall(entity_id = entityId, oscillating = oscillating))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Fan oscillate failed: ${e.message}")
            }
        }
    }

    fun setFanDirection(entityId: String, direction: String) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("fan", "set_direction", HAServiceCall(entity_id = entityId, direction = direction))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Fan direction failed: ${e.message}")
            }
        }
    }

    fun setHumidifierTarget(entityId: String, humidity: Int) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("humidifier", "set_humidity", HAServiceCall(entity_id = entityId, humidity = humidity))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Humidifier target failed: ${e.message}")
            }
        }
    }

    fun setHumidifierMode(entityId: String, mode: String) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("humidifier", "set_mode", HAServiceCall(entity_id = entityId, mode = mode))
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Humidifier mode failed: ${e.message}")
            }
        }
    }

    /** Arms/disarms an alarm_control_panel. [onResult] reports success so the keypad can show
     * "incorrect code" feedback when Home Assistant rejects the code. */
    fun setAlarmState(entityId: String, service: String, code: String?, onResult: (Boolean) -> Unit) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                val beforeState = _entities.value.find { it.entity_id == entityId }?.state?.lowercase()
                currentClient.callService(
                    "alarm_control_panel",
                    service,
                    HAServiceCall(entity_id = entityId, code = code?.takeIf { it.isNotBlank() })
                )
                refreshAfterServiceCall()
                val afterState = _entities.value.find { it.entity_id == entityId }?.state?.lowercase()
                val stateAccepted = when (service) {
                    "alarm_disarm" -> afterState == "disarmed"
                    "alarm_arm_home" -> afterState in setOf("armed_home", "arming", "pending")
                    "alarm_arm_away" -> afterState in setOf("armed_away", "arming", "pending")
                    "alarm_arm_night" -> afterState in setOf("armed_night", "arming", "pending")
                    "alarm_arm_custom_bypass" -> afterState in setOf("armed_custom_bypass", "arming", "pending")
                    "alarm_arm_vacation" -> afterState in setOf("armed_vacation", "arming", "pending")
                    else -> afterState != beforeState
                }
                onResult(stateAccepted)
            } catch (e: Exception) {
                addLog("Alarm command failed: ${e.message}")
                onResult(false)
            }
        }
    }

    fun callService(domain: String, service: String, call: HAServiceCall) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService(domain, service, call)
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Service call failed: ${e.message}")
            }
        }
    }

    /** Calls a service that returns data (`return_response`). Throws when HA is not connected or
     *  the call fails, so the caller can show why. */
    suspend fun callServiceForResponse(
        domain: String,
        service: String,
        serviceData: JsonObject = JsonObject(emptyMap()),
        target: JsonObject? = null
    ): JsonObject? {
        val currentClient = client ?: error("Home Assistant is not connected")
        return withContext(Dispatchers.IO) {
            currentClient.callServiceForResponse(domain, service, serviceData, target)
        }
    }

    /** True while the app is showing the built-in demo home rather than a real server. */
    fun isDemoMode(): Boolean = isDemoServerUrl(_currentUrl.value)

    /** Runs a service call from UI that needs completion/error feedback instead of silently
     * dispatching work into [viewModelScope]. */
    /** Enables a disabled entity in HA's registry and reloads the registries, so the feature
     *  that needed it (a Wi-Fi QR code) can use it once the integration has reloaded. */
    suspend fun enableEntity(entityId: String): Result<Unit> = enableEntities(listOf(entityId))

    /** Enables registry-disabled entities, then re-reads the registries once. */
    suspend fun enableEntities(entityIds: List<String>): Result<Unit> {
        val currentClient = client ?: return Result.failure(IllegalStateException("Home Assistant is not connected"))
        if (isDemoMode() || entityIds.isEmpty()) return Result.success(Unit)
        return runCatching { entityIds.forEach { currentClient.enableEntity(it) } }.also { fetchRegistries(force = true) }
    }

    /** Disables registry entities again (the reverse of [enableEntities]), then re-reads the registries. */
    suspend fun disableEntities(entityIds: List<String>): Result<Unit> {
        val currentClient = client ?: return Result.failure(IllegalStateException("Home Assistant is not connected"))
        if (isDemoMode() || entityIds.isEmpty()) return Result.success(Unit)
        return runCatching { entityIds.forEach { currentClient.disableEntity(it) } }.also { fetchRegistries(force = true) }
    }

    /** An image entity's picture, fetched with the session token; null when there is none yet. */
    suspend fun fetchImageEntity(entityId: String): ByteArray? {
        val currentClient = client ?: return null
        if (isDemoMode()) return null
        return runCatching { currentClient.getImageEntityBytes(entityId) }.getOrNull()
    }

    /** Asks Home Assistant to poll [entityIds]' integrations now. The new states arrive as ordinary
     *  state_changed events, so unlike [callServiceRawAwait] nothing is re-fetched afterwards. */
    suspend fun requestEntityUpdate(entityIds: List<String>) {
        if (entityIds.isEmpty() || isDemoMode()) return
        val currentClient = client ?: return
        val _ = runCatching {
            currentClient.callServiceRaw("homeassistant", "update_entity", buildJsonObject {
                put("entity_id", JsonArray(entityIds.map { JsonPrimitive(it) }))
            })
        }
    }

    suspend fun callServiceRawAwait(domain: String, service: String, payload: JsonObject) {
        val currentClient = client ?: error("Home Assistant is not connected")
        currentClient.callServiceRaw(domain, service, payload)
        refreshAfterServiceCall()
    }

    /** Reports an NFC tag read to Home Assistant through this phone's mobile_app webhook (see
     *  [NfcTagReporting]), pinned to the instance that was active when the tag was tapped. Called
     *  for every tag tap that is not claimed by [NfcTagManager.pendingWrite]. */
    fun reportNfcTagScan(tagId: String, targetInstanceId: String?) {
        viewModelScope.launch {
            val context = appContext
            if (targetInstanceId == null || context == null) {
                _nfcScanResult.value = NfcScanResult(tagId, false)
                return@launch
            }
            val success = NfcTagReporting.reportAndRecord(context, targetInstanceId, tagId)
            if (!success) addLog("NFC tag scan could not be reported to Home Assistant.")
            _nfcScanResult.value = NfcScanResult(tagId, success)
        }
    }

    /** Records a completed tag write in the local recent-activity list. The write itself already
     *  happened on the tag (via [writeUri]) before this is called — writing needs no Home
     *  Assistant call, only a scan does. */
    fun recordNfcTagWrite(tagId: String, label: String? = null) {
        viewModelScope.launch {
            val entry = HKINfcTagActivity(tagId = tagId, label = label, epochMillis = System.currentTimeMillis(), wasWrite = true)
            prefs.saveNfcTagActivity((listOf(entry) + prefs.nfcTagActivity.first()).take(20))
        }
    }

    /** Loads the live Home Assistant automation and only marks it editable when HA confirms that
     * it belongs to the UI-managed automations file. */
    suspend fun loadAutomation(entityId: String): HAAutomationDocument {
        val currentClient = client ?: error("Home Assistant is not connected")
        val entity = _entitiesById.value[entityId]
        val id = entity?.attributes?.get("id")?.jsonPrimitive?.contentOrNull
            ?: _entityRegistry.value.firstOrNull { it.entity_id == entityId }?.unique_id
        val editableConfig = id?.let { currentClient.getAutomationFileConfig(it) }
        return if (editableConfig != null) {
            HAAutomationDocument(id, entityId, editableConfig, editable = true)
        } else {
            HAAutomationDocument(id, entityId, currentClient.getAutomationStateConfig(entityId), editable = false)
        }
    }

    /** Returns HA validation messages, or an empty list once the native automation has been
     * written, reloaded, and observed in HA's live entity state. */
    suspend fun saveAutomation(id: String, config: JsonObject): List<String> {
        val currentClient = client ?: error("Home Assistant is not connected")
        val errors = currentClient.validateAutomationConfig(config)
        if (errors.isNotEmpty()) return errors
        currentClient.saveAutomationConfig(id, config)
        if (currentClient.getAutomationFileConfig(id) == null) {
            error("Home Assistant did not confirm the saved automation")
        }

        suspend fun awaitLoadedAutomation(attempts: Int): String? {
            var registry = _entityRegistry.value
            for (attempt in 0 until attempts) {
                if (attempt > 0) delay(500.milliseconds)
                val latest = currentClient.getEntities()
                if (attempt == 0 || attempt % 4 == 0) {
                    runCatching { currentClient.getEntityRegistry() }
                        .onSuccess {
                            registry = it
                            _entityRegistry.value = it
                        }
                        .onFailure { addLog("Automation registry refresh failed: ${it.message}") }
                }
                publishEntities(latest)
                loadedAutomationEntityId(id, latest, registry)?.let { return it }
            }
            return null
        }

        // Saving through HA's config endpoint schedules an asynchronous reload, but explicitly
        // reload here as well so a newly-created automation is available before HKI7 reports
        // success. An empty payload performs the full reload across supported HA versions.
        try {
            currentClient.callServiceRaw("automation", "reload", buildJsonObject { })
        } catch (error: Exception) {
            throw Exception(
                "The automation was written, but Home Assistant could not reload automations: ${error.message}",
                error
            )
        }
        val loadedEntityId = awaitLoadedAutomation(attempts = 20)
        if (loadedEntityId == null) {
            val registry = runCatching { currentClient.getEntityRegistry() }.getOrDefault(_entityRegistry.value)
            val registeredEntityId = registeredAutomationEntityId(id, registry)
            val detail = if (registeredEntityId != null) {
                "$registeredEntityId was registered but has no live state."
            } else {
                "No automation entity was created. Verify that configuration.yaml includes automation: !include automations.yaml."
            }
            error("The automation was written, but Home Assistant did not load it. $detail")
        }
        return emptyList()
    }

    /**
     * Every `<domain>.track_parcel` / `<domain>.untrack_parcel` Home Assistant exposes, keyed by its
     * full action name, with the fields each one takes. Asked of Home Assistant rather than
     * hardcoded: the carrier list grows faster than the app ships, and a stale guess either hides
     * manual tracking that works or offers a button that fails. Reuses the cached service registry
     * the automation editor already fetches. Empty when the registry is unavailable, so callers can
     * fall back to what they were built with.
     */
    suspend fun parcelServiceDefinitions(): Map<String, HAActionDefinition> = runCatching {
        getAutomationActions()
            .filter { it.key.endsWith(".track_parcel") || it.key.endsWith(".untrack_parcel") || it.key.endsWith(".update_contents") }
            .associateBy { it.key }
    }.getOrDefault(emptyMap())

    suspend fun getAutomationActions(): List<HAActionDefinition> {
        return automationActionsMutex.withLock {
            if (cachedAutomationActions.isNotEmpty()) return@withLock cachedAutomationActions
            val currentClient = client ?: error("Home Assistant is not connected")
            currentClient.getActionDefinitions().also { cachedAutomationActions = it }
        }
    }

    /** Reads current integration options without changing them. Entries that do not expose an
     * options form (or require permissions the current user lacks) are omitted. */
    /** Adaptive Lighting membership as options-flow-shaped forms. Prefers the hki7 component (which
     * any user may read); falls back to the admin-only options flow when the component is absent, so
     * non-admins get the room Adaptive Lighting sections only when the component is installed. */
    private suspend fun fetchAdaptiveLightingLightForms(entryIds: Collection<String>): Map<String, JsonObject> {
        val currentClient = client ?: return emptyMap()
        val viaComponent = runCatching { currentClient.hki7AdaptiveLightingLights() }.getOrNull()
        if (viaComponent != null) {
            return entryIds.distinct().mapNotNull { id ->
                viaComponent[id]?.let { lights -> id to adaptiveLightingLightsForm(lights) }
            }.toMap()
        }
        return getConfigEntryOptionsForms(entryIds)
    }

    private fun adaptiveLightingLightsForm(lights: List<String>): JsonObject = JsonObject(
        mapOf(
            "data_schema" to JsonArray(
                listOf(
                    JsonObject(
                        mapOf(
                            "name" to JsonPrimitive("lights"),
                            "suggested_value" to JsonArray(lights.map { JsonPrimitive(it) })
                        )
                    )
                )
            )
        )
    )

    suspend fun getConfigEntryOptionsForms(entryIds: Collection<String>): Map<String, JsonObject> {
        val currentClient = client ?: return emptyMap()
        return buildMap {
            entryIds.distinct().forEach { entryId ->
                runCatching { currentClient.getConfigEntryOptionsForm(entryId) }
                    .onSuccess { form -> form?.let { put(entryId, it) } }
                    .onFailure { addLog("Options read failed for $entryId: ${it.message}") }
            }
        }
    }

    suspend fun deleteAutomation(id: String) {
        val currentClient = client ?: error("Home Assistant is not connected")
        currentClient.deleteAutomationConfig(id)
        refreshEntities(isSilent = true, includeDashboardRefresh = false)
    }

    fun setAutomationEnabled(entityId: String, enabled: Boolean) {
        callService(
            "automation",
            if (enabled) "turn_on" else "turn_off",
            HAServiceCall(entity_id = entityId)
        )
    }

    fun runAutomation(entityId: String) {
        callServiceRaw(
            "automation",
            "trigger",
            buildJsonObject {
                put("entity_id", entityId)
                put("skip_condition", true)
            }
        )
    }

    /** Requests a Core restart and tracks its real lifecycle separately from ordinary reconnects.
     * Home Assistant can report STOPPING/STARTING while its HTTP API is available; the gap between
     * those phases is expected to be unreachable. */
    suspend fun restartHomeAssistant() {
        val currentClient = client ?: error("Home Assistant is not connected")
        val previousStatus = _status.value
        homeAssistantRestartMonitorJob?.cancel()
        _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.RESTARTING
        _status.value = ConnectionStatus.CONNECTING

        // The demo has no core to restart. Left to the real path it would sit on "restarting" for the
        // full HOME_ASSISTANT_RESTART_TIMEOUT_MS: the demo client always answers RUNNING, so the
        // monitor never observes a transition and never satisfies its completion check.
        if (isDemoServerUrl(_currentUrl.value)) {
            simulateHomeAssistantRestart(previousStatus)
            return
        }

        try {
            currentClient.callServiceRaw("homeassistant", "restart", buildJsonObject { })
        } catch (error: Exception) {
            _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.NONE
            _status.value = previousStatus
            throw error
        }

        monitorHomeAssistantRestart(currentClient)
    }

    /** Walks the demo through the phases a real restart reports, at a pace that reads as a restart
     *  without making a reviewer wait. Shows off the feature rather than disabling it. */
    private fun simulateHomeAssistantRestart(previousStatus: ConnectionStatus) {
        homeAssistantRestartMonitorJob?.cancel()
        homeAssistantRestartMonitorJob = viewModelScope.launch {
            addLog("Demo: simulating a Home Assistant restart.")
            delay(1.5.seconds)
            _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.STOPPING
            delay(1.5.seconds)
            _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.STARTING
            delay(2.seconds)
            _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.RESTORING
            refreshEntities(includeDashboardRefresh = false)
            refreshJob?.join()
            delay(1.seconds)
            _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.NONE
            _status.value = if (previousStatus == ConnectionStatus.CONNECTED) {
                ConnectionStatus.CONNECTED
            } else previousStatus
            addLog("Demo: restart finished.")
        }
    }

    private fun monitorHomeAssistantRestart(restartingClient: HomeAssistantClient) {
        homeAssistantRestartMonitorJob?.cancel()
        homeAssistantRestartMonitorJob = viewModelScope.launch(Dispatchers.IO) {
            val startedAt = SystemClock.elapsedRealtime()
            val deadline = startedAt + HOME_ASSISTANT_RESTART_TIMEOUT_MS
            var observedRestartTransition = false

            while (currentCoroutineContext().isActive && SystemClock.elapsedRealtime() < deadline) {
                val coreState = try {
                    withTimeout(3.seconds) { restartingClient.getCoreState() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }

                when (coreState) {
                    HACoreState.STOPPING,
                    HACoreState.FINAL_WRITE -> {
                        observedRestartTransition = true
                        _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.STOPPING
                    }
                    HACoreState.STARTING -> {
                        observedRestartTransition = true
                        _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.STARTING
                    }
                    HACoreState.NOT_RUNNING,
                    HACoreState.STOPPED -> {
                        observedRestartTransition = true
                        _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.RESTARTING
                    }
                    HACoreState.RUNNING -> {
                        if (observedRestartTransition) {
                            _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.RESTORING
                            refreshEntities(includeDashboardRefresh = false)
                            refreshJob?.join()
                            if (_status.value == ConnectionStatus.CONNECTED) {
                                _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.NONE
                                addLog("Home Assistant restart completed.")
                                return@launch
                            }
                        }
                    }
                    HACoreState.UNKNOWN -> Unit
                    null -> {
                        // No response is the normal middle of a restart. It is not enough to prove
                        // a restart in the generic reconnect path, but here HKI7 issued the command.
                        observedRestartTransition = true
                        _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.RESTARTING

                        // Compatibility fallback for HA/proxies without /api/core/state: the live
                        // reconnect path still provides a trustworthy successful state refresh.
                        if (_status.value == ConnectionStatus.CONNECTED &&
                            SystemClock.elapsedRealtime() - startedAt >=
                            HOME_ASSISTANT_RESTART_FALLBACK_CONNECTED_MS
                        ) {
                            _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.NONE
                            addLog("Home Assistant reconnected after restart.")
                            return@launch
                        }
                    }
                }
                delay(1.seconds)
            }

            addLog("Home Assistant restart monitor timed out; returning to normal connection checks.")
            _homeAssistantRestartPhase.value = HomeAssistantRestartPhase.NONE
            refreshEntities(includeDashboardRefresh = false)
        }
    }

    private fun callLightService(entityId: String, call: HAServiceCall) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callService("light", "turn_on", call)
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Service call failed: ${e.message}")
            }
        }
    }

    fun logout(keepConfig: Boolean = true) {
        viewModelScope.launch {
            val url = prefs.serverUrl.first()?.takeIf { it.isNotBlank() } ?: prefs.internalUrl.first()
            val refresh = prefs.refreshToken.first()
            if (keepConfig) prefs.clearAuth() else prefs.clearAll()
            // Best-effort server-side revoke so the old session doesn't linger in Home
            // Assistant's active-sessions list after the local tokens are gone.
            if (!url.isNullOrBlank() && !refresh.isNullOrBlank() && !isDemoServerUrl(url)) {
                val _ = runCatching { HomeAssistantClient.revokeRefreshToken(url, refresh) }
            }
        }
    }

    /** Browses a media player's library (playlists, favorites, …); null when unsupported/offline. */
    suspend fun browseMediaSource(contentId: String): HAMediaBrowseItem? = client?.browseMediaSource(contentId)

    suspend fun resolveMediaSource(contentId: String): Pair<String, String?>? = client?.resolveMediaSource(contentId)

    suspend fun browseMedia(entityId: String, contentId: String? = null, contentType: String? = null): HAMediaBrowseItem? =
        runCatching { client?.browseMedia(entityId, contentId, contentType) }.getOrNull()

    /** Manual reconnect from the connection-error overlay; true when it ends up CONNECTED. */
    suspend fun retryConnection(): Boolean {
        refreshEntities()
        // Skip the replayed current (ERROR) value, then wait for this attempt to settle.
        val settled = withTimeoutOrNull(20.seconds) {
            status.drop(1).first { it == ConnectionStatus.CONNECTED || it == ConnectionStatus.ERROR }
        }
        return settled == ConnectionStatus.CONNECTED
    }

    /** A denied Android 17 local-network permission can make the normal LAN failure handling latch
     *  onto the remote URL. Granting it is a new connection condition, so discard that fallback
     *  and reconnect immediately instead of waiting for Wi-Fi to change. */
    fun onLocalNetworkPermissionGranted() {
        clearInternalUrlFallback()
        refreshEntities()
    }

    /** Clears credentials (config preserved) and routes the user to the login screen. */
    fun forceRelogin(reason: String) {
        viewModelScope.launch { prefs.clearAuth() }
        _forcedLogoutReason.value = reason
    }

    /** Routes the user to the login screen while keeping the stored tokens — a successful login
     *  simply overwrites them. Blank reason means user-initiated, so no snackbar is shown. */
    fun requestRelogin() {
        _forcedLogoutReason.value = ""
    }

    fun clearForcedLogoutReason() {
        _forcedLogoutReason.value = null
    }

    fun toggleEditMode() {
        _isEditMode.value = !_isEditMode.value
        if (!_isEditMode.value) {
            // Save the current area order so room reorder is preserved
            val currentOrder = _areas.value.map { it.area_id }
            viewModelScope.launch {
                prefs.saveAreaOrder(currentOrder)
                // Done/Save is the family-dashboard commit point. The app filters to dashboards
                // owned by this user, and the component independently enforces the same ownership.
                appContext?.let { val _ = runCatching { HaDashboardSharing.pushOwnedUpdates(it, prefs) } }
            }
            _areaWidgetsMapping.value = _areaWidgetsMapping.value.toMap()
            _areaConfigsMapping.value = _areaConfigsMapping.value.toMap()
            _areas.value = _areas.value.toList()
            // Don't bump uiRevision on toggle — prevents scroll reset and animation jank
        }
    }

    fun reportDeviceTelemetry(context: Context) {
        viewModelScope.launch {
            runCatching { reportTelemetryNow(context.applicationContext, prefs, log = ::addLog) }
                .onFailure { addLog("Device telemetry failed: ${it.message}") }
        }
    }

    /** Clears server-owned foreground state before atomically loading another instance. This keeps
     * entities with identical ids in two homes from appearing under the wrong dashboard while the
     * replacement websocket is connecting. */
    fun switchHomeAssistantInstance(instanceId: String) {
        viewModelScope.launch {
            if (prefs.activeHomeAssistantInstanceId.first() == instanceId) return@launch
            clearForHomeAssistantInstanceTransition()
            prefs.switchHomeAssistantInstance(instanceId)
            // The watch follows whichever server the phone is on rather than carrying a switcher
            // of its own. Without this it would keep talking to the previous one — pointing at a
            // house the user has stopped looking at, which is worse than showing nothing.
            appContext?.let { WearSync.push(it) }
        }
    }

    fun removeHomeAssistantInstance(instanceId: String) {
        viewModelScope.launch {
            if (prefs.activeHomeAssistantInstanceId.first() == instanceId) {
                clearForHomeAssistantInstanceTransition()
            }
            if (prefs.removeHomeAssistantInstance(instanceId)) {
                appContext?.let { LocationWork.syncNow(it) }
            }
        }
    }

    private fun clearForHomeAssistantInstanceTransition() {
        stopSync()
        client?.dispose()
        client = null
        connectedInstanceId.value = null
        activeConnectionKey = null
        _connectionError.value = null
        _status.value = ConnectionStatus.CONNECTING
        publishEntities(emptyList())
        _people.value = emptyList()
        _weather.value = null
        _weatherForecast.value = emptyList()
        _weatherForecastCache.value = emptyMap()
        _areas.value = emptyList()
        _floors.value = emptyList()
        _entityRegistry.value = emptyList()
        _deviceRegistry.value = emptyList()
        _activeCameraPopup.value = null
        _screensaverVisible.value = false
    }

    /** Arms presence/telemetry the way the official app does: an immediate report now, zone geofences
     *  for instant arrival/departure, and a periodic WorkManager job for the background battery/location
     *  refresh — no persistent foreground service. The service is started only while the user opts into
     *  High Accuracy continuous tracking. */
    fun startLocationReporting(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        setBatteryMonitoring(true)
        // Periodic Doze-friendly battery/location + geofence refresh, plus an immediate one-shot run.
        // The worker reads serverUrl/token straight from prefs and also (re)registers the mobile_app
        // integration + syncs geofences, so the device registers right after a fresh login regardless
        // of whether the websocket client is ready yet. Using this single path (instead of also calling
        // reportDeviceTelemetry here) avoids two concurrent first-time registrations becoming duplicates.
        LocationWork.schedule(ctx)
        LocationWork.syncNow(ctx)
        // Official-app-style passive background location: keeps the fused provider warm so
        // geofence transitions fire promptly, and reports the throttled background fixes to HA.
        BackgroundLocationReceiver.register(ctx)
        observeHighAccuracyService(ctx)
    }

    /** Starts/stops the foreground service in lock-step with the High Accuracy setting: it exists only
     *  for continuous GPS, so normal mode keeps the process free to be Dozed by the OS. */
    private fun observeHighAccuracyService(context: Context) {
        if (highAccuracyJob?.isActive == true) return
        highAccuracyJob = viewModelScope.launch {
            prefs.highAccuracyLocation.collect { highAccuracy ->
                if (highAccuracy) LocationForegroundService.start(context)
                else LocationForegroundService.stop(context)
            }
        }
    }

    /** While the app is in the foreground, mirror the official app's live updates: watch
     *  ACTION_BATTERY_CHANGED and push telemetry whenever the battery level or charging state actually
     *  changes. Gated on real changes so we don't spam on every noisy micro-broadcast (temp/voltage).
     *  In the background, charging is handled by the manifest [PowerBroadcastReceiver] and level by the
     *  periodic worker, so this runs only while visible. */
    private fun setBatteryMonitoring(enabled: Boolean) {
        val ctx = appContext ?: return
        if (enabled) {
            if (batteryReceiver != null) return
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: android.content.Intent?) {
                    intent ?: return
                    val level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1)
                    val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
                    val status = intent.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
                    val charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == android.os.BatteryManager.BATTERY_STATUS_FULL
                    if (pct != lastReportedBatteryPct || charging != lastReportedCharging) {
                        lastReportedBatteryPct = pct
                        lastReportedCharging = charging
                        appContext?.let { reportDeviceTelemetry(it) }
                    }
                }
            }
            val _ = runCatching {
                androidx.core.content.ContextCompat.registerReceiver(
                    ctx, receiver,
                    android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED),
                    androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
                )
            }
            batteryReceiver = receiver
        } else {
            batteryReceiver?.let { val _ = runCatching { ctx.unregisterReceiver(it) } }
            batteryReceiver = null
        }
    }

    override fun onCleared() {
        PushDiagnostics.removeListener(pushDiagnosticsListener)
        internalUrlRetryJob?.cancel()
        homeAssistantRestartMonitorJob?.cancel()
        stopSync()
        client?.dispose()
        client = null
        networkMonitor?.close()
        setBatteryMonitoring(false)
    }

    fun saveMobileDeviceName(context: Context, name: String?) {
        viewModelScope.launch {
            prefs.saveMobileDeviceName(name)
            reportDeviceTelemetry(context)
        }
    }

    fun addStackToArea(areaId: String, title: String?, icon: String? = null) {
        if (_aestheticsOnlyEditing.value) return
        takeSnapshot()
        bumpWidgetUi()
        val currentMapping = _areaWidgetsMapping.value.toMutableMap()
        val currentList = currentMapping[areaId]?.toMutableList() ?: mutableListOf()
        currentList.add(
            HKIButtonStack(
                id = UUID.randomUUID().toString(),
                title = title,
                icon = icon,
                columns = 3,
                isSquare = true
            )
        )
        currentMapping[areaId] = currentList
        _areaWidgetsMapping.value = currentMapping
        viewModelScope.launch { prefs.saveAreaWidgets(currentMapping) }
    }

    fun addVacuumStackToArea(areaId: String, title: String? = "Vacuum", icon: String? = "CleaningServices") {
        if (_aestheticsOnlyEditing.value) return
        takeSnapshot()
        bumpWidgetUi()
        val currentMapping = _areaWidgetsMapping.value.toMutableMap()
        val currentList = currentMapping[areaId]?.toMutableList() ?: mutableListOf()
        currentList.add(
            HKIButtonStack(
                id = UUID.randomUUID().toString(),
                title = title,
                icon = icon,
                entityIds = emptyList(),
                columns = 2,
                isSquare = true,
                stackType = "vacuum"
            )
        )
        currentMapping[areaId] = currentList
        _areaWidgetsMapping.value = currentMapping
        viewModelScope.launch { prefs.saveAreaWidgets(currentMapping) }
    }

    fun addCameraStackToArea(areaId: String, title: String? = "Cameras", icon: String? = "CameraAlt") {
        if (_aestheticsOnlyEditing.value) return
        takeSnapshot()
        bumpWidgetUi()
        val currentMapping = _areaWidgetsMapping.value.toMutableMap()
        val currentList = currentMapping[areaId]?.toMutableList() ?: mutableListOf()
        currentList.add(
            HKIButtonStack(
                id = UUID.randomUUID().toString(),
                title = title,
                icon = icon,
                entityIds = emptyList(),
                columns = 2,
                isSquare = false,
                stackType = "camera"
            )
        )
        currentMapping[areaId] = currentList
        _areaWidgetsMapping.value = currentMapping
        viewModelScope.launch { prefs.saveAreaWidgets(currentMapping) }
    }

    fun addWeatherStackToArea(areaId: String, title: String? = "Weather", icon: String? = null) {
        if (_aestheticsOnlyEditing.value) return
        takeSnapshot()
        bumpWidgetUi()
        val currentMapping = _areaWidgetsMapping.value.toMutableMap()
        val currentList = currentMapping[areaId]?.toMutableList() ?: mutableListOf()
        currentList.add(
            HKIButtonStack(
                id = UUID.randomUUID().toString(),
                title = title,
                icon = icon,
                entityIds = emptyList(),
                columns = 1,
                isSquare = false,
                showBadge = false,
                cornerRadius = 24,
                stackType = "weather"
            )
        )
        currentMapping[areaId] = currentList
        _areaWidgetsMapping.value = currentMapping
        viewModelScope.launch { prefs.saveAreaWidgets(currentMapping) }
    }

    fun addSwipingStackToArea(areaId: String) {
        if (_aestheticsOnlyEditing.value) return
        takeSnapshot()
        bumpWidgetUi()
        val currentMapping = _areaWidgetsMapping.value.toMutableMap()
        val currentList = currentMapping[areaId]?.toMutableList() ?: mutableListOf()
        currentList.add(HKISwipingStack(id = UUID.randomUUID().toString()))
        currentMapping[areaId] = currentList
        _areaWidgetsMapping.value = currentMapping
        viewModelScope.launch { prefs.saveAreaWidgets(currentMapping) }
    }

    fun addEmptyStackToArea(areaId: String) {
        if (_aestheticsOnlyEditing.value) return
        takeSnapshot()
        bumpWidgetUi()
        val currentMapping = _areaWidgetsMapping.value.toMutableMap()
        val currentList = currentMapping[areaId]?.toMutableList() ?: mutableListOf()
        currentList.add(HKIEmptyStack(id = UUID.randomUUID().toString()))
        currentMapping[areaId] = currentList
        _areaWidgetsMapping.value = currentMapping
        viewModelScope.launch { prefs.saveAreaWidgets(currentMapping) }
    }

    fun addSingleEntityWidgetToArea(
        areaId: String,
        type: String,
        entityId: String,
        config: HKIButtonConfig = HKIButtonConfig()
    ) {
        if (_aestheticsOnlyEditing.value) return
        takeSnapshot()
        bumpWidgetUi()
        val currentMapping = _areaWidgetsMapping.value.toMutableMap()
        val currentList = currentMapping[areaId]?.toMutableList() ?: mutableListOf()
        currentList.add(
            HKISingleEntityWidget(
                id = UUID.randomUUID().toString(),
                entityId = entityId,
                kind = type,
                // New tile/entity/button widgets default to a half-width square; cameras keep their
                // full-width 16:9 so the picture isn't cropped into a tiny square.
                width = if (type == "camera") "full" else "half",
                isSquare = type != "camera",
                config = config
            )
        )
        currentMapping[areaId] = currentList
        _areaWidgetsMapping.value = currentMapping
        viewModelScope.launch { prefs.saveAreaWidgets(currentMapping) }
    }

    /** Calls an arbitrary service with a free-form JSON payload (custom actions). */
    fun callServiceRaw(domain: String, service: String, payload: JsonObject) {
        val currentClient = client ?: return
        viewModelScope.launch {
            try {
                currentClient.callServiceRaw(domain, service, payload)
                refreshAfterServiceCall()
            } catch (e: Exception) {
                addLog("Service call failed: ${e.message}")
            }
        }
    }

    /** Domain-based default behavior for a plain tap (used when an action resolves to "default"). */
    private fun defaultActionType(entityId: String, trigger: String, cameraStack: Boolean = false): String {
        return if (trigger != "tap" || cameraStack) "more_info" else dashboardDefaultTap(entityId)
    }

    /** Runs a structured [HKIAction] against [ownerEntityId]. Side-effecting types (toggle,
     *  call_service) execute inline and return [ActionOutcome.Handled]; UI-routing types return an
     *  outcome the caller resolves (open more-info, navigate, open URL). */
    fun executeAction(action: HKIAction, ownerEntityId: String, trigger: String = "tap"): ActionOutcome {
        val type = action.type.takeUnless { it == "default" } ?: defaultActionType(ownerEntityId, trigger)
        return when (type) {
            "none" -> ActionOutcome.None
            // An action button or spacer has no entity of its own, so a toggle or more-info that
            // falls back to the owner has nothing to act on; only an explicit target counts.
            "toggle" -> {
                val target = action.targetEntityId ?: ownerEntityId.takeUnless(::isSyntheticItemId)
                when {
                    target == null -> ActionOutcome.None
                    // Nothing to toggle (a lock, a number, a select…): open its dialog instead of
                    // calling a service that does not exist.
                    entityToggleService(target) == null -> ActionOutcome.OpenMoreInfo(target)
                    else -> { toggleEntity(target); ActionOutcome.Handled }
                }
            }
            "more_info" -> {
                val target = action.moreInfoEntityId ?: action.targetEntityId
                    ?: ownerEntityId.takeUnless(::isSyntheticItemId)
                if (target == null) ActionOutcome.None else ActionOutcome.OpenMoreInfo(target)
            }
            "navigate" -> action.navigationTarget?.let { ActionOutcome.Navigate(it) } ?: ActionOutcome.None
            "url" -> action.url?.takeIf { it.isNotBlank() }?.let { ActionOutcome.OpenUrl(it) } ?: ActionOutcome.None
            // The popup host lives at the app root, so opening one needs no per-surface plumbing.
            "custom_popup" -> {
                val popupId = action.popupId?.takeIf { id -> customPopups.value.any { it.id == id } }
                if (popupId == null) ActionOutcome.None else { openCustomPopup(popupId); ActionOutcome.Handled }
            }
            "call_service" -> {
                val service = action.service?.takeIf { it.contains(".") }
                if (service == null) { ActionOutcome.None }
                else {
                    val domain = service.substringBefore(".")
                    val name = service.substringAfter(".")
                    val payload = buildHKIActionServicePayload(action, ownerEntityId)
                    callServiceRaw(domain, name, payload)
                    ActionOutcome.Handled
                }
            }
            else -> ActionOutcome.None
        }
    }

    /** Resolves the effective action for a button/badge trigger, preferring the structured
     *  override, then the legacy string, then the domain default. */
    fun resolveButtonAction(config: HKIButtonConfig?, entityId: String, trigger: String, cameraStack: Boolean = false): HKIAction {
        val ex = when (trigger) {
            "double" -> config?.doubleTapActionEx
            "hold" -> config?.holdActionEx
            else -> config?.tapActionEx
        }
        if (ex != null) return ex
        // An action button only does what it was explicitly given; there is no entity to fall back
        // on, so the domain-based default (toggle / more-info) would be a no-op anyway.
        if (isSyntheticItemId(entityId)) return HKIAction(type = "none")
        val legacy = when (trigger) {
            "double" -> config?.doubleTapAction
            "hold" -> config?.holdAction
            else -> config?.tapAction
        } ?: defaultActionType(entityId, trigger, cameraStack)
        // Vacuums have no meaningful toggle; their tap opens the rich dialog. The stored default is
        // "toggle" (shared by all button configs), so treat that as open-dialog. A user who really
        // wants a different action sets a structured override (handled above via [ex]).
        if (legacy == "toggle" && entityId.substringBefore(".") == "vacuum") {
            return HKIAction(type = "more_info")
        }
        return HKIAction(type = legacy)
    }

    fun performButtonAction(areaId: String, stackId: String, entityId: String, trigger: String): ActionOutcome {
        val stack = _areaWidgetsMapping.value[areaId]?.filterIsInstance<HKIButtonStack>()?.firstOrNull { it.id == stackId }
        val config = stack?.buttonConfigs?.get(entityId)
        val action = resolveButtonAction(config, entityId, trigger, cameraStack = stack?.stackType == "camera")
        return executeAction(action, entityId, trigger)
    }

    fun addManualFloor(name: String): HAFloor? {
        if (_dashboardMode.value == "auto") return null
        takeSnapshot()
        val floor = HAFloor(floor_id = "manual_floor_${UUID.randomUUID()}", name = name)
        val updated = _floors.value + floor
        _floors.value = updated
        viewModelScope.launch { prefs.saveFloors(updated) }
        return floor
    }

    fun updateFloor(floor: HAFloor) {
        takeSnapshot()
        val updated = if (_floors.value.any { it.floor_id == floor.floor_id }) {
            _floors.value.map { if (it.floor_id == floor.floor_id) floor else it }
        } else {
            _floors.value + floor
        }
        _floors.value = updated
        viewModelScope.launch { prefs.saveFloors(updated) }
    }

    fun moveFloor(floorId: String, offset: Int) {
        if (offset == 0) return
        val current = _floors.value
        val from = current.indexOfFirst { it.floor_id == floorId }
        if (from < 0) return
        val to = (from + offset).coerceIn(0, current.lastIndex)
        if (from == to) return
        takeSnapshot()
        val updated = current.toMutableList().apply { add(to, removeAt(from)) }
        _floors.value = updated
        viewModelScope.launch { prefs.saveFloors(updated) }
    }

    fun deleteFloor(floorId: String) {
        if (_dashboardMode.value == "auto") return
        takeSnapshot()
        val updatedFloors = _floors.value.filterNot { it.floor_id == floorId }
        val updatedConfigs = _areaConfigsMapping.value.mapValues { (_, config) ->
            if (config.floorId == floorId) config.copy(floorId = null) else config
        }
        _floors.value = updatedFloors
        _areaConfigsMapping.value = updatedConfigs
        viewModelScope.launch {
            prefs.saveFloors(updatedFloors)
            prefs.saveAreaConfigs(updatedConfigs)
        }
    }

    fun addManualArea(name: String, floorId: String? = null) {
        if (_dashboardMode.value == "auto") return
        if (_aestheticsOnlyEditing.value) return
        takeSnapshot()
        val area = HAArea(area_id = "manual_area_${UUID.randomUUID()}", name = name, floor_id = floorId)
        val updated = _areas.value + area
        _areas.value = updated
        viewModelScope.launch {
            prefs.saveAreas(updated)
            prefs.saveAreaOrder(updated.map { it.area_id })
        }
    }

    fun createDashboard(name: String, auto: Boolean) {
        viewModelScope.launch {
            if (prefs.createDashboard(name, auto) == null) return@launch
            _dashboardMode.value = if (auto) "auto" else "manual"
            _areaWidgetsMapping.value = emptyMap()
            _areaConfigsMapping.value = emptyMap()
            _pageConfigsMapping.value = if (auto) emptyMap() else emptyManualPageConfigs()
            if (!auto) {
                _areas.value = emptyList()
                _floors.value = emptyList()
                prefs.savePageConfigs(_pageConfigsMapping.value)
            } else {
                refreshEntities(isSilent = true)
            }
        }
    }

    fun switchDashboard(id: String) {
        viewModelScope.launch {
            if (prefs.switchDashboard(id)) {
                _areas.value = prefs.savedAreas.first()
                _floors.value = prefs.savedFloors.first()
                _areaWidgetsMapping.value = prefs.areaWidgets.first()
                _areaConfigsMapping.value = prefs.areaConfigs.first()
                _pageConfigsMapping.value = prefs.pageConfigs.first()
                _dashboardMode.value = prefs.dashboardMode.first()
                if (_dashboardMode.value == "auto") refreshEntities(isSilent = true)
            }
        }
    }

    fun copyDashboard(id: String, name: String) { viewModelScope.launch { prefs.copyDashboard(id, name) } }

    /** Activates a newly selected family dashboard even when ordinary dashboard switching is
     * disabled. This is the controlled subscription entry point, not a general switch bypass. */
    fun useFamilyDashboard(id: String) {
        viewModelScope.launch {
            // Only first-run onboarding removes its placeholder dashboard when switching is denied.
            // Existing user-created dashboards are retained here so a later permission change can
            // reveal them again without data loss.
            prefs.useSharedDashboardAsInitial(id, discardOtherDashboards = false)
            _areas.value = prefs.savedAreas.first()
            _floors.value = prefs.savedFloors.first()
            _areaWidgetsMapping.value = prefs.areaWidgets.first()
            _areaConfigsMapping.value = prefs.areaConfigs.first()
            _pageConfigsMapping.value = prefs.pageConfigs.first()
            _dashboardMode.value = prefs.dashboardMode.first()
        }
    }

    private var sharedSyncJob: Job? = null
    /** Pull-and-merge any updates to shared dashboards this user imported, keeping their own aesthetic
     * changes. Runs on foreground return; reloads the live view if the active dashboard was updated. */
    fun syncSharedDashboards() {
        val ctx = appContext ?: return
        if (sharedSyncJob?.isActive == true) return
        sharedSyncJob = viewModelScope.launch(Dispatchers.IO) {
            val _ = runCatching { HaParentalControls.refreshForCurrentUser(ctx, prefs) }
            val _ = runCatching { HaParentalControls.refreshRoomFollowRoster(ctx, prefs) }
            // Tell the component which HKI version this device runs, so an admin can see who is
            // behind. Deliberately here rather than on the mobile_app telemetry path: that one is
            // gated on location or notifications being enabled, and this must cover every device.
            val _ = runCatching { HaFamilyDevices.report(ctx, prefs) }
            // Owner side: push this user's local edits to any dashboards they've shared, so recipients
            // pick them up. Runs first so a recipient's pull below sees the freshest content.
            val _ = runCatching { HaDashboardSharing.pushOwnedUpdates(ctx, prefs) }
            val result = runCatching { HaDashboardSharing.syncUpdates(ctx, prefs) }.getOrNull() ?: return@launch
            if (result.accessLost) {
                // Never silently replace a centrally-managed dashboard. The host shows the chooser
                // again with Auto/Empty/Restore enabled strictly according to the cached policy.
                // The prune transaction persisted this state atomically with removing the dashboard.
            } else if (result.activeChanged) {
                _areas.value = prefs.savedAreas.first()
                _floors.value = prefs.savedFloors.first()
                _areaWidgetsMapping.value = prefs.areaWidgets.first()
                _areaConfigsMapping.value = prefs.areaConfigs.first()
                _pageConfigsMapping.value = prefs.pageConfigs.first()
                if (_dashboardMode.value == "auto") refreshEntities(isSilent = true)
            }
        }
    }
    fun renameDashboard(id: String, name: String) { viewModelScope.launch { prefs.renameDashboard(id, name) } }
    fun deleteDashboard(id: String) { viewModelScope.launch { prefs.deleteDashboard(id) } }
    fun setDefaultDashboard(id: String) { viewModelScope.launch { prefs.setDefaultDashboard(id) } }

    fun reimportRooms(fromScratch: Boolean) {
        if (_aestheticsOnlyEditing.value || !allowReimport.value) return
        viewModelScope.launch {
            val currentClient = client ?: return@launch
            try {
                val (importedAreas, importedFloors, entityRegistry, deviceRegistry) = coroutineScope {
                    val areas = async { withTimeout(10.seconds) { currentClient.getAreas() } }
                    val floors = async { withTimeout(10.seconds) { currentClient.getFloors() } }
                    val registry = async { withTimeout(10.seconds) { currentClient.getEntityRegistry() } }
                    val devices = async { withTimeout(10.seconds) { currentClient.getDeviceRegistry() } }
                    DashboardRegistrySnapshot(areas.await(), floors.await(), registry.await(), devices.await())
                }
                if (!isCompleteDashboardRegistrySnapshot(_entities.value, importedAreas, importedFloors, entityRegistry, deviceRegistry)) {
                    // Abort before the from-scratch clear below: replacing existing rooms with a
                    // degraded snapshot would destroy them for no gain.
                    addLog("Room re-import skipped: Home Assistant returned an incomplete snapshot; try again.")
                    return@launch
                }
                val savedFloorsById = if (fromScratch) emptyMap() else _floors.value.associateBy { it.floor_id }
                val floorsWithLocalLayout = importedFloors.map { imported ->
                    savedFloorsById[imported.floor_id]?.let { saved ->
                        imported.copy(
                            columns = saved.columns,
                            isSquare = saved.isSquare,
                            cornerRadius = saved.cornerRadius,
                            compactTiles = saved.compactTiles,
                            width = saved.width
                        )
                    } ?: imported.withDefaultRoomLayout()
                }
                if (fromScratch) {
                    _areas.value = emptyList()
                    _floors.value = emptyList()
                    _areaWidgetsMapping.value = emptyMap()
                    _areaConfigsMapping.value = emptyMap()
                    prefs.clearDashboardConfig(keepMode = true)
                } else {
                    protectExistingRoomsOnNextImport = true
                }
                _entityRegistry.value = entityRegistry
                prefetchAdaptiveLightingOptions(entityRegistry)
                prefetchWeatherRoleEntities(currentClient, entityRegistry)
                _deviceRegistry.value = deviceRegistry
                _areas.value = importedAreas
                _floors.value = floorsWithLocalLayout
                // Deliberately update only room/floor state. Page configs for climate, security,
                // energy, and battery are not touched by a Rooms re-import.
                autoPopulateDashboard(importedAreas, floorsWithLocalLayout, _entities.value, entityRegistry, deviceRegistry)
                addLog("Re-imported ${importedAreas.size} rooms from Home Assistant")
            } catch (e: Exception) {
                protectExistingRoomsOnNextImport = false
                addLog("Room re-import failed: ${e.message}")
            }
        }
    }

    fun clearRoomImports() {
        if (_aestheticsOnlyEditing.value || !allowReimport.value) return
        _areas.value = emptyList()
        _floors.value = emptyList()
        _areaWidgetsMapping.value = emptyMap()
        _areaConfigsMapping.value = emptyMap()
        viewModelScope.launch {
            prefs.saveAreas(emptyList())
            prefs.saveFloors(emptyList())
            prefs.saveAreaWidgets(emptyMap())
            prefs.saveAreaConfigs(emptyMap())
            prefs.saveAreaOrder(emptyList())
        }
    }

    fun reimportClimate(fromScratch: Boolean) {
        if (_aestheticsOnlyEditing.value || !allowReimport.value) return
        val current = _pageConfigsMapping.value["climate"] ?: HKIPageConfig()
        val old = if (fromScratch) current.climateConfig.userSetup()
            else current.climateConfig ?: HKIClimateConfig()
        updatePageConfig("climate", current.copy(climateConfig = importedClimateConfig(old)))
    }

    /** [old] plus everything Climate discovers right now, as an explicit (manualOnly) list. */
    private fun importedClimateConfig(old: HKIClimateConfig): HKIClimateConfig {
        val all = _entities.value
        val registryById = _entityRegistry.value.associateBy { it.entity_id }
        val sensorClasses = mapOf(
            "temperature" to setOf("temperature"), "humidity" to setOf("humidity"),
            "pressure" to setOf("pressure", "atmospheric_pressure"), "co2" to setOf("carbon_dioxide", "co2"),
            "air" to setOf("aqi", "pm1", "pm10", "pm25", "volatile_organic_compounds")
        )
        // Earlier imports put outdoor sensors under Temperature/Humidity/Pressure and F1 race weather
        // anywhere; a re-import takes them out again (outdoor ones move to Outside below).
        val byId = all.associateBy { it.entity_id }
        fun misplaced(id: String): Boolean {
            val e = byId[id] ?: return false
            return e.isRaceWeatherSensor(registryById[id]) ||
                (e.deviceClass in OUTSIDE_CLIMATE_CLASSES && e.isOutsideClimateSensor()) ||
                (e.deviceClass == "aqi" && e.aqiScale().let { it != null && it != preferredAqiScale() })
        }
        val outside = outsideClimateImport(all, registryById)
        return old.copy(
            manualOnly = true,
            extraClimateIds = (old.extraClimateIds + all.filter { it.entity_id.startsWith("climate.") }.map { it.entity_id }).distinct(),
            extraHumidifierIds = (old.extraHumidifierIds + all.filter { it.entity_id.startsWith("humidifier.") }.map { it.entity_id }).distinct(),
            extraFanIds = (old.extraFanIds + all.filter { it.entity_id.startsWith("fan.") }.map { it.entity_id }).distinct(),
            extraSensorIds = sensorClasses.mapValues { (key, classes) ->
                (old.extraSensorIds[key].orEmpty().filterNot(::misplaced) + all.filter {
                    it.deviceClass in classes && it.isAutoClimateSensorFor(key, registryById[it.entity_id])
                }.map { it.entity_id }).distinct()
            },
            outsideTemperatureIds = (old.outsideTemperatureIds + outside.temperature).distinct(),
            outsideHumidityIds = (old.outsideHumidityIds + outside.humidity).distinct(),
            outsidePressureIds = (old.outsidePressureIds + outside.pressure).distinct()
        )
    }

    private data class OutsideClimateImport(
        val temperature: List<String>,
        val humidity: List<String>,
        val pressure: List<String>
    )

    /** Outdoor sensors found by name, split into the Outside group's three lists. */
    private fun outsideClimateImport(
        all: List<HAEntity>,
        registryById: Map<String, HAEntityRegistryEntry>
    ): OutsideClimateImport {
        val outside = all.filter { it.isAutoClimateSensorFor("outside", registryById[it.entity_id]) }
        return OutsideClimateImport(
            temperature = outside.filter { it.deviceClass == "temperature" }.map { it.entity_id },
            humidity = outside.filter { it.deviceClass == "humidity" }.map { it.entity_id },
            pressure = outside.filter { it.deviceClass == "pressure" || it.deviceClass == "atmospheric_pressure" }.map { it.entity_id }
        )
    }

    fun clearClimateImports() {
        if (_aestheticsOnlyEditing.value || !allowReimport.value) return
        val current = _pageConfigsMapping.value["climate"] ?: HKIPageConfig()
        updatePageConfig("climate", current.copy(climateConfig = current.climateConfig.userSetup().copy(manualOnly = true)))
    }

    fun reimportSecurity(fromScratch: Boolean) {
        if (_aestheticsOnlyEditing.value || !allowReimport.value) return
        val current = _pageConfigsMapping.value["security"] ?: HKIPageConfig()
        val old = if (fromScratch) HKISecurityConfig() else current.securityConfig ?: HKISecurityConfig()
        updatePageConfig("security", current.copy(securityConfig = importedSecurityConfig(old)))
    }

    /** [old] plus everything Security discovers right now, as an explicit (manualOnly) list. */
    private fun importedSecurityConfig(old: HKISecurityConfig): HKISecurityConfig {
        val keys = AUTO_SECURITY_GROUP_KEYS
        val imported = keys.associateWith { key -> _entities.value.filter { it.isAutoSecurityEntityFor(key) }.map { it.entity_id } }
        // Appliance doors, open-window detection and child locks used to be imported as Doors,
        // Windows and Locks. A re-import moves them to their own groups instead of leaving a copy
        // behind, since nobody picked a dishwasher door as a front door on purpose.
        val movedOut = mapOf(
            "doors" to "appliance_doors", "openings" to "appliance_doors",
            "windows" to "window_detection", "locks" to "child_locks"
        )
        return old.copy(
            manualOnly = true,
            // Covers from the old catch-all Covers group move to the group of their type.
            extraEntityIds = keys.associateWith { key ->
                val moved = movedOut[key]?.let { imported[it].orEmpty().toSet() }.orEmpty()
                val legacyCovers = old.extraEntityIds["covers"].orEmpty()
                    .filter { id -> _entities.value.firstOrNull { it.entity_id == id }?.coverSecurityType() == key }
                (old.extraEntityIds[key].orEmpty().filterNot { it in moved } + legacyCovers + imported[key].orEmpty()).distinct()
            }
        )
    }

    fun clearSecurityImports() {
        if (_aestheticsOnlyEditing.value || !allowReimport.value) return
        val current = _pageConfigsMapping.value["security"] ?: HKIPageConfig()
        updatePageConfig("security", current.copy(securityConfig = HKISecurityConfig(manualOnly = true)))
    }

    fun reimportEnergy(fromScratch: Boolean) {
        if (_aestheticsOnlyEditing.value || !allowReimport.value) return
        val current = _pageConfigsMapping.value["energy"] ?: HKIPageConfig()
        val retained = if (fromScratch) HKIEnergyConfig() else (current.energyConfig ?: HKIEnergyConfig()).copy(manualOnly = false)
        updatePageConfig("energy", current.copy(energyConfig = retained))
        importHomeAssistantEnergyPreferences(force = true)
    }

    fun clearEnergyImports() {
        if (_aestheticsOnlyEditing.value || !allowReimport.value) return
        val current = _pageConfigsMapping.value["energy"] ?: HKIPageConfig()
        updatePageConfig("energy", current.copy(energyConfig = HKIEnergyConfig(manualOnly = true)))
    }

    fun reimportBattery(fromScratch: Boolean) {
        if (_aestheticsOnlyEditing.value || !allowReimport.value) return
        val current = _pageConfigsMapping.value["battery"] ?: HKIPageConfig()
        val old = if (fromScratch) HKIBatteryConfig() else current.batteryConfig ?: HKIBatteryConfig()
        val imported = _entities.value.filter { it.isBatteryPercentageSensor() }.map { it.entity_id }
        updatePageConfig(
            "battery",
            current.copy(batteryConfig = old.copy(manualOnly = true, extraEntityIds = imported.distinct()))
        )
    }

    fun clearBatteryImports() {
        if (_aestheticsOnlyEditing.value || !allowReimport.value) return
        val current = _pageConfigsMapping.value["battery"] ?: HKIPageConfig()
        updatePageConfig("battery", current.copy(batteryConfig = HKIBatteryConfig(manualOnly = true)))
    }

    private fun emptyManualPageConfigs(): Map<String, HKIPageConfig> = mapOf(
        "climate" to HKIPageConfig(climateConfig = HKIClimateConfig(manualOnly = true)),
        "security" to HKIPageConfig(securityConfig = HKISecurityConfig(manualOnly = true)),
        "battery" to HKIPageConfig(batteryConfig = HKIBatteryConfig(manualOnly = true)),
        "energy" to HKIPageConfig(energyConfig = HKIEnergyConfig(manualOnly = true))
    )

    private suspend fun freezeAutoGeneratedEntityViews(allEntities: List<HAEntity>) {
        val registryById = _entityRegistry.value.associateBy { it.entity_id }
        val frozenOutside = outsideClimateImport(allEntities, registryById)
        val climateGroups = listOf(
            "temperature" to setOf("temperature"),
            "humidity" to setOf("humidity"),
            "pressure" to setOf("pressure", "atmospheric_pressure"),
            "co2" to setOf("carbon_dioxide", "co2"),
            "air" to setOf("aqi", "pm1", "pm10", "pm25", "volatile_organic_compounds")
        )
        val climate = HKIClimateConfig(
            manualOnly = true,
            extraClimateIds = allEntities.filter { it.entity_id.startsWith("climate.") }.map { it.entity_id },
            extraHumidifierIds = allEntities.filter { it.entity_id.startsWith("humidifier.") }.map { it.entity_id },
            extraFanIds = allEntities.filter { it.entity_id.startsWith("fan.") }.map { it.entity_id },
            extraSensorIds = climateGroups.associate { (key, classes) ->
                key to allEntities.filter {
                    it.deviceClass in classes && it.isAutoClimateSensorFor(key, registryById[it.entity_id])
                }.map { it.entity_id }
            },
            outsideTemperatureIds = frozenOutside.temperature,
            outsideHumidityIds = frozenOutside.humidity,
            outsidePressureIds = frozenOutside.pressure
        )
        val securityKeys = AUTO_SECURITY_GROUP_KEYS
        val security = HKISecurityConfig(
            manualOnly = true,
            extraEntityIds = securityKeys.associateWith { key -> allEntities.filter { it.isAutoSecurityEntityFor(key) }.map { it.entity_id } }
        )
        val batteryIds = allEntities.filter { it.isBatteryPercentageSensor() }.map { it.entity_id }
        val updated = _pageConfigsMapping.value.toMutableMap().apply {
            this["climate"] = (this["climate"] ?: HKIPageConfig()).copy(climateConfig = climate)
            this["security"] = (this["security"] ?: HKIPageConfig()).copy(securityConfig = security)
            this["battery"] = (this["battery"] ?: HKIPageConfig()).copy(
                batteryConfig = HKIBatteryConfig(manualOnly = true, extraEntityIds = batteryIds)
            )
        }
        _pageConfigsMapping.value = updated
        prefs.savePageConfigs(updated)
    }

    /** Appends any prebuilt widget (used by the energy card/stack widgets). */
    fun addWidgetToArea(areaId: String, widget: HKIRoomWidget) {
        if (_aestheticsOnlyEditing.value) return
        takeSnapshot()
        bumpWidgetUi()
        val currentMapping = _areaWidgetsMapping.value.toMutableMap()
        val currentList = currentMapping[areaId]?.toMutableList() ?: mutableListOf()
        currentList.add(widget)
        currentMapping[areaId] = currentList
        _areaWidgetsMapping.value = currentMapping
        viewModelScope.launch { prefs.saveAreaWidgets(currentMapping) }
    }

    private val _copiedItem = MutableStateFlow<HKICopiedItem?>(null)
    /** The dashboard item last taken with Copy. Kept while the app runs, so it can be pasted on any
     *  view or dashboard, as often as wanted. */
    val copiedItem: StateFlow<HKICopiedItem?> = _copiedItem

    fun copyItem(item: HKICopiedItem) {
        _copiedItem.value = item
    }

    fun pasteItemIntoArea(areaId: String) {
        _copiedItem.value?.asWidget()?.let { addWidgetToArea(areaId, it) }
    }

    /** Pastes into the stack or container with [stackId], also when it sits inside another one. */
    fun pasteItemIntoStack(stackId: String): HKIPasteResult {
        val item = _copiedItem.value
        if (item == null || _aestheticsOnlyEditing.value) return HKIPasteResult.NOT_SUPPORTED
        for ((areaId, widgets) in _areaWidgetsMapping.value) {
            for (topLevel in widgets) {
                val stack = topLevel.findWidget(stackId) ?: continue
                val (result, updated) = item.pastedInto(stack)
                if (updated != null) updateWidget(areaId, topLevel.replacingWidget(updated))
                return result
            }
        }
        return HKIPasteResult.NOT_SUPPORTED
    }

    fun addSubtitleToArea(areaId: String, text: String, icon: String? = null) {
        if (_aestheticsOnlyEditing.value) return
        takeSnapshot()
        bumpWidgetUi()
        val currentMapping = _areaWidgetsMapping.value.toMutableMap()
        val currentList = currentMapping[areaId]?.toMutableList() ?: mutableListOf()
        currentList.add(HKISubtitleWidget(id = UUID.randomUUID().toString(), text = text, icon = icon))
        currentMapping[areaId] = currentList
        _areaWidgetsMapping.value = currentMapping
        viewModelScope.launch { prefs.saveAreaWidgets(currentMapping) }
    }

    fun addWeatherToArea(areaId: String, entityId: String?, style: String, title: String? = null) {
        if (_aestheticsOnlyEditing.value) return
        takeSnapshot()
        bumpWidgetUi()
        val currentMapping = _areaWidgetsMapping.value.toMutableMap()
        val currentList = currentMapping[areaId]?.toMutableList() ?: mutableListOf()
        currentList.add(HKIWeatherWidget(id = UUID.randomUUID().toString(), entityId = entityId, style = style, title = title))
        currentMapping[areaId] = currentList
        _areaWidgetsMapping.value = currentMapping
        viewModelScope.launch { prefs.saveAreaWidgets(currentMapping) }
    }

    fun updateWidget(areaId: String, updatedWidget: HKIRoomWidget) {
        val existingWidget = _areaWidgetsMapping.value[areaId]?.firstOrNull { it.id == updatedWidget.id }
        if (_aestheticsOnlyEditing.value && existingWidget == null) return
        // Treat the stored widget as authoritative for entities, actions, visibility and behavior.
        // Only the proposed widget's visual fields are layered over it in aesthetics-only mode.
        val safeWidget = if (_aestheticsOnlyEditing.value) {
            mergeWidgetAesthetics(existingWidget!!, updatedWidget)
        } else updatedWidget
        takeSnapshot()
        bumpWidgetUi()
        ignoreWidgetPrefsUntil = SystemClock.elapsedRealtime() + 2500
        val currentMapping = _areaWidgetsMapping.value.toMutableMap()
        val currentList = currentMapping[areaId]?.toMutableList() ?: return
        val index = currentList.indexOfFirst { it.id == safeWidget.id }
        if (index != -1) {
            currentList[index] = safeWidget
            currentMapping[areaId] = currentList
            _areaWidgetsMapping.value = currentMapping
            viewModelScope.launch { prefs.saveAreaWidgets(currentMapping) }
        }
    }

    /** True when [updated] adds or removes buttons/children versus the stored widget of the same id
     * (membership compared as a set, so a pure reorder is not considered structural). An unknown id
     * counts as structural — it would be a new insertion. Used to gate aesthetics-only editing. */
    private fun isStructuralWidgetChange(areaId: String, updated: HKIRoomWidget): Boolean {
        val existing = _areaWidgetsMapping.value[areaId]?.firstOrNull { it.id == updated.id } ?: return true
        if (existing::class != updated::class) return true
        fun ids(widgets: List<HKIRoomWidget>) = widgets.mapTo(HashSet()) { it.id }
        return when (existing) {
            is HKIButtonStack -> existing.entityIds.toSet() != (updated as HKIButtonStack).entityIds.toSet()
            is HKIEmptyStack -> ids(existing.widgets) != ids((updated as HKIEmptyStack).widgets)
            is HKISwipingStack -> ids(existing.widgets) != ids((updated as HKISwipingStack).widgets)
            is HKISensorGraphStack -> existing.graphs.mapTo(HashSet()) { it.id } !=
                (updated as HKISensorGraphStack).graphs.mapTo(HashSet()) { it.id }
            else -> false
        }
    }

    fun deleteWidget(areaId: String, widgetId: String) {
        if (_aestheticsOnlyEditing.value) return
        takeSnapshot()
        bumpWidgetUi()
        ignoreWidgetPrefsUntil = SystemClock.elapsedRealtime() + 2500
        val currentMapping = _areaWidgetsMapping.value.toMutableMap()
        val currentList = currentMapping[areaId]?.toMutableList() ?: return
        currentList.removeAll { it.id == widgetId }
        currentMapping[areaId] = currentList
        _areaWidgetsMapping.value = currentMapping
        viewModelScope.launch { prefs.saveAreaWidgets(currentMapping) }
    }

    fun moveWidgetInArea(areaId: String, from: Int, to: Int) {
        takeSnapshot()
        bumpWidgetUi()
        ignoreWidgetPrefsUntil = SystemClock.elapsedRealtime() + 2500
        val currentMapping = _areaWidgetsMapping.value.toMutableMap()
        val currentList = currentMapping[areaId]?.toMutableList() ?: return
        if (from in currentList.indices && to in currentList.indices) {
            currentList.add(to, currentList.removeAt(from))
            currentMapping[areaId] = currentList
            _areaWidgetsMapping.value = currentMapping
            viewModelScope.launch { prefs.saveAreaWidgets(currentMapping) }
        }
    }

    fun updateAreaConfig(areaId: String, config: HKIAreaConfig) {
        val safeConfig = if (_aestheticsOnlyEditing.value) {
            mergeAreaConfigAesthetics(_areaConfigsMapping.value[areaId] ?: HKIAreaConfig(), config)
        } else config
        takeSnapshot()
        _uiRevision.value += 1
        ignoreConfigPrefsUntil = SystemClock.elapsedRealtime() + 2500
        val currentMapping = _areaConfigsMapping.value.toMutableMap()
        currentMapping[areaId] = safeConfig
        _areaConfigsMapping.value = currentMapping
        viewModelScope.launch { prefs.saveAreaConfigs(currentMapping) }
    }

    fun updatePageConfig(pageKey: String, config: HKIPageConfig) {
        val safeConfig = if (_aestheticsOnlyEditing.value) {
            mergePageConfigAesthetics(_pageConfigsMapping.value[pageKey] ?: HKIPageConfig(), config)
        } else config
        takeSnapshot()
        val updated = _pageConfigsMapping.value.toMutableMap()
        updated[pageKey] = safeConfig
        _pageConfigsMapping.value = updated
        viewModelScope.launch { prefs.savePageConfigs(updated) }
    }

    private fun bumpWidgetUi() {
        _uiRevision.value += 1
        ignoreWidgetPrefsUntil = SystemClock.elapsedRealtime() + 5000
    }

    private suspend fun autoPopulateDashboard(
        areas: List<HAArea>,
        floors: List<HAFloor>,
        entities: List<HAEntity>,
        registry: List<HAEntityRegistryEntry>,
        devices: List<HADeviceRegistryEntry>
    ) {
        // Room membership lives in Adaptive Lighting's options form. Wait for the connect-time
        // prefetch so the widget is present in the first completed auto import, not one refresh later.
        adaptiveLightingOptionsRefreshJob?.join()
        prefs.seedHeaderLeftAlarmEntitiesIfUnset(
            entities.filter { it.entity_id.startsWith("alarm_control_panel.") }.map { it.entity_id },
            showByDefault = true
        )
        val existingWidgets = _areaWidgetsMapping.value.toMutableMap()
        val existingConfigs = _areaConfigsMapping.value.toMutableMap()
        var changedWidgets = false
        var changedConfigs = false
        val areaByDevice = devices.associate { it.id to it.area_id }
        val registryAreaByEntity = registry.associate { entry ->
            entry.entity_id to (entry.area_id ?: entry.device_id?.let { areaByDevice[it] })
        }
        val areaByEntity = entities.associate { entity ->
            entity.entity_id to (
                registryAreaByEntity[entity.entity_id]
                    ?: entity.attributes?.get("area_id")?.jsonPrimitive?.contentOrNull
            )
        }
        val entitiesById = entities.associateBy(HAEntity::entity_id)
        val adaptiveProfileMembers = adaptiveLightingProfileMembers(
            registry = registry,
            entitiesById = entitiesById,
            optionsForms = _adaptiveLightingOptionsForms.value
        )
        val entitiesByArea = entities.groupBy { areaByEntity[it.entity_id] }
        val climateWindowEntityIds = climateOwnedWindowEntityIds(entities, registry)
        // Integration (platform) per entity, so aggregated auto badges never merge entities from
        // different integrations (e.g. all Tado together, all Tuya together, never mixed).
        val platformByEntityId = registry.associate { it.entity_id to it.platform }

        areas.forEach { area ->
            val rawAreaEntities = entitiesByArea[area.area_id]
                .orEmpty()
                .filter { it.entity_id.substringBefore(".") in AUTO_ROOM_IMPORT_DOMAINS }
            val espresenceSwitchExclusions = espresenceSwitchEntityIdsToExclude(
                entities = rawAreaEntities,
                registry = registry,
                devices = devices
            )
            val areaEntities = rawAreaEntities.filterNot { it.entity_id in espresenceSwitchExclusions }
            val discoveredRoomStatus = discoverRoomStatus(
                entities = areaEntities,
                excludedWindowEntityIds = climateWindowEntityIds
            )
            val cameraDeviceSiblingExclusions = cameraDeviceSiblingEntityIdsToExclude(
                areaEntityIds = areaEntities.map(HAEntity::entity_id),
                registry = registry
            )
            val roomCounterDeviceControlExclusions = roomCounterDeviceControlEntityIdsToExclude(
                areaEntityIds = areaEntities.map(HAEntity::entity_id),
                roomStatusEntityIds = discoveredRoomStatus.entityIds,
                registry = registry
            )
            val applianceSiblingExclusions = applianceDeviceSiblingControlEntityIdsToExclude(
                areaEntityIds = areaEntities.map(HAEntity::entity_id),
                registry = registry
            )
            val autoControlEntities = areaEntities.filterNot {
                it.entity_id in cameraDeviceSiblingExclusions ||
                    it.entity_id in roomCounterDeviceControlExclusions ||
                    it.entity_id in applianceSiblingExclusions ||
                    isChildLockEntity(it.entity_id, it.friendlyName)
            }
            val mediaPlayerIds = areaEntities
                .filter { it.entity_id.startsWith("media_player.") }
                .map(HAEntity::entity_id)
            if (protectExistingRoomsOnNextImport && (existingWidgets.containsKey(area.area_id) || existingConfigs.containsKey(area.area_id))) {
                // Refresh auto-owned summary and media bindings on older imported rooms while
                // preserving every source group the user customized explicitly.
                val current = existingConfigs[area.area_id]
                if (current != null) {
                    var enriched = current
                    if (!current.roomEntitiesCustomized) {
                        enriched = enriched.copy(
                            roomStatusEntityIds = discoveredRoomStatus.entityIds,
                            roomTemperatureEntityId = null,
                            roomHumidityEntityId = null,
                            roomTemperatureEntityIds = discoveredRoomStatus.temperatureEntityIds,
                            roomHumidityEntityIds = discoveredRoomStatus.humidityEntityIds
                        )
                    }
                    if (!current.mediaPlayersCustomized) {
                        enriched = enriched.copy(
                            mediaPlayerEntityId = null,
                            mediaPlayerEntityIds = mediaPlayerIds
                        )
                    }
                    if (enriched != current) {
                        existingConfigs[area.area_id] = enriched
                        changedConfigs = true
                    }
                }
                return@forEach
            }
            val entityIdsByDomain = autoControlEntities.groupBy(
                keySelector = { it.entity_id.substringBefore(".") },
                valueTransform = { it.entity_id }
            )
            val lockIds = entityIdsByDomain["lock"].orEmpty()
            val climateIds = entityIdsByDomain["climate"].orEmpty()
            val cameraIds = entityIdsByDomain["camera"].orEmpty()
            val blindIds = entityIdsByDomain["cover"].orEmpty()

            /**
             * Map cameras for Valetudo robots, so an imported vacuum badge opens straight into its
             * live map instead of requiring the camera to be bound by hand.
             *
             * Valetudo publishes the map as an MQTT-autodiscovered `camera` on the same device as
             * the vacuum, which is the reliable signal — matching on names alone would pick up any
             * camera that happens to live in the room. A robot that publishes no such camera simply
             * gets no binding, exactly as before.
             */
            fun valetudoMapsFor(vacuumIds: List<String>): Map<String, String> {
                val deviceOf = registry.associate { it.entity_id to it.device_id }
                val camerasByDevice = registry.asSequence()
                    .filter { it.entity_id.startsWith("camera.") && it.disabled_by == null }
                    .groupBy { it.device_id }
                return vacuumIds.mapNotNull { vacuumId ->
                    val deviceId = deviceOf[vacuumId] ?: return@mapNotNull null
                    val camera = camerasByDevice[deviceId]?.firstOrNull { entry ->
                        val text = "${entry.entity_id} ${entitiesById[entry.entity_id]?.friendlyName.orEmpty()}"
                        text.contains("map", ignoreCase = true)
                    } ?: return@mapNotNull null
                    vacuumId to camera.entity_id
                }.toMap()
            }

            fun autoBadge(domain: String, side: String, shape: String): HKIBadge? {
                val ids = entityIdsByDomain[domain].orEmpty()
                if (ids.isEmpty()) return null
                return HKIBadge(
                    id = "auto_${area.area_id}_$domain",
                    entityId = ids.first(),
                    entityIds = ids,
                    shape = shape,
                    side = side
                )
            }

            // Air purifiers are fans without a device_class; when every aggregated fan looks like a
            // purifier (by name or device model) the badge shows the air-purifier icon instead of the
            // generic fan icon. Mixed rooms keep the default fan icon.
            fun fanBadge(): HKIBadge? {
                val ids = entityIdsByDomain["fan"].orEmpty()
                if (ids.isEmpty()) return null
                val allPurifiers = ids.all { id ->
                    isLikelyAirPurifierFan(id, entitiesById[id]?.friendlyName, registry, devices)
                }
                return HKIBadge(
                    id = "auto_${area.area_id}_fan",
                    entityId = ids.first(),
                    entityIds = ids,
                    shape = "circle",
                    side = "right",
                    customIcon = if (allPurifiers) "air-purifier" else null
                )
            }

            // Climate badges are split per integration so, for example, a Tado thermostat and a Tuya
            // AC never merge into one aggregated pill. Entities are grouped by their registry platform
            // (unknown-platform entities form a single fallback group); known platforms sort first and
            // alphabetically so re-imports stay stable.
            fun climateBadges(): List<HKIBadge> {
                val ids = entityIdsByDomain["climate"].orEmpty()
                if (ids.isEmpty()) return emptyList()
                return ids.groupBy { platformByEntityId[it] }
                    .entries
                    .sortedWith(compareBy({ it.key == null }, { it.key ?: "" }))
                    .map { (platform, groupIds) ->
                        HKIBadge(
                            id = "auto_${area.area_id}_climate_${platform ?: "unknown"}",
                            entityId = groupIds.first(),
                            entityIds = groupIds,
                            shape = "pill",
                            side = "right"
                        )
                    }
            }

            val importedBadges = buildList {
                // Left lane: cameras, then vacuums beside them (a vacuum alone still sits on the left).
                autoBadge("camera", side = "left", shape = "circle")?.let(::add)
                autoBadge("vacuum", side = "left", shape = "circle")
                    ?.let { badge -> badge.copy(vacuumMapEntityIds = valetudoMapsFor(badge.entityIds)) }
                    ?.let(::add)

                // Right lane is ordered from left to right. Climate is deliberately appended last,
                // with lock (or cover when there is no lock) immediately before it when available.
                fanBadge()?.let(::add)
                autoBadge("humidifier", side = "right", shape = "circle")?.let(::add)
                autoBadge("cover", side = "right", shape = "circle")?.let(::add)
                autoBadge("lock", side = "right", shape = "circle")?.let(::add)
                addAll(climateBadges())
            }

            val current = existingConfigs[area.area_id] ?: HKIAreaConfig()
            val importedConfig = current.copy(
                floorId = area.floor_id,
                icon = current.icon ?: area.icon,
                wallpaper = current.wallpaper ?: area.picture,
                mediaPlayerEntityId = if (current.mediaPlayersCustomized) {
                    current.mediaPlayerEntityId
                } else {
                    null
                },
                mediaPlayerEntityIds = if (current.mediaPlayersCustomized) {
                    current.mediaPlayerEntityIds
                } else {
                    mediaPlayerIds
                },
                lockEntityId = lockIds.firstOrNull(),
                climateEntityId = climateIds.firstOrNull(),
                cameraEntityId = cameraIds.firstOrNull(),
                blindEntityId = blindIds.firstOrNull(),
                lockEntityIds = lockIds,
                climateEntityIds = climateIds,
                cameraEntityIds = cameraIds,
                blindEntityIds = blindIds,
                lockIcon = current.lockIcon ?: "Door",
                climateIcon = current.climateIcon ?: "thermostat",
                cameraIcon = current.cameraIcon ?: "CameraAlt",
                blindIcon = current.blindIcon ?: "Blinds",
                roomStatusEntityIds = if (current.roomEntitiesCustomized) {
                    current.roomStatusEntityIds
                } else {
                    discoveredRoomStatus.entityIds
                },
                roomTemperatureEntityId = if (current.roomEntitiesCustomized) {
                    current.roomTemperatureEntityId
                } else {
                    null
                },
                roomHumidityEntityId = if (current.roomEntitiesCustomized) {
                    current.roomHumidityEntityId
                } else {
                    null
                },
                roomTemperatureEntityIds = if (current.roomEntitiesCustomized) {
                    current.roomTemperatureEntityIds
                } else {
                    discoveredRoomStatus.temperatureEntityIds
                },
                roomHumidityEntityIds = if (current.roomEntitiesCustomized) {
                    current.roomHumidityEntityIds
                } else {
                    discoveredRoomStatus.humidityEntityIds
                },
                badgeBar = HKIBadgeBarConfig(
                    badges = importedBadges,
                    alignment = "split",
                    leftOverflow = false,
                    rightOverflow = true
                )
            )
            if (existingConfigs[area.area_id] != importedConfig) {
                existingConfigs[area.area_id] = importedConfig
                changedConfigs = true
            }

            val stackEntitiesByDomain = autoControlEntities
                .filter { it.entity_id.substringBefore(".") in AUTO_ROOM_STACK_DOMAINS }
                .groupBy { it.entity_id.substringBefore(".") }
            val roomAdaptiveProfileIds = adaptiveLightingProfileIdsForArea(
                areaId = area.area_id,
                profileMembers = adaptiveProfileMembers,
                areaByEntity = areaByEntity,
                entitiesById = entitiesById
            )
            val adaptiveStack = buildAutoAdaptiveLightingRoomStack(
                profileIds = roomAdaptiveProfileIds,
                existingWidgets = existingWidgets[area.area_id].orEmpty()
            )
            val entityStacks = orderedAutoRoomStackDomains(stackEntitiesByDomain.keys)
                .map { domain ->
                    val title = autoStackTitle(domain)
                    val grouped = stackEntitiesByDomain.getValue(domain)
                    val existingStack = existingWidgets[area.area_id]
                        ?.filterIsInstance<HKIButtonStack>()
                        ?.firstOrNull { it.title == title }
                    HKIButtonStack(
                        id = existingStack?.id ?: UUID.randomUUID().toString(),
                        title = title,
                        icon = existingStack?.icon ?: autoStackIcon(title),
                        entityIds = existingStack?.entityIds
                            ?.filter { id -> grouped.any { it.entity_id == id } }
                            ?: grouped.map { it.entity_id },
                        columns = existingStack?.columns ?: 3,
                        showBadge = existingStack?.showBadge ?: true,
                        isSquare = existingStack?.isSquare ?: true,
                        buttonStyle = existingStack?.buttonStyle.orEmpty(),
                        cornerRadius = existingStack?.cornerRadius ?: 28,
                        isHidden = existingStack?.isHidden ?: false,
                        defaultCollapsed = existingStack?.defaultCollapsed ?: false,
                        isCollapsed = existingStack?.isCollapsed,
                        buttonConfigs = existingStack?.buttonConfigs.orEmpty()
                    )
                }
            val stacks = listOfNotNull(adaptiveStack) + entityStacks
            if (existingWidgets[area.area_id] != stacks) {
                existingWidgets[area.area_id] = stacks
                changedWidgets = true
            }
        }

        if (_areas.value.map { it.area_id }.toSet() == areas.map { it.area_id }.toSet()) {
            sortAreas(_areas.value.map { it.area_id })
        }

        if (changedWidgets) {
            _areaWidgetsMapping.value = existingWidgets
            prefs.saveAreaWidgets(existingWidgets)
        }
        if (changedConfigs) {
            _areaConfigsMapping.value = existingConfigs
            prefs.saveAreaConfigs(existingConfigs)
        }
        // These preference updates must finish before finishAutoGeneration snapshots the active dashboard.
        // Detached saves allowed the empty onboarding configuration to win on process shutdown.
        prefs.saveAreas(areas)
        prefs.saveFloors(floors)
        prefs.saveAreaOrder(areas.map { it.area_id })
        protectExistingRoomsOnNextImport = false
    }

    private fun autoStackTitle(domain: String): String {
        return when (domain) {
            "light" -> "Lights"
            "switch" -> "Switches"
            "climate" -> "Climate"
            "cover" -> "Covers"
            "lock" -> "Locks"
            "camera" -> "Cameras"
            "sensor" -> "Sensors"
            "binary_sensor" -> "Binary Sensors"
            else -> domain.replace("_", " ").replaceFirstChar { it.uppercase() }
        }
    }

    private fun autoStackIcon(title: String): String {
        return when (title) {
            "Lights" -> "Lightbulb"
            "Switches" -> "Power"
            "Climate" -> "Thermometer"
            "Covers" -> "Window"
            "Locks" -> "Lock"
            "Cameras" -> "CameraAlt"
            "Sensors" -> "Air"
            "Binary Sensors" -> "Security"
            else -> "Lightbulb"
        }
    }

    fun moveArea(fromIndex: Int, toIndex: Int) {
        takeSnapshot()
        val currentList = _areas.value.toMutableList()
        if (fromIndex in currentList.indices && toIndex in currentList.indices) {
            currentList.add(toIndex, currentList.removeAt(fromIndex))
            _areas.value = currentList
            viewModelScope.launch { prefs.saveAreaOrder(currentList.map { it.area_id }) }
        }
    }

    fun toggleFloorCollapsed(floorId: String) {
        _collapsedFloorIds.value = if (floorId in _collapsedFloorIds.value) {
            _collapsedFloorIds.value - floorId
        } else {
            _collapsedFloorIds.value + floorId
        }
    }

    fun deleteArea(areaId: String) {
        if (_dashboardMode.value == "auto") return
        if (_aestheticsOnlyEditing.value) return
        takeSnapshot()
        val currentList = _areas.value.toMutableList()
        currentList.removeAll { it.area_id == areaId }
        _areas.value = currentList
        val currentMapping = _areaWidgetsMapping.value.toMutableMap().apply { remove(areaId) }
        _areaWidgetsMapping.value = currentMapping
        val configMapping = _areaConfigsMapping.value.toMutableMap().apply { remove(areaId) }
        _areaConfigsMapping.value = configMapping
        viewModelScope.launch {
            prefs.saveAreaOrder(currentList.map { it.area_id })
            prefs.saveAreas(currentList)
            prefs.saveAreaWidgets(currentMapping)
            prefs.saveAreaConfigs(configMapping)
        }
    }

    val greetingPeriod: GreetingPeriod
        get() = when (LocalTime.now().hour) {
            in 5..11 -> GreetingPeriod.MORNING
            in 12..17 -> GreetingPeriod.AFTERNOON
            in 18..21 -> GreetingPeriod.EVENING
            else -> GreetingPeriod.NIGHT
        }
}

enum class GreetingPeriod { MORNING, AFTERNOON, EVENING, NIGHT }
