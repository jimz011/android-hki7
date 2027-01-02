@file:Suppress(
    "PropertyName",
    "SpellCheckingInspection",
    "GrazieInspection",
    "unused"
)

package com.jimz011apps.hki7.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

/** Runtime state returned by Home Assistant's lightweight `/api/core/state` endpoint. */
enum class HACoreState {
    NOT_RUNNING,
    STARTING,
    RUNNING,
    STOPPING,
    FINAL_WRITE,
    STOPPED,
    UNKNOWN;

    companion object {
        fun fromApiValue(value: String?): HACoreState =
            entries.firstOrNull { it.name == value?.trim()?.uppercase() } ?: UNKNOWN
    }
}

/** A user-created bottom-navigation page backed by the same widget canvas as Home. */
@Serializable
data class HKICustomPage(
    val id: String,
    val name: String,
    val subtitle: String = "",
    val icon: String = "view-dashboard"
)

/** A user-built dialog opened by a `custom_popup` action. Like a custom page, its contents are
 * widgets stored under a reserved widget-area id ([customPopupWidgetAreaId]), so popups travel
 * through backups and family sharing with the rest of the dashboard. */
@Serializable
data class HKICustomPopup(
    val id: String,
    val name: String,
    val icon: String? = null,
    /** Optional entity whose state drives the dialog's status line and its history/activity view.
     *  Without one the dialog shows the popup name alone and hides the history button. */
    val statusEntityId: String? = null
)

/** Widget-area id holding [popupId]'s widgets, mirroring the `__custom_page_<id>__` convention. */
fun customPopupWidgetAreaId(popupId: String): String = "__popup_${popupId}__"

/** Domain of the synthetic entity ids used by empty (transparent) placeholder buttons. Real Home
 *  Assistant entity ids never use it, so a spacer can live in [HKIButtonStack.entityIds] and in
 *  [HKISingleEntityWidget.entityId] without colliding with an actual entity. */
const val SPACER_ENTITY_DOMAIN = "hki7_spacer"

/** True for the synthetic id of an empty button: it renders as blank space and has no state,
 *  actions, or settings. */
fun isSpacerEntityId(entityId: String): Boolean = entityId.startsWith("$SPACER_ENTITY_DOMAIN.")

/** A fresh empty-button id. Each spacer gets its own so several can sit in the same stack. */
fun newSpacerEntityId(): String = "$SPACER_ENTITY_DOMAIN.${java.util.UUID.randomUUID()}"

/** Domain of the synthetic ids used by action buttons and badges: items that carry a name, an icon,
 *  and their own tap/hold/double-tap actions without belonging to any Home Assistant entity. Use
 *  them for navigation, a service call, a URL, or a custom popup. */
const val ACTION_ITEM_DOMAIN = "hki7_action"

/** True for an entity-less action button or badge. */
fun isActionItemId(entityId: String): Boolean = entityId.startsWith("$ACTION_ITEM_DOMAIN.")

/** A fresh action-button id, so several can live in the same stack or badge bar. */
fun newActionItemId(): String = "$ACTION_ITEM_DOMAIN.${java.util.UUID.randomUUID()}"

/** True for any id the app invents rather than reads from Home Assistant (spacers and action
 *  items). These never resolve to an entity, so state, toggling, and more-info do not apply. */
fun isSyntheticItemId(entityId: String): Boolean =
    isSpacerEntityId(entityId) || isActionItemId(entityId)

/** Like [JsonElement.jsonPrimitive], but null instead of throwing when a normally-scalar attribute
 *  arrives as an object/array. Some integrations attach richer per-entity payloads than Home
 *  Assistant's own schema implies for that attribute name; one such mismatch on one entity
 *  shouldn't crash every dialog that reads it. */
val JsonElement.jsonPrimitiveOrNull: JsonPrimitive?
    get() = this as? JsonPrimitive

/** Reads a whole number that Home Assistant may send as `6`, `6.0`, `"6"` or `"6.0"`.
 *
 *  Template entities and some integrations report integer attributes as floats (a template cover
 *  sends `current_position: 6.0`), and kotlinx's `intOrNull` / `String.toIntOrNull()` return null
 *  for those. Fractions round half away from zero (`6.5` → 7, `-6.5` → -7), values outside the
 *  Int range clamp to it, and blanks, NaN, infinities and non-numeric text give null. */
fun String.toHaIntOrNull(): Int? {
    val text = trim()
    if (text.isEmpty()) return null
    text.toIntOrNull()?.let { return it }
    val value = text.toDoubleOrNull() ?: return null
    if (!value.isFinite()) return null
    val rounded = if (value < 0) -Math.round(-value) else Math.round(value)
    return rounded.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
}

/** The scalar's text, with a whole float such as `2.0` written as `2` ("Season 2", not "Season 2.0").
 *  Other text, fractions included, is returned unchanged; JSON null gives null. */
val JsonPrimitive.wholeNumberText: String?
    get() {
        val text = contentOrNull ?: return null
        val value = text.toDoubleOrNull()?.takeIf { it.isFinite() && it % 1.0 == 0.0 } ?: return text
        return if (text.toLongOrNull() != null) text else value.toLong().toString()
    }

/** [toHaIntOrNull] for a JSON scalar: numbers and numeric strings both count, `null` does not. */
val JsonPrimitive.haIntOrNull: Int?
    get() = if (this is JsonNull) null else content.toHaIntOrNull()

/** [toHaIntOrNull] for any JSON element; objects and arrays give null instead of throwing. */
val JsonElement?.haIntOrNull: Int?
    get() = (this as? JsonPrimitive)?.haIntOrNull

/** The named attribute as a whole number, accepting the float forms described at [toHaIntOrNull]. */
fun HAEntity.intAttribute(name: String): Int? = attributes?.get(name).haIntOrNull

/** The entity state as a whole number (`"85"` and `"85.0"` both give 85), or null when it is not
 *  numeric, e.g. `unavailable`. */
val HAEntity.stateIntOrNull: Int?
    get() = state.toHaIntOrNull()

@Serializable
@Immutable
data class HAEntity(
    val entity_id: String,
    val state: String,
    val attributes: JsonObject? = null,
    val last_changed: String? = null,
    val last_updated: String? = null
) {
    val friendlyName: String?
        get() = attributes?.get("friendly_name")?.jsonPrimitiveOrNull?.contentOrNull

    val temperature: Double?
        get() = attributes?.get("temperature")?.jsonPrimitiveOrNull?.doubleOrNull

    val humidity: Double?
        get() = attributes?.get("humidity")?.jsonPrimitiveOrNull?.doubleOrNull

    /** What a climate device currently reads, as opposed to [temperature], which is its target. */
    val currentTemperature: Double?
        get() = attributes?.get("current_temperature")?.jsonPrimitiveOrNull?.doubleOrNull

    /** Bounds and step Home Assistant reports for a climate target, with its documented defaults
     *  when the integration does not say. Used to keep a nudge inside what the device accepts. */
    val minTemp: Double
        get() = attributes?.get("min_temp")?.jsonPrimitiveOrNull?.doubleOrNull ?: 7.0

    val maxTemp: Double
        get() = attributes?.get("max_temp")?.jsonPrimitiveOrNull?.doubleOrNull ?: 35.0

    val targetTempStep: Double
        get() = attributes?.get("target_temp_step")?.jsonPrimitiveOrNull?.doubleOrNull ?: 0.5

    val pressure: Double?
        get() = attributes?.get("pressure")?.jsonPrimitiveOrNull?.doubleOrNull

    val windSpeed: Double?
        get() = attributes?.get("wind_speed")?.jsonPrimitiveOrNull?.doubleOrNull

    val precipitation: Double?
        get() = attributes?.get("precipitation")?.jsonPrimitiveOrNull?.doubleOrNull

    val entityPicture: String?
        get() = attributes?.get("entity_picture")?.jsonPrimitiveOrNull?.contentOrNull

    val icon: String?
        get() = attributes?.get("icon")?.jsonPrimitiveOrNull?.contentOrNull

    val mediaTitle: String?
        get() = attributes?.get("media_title")?.jsonPrimitiveOrNull?.contentOrNull

    val mediaArtist: String?
        get() = attributes?.get("media_artist")?.jsonPrimitiveOrNull?.contentOrNull

    val brightness: Int?
        get() = attributes?.get("brightness").haIntOrNull

    val colorTempKelvin: Int?
        get() = attributes?.get("color_temp_kelvin").haIntOrNull

    val minKelvin: Int?
        get() = attributes?.get("min_color_temp_kelvin").haIntOrNull
        
    val maxKelvin: Int?
        get() = attributes?.get("max_color_temp_kelvin").haIntOrNull

    val rgbColor: List<Int>?
        get() {
            val arr = attributes?.get("rgb_color") as? JsonArray
            return arr?.mapNotNull { it.haIntOrNull }
        }

    val effect: String?
        get() = attributes?.get("effect")?.jsonPrimitiveOrNull?.contentOrNull

    val effectList: List<String>
        get() = (attributes?.get("effect_list") as? JsonArray)
            ?.mapNotNull { it.jsonPrimitiveOrNull?.contentOrNull }
            .orEmpty()

    val supportedColorModes: List<String>
        get() = (attributes?.get("supported_color_modes") as? JsonArray)?.mapNotNull { it.jsonPrimitiveOrNull?.content } ?: emptyList()
        
    val supportsBrightness: Boolean
        get() = brightness != null || supportedColorModes.any {
            it in listOf("brightness", "color_temp", "hs", "rgb", "rgbw", "rgbww", "xy")
        }
        
    val supportsColorTemp: Boolean
        get() = supportedColorModes.contains("color_temp")
        
    val supportsColor: Boolean
        get() = supportedColorModes.any { it in listOf("hs", "rgb", "rgbw", "rgbww", "xy") }

    val forecast: List<HAWeatherForecast>?
        get() {
            val arr = attributes?.get("forecast") as? JsonArray
            return arr?.map { it.asHAWeatherForecast() }
        }

    // Group/light-group entities (e.g. light.living_room) expose their members via an
    // `entity_id` attribute holding the list of member entity ids.
    val childEntityIds: List<String>
        get() = (attributes?.get("entity_id") as? JsonArray)
            ?.mapNotNull { it.jsonPrimitiveOrNull?.contentOrNull }
            .orEmpty()

    val hvacModes: List<String>
        get() = (attributes?.get("hvac_modes") as? JsonArray)
            ?.mapNotNull { it.jsonPrimitiveOrNull?.contentOrNull }
            .orEmpty()

    val deviceClass: String?
        get() = attributes?.get("device_class")?.jsonPrimitiveOrNull?.contentOrNull

    // person.* entities carry the linked Home Assistant user id, used to match logbook actors to their avatar.
    val userId: String?
        get() = attributes?.get("user_id")?.jsonPrimitiveOrNull?.contentOrNull

    // ── climate: fan / swing modes ──────────────────────────────────────────
    val fanMode: String?
        get() = attributes?.get("fan_mode")?.jsonPrimitiveOrNull?.contentOrNull
    val fanModes: List<String>
        get() = (attributes?.get("fan_modes") as? JsonArray)?.mapNotNull { it.jsonPrimitiveOrNull?.contentOrNull }.orEmpty()
    val swingMode: String?
        get() = attributes?.get("swing_mode")?.jsonPrimitiveOrNull?.contentOrNull
    val swingModes: List<String>
        get() = (attributes?.get("swing_modes") as? JsonArray)?.mapNotNull { it.jsonPrimitiveOrNull?.contentOrNull }.orEmpty()
    val swingHorizontalMode: String?
        get() = attributes?.get("swing_horizontal_mode")?.jsonPrimitiveOrNull?.contentOrNull
    val swingHorizontalModes: List<String>
        get() = (attributes?.get("swing_horizontal_modes") as? JsonArray)?.mapNotNull { it.jsonPrimitiveOrNull?.contentOrNull }.orEmpty()

    // ── cover: position and tilt ─────────────────────────────────────────────
    /** `current_position` (0 closed … 100 open); template covers may send it as `6.0`. */
    val coverPosition: Int?
        get() = attributes?.get("current_position").haIntOrNull
    val tiltPosition: Int?
        get() = attributes?.get("current_tilt_position").haIntOrNull
    val supportsTilt: Boolean
        get() = attributes?.containsKey("current_tilt_position") == true

    // ── fan domain ───────────────────────────────────────────────────────────
    val fanPercentage: Int?
        get() = attributes?.get("percentage").haIntOrNull
    val fanPresetMode: String?
        get() = attributes?.get("preset_mode")?.jsonPrimitiveOrNull?.contentOrNull
    val fanPresetModes: List<String>
        get() = (attributes?.get("preset_modes") as? JsonArray)?.mapNotNull { it.jsonPrimitiveOrNull?.contentOrNull }.orEmpty()
    val fanOscillating: Boolean?
        get() = attributes?.get("oscillating")?.jsonPrimitiveOrNull?.booleanOrNull
    val fanDirection: String?
        get() = attributes?.get("direction")?.jsonPrimitiveOrNull?.contentOrNull

    // ── humidifier domain ────────────────────────────────────────────────────
    val currentHumidity: Double?
        get() = attributes?.get("current_humidity")?.jsonPrimitiveOrNull?.doubleOrNull
    val minHumidity: Int?
        get() = attributes?.get("min_humidity").haIntOrNull
    val maxHumidity: Int?
        get() = attributes?.get("max_humidity").haIntOrNull
    val humidifierMode: String?
        get() = attributes?.get("mode")?.jsonPrimitiveOrNull?.contentOrNull
    val humidifierAvailableModes: List<String>
        get() = (attributes?.get("available_modes") as? JsonArray)?.mapNotNull { it.jsonPrimitiveOrNull?.contentOrNull }.orEmpty()

    // ── media_player domain ──────────────────────────────────────────────────
    val mediaAlbumName: String?
        get() = attributes?.get("media_album_name")?.jsonPrimitiveOrNull?.contentOrNull
    val mediaDuration: Double?
        get() = attributes?.get("media_duration")?.jsonPrimitiveOrNull?.doubleOrNull
    val mediaPosition: Double?
        get() = attributes?.get("media_position")?.jsonPrimitiveOrNull?.doubleOrNull
    val mediaPositionUpdatedAt: String?
        get() = attributes?.get("media_position_updated_at")?.jsonPrimitiveOrNull?.contentOrNull
    val volumeLevel: Double?
        get() = attributes?.get("volume_level")?.jsonPrimitiveOrNull?.doubleOrNull
    val isVolumeMuted: Boolean?
        get() = attributes?.get("is_volume_muted")?.jsonPrimitiveOrNull?.booleanOrNull
    val mediaShuffle: Boolean?
        get() = attributes?.get("shuffle")?.jsonPrimitiveOrNull?.booleanOrNull
    val mediaRepeat: String?
        get() = attributes?.get("repeat")?.jsonPrimitiveOrNull?.contentOrNull
    val mediaSource: String?
        get() = attributes?.get("source")?.jsonPrimitiveOrNull?.contentOrNull
    val sourceList: List<String>
        get() = (attributes?.get("source_list") as? JsonArray)?.mapNotNull { it.jsonPrimitiveOrNull?.contentOrNull }.orEmpty()
    val appName: String?
        get() = attributes?.get("app_name")?.jsonPrimitiveOrNull?.contentOrNull

    // Episodic and broadcast metadata. Android TV players in particular report the show and
    // episode separately from media_title, so a title on its own reads as "Chapter 4" with no
    // indication of what it is a chapter of.
    val mediaSeriesTitle: String?
        get() = attributes?.get("media_series_title")?.jsonPrimitiveOrNull?.contentOrNull
    val mediaSeason: String?
        get() = attributes?.get("media_season")?.jsonPrimitiveOrNull?.wholeNumberText
    val mediaEpisode: String?
        get() = attributes?.get("media_episode")?.jsonPrimitiveOrNull?.wholeNumberText
    val mediaChannel: String?
        get() = attributes?.get("media_channel")?.jsonPrimitiveOrNull?.contentOrNull

    // ── alarm_control_panel domain ──────────────────────────────────────────
    val supportedFeatures: Int
        get() = attributes?.get("supported_features").haIntOrNull ?: 0
    // null = no code needed, "number" = numeric keypad, "text" = free text
    val alarmCodeFormat: String?
        get() = attributes?.get("code_format")?.jsonPrimitiveOrNull?.contentOrNull
    val alarmCodeArmRequired: Boolean
        get() = attributes?.get("code_arm_required")?.jsonPrimitiveOrNull?.booleanOrNull ?: true
}

/** Home Assistant's `VacuumEntityFeature` bits (`homeassistant/components/vacuum/const.py`). */
object VacuumFeature {
    const val PAUSE = 4
    const val STOP = 8
    const val RETURN_HOME = 16
    const val FAN_SPEED = 32
    const val SEND_COMMAND = 256
    const val LOCATE = 512
    const val CLEAN_SPOT = 1024
    const val MAP = 2048
    const val STATE = 4096
    const val START = 8192
    /** Home Assistant 2026.3: `vacuum.clean_area` cleans HA areas through the segment-to-area
     *  mapping stored in the entity registry options. */
    const val CLEAN_AREA = 16384
}

/** Whether a vacuum declares [feature]. An entity that reports no `supported_features` at all
 *  (older custom integrations, the demo) is treated as supporting everything, so its controls
 *  do not disappear; one that reports a value is taken at its word, as Home Assistant does. */
fun HAEntity.vacuumSupports(feature: Int): Boolean {
    val raw = attributes?.get("supported_features").haIntOrNull ?: return feature != VacuumFeature.CLEAN_AREA
    return raw and feature != 0
}

/** Returns a presentation-only copy with a locally configured friendly name. */
fun HAEntity.withDisplayName(name: String?): HAEntity {
    if (name.isNullOrBlank()) return this
    val updated = (attributes?.toMutableMap() ?: mutableMapOf()).apply {
        put("friendly_name", JsonPrimitive(name.trim()))
    }
    return copy(attributes = JsonObject(updated))
}

@Serializable
data class HAWeatherForecast(
    val datetime: String,
    val condition: String? = null,
    val temperature: Double? = null,
    val templow: Double? = null,
    val precipitation: Double? = null
)

@Serializable
data class HACalendarDateTime(
    val date: String? = null,
    val dateTime: String? = null
)

@Serializable
data class HACalendarEvent(
    val summary: String? = null,
    val start: HACalendarDateTime? = null,
    val end: HACalendarDateTime? = null,
    val description: String? = null,
    val location: String? = null,
    val entityId: String = ""
)

fun JsonElement.asHAWeatherForecast(): HAWeatherForecast {
    val obj = this.jsonObject
    return HAWeatherForecast(
        datetime = obj["datetime"]?.jsonPrimitiveOrNull?.content ?: "",
        condition = obj["condition"]?.jsonPrimitiveOrNull?.contentOrNull,
        temperature = obj["temperature"]?.jsonPrimitiveOrNull?.doubleOrNull,
        templow = obj["templow"]?.jsonPrimitiveOrNull?.doubleOrNull,
        precipitation = obj["precipitation"]?.jsonPrimitiveOrNull?.doubleOrNull
    )
}

/** A battery-view entity must be a percentage sensor explicitly classified as a battery by HA. */
fun HAEntity.isBatteryPercentageSensor(): Boolean =
    entity_id.startsWith("sensor.") &&
        deviceClass.equals("battery", ignoreCase = true) &&
        attributes?.get("unit_of_measurement")?.jsonPrimitiveOrNull?.contentOrNull?.trim() == "%"

@Serializable
data class HAArea(
    val area_id: String,
    val name: String,
    val picture: String? = null,
    val icon: String? = null,
    val floor_id: String? = null
)

@Serializable
data class HAFloor(
    val floor_id: String,
    val name: String,
    val level: Int? = null,
    val icon: String? = null,
    val columns: Int = 1,
    val isSquare: Boolean = false,
    val cornerRadius: Int = 24,
    val compactTiles: Boolean = true,
    val width: String = "full"   // "full" | "half" — size of every room card on this floor
)

@Serializable
data class HAEntityRegistryEntry(
    val entity_id: String,
    val area_id: String? = null,
    val device_id: String? = null,
    val platform: String? = null,
    /** Config entry that owns this entity, when it was created by an integration. */
    val config_entry_id: String? = null,
    /** Stable integration-defined key; unlike an entity id this survives user renames. */
    val translation_key: String? = null,
    val unique_id: String? = null,
    /** Unit recorded in the entity registry. May be null on older Home Assistant versions. */
    val unit_of_measurement: String? = null,
    /** The user's explicit icon override, stored in the registry rather than the entity state.
     * Home Assistant only exposes this here (state attributes carry an `icon` only for
     * customize:-based overrides), so it must be merged in to honour icons set in HA. */
    val icon: String? = null,
    /** The integration-provided default icon (HA's fallback when there is no user override). */
    val original_icon: String? = null,
    /** "config" | "diagnostic" | null (= primary control/sensor). */
    val entity_category: String? = null,
    val disabled_by: String? = null,
    val hidden_by: String? = null
)

/** Lightweight response model for `config_entries/get`. */
@Serializable
data class HAConfigEntry(
    val entry_id: String,
    val domain: String,
    val title: String = "",
    val state: String? = null,
    val disabled_by: String? = null
)

@Serializable
data class HADeviceRegistryEntry(
    val id: String,
    val area_id: String? = null,
    val name: String? = null,
    val name_by_user: String? = null,
    /** Parent hub device (e.g. inverters report their Envoy here). */
    val via_device_id: String? = null,
    val manufacturer: String? = null,
    val model: String? = null,
    val sw_version: String? = null,
    /** The device's own web UI, when its integration knows one (AdGuard, UniFi, …). */
    val configuration_url: String? = null
)

@Serializable
data class HAServiceCall(
    val entity_id: String,
    val brightness: Int? = null,
    val color_temp_kelvin: Int? = null,
    val rgb_color: List<Int>? = null,
    val effect: String? = null,
    val temperature: Float? = null,
    val position: Int? = null,
    val tilt_position: Int? = null,
    val hvac_mode: String? = null,
    val fan_mode: String? = null,
    val swing_mode: String? = null,
    val swing_horizontal_mode: String? = null,
    val fan_speed: String? = null,
    val segments: List<Int>? = null,
    val command: String? = null,
    val percentage: Int? = null,
    val preset_mode: String? = null,
    val oscillating: Boolean? = null,
    val direction: String? = null,
    val humidity: Int? = null,
    val mode: String? = null,
    val code: String? = null,
    /** select/input_select.select_option */
    val option: String? = null,
    /** number/input_number/text/input_text.set_value (HA coerces numeric strings). */
    val value: String? = null,
    // media_player services
    val volume_level: Float? = null,
    val is_volume_muted: Boolean? = null,
    val shuffle: Boolean? = null,
    val repeat: String? = null,
    val seek_position: Double? = null,
    val source: String? = null,
    val media_content_id: String? = null,
    val media_content_type: String? = null
)

/** One node of a media_player/browse_media tree (playlists, albums, favorites, …). */
@Serializable
data class HAMediaBrowseItem(
    val title: String? = null,
    val media_content_id: String? = null,
    val media_content_type: String? = null,
    val media_class: String? = null,
    val can_play: Boolean = false,
    val can_expand: Boolean = false,
    val thumbnail: String? = null,
    /** Optional provider metadata; many HA media sources omit these fields. */
    val artist: String? = null,
    val duration: Double? = null,
    val children: List<HAMediaBrowseItem> = emptyList()
)

@Serializable
data class HATokenResponse(
    val access_token: String,
    val expires_in: Int,
    val refresh_token: String? = null,
    val token_type: String
)

@Serializable
data class HAHistoryEntry(
    val state: String,
    val last_changed: String,
    val attributes: JsonObject? = null,
    val context: HAContext? = null,
    val context_id: String? = null,
    val context_user_id: String? = null,
    val context_parent_id: String? = null,
    val actorId: String? = null,
    val actorName: String? = null
)

@Serializable
data class HAContext(
    val id: String? = null,
    val parent_id: String? = null,
    val user_id: String? = null
)

@Serializable
data class HALogbookEntry(
    val name: String? = null,
    val message: String? = null,
    val entity_id: String? = null,
    @SerialName("when") val time: String,
    val context_user_id: String? = null,
    val domain: String? = null
)

/**
 * One humanified logbook event from the websocket `logbook/event_stream` subscription.
 *
 * Deliberately separate from [HALogbookEntry] rather than a shared model: the REST logbook sends
 * `when` as an ISO-8601 string, while the websocket API sends it as a float of seconds since the
 * epoch. Decoding one shape with the other's model fails outright, and the difference is in the
 * wire format rather than anything meaningful about the event.
 *
 * [state] is the entity's new state; [message] is set instead for the domains Home Assistant
 * phrases itself. [contextUserId] is who caused it, when it was a person rather than an automation.
 */
@Serializable
data class HALogbookEvent(
    @SerialName("entity_id") val entityId: String? = null,
    val name: String? = null,
    val state: String? = null,
    val message: String? = null,
    val domain: String? = null,
    val icon: String? = null,
    /** Seconds since the epoch, as a float — not the ISO string the REST logbook returns. */
    @SerialName("when") val whenSeconds: Double = 0.0,
    @SerialName("context_user_id") val contextUserId: String? = null,
    @SerialName("context_name") val contextName: String? = null,
    @SerialName("context_entity_id") val contextEntityId: String? = null,
) {
    val timestamp: Long get() = (whenSeconds * 1000).toLong()
}

/** The household event-timeline roster as it applies to one user.
 *
 * [visible] and [visibleDomains] are what the component says this caller may see, already
 * filtered by their policy. [all]/[allDomains] are the unfiltered roster and are non-null for
 * admins only — the roster editor needs them, and anyone else being able to read them would
 * defeat the point of filtering [visible].
 *
 * Domains stay unexpanded all the way from storage to here so that they keep meaning "every
 * entity of this kind, including ones added later"; [resolve] is what turns them into the
 * concrete ids a logbook subscription needs. */
data class Hki7EventsRoster(
    val visible: List<String> = emptyList(),
    val visibleDomains: List<String> = emptyList(),
    val all: List<String>? = null,
    val allDomains: List<String>? = null,
) {
    /** True when an admin has configured nothing at all — neither entities nor domains. */
    val isEmpty: Boolean get() = visible.isEmpty() && visibleDomains.isEmpty()

    /**
     * The concrete entity ids to subscribe to: the named entities plus every entity belonging to
     * a rostered domain, in [entities]' own order so the result is stable between calls.
     *
     * Capped at [limit]. One domain can cover hundreds of entities on a large install, and every
     * one of them is a logbook subscription the phone pays for — the cap is what stops "all
     * sensors" from being a decision an admin can make on someone else's battery.
     */
    fun resolve(entities: List<HAEntity>, limit: Int = MAX_RESOLVED_EVENT_ENTITIES): List<String> {
        if (visibleDomains.isEmpty()) return visible.take(limit)
        val named = visible.toSet()
        val domains = visibleDomains.toSet()
        val fromDomains = entities.asSequence()
            .map { it.entity_id }
            .filter { it.substringBefore('.') in domains && it !in named }
        // Named entities first: an admin picked those deliberately, so they should never be the
        // ones a domain's overflow pushes out of the list.
        return (visible.asSequence() + fromDomains).take(limit).toList()
    }
}

/** Ceiling on the entity ids one timeline subscription may cover once domains are expanded. */
const val MAX_RESOLVED_EVENT_ENTITIES = 250

/** One point from the recorder statistics API (per-hour or per-day aggregate). */
data class HAStatPoint(
    val startMs: Long,
    val mean: Float?,
    val change: Float?
)

/** A single entity change streamed from the websocket `state_changed` subscription.
 *  [newState] is null when the entity was removed. [oldState] is the previous HA state when the
 *  event included it, otherwise null. */
data class HAStateChange(
    val entityId: String,
    val newState: HAEntity?,
    val oldState: HAEntity? = null,
)

/**
 * One tappable button attached to a notification — HA's `data.actions`. Most entries fire a
 * `mobile_app_notification_action` event back to HA; the two reserved action names behave
 * differently (see [isUri] and [isReply]).
 */
@Serializable
data class HKINotificationAction(
    val action: String,
    val title: String,
    /** Set on `action: "URI"` entries: opened directly instead of firing an event. */
    val uri: String? = null,
    /** Arbitrary payload echoed back to HA inside the fired event. */
    val actionData: JsonObject? = null,
    /** HA's `behavior: "textInput"`, the cross-platform spelling of a reply action. */
    val behavior: String? = null
) {
    val isUri: Boolean get() = action.equals("URI", ignoreCase = true) && !uri.isNullOrBlank()
    val isReply: Boolean
        get() = action.equals("REPLY", ignoreCase = true) || behavior.equals("textInput", ignoreCase = true)
}

/** One entry in the on-device notification history (delivered via the websocket push channel).
 *  Non-archived entries are purged 48h after arrival; archived entries are kept forever. */
@Serializable
data class HKINotification(
    val id: String,
    val title: String? = null,
    val message: String,
    val timestamp: Long,
    val tag: String? = null,
    /** Source server for multi-instance delivery. Null keeps pre-migration history readable. */
    val instanceId: String? = null,
    val instanceName: String? = null,
    val read: Boolean = false,
    val archived: Boolean = false,
    /** Buttons from `data.actions`. Kept in history so the in-app panel can offer them too —
     *  while HKI is visible no system notification is posted, so this is the only place they show. */
    val actions: List<HKINotificationAction> = emptyList(),
    /** `data.clickAction`: where tapping the notification body should go. */
    val clickAction: String? = null,
    /** Local copy of `data.image`, downloaded once on arrival so the in-app panel can show it
     *  offline and without re-authenticating against the sending server. */
    val imagePath: String? = null,
    /** Local copy of `data.video`, for playing it in the app. [imagePath] then holds a frame of it
     *  when the notification had no picture of its own. Only the newest videos are kept on disk,
     *  so the file may be gone while the entry remains. */
    val videoPath: String? = null,
    /** Local copy of `data.icon_url`: the notification's subject (a carrier logo, a person's
     *  photo), shown small beside the text. Kept apart from [imagePath], the event's picture, which
     *  never stands in for it. */
    val iconPath: String? = null,
    /** Client-side only: the action already fired from this entry, so the panel can retire the
     *  buttons. HA has no concept of a spent action — it would happily fire the event again. */
    val firedAction: String? = null,
    /** `data.when`: when the event happened according to the sender, in epoch milliseconds. Null
     *  without it. Orders notifications with the same tag that arrive late or out of order. */
    val sentAt: Long? = null
)

/** Response from HA's `/api/mobile_app/registrations`. */
@Serializable
data class MobileAppRegistration(
    val webhook_id: String,
    val cloudhook_url: String? = null,
    val remote_ui_url: String? = null,
    val secret: String? = null
)

/** Home Assistant (or a proxy in front of it) rejected the source before servicing the request.
 * Keep the saved session: HTTP 403 commonly means HA's IP ban, not an invalid access token. */
class HomeAssistantForbiddenException(
    cause: Throwable? = null
) : Exception("HOME_ASSISTANT_FORBIDDEN", cause)

/** Thrown when a token refresh receives a non-successful HTTP response. [invalidGrant] identifies
 * the one OAuth response that proves the refresh token itself is dead. Other failures preserve the
 * session; in particular, HTTP 403 is normally an IP ban or reverse-proxy rule. */
class TokenRefreshException(
    val invalidGrant: Boolean,
    val statusCode: Int? = null,
    message: String? = null,
    cause: Throwable? = null
) : Exception(message, cause) {
    /** Only OAuth's explicit invalid_grant proves this saved session requires a new login. */
    val isClientRejection: Boolean
        get() = invalidGrant
}

@Serializable
data class HAUser(
    val id: String,
    val name: String? = null,
    val username: String? = null,
    val is_admin: Boolean? = null,
    val is_active: Boolean? = null,
    val system_generated: Boolean? = null
)

@Serializable
data class HKIAreaConfig(
    val lockEntityId: String? = null,
    val climateEntityId: String? = null,
    val cameraEntityId: String? = null,
    val blindEntityId: String? = null,
    val name: String? = null,
    val mediaPlayerEntityId: String? = null,
    /** Media players associated with this room. Supersedes the singular legacy field. */
    val mediaPlayerEntityIds: List<String> = emptyList(),
    /** True after the user changes the room's automatically discovered media-player sources. */
    val mediaPlayersCustomized: Boolean = false,
    val icon: String? = null,
    val wallpaper: String? = null,
    val headerColor: String? = null,
    val floorId: String? = null,
    val lockEntityIds: List<String> = emptyList(),
    val climateEntityIds: List<String> = emptyList(),
    val cameraEntityIds: List<String> = emptyList(),
    val blindEntityIds: List<String> = emptyList(),
    val lockIcon: String? = null,
    val climateIcon: String? = null,
    val cameraIcon: String? = null,
    val blindIcon: String? = null,
    val badgeBar: HKIBadgeBarConfig? = null,
    /** Entities used for the active-state summary on room cards and room headers, keyed by role. */
    val roomStatusEntityIds: Map<String, List<String>> = emptyMap(),
    /** Legacy single source for the room's current temperature. */
    val roomTemperatureEntityId: String? = null,
    /** Legacy single source for the room's current humidity. */
    val roomHumidityEntityId: String? = null,
    /** Sources averaged for the room's current temperature. Supersedes the singular legacy field. */
    val roomTemperatureEntityIds: List<String> = emptyList(),
    /** Sources averaged for the room's current humidity. Supersedes the singular legacy field. */
    val roomHumidityEntityIds: List<String> = emptyList(),
    /** Power sensors summed for the room's current power usage. Chosen by the user, never discovered. */
    val roomPowerEntityIds: List<String> = emptyList(),
    /** True after a user changes any of the automatically discovered room sources. */
    val roomEntitiesCustomized: Boolean = false
)

/** One editable field exposed for an action by Home Assistant's get_services command. */
data class HAActionFieldDefinition(
    val key: String,
    val name: String,
    val description: String = "",
    val required: Boolean = false,
    val selector: JsonObject? = null
) {
    val acceptsText: Boolean
        get() = key in setOf("message", "title") ||
            selector?.containsKey("text") == true || selector?.containsKey("template") == true

    val multiline: Boolean
        get() = key == "message" ||
            ((selector?.get("text") as? JsonObject)?.get("multiline") as? JsonPrimitive)
                ?.booleanOrNull == true
}

/** One native Home Assistant service action exposed by the get_services WebSocket command. */
data class HAActionDefinition(
    val key: String,
    val name: String,
    val description: String = "",
    /** Presence means Home Assistant exposes its area/device/entity target selector. */
    val target: JsonObject? = null,
    val fields: List<HAActionFieldDefinition> = emptyList()
) {
    val supportsTarget: Boolean get() = target != null
}

/** A configurable tap/hold/double-tap action. Modeled on Home Assistant's action config: it can
 *  toggle, open more-info, call an arbitrary service with data, navigate within the app, or open a
 *  URL. [type] "default" defers to the domain-based heuristic in the view model. */
@Serializable
data class HKIAction(
    val type: String = "default",       // default | none | toggle | more_info | call_service | navigate | url | custom_popup
    val service: String? = null,        // "light.turn_on"
    val targetEntityId: String? = null, // service/toggle target; null = the button's own entity
    /** owner = the button/badge entity when no explicit target is set; none = omit a target. */
    val targetMode: String = "owner",  // owner | entity | none
    val data: JsonObject? = null,       // arbitrary service data
    val moreInfoEntityId: String? = null, // more_info of a different entity
    val navigationTarget: String? = null, // "home"|"rooms"|"energy"|"climate"|"security"|"battery"|"room:<areaId>"
    val url: String? = null,
    /** [HKICustomPopup.id] opened by a "custom_popup" action. Popups are shared, so several items
     *  can point at the same one. */
    val popupId: String? = null
)

fun buildHKIActionServicePayload(action: HKIAction, ownerEntityId: String): JsonObject =
    buildJsonObject {
        val target = when (action.targetMode) {
            "none" -> null
            else -> action.targetEntityId ?: ownerEntityId
        }
        if (!target.isNullOrBlank()) put("entity_id", target)
        action.data?.forEach { (key, value) -> put(key, value) }
    }

/** A user-added quick-access button shown in one of a dialog's two pill rows. Each targets an entity and carries
 *  its own tap/hold/double-tap actions. */
@Serializable
data class HKIActionButton(
    val id: String,
    val entityId: String,
    val name: String? = null,
    val icon: String? = null,
    val tapAction: HKIAction = HKIAction(type = "more_info"),
    val holdAction: HKIAction = HKIAction(type = "default"),
    val doubleTapAction: HKIAction = HKIAction(type = "default"),
    /** Which row it sits in: "top" (under the dialog's header) or "bottom", where every button was
     *  before 1.4.3. */
    val position: String = POSITION_BOTTOM
) {
    val isTop: Boolean get() = position == POSITION_TOP

    companion object {
        const val POSITION_TOP = "top"
        const val POSITION_BOTTOM = "bottom"
    }
}

/** These buttons with the ones in [ids] (one row of a dialog) in that order; the others keep theirs. */
fun List<HKIActionButton>.withRowOrder(ids: List<String>): List<HKIActionButton> {
    val byId = associateBy { it.id }
    val ordered = ids.mapNotNull(byId::get)
    return filterNot { it.id in ids } + ordered
}

@Serializable
data class HKIBadge(
    val id: String,
    val entityId: String,
    // Multiple entities aggregate into one badge. When empty, [entityId] is the sole entity.
    val entityIds: List<String> = emptyList(),
    val shape: String = "pill",        // "pill" or "circle"
    val side: String = "right",        // "left" or "right" (only used in split alignment)
    val showName: Boolean = false,
    /** Optional custom label shown in place of the entity's friendly name when [showName] is on. */
    val customName: String? = null,
    /** Hidden outright until unhidden (edit-mode still shows it so it can be restored). */
    val hidden: Boolean = false,
    /** Optional visibility schedule, same semantics as buttons (see `isVisibleAt`). */
    val visibilityStart: String? = null,
    val visibilityEnd: String? = null,
    val visibilityRangeMode: String = "show",   // "show" (visible within) or "hide" (hidden within)
    val visibilityRecurrence: String = "none",   // none | daily | weekly | monthly | yearly
    /** Optional entity-state condition, same semantics as [HKIButtonConfig.visibilityConditionEntityId]. */
    val visibilityConditionEntityId: String? = null,
    val visibilityConditionState: String? = null,
    val visibilityConditionNegate: Boolean = false,
    /** Combinable visibility rules; supersedes the flat fields above (see `normalizedVisibilityConditions`). */
    val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    val showState: Boolean = true,
    /** When set, the badge shows this attribute's value instead of the entity state. */
    val stateAttribute: String? = null,
    /** Optional unit suffix appended to the shown attribute value (e.g. "°C", "%", "W", "kW"). */
    val stateUnit: String? = null,
    /** Renders the shown value (state or attribute) as a live descending countdown, for entities
     *  whose value is a completion timestamp (washer/dryer/dishwasher "finished at" time). */
    val stateAsTimer: Boolean = false,
    /** Optional machine/operation-state entity gating [stateAsTimer] (only counts down while it reads
     *  running); null gates on the timestamp alone. */
    val timerStateEntityId: String? = null,
    val showIcon: Boolean = true,
    val customIcon: String? = null,
    // Per-icon animation override: "auto" (follow the global setting + domain default), "off",
    // or a forced effect: "glow", "spin", "pulse".
    val iconAnimation: String = "auto",
    val tapAction: String = "auto",    // "auto", "toggle", "more_info"
    val holdAction: String = "auto",   // "auto", "toggle", "more_info"
    // Structured action overrides (win over the legacy string fields above when non-null).
    val tapActionEx: HKIAction? = null,
    val holdActionEx: HKIAction? = null,
    val doubleTapActionEx: HKIAction? = null,
    // User-added quick-access buttons for this badge's dialog nav bar.
    val customButtons: List<HKIActionButton> = emptyList(),
    /** Climate dialog control: "slider" (default) or "dial". */
    val climateDialogControl: String = "slider",
    /** Step used by the climate dialog's + / - buttons; null follows the entity's target_temp_step. */
    val climateStepSize: Double? = null,
    // Lock: optional door/contact sensor(s). Legacy single-sensor + per-lock map.
    val doorEntityId: String? = null,
    val doorEntityIds: Map<String, String> = emptyMap(),       // lockEntityId -> door sensor
    // Vacuum: per-entity map camera + battery sensor overrides.
    val vacuumDeviceIds: Map<String, String> = emptyMap(),
    val vacuumMapEntityIds: Map<String, String> = emptyMap(),
    val vacuumBatteryEntityIds: Map<String, String> = emptyMap(),
    val vacuumWaterEntityIds: Map<String, String> = emptyMap(),
    val vacuumEmptyBinEntityIds: Map<String, String> = emptyMap(),
    // Humidifier: linked speed control + device-autofilled auxiliary entities (see HKIButtonConfig).
    val humidifierFanEntityId: String? = null,
    val humidifierDeviceId: String? = null,
    val humidifierAuxEntityIds: Map<String, String> = emptyMap()
) {
    /** All entity ids this badge represents (falls back to the single [entityId]). */
    val effectiveEntityIds: List<String>
        get() = entityIds.ifEmpty { listOf(entityId) }

    fun doorEntityIdFor(lockEntityId: String): String? =
        doorEntityIds[lockEntityId] ?: if (effectiveEntityIds.size == 1) doorEntityId else null
}

@Serializable
data class HKIBadgeBarConfig(
    val badges: List<HKIBadge> = emptyList(),
    val visible: Boolean = true,
    val alignment: String = "split",   // "left", "center", "right", "split"
    val spanIcons: Boolean = false,
    val leftOverflow: Boolean = false,
    val rightOverflow: Boolean = false
)

@Serializable
data class HKIPageConfig(
    val wallpaper: String? = null,
    val headerColor: String? = null,
    val showPeople: Boolean = true,
    val peopleSort: String = "changed",
    val customPeopleOrder: List<String> = emptyList(),
    val hiddenPeople: List<String> = emptyList(),
    val badgeBar: HKIBadgeBarConfig? = null,
    val energyConfig: HKIEnergyConfig? = null,
    val climateConfig: HKIClimateConfig? = null,
    val securityConfig: HKISecurityConfig? = null,
    val batteryConfig: HKIBatteryConfig? = null,
    val house3dConfig: HKIHouse3dConfig? = null,
    val vacuumEntityId: String? = null,
    val vacuumMapEntityId: String? = null,
    /** Per-person custom nav-bar buttons for the person dialog, keyed by person entity id. */
    val personButtons: Map<String, List<HKIActionButton>> = emptyMap(),
    /** Whole groups hidden from this view through page settings > Visibility (Security group keys,
     *  Climate tiles/sections, Energy cards). The entities stay configured; only the group is hidden. */
    val hiddenSections: List<String> = emptyList(),
    /** User order of this view's category tiles (Security groups, Climate tiles, Energy live
     *  tiles). Keys not listed keep their default order after the listed ones. */
    val sectionOrder: List<String> = emptyList()
)

/** The model on the 3D home view: a custom card script that Home Assistant serves. */
@Serializable
data class HKIHouse3dConfig(
    /** Where the script is, for example `/local/hki-3d-home.js`. */
    val script: String = "",
    /** The custom element to show; blank finds the card the script registers. */
    val element: String = "",
    /** JSON object passed to the card's `setConfig`. */
    val options: String = "",
    /** The full page header instead of the compact one, at the cost of room for the model. */
    val largeHeader: Boolean = false
) {
    val isConfigured: Boolean get() = script.isNotBlank()
}

@Serializable
data class HKIBatteryConfig(
    val useBatteryNotes: Boolean = false,
    /** When true, only explicitly selected entities/devices are shown. */
    val manualOnly: Boolean = false,
    val hiddenEntityIds: List<String> = emptyList(),
    val extraEntityIds: List<String> = emptyList(),
    val extraDeviceIds: List<String> = emptyList(),
    val entityOrder: List<String> = emptyList(),
    val customNames: Map<String, String> = emptyMap()
)

/** Entity bindings for the Security page. Entities are normally discovered from their Home
 * Assistant domain/device class; these lists hold manual additions, removals and user ordering. */
@Serializable
data class HKISecurityConfig(
    /** Disable device-class/domain discovery until the user explicitly imports or adds entities. */
    val manualOnly: Boolean = false,
    val extraEntityIds: Map<String, List<String>> = emptyMap(),
    val hiddenEntityIds: List<String> = emptyList(),
    val entityOrder: List<String> = emptyList(),
    val customNames: Map<String, String> = emptyMap(),
    /** Per-entity MDI icon slug overriding the group's default icon. */
    val customIcons: Map<String, String> = emptyMap(),
    /** Per-camera button config (name, refresh interval), same settings as camera widgets. */
    val cameraConfigs: Map<String, HKIButtonConfig> = emptyMap()
)

/** Entity bindings for the Climate page. Sensors/devices are auto-discovered by domain and
 *  device_class; this config holds the user's manual additions and removals on top of that. */
@Serializable
data class HKIClimateConfig(
    /** Disable device-class/domain discovery until the user explicitly imports or adds entities. */
    val manualOnly: Boolean = false,
    /** Extra sensors added manually, keyed by group ("temperature", "humidity", "pressure", "co2", "air"). */
    val extraSensorIds: Map<String, List<String>> = emptyMap(),
    /** Extra thermostat/AC entities beyond the auto-discovered climate.* domain. */
    val extraClimateIds: List<String> = emptyList(),
    /** Fan entities treated as air purifiers (fans carry no device_class, so the user selects them). */
    val purifierEntityIds: List<String> = emptyList(),
    /** Extra humidifier/dehumidifier entities beyond the auto-discovered humidifier.* domain. */
    val extraHumidifierIds: List<String> = emptyList(),
    /** Optional fan entity linked to a humidifier (keyed by humidifier entity id): supplies the fan
     *  speed options shown in place of the humidifier's modes button. */
    val humidifierFanEntityIds: Map<String, String> = emptyMap(),
    /** Outside sensors (never auto-discovered — we can't tell which sensors are outdoors). These feed
     *  the "Outside" tile/detail page and the hero's outside-temperature subtitle. */
    val outsideTemperatureIds: List<String> = emptyList(),
    val outsideHumidityIds: List<String> = emptyList(),
    val outsidePressureIds: List<String> = emptyList(),
    /** Optional weather.* entity for Outside: its temperature/humidity/pressure attributes are used
     *  directly. Auto-generation fills this with the header pill's weather entity. */
    val outsideWeatherEntityId: String? = null,
    /** Fan entities captured by one-time auto generation. */
    val extraFanIds: List<String> = emptyList(),
    /** Entities removed via edit mode; excluded from cards, tiles, graphs and averages. */
    val hiddenEntityIds: List<String> = emptyList(),
    /** Optional user order for climate devices/sensors on detail pages. */
    val entityOrder: List<String> = emptyList(),
    val customNames: Map<String, String> = emptyMap(),
    /** Per-climate-device MDI icon slug overriding the default hvac icon. */
    val customIcons: Map<String, String> = emptyMap(),
    /** Page-wide thermostat style, overridden only by entries in [deviceCardStyles]. */
    val defaultDeviceCardStyle: String = "dial",
    /** Page-wide thermostat width, overridden only by entries in [deviceCardWidths]. */
    val defaultDeviceCardWidth: String = "half",
    /** Legacy per-device style overrides; the page-wide default is a thermostat dial. */
    val deviceCardStyles: Map<String, String> = emptyMap(),
    /** Per-device width on the main page: "full", "half", or "third". */
    val deviceCardWidths: Map<String, String> = emptyMap(),
    /** Per-device shape on the main page: "standard" (default) or "square". */
    val deviceCardShapes: Map<String, String> = emptyMap(),
    /** Thermostat dialog settings keyed by climate entity id. Kept here, once per thermostat, so the
     *  dialog is the same whichever surface opens it: a button, a header pill, a tile, the Climate
     *  view or a room's climate control. */
    val dialogSettings: Map<String, HKIClimateDialogSettings> = emptyMap(),
    /** The user's own buttons, one row at the top of the Climate view's Thermostats section. */
    val thermostatButtons: List<HKIActionButton> = emptyList(),
    /** Custom buttons of thermostat dialogs, keyed by climate entity id and shared by every surface
     *  just like [dialogSettings]. An empty list means the user removed them all. */
    val dialogButtons: Map<String, List<HKIActionButton>> = emptyMap()
)

/** How one thermostat's dialog looks and what it offers (see [HKIClimateConfig.dialogSettings]). */
@Serializable
data class HKIClimateDialogSettings(
    /** "slider" or "dial"; null leaves it to the surface (a dial on the Climate view, else a slider). */
    val dialogControl: String? = null,
    /** Step used by the + / - buttons; null follows the entity's target_temp_step. */
    val stepSize: Double? = null,
    /** Separate sensors graphed in the dialog's Activity view. */
    val temperatureSensorEntityId: String? = null,
    val humiditySensorEntityId: String? = null,
    /** On/off radiator fans (switch, fan or input_boolean entities) shown as toggles in the dialog. */
    val radiatorFanEntityIds: List<String> = emptyList()
) {
    val isEmpty: Boolean
        get() = dialogControl == null && stepSize == null && temperatureSensorEntityId.isNullOrBlank() &&
            humiditySensorEntityId.isNullOrBlank() && radiatorFanEntityIds.isEmpty()

    /** Sensors to graph in the Activity view, in display order. */
    val graphEntityIds: List<String>
        get() = listOfNotNull(temperatureSensorEntityId, humiditySensorEntityId).filter { it.isNotBlank() }
}

/** Entity bindings for the Energy dashboard's power-flow visualization. All optional. */
@Serializable
data class HKIEnergyConfig(
    /** Start with no inferred energy entities; only explicit selections are shown. */
    val manualOnly: Boolean = false,
    /** True after importing Home Assistant's Energy dashboard preferences; disables class-wide discovery. */
    val usesHomeAssistantEnergyPreferences: Boolean = false,
    /** Migration marker: the HA import also resolved source statistics to their related device entities. */
    val hasImportedRelatedEntities: Boolean = false,
    val solarPowerEntityId: String? = null,
    val gridPowerEntityId: String? = null,
    val homePowerEntityId: String? = null,
    val batteryPowerEntityId: String? = null,
    val solarEnergyEntityId: String? = null,
    val gridImportEntityId: String? = null,
    val gridExportEntityId: String? = null,
    val energyCostEntityId: String? = null,
    val gridCarbonFootprintEntityId: String? = null,
    val batteryEntityId: String? = null,
    val solarForecastEntityId: String? = null,
    val gasEntityId: String? = null,
    val gasCostEntityId: String? = null,
    /** District/city-heating energy meter. Typically reported in J, MJ, or GJ. */
    val cityHeatingEntityId: String? = null,
    /** Optional live district-heating power/flow sensor. */
    val cityHeatingCurrentEntityId: String? = null,
    val cityHeatingCostEntityId: String? = null,
    val waterEntityId: String? = null,
    val waterCostEntityId: String? = null,
    /** Optional user order for the cards on the main Energy page. */
    val cardOrder: List<String> = emptyList(),
    val customNames: Map<String, String> = emptyMap(),
    /** Power sensors the user tracks as individual devices (shown under Top consumers). */
    val deviceEntityIds: List<String> = emptyList(),
    /** Energy-counter sensors the user adds to Device energy. */
    val energyDeviceEntityIds: List<String> = emptyList(),
    /** Individual water meters configured in Home Assistant's Energy dashboard. */
    val waterDeviceEntityIds: List<String> = emptyList(),
    /** Auto-discovered device_class=power sensors explicitly removed by the user. */
    val hiddenPowerDeviceEntityIds: List<String> = emptyList(),
    /** Auto-discovered device_class=energy sensors explicitly removed by the user. */
    val hiddenEnergyDeviceEntityIds: List<String> = emptyList(),
    /** Individual water meters explicitly removed by the user. */
    val hiddenWaterDeviceEntityIds: List<String> = emptyList(),
    // HA-style electricity sensors (P1 meter): per-phase power and tariff-split energy counters.
    val powerPhase1EntityId: String? = null,
    val powerPhase2EntityId: String? = null,
    val powerPhase3EntityId: String? = null,
    // Per-phase current (A) and voltage (V), shown on the Electricity tab.
    val currentPhase1EntityId: String? = null,
    val currentPhase2EntityId: String? = null,
    val currentPhase3EntityId: String? = null,
    val voltagePhase1EntityId: String? = null,
    val voltagePhase2EntityId: String? = null,
    val voltagePhase3EntityId: String? = null,
    // Live flow rates for the Gas/Water tiles (falls back to today's total when unset).
    val gasCurrentEntityId: String? = null,
    val waterCurrentEntityId: String? = null,
    val gridImportTariff1EntityId: String? = null,
    val gridImportTariff2EntityId: String? = null,
    val gridExportTariff1EntityId: String? = null,
    val gridExportTariff2EntityId: String? = null,
    /**
     * Meters each phase on its own instead of netting the connection as a whole. A three-phase
     * house with solar on a single phase feeds back on that phase while still drawing on the other
     * two, so import and export are live at the same moment — something a single net figure cannot
     * express. Off by default; the per-phase slots below only apply while this is on.
     */
    val perPhaseGridFlow: Boolean = false,
    // Per-phase live import/export power (both positive, as P1/DSMR meters report them).
    val gridImportPhase1EntityId: String? = null,
    val gridImportPhase2EntityId: String? = null,
    val gridImportPhase3EntityId: String? = null,
    val gridExportPhase1EntityId: String? = null,
    val gridExportPhase2EntityId: String? = null,
    val gridExportPhase3EntityId: String? = null,
    // Extended solar sensors + multi-entity forecast (like HA's energy dashboard).
    val solarLast7DaysEntityId: String? = null,
    val solarLifetimeEntityId: String? = null,
    val solarForecastEntityIds: List<String> = emptyList(),
    /** Home Assistant solar forecast config-entry ids used by energy/solar_forecast. */
    val solarForecastConfigEntryIds: List<String> = emptyList(),
    /** HA device whose entities (per-inverter sensors) are listed on the Solar page. */
    val solarDeviceId: String? = null,
    // Source devices per category: picking one auto-fills the matching entity fields.
    val electricityDeviceId: String? = null,
    val batteryDeviceId: String? = null,
    val carbonDeviceId: String? = null,
    val gasDeviceId: String? = null,
    val cityHeatingDeviceId: String? = null,
    val waterDeviceId: String? = null,
    /**
     * Currency for the cost stats on the Energy view: an ISO-4217 code ("EUR", "SEK") or a bare
     * symbol. Null/blank means automatic — the cost sensor's own `unit_of_measurement` decides,
     * and the device region is the last resort.
     */
    val currencyCode: String? = null,
    /** Energy sensor roles explicitly changed by the user; source-device guesses must preserve them. */
    val customizedEntityRoles: Set<String> = emptySet()
)

/**
 * One visibility rule. A button, badge, or widget holds a list of these. Each block after the first
 * stores its AND/OR connector, so time, entity, and person rules can be mixed in one expression.
 *
 * [type] selects which fields apply: [VISIBILITY_TYPE_TIME] uses [start]/[end]/[rangeMode]/
 * [recurrence]; [VISIBILITY_TYPE_ENTITY] uses [entityId]/[state]/[negate];
 * [VISIBILITY_TYPE_PERSON] uses [userId]/[negate] to match the signed-in Home Assistant user.
 */
@Serializable
data class HKIVisibilityCondition(
    val type: String = VISIBILITY_TYPE_ENTITY,
    /** Operator joining this block to the previous one. Null preserves the legacy global match mode. */
    val connector: String? = null,
    /** Entity rule: passes while [entityId]'s state does (or, with [negate], doesn't) equal [state]. */
    val entityId: String? = null,
    val state: String? = null,
    /** Person rule: Home Assistant user id selected by an admin for a shared dashboard. */
    val userId: String? = null,
    val negate: Boolean = false,
    /** Time rule: ISO-8601 local date-time bounds, same semantics as the legacy flat fields. */
    val start: String? = null,
    val end: String? = null,
    val rangeMode: String = "show",
    val recurrence: String = "none",
)

const val VISIBILITY_TYPE_ENTITY = "entity"
const val VISIBILITY_TYPE_TIME = "time"
const val VISIBILITY_TYPE_PERSON = "person"
const val VISIBILITY_CONNECTOR_AND = "and"
const val VISIBILITY_CONNECTOR_OR = "or"
/** Every block must pass. */
const val VISIBILITY_MATCH_ALL = "all"
/** At least one block must pass. */
const val VISIBILITY_MATCH_ANY = "any"

@Serializable
sealed class HKIRoomWidget {
    abstract val id: String
    abstract val width: String
    /** Whole-widget visibility: the same hide/schedule/recurrence rule buttons and badges use (see
     * [HKIButtonConfig.hidden] and friends, evaluated by `isVisibleAt`/`isWidgetVisibleNow`). */
    abstract val isHidden: Boolean
    abstract val visibilityStart: String?
    abstract val visibilityEnd: String?
    abstract val visibilityRangeMode: String
    abstract val visibilityRecurrence: String
    /** Optional entity-state condition, same semantics as [HKIButtonConfig.visibilityConditionEntityId]. */
    abstract val visibilityConditionEntityId: String?
    abstract val visibilityConditionState: String?
    abstract val visibilityConditionNegate: Boolean
    /** Combinable visibility rules; supersedes the flat fields above, which are kept so dashboards
     * saved before blocks existed keep working (see `normalizedVisibilityConditions`). */
    abstract val visibilityConditions: List<HKIVisibilityCondition>
    abstract val visibilityMatch: String
}

@Serializable
@SerialName("button_stack")
data class HKIButtonStack(
    override val id: String,
    override val width: String = "full",
    val title: String? = null,
    val icon: String? = null,
    val entityIds: List<String> = emptyList(),
    val columns: Int = 2,
    val showBadge: Boolean = true,
    /** Used by standalone-style widgets such as Adaptive Lighting to hide their heading. */
    val showName: Boolean = true,
    /** Whether the stack's heading text and icon appear.
     *
     * Both default on, so a stack saved before these existed looks exactly as it did — a blank
     * title still shows nothing. They exist because clearing the text field was previously the
     * only way to get a heading-less stack, which hid that such a thing was even possible. */
    val showTitle: Boolean = true,
    val showTitleIcon: Boolean = true,
    /** Centres the heading's icon and text instead of aligning them to the left edge. */
    val centerTitle: Boolean = false,
    val isSquare: Boolean = true,
    val cornerRadius: Int = 28,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    /**
     * Forces every button in this stack to render icon-only, so a stack of twenty buttons does not
     * need the switch flipped twenty times. An override rather than a default, because a button's
     * own `iconOnly = false` cannot be told apart from "never set".
     */
    val childIconOnly: Boolean = false,
    /** Which elements this stack's buttons may show, so a stack of twenty need not be set twenty
     *  times. These mask the buttons' own switches rather than overriding them: turning one off
     *  here turns it off for every child, while leaving it on lets each button decide. There is no
     *  third state to mean "unset", and a mask gets the useful direction without inventing one. */
    val childShowIcon: Boolean = true,
    val childShowName: Boolean = true,
    val childShowState: Boolean = true,
    /** Icon size handed down to this stack's buttons; a button's own size still wins. */
    val childIconSize: Int = ICON_SIZE_AUTO,
    val collapsible: Boolean = true,
    val defaultCollapsed: Boolean = false,
    val isCollapsed: Boolean? = null,
    val stackType: String = "buttons",
    val cameraUrls: List<String> = emptyList(),
    val cameraAspectRatio: Float = 16f / 9f,
    /** Empty preserves the legacy isSquare behavior; otherwise "standard", "square", or "tile". */
    val buttonStyle: String = "",
    val buttonConfigs: Map<String, HKIButtonConfig> = emptyMap(),
    /** Adaptive Lighting config-entry ids exposed by an `adaptive_lighting` stack.
     * Empty means every installed profile; auto-generated room widgets always store an explicit
     * room-scoped list so they cannot operate profiles from another area. */
    val adaptiveLightingProfileIds: List<String> = emptyList(),
    /** Prevents auto-generated room widgets from exposing profiles outside their imported room. */
    val adaptiveLightingRoomScoped: Boolean = false,
    /** "full" shows every control; "double_row" keeps only identity and the two action buttons. */
    val adaptiveLightingLayout: String = "full",
    /** Centers the Adapt now / Pause action row in either Adaptive Lighting layout. */
    val adaptiveLightingCenterActions: Boolean = false
) : HKIRoomWidget()

@Serializable
@SerialName("swiping_stack")
data class HKISwipingStack(
    override val id: String,
    override val width: String = "full",
    /** Optional visible heading; null keeps the legacy header-free presentation outside edit mode. */
    val title: String? = null,
    /** Optional Material Design Icon slug displayed beside the heading. */
    val icon: String? = null,
    val widgets: List<HKIRoomWidget> = emptyList(),
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    val isSquare: Boolean = false,
    val cornerRadius: Int = 28,
    val collapsible: Boolean = true,
    val defaultCollapsed: Boolean = false,
    val isCollapsed: Boolean? = null,
    val autoplay: Boolean = true,
    val autoplayIntervalSeconds: Int = 3,
    val animationDurationMs: Int = 450,
    val animation: String = "swipe"
) : HKIRoomWidget()

@Serializable
@SerialName("empty_stack")
data class HKIEmptyStack(
    override val id: String,
    override val width: String = "full",
    /** Optional visible heading. Null preserves the legacy "Empty Stack" label. */
    val title: String? = null,
    /** Optional Material Design Icon slug displayed beside the heading. */
    val icon: String? = null,
    val widgets: List<HKIRoomWidget> = emptyList(),
    val columns: Int = 2,
    val showBadge: Boolean = true,
    val isSquare: Boolean = true,
    val cornerRadius: Int = 28,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    val collapsible: Boolean = true,
    val defaultCollapsed: Boolean = false,
    val isCollapsed: Boolean? = null
) : HKIRoomWidget()

@Serializable
@SerialName("single_entity")
data class HKISingleEntityWidget(
    override val id: String,
    override val width: String = "full",
    val entityId: String,
    val kind: String = "button",       // "button" | "camera" | "vacuum"
    val isSquare: Boolean = kind != "camera",
    val cornerRadius: Int = 28,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    val cameraAspectRatio: Float = 16f / 9f,
    /** Empty preserves the legacy isSquare behavior; otherwise "standard", "square", or "tile". */
    val buttonStyle: String = "",
    val config: HKIButtonConfig = HKIButtonConfig()
) : HKIRoomWidget()

/** Icon size sentinel: pick a size from how many columns the button's stack is showing. */
const val ICON_SIZE_AUTO = 0

/**
 * Square button whose icon is centred on both axes above the name and state.
 *
 * A fourth option beside Standard/Square/Tile rather than a set of per-element alignment
 * controls: those were tried and were more fiddly than the one arrangement anyone actually
 * wanted. The card is square exactly as `Square` is; what differs is that the icon owns the space
 * above the text and sits in the middle of it, so a grid of these reads as a keypad.
 */
const val BUTTON_STYLE_CENTERED = "centered"

/** The value the first attempt at this layout was stored under, before it was reworked. Buttons
 *  saved during that build still carry it, so it is read as [BUTTON_STYLE_CENTERED]. */
private const val LEGACY_STYLE_CENTERED = "compact"

/**
 * How one button actually draws: its shape, and where each element sits inside it.
 *
 * Two legacy inputs are folded in here rather than migrated destructively, because nothing
 * rewrites a stored dashboard on read and a family-shared one is not ours to rewrite at all:
 * [HKIButtonConfig.iconOnly] from before name/state could be hidden individually, and the
 * short-lived `"compact"` style from the build where centring was a shape. Both mean the same
 * thing — icon alone, centred — so both resolve to it.
 */
data class ButtonLayout(
    /** The face to draw on: "standard", "square" or "tile". Centred is not one of these — it is a
     *  square face with a different arrangement inside, which [centered] carries. */
    val shape: String,
    /** Icon centred on both axes above the text, rather than sitting at the top-left. */
    val centered: Boolean,
    val showIcon: Boolean,
    val showName: Boolean,
    val showState: Boolean,
) {
    /** True when the icon has the card to itself, which is what the old icon-only switch produced
     *  and what the tile layout needs to know to centre its glyph. */
    val iconOnly: Boolean get() = showIcon && !showName && !showState
}

private fun shapeFrom(style: String, isSquare: Boolean): String = when {
    // Centred is square plus an arrangement; the shape underneath it is a square card.
    style == BUTTON_STYLE_CENTERED || style == LEGACY_STYLE_CENTERED -> "square"
    style.isNotBlank() -> style
    isSquare -> "square"
    else -> "standard"
}

private fun isCentered(style: String): Boolean =
    style == BUTTON_STYLE_CENTERED || style == LEGACY_STYLE_CENTERED

/**
 * Layout for a button inside a stack.
 *
 * The stack decides the shape and masks which elements its children may show; the child decides
 * the rest. The stack's legacy `childIconOnly`, and the child's own legacy `iconOnly`, both mean
 * "icon alone, centred" and are honoured here rather than migrated — nothing rewrites a stored
 * dashboard on read, and a family-shared one is not ours to rewrite at all.
 */
fun resolvedButtonLayout(stack: HKIButtonStack, config: HKIButtonConfig?): ButtonLayout {
    val shape = shapeFrom(stack.buttonStyle, stack.isSquare)
    val legacyIconOnly = stack.childIconOnly || config?.iconOnly == true
    if (legacyIconOnly) {
        return ButtonLayout(shape, centered = true, showIcon = true, showName = false, showState = false)
    }
    return ButtonLayout(
        shape = shape,
        centered = isCentered(stack.buttonStyle),
        showIcon = stack.childShowIcon && (config?.showIcon ?: true),
        showName = stack.childShowName && (config?.showName ?: true),
        showState = stack.childShowState && (config?.showState ?: true),
    )
}

/** Layout for a standalone single-entity button. */
fun resolvedButtonLayout(widget: HKISingleEntityWidget): ButtonLayout {
    val shape = shapeFrom(widget.buttonStyle, widget.isSquare)
    if (widget.config.iconOnly) {
        return ButtonLayout(shape, centered = true, showIcon = true, showName = false, showState = false)
    }
    return ButtonLayout(
        shape = shape,
        centered = isCentered(widget.buttonStyle),
        showIcon = widget.config.showIcon,
        showName = widget.config.showName,
        showState = widget.config.showState,
    )
}

/**
 * Glyph size for an icon-only button.
 *
 * A fixed 40dp reads well at one or two columns but overflows a narrow button, which is what made
 * icon-only unusable in the six-column custom popups. Sizes cascade: the button's own setting wins,
 * then the stack's default for its children, then the column-derived size below.
 */
fun iconOnlyIconSizeDp(
    buttonIconSize: Int = ICON_SIZE_AUTO,
    stackIconSize: Int = ICON_SIZE_AUTO,
    columns: Int = 1
): Int {
    if (buttonIconSize > ICON_SIZE_AUTO) return buttonIconSize
    if (stackIconSize > ICON_SIZE_AUTO) return stackIconSize
    return when (columns.coerceAtLeast(1)) {
        1, 2 -> 40
        3 -> 34
        4 -> 28
        5 -> 24
        else -> 20
    }
}

@Serializable
data class HKIButtonConfig(
    val name: String? = null,
    val icon: String? = null,
    /** Leaves this button out of the room's automatic counters. The Lights and Devices counters
     *  tally every light and switch shown in a room, which is right until a room contains one that
     *  is not really part of it — a TV backlight, a server-rack fan, a switch that drives something
     *  in another room entirely. Hiding the button would remove the control too; this keeps it and
     *  only stops it being counted. */
    val excludeFromCounters: Boolean = false,
    // Per-icon animation override: "auto" (follow the global setting + domain default), "off",
    // or a forced effect: "glow", "spin", "pulse".
    val iconAnimation: String = "auto",
    /** When set, the button's secondary line shows this entity attribute's value instead of the
     *  state. Null shows the state (the default). */
    val stateAttribute: String? = null,
    /** Optional unit suffix appended to the shown attribute value (e.g. "°C", "%", "W", "kW"). */
    val stateUnit: String? = null,
    /** Power sensor shown at the end of the state line ("300W"). Null: not chosen yet, so the
     *  settings offer a PowerCalc/same-device match; blank: the user chose none. */
    val powerEntityId: String? = null,
    /** Renders the shown value (state or attribute) as a live descending countdown, for entities
     *  whose value is a completion timestamp (washer/dryer/dishwasher "finished at" time). */
    val stateAsTimer: Boolean = false,
    /** Optional machine/operation-state entity gating [stateAsTimer]: some integrations keep a stale
     *  future completion time while the appliance is off, so the timer only shows when this entity
     *  reads as running. Null means gate on the timestamp alone. */
    val timerStateEntityId: String? = null,
    /** Optional fan / select / input_select entity that supplies a humidifier's speed options in its
     *  dialog (its modes then live in the dialog's nav bar). */
    val humidifierFanEntityId: String? = null,
    /** Optional HA device whose related entities auto-fill [humidifierAuxEntityIds]. */
    val humidifierDeviceId: String? = null,
    /** Auxiliary humidifier entities shown in its dialog, keyed by slot
     *  (current_humidity, tank_level, pm25, error, bucket_full, clean_filter, defrost, ionizer,
     *  pump, sleep, beep). Auto-filled from [humidifierDeviceId] or set manually. */
    val humidifierAuxEntityIds: Map<String, String> = emptyMap(),
    /** Per-item visibility inside a multi-item widget. [hidden] hides it until unhidden. When
     * [visibilityStart]/[visibilityEnd] (ISO-8601 local date-time, e.g. "2026-12-24T00:00") are set,
     * [visibilityRangeMode] decides whether that window is when the item is shown ("show") or hidden
     * ("hide") — e.g. a Christmas button set to "show" for 24–26 Dec. */
    val hidden: Boolean = false,
    val visibilityStart: String? = null,
    val visibilityEnd: String? = null,
    val visibilityRangeMode: String = "show",
    /** How the window repeats: "none" (the exact dates), or "daily"/"weekly"/"monthly"/"yearly",
     * where only the relevant part of the bounds matters (e.g. yearly ignores the year, so a
     * Christmas button recurs every 24–26 Dec). */
    val visibilityRecurrence: String = "none",
    /** Optional entity-state condition, like a Home Assistant conditional card: when
     * [visibilityConditionEntityId] is set, this item is also gated on whether that entity's current
     * state does/doesn't equal [visibilityConditionState], per [visibilityConditionNegate].
     * Combines (AND) with the hidden/schedule rule above. */
    val visibilityConditionEntityId: String? = null,
    val visibilityConditionState: String? = null,
    val visibilityConditionNegate: Boolean = false,
    /** Combinable visibility rules; supersedes the flat fields above, which are kept so items saved
     * before blocks existed keep working (see `normalizedVisibilityConditions`). */
    val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    /** Superseded by [showName]/[showState] plus centred alignment. Kept because dashboards saved
     *  before those existed still carry it, including family dashboards published from a phone
     *  that has not updated yet; [resolvedButtonLayout] is what reconciles them. */
    val iconOnly: Boolean = false,
    /** Which of the button's three elements are drawn. All on by default; hiding the name and the
     *  state is what the old icon-only switch did, and that is now two of these plus an icon size. */
    val showIcon: Boolean = true,
    val showName: Boolean = true,
    val showState: Boolean = true,
    /** Icon-only glyph size in dp. [ICON_SIZE_AUTO] scales it to the stack's column count. */
    val iconSize: Int = ICON_SIZE_AUTO,
    /** Light-only Google Home-style full-height brightness control. */
    val showBrightnessSlider: Boolean = false,
    val cameraUrl: String? = null,
    val cameraRefreshInterval: Int = 5,
    val isCustomUrl: Boolean = false,
    val tapAction: String = "toggle",
    val doubleTapAction: String = "more_info",
    val holdAction: String = "more_info",
    // Structured action overrides (win over the legacy string fields above when non-null).
    val tapActionEx: HKIAction? = null,
    val holdActionEx: HKIAction? = null,
    val doubleTapActionEx: HKIAction? = null,
    // User-added quick-access buttons for this button's dialog nav bar.
    val customButtons: List<HKIActionButton> = emptyList(),
    val lockEnabled: Boolean = false,
    val lockUnlockMode: String = "double_tap", // "double_tap" | "pin"
    val lockPin: String? = null,
    val lockRelockSeconds: Int = 30,
    // Lock buttons: an optional door/contact sensor whose open state turns the lock card red.
    val doorEntityId: String? = null,
    // Vacuum buttons: how the button renders and which map/battery entities to pull from.
    val vacuumDisplayMode: String = "static",   // "static" | "camera" | "external"
    val vacuumDeviceId: String? = null,
    val vacuumMapEntityId: String? = null,
    val vacuumBatteryEntityId: String? = null,
    val vacuumWaterEntityId: String? = null,
    val vacuumEmptyBinEntityId: String? = null,
    val vacuumImageUrl: String? = null,
    // Climate buttons: optional separate temp/humidity sensors, graphed in the entity's Activity tab.
    val climateTempSensorEntityId: String? = null,
    val climateHumiditySensorEntityId: String? = null,
    /** Climate dialog control: "slider" (default) or "dial". */
    val climateDialogControl: String = "slider",
    /** Step used by the climate dialog's + / - buttons; null follows the entity's target_temp_step. */
    val climateStepSize: Double? = null,
    // Weather stack items: each item is a weather card with its own style/entity/image.
    val weatherStyle: String? = null,           // "current" | "forecast" | "hourly" | "wind" | "rainmap"
    val weatherEntityId: String? = null,        // null = app's default weather entity
    val weatherImageUrl: String? = null          // rainmap style: external radar/rain map image URL
)

@Serializable
@SerialName("subtitle")
data class HKISubtitleWidget(
    override val id: String,
    override val width: String = "full",
    val text: String,
    val icon: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL
) : HKIRoomWidget()

/** One card from the Energy view, embeddable on any page. cardKey selects the card (see
 *  energyCardCatalog in EnergyScreen). Data always reflects "today". */
@Serializable
@SerialName("energy_card")
data class HKIEnergyCardWidget(
    override val id: String,
    override val width: String = "full",
    val cardKey: String = "house",
    val title: String? = null,
    val icon: String? = null,
    val cornerRadius: Int = 28,
    val backgroundUrl: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    /** Per-card entity bindings; null inherits the Energy view's settings. */
    val energyConfig: HKIEnergyConfig? = null
) : HKIRoomWidget()

/** A stack of energy cards, collapsible like the other stacks. */
@Serializable
@SerialName("energy_stack")
data class HKIEnergyStack(
    override val id: String,
    override val width: String = "full",
    val title: String? = null,
    val icon: String? = null,
    val cardKeys: List<String> = emptyList(),
    val cornerRadius: Int = 28,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    val collapsible: Boolean = true,
    val defaultCollapsed: Boolean = false,
    val isCollapsed: Boolean? = null,
    /** Entity bindings applied to every card in the stack; null inherits the Energy view's settings. */
    val energyConfig: HKIEnergyConfig? = null
) : HKIRoomWidget()

/** One card from the Climate view, embeddable on any page. cardKey selects the card (see
 *  climateCardCatalog in ClimateScreen). */
@Serializable
@SerialName("climate_card")
data class HKIClimateCardWidget(
    override val id: String,
    override val width: String = "full",
    val cardKey: String = "hero",
    val title: String? = null,
    val icon: String? = null,
    val cornerRadius: Int = 28,
    val isSquare: Boolean = false,
    val backgroundUrl: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    /** Per-card entities; empty inherits the Climate view's auto-discovered entities. */
    val entityIds: List<String> = emptyList()
) : HKIRoomWidget()

/** A stack of climate cards, collapsible like the energy stack. */
@Serializable
@SerialName("climate_stack")
data class HKIClimateStack(
    override val id: String,
    override val width: String = "full",
    val title: String? = null,
    val icon: String? = null,
    val cardKeys: List<String> = emptyList(),
    val cornerRadius: Int = 28,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    val collapsible: Boolean = true,
    val defaultCollapsed: Boolean = false,
    val isCollapsed: Boolean? = null,
    /** Entities applied to every card in the stack; empty inherits the Climate view's discovery. */
    val entityIds: List<String> = emptyList()
) : HKIRoomWidget()

/** Media player tile that uses the current album art (entity_picture) as its background. */
@Serializable
@SerialName("media_player")
data class HKIMediaPlayerWidget(
    override val id: String,
    override val width: String = "full",
    val entityId: String,
    val title: String? = null,
    val icon: String? = "speaker",
    val isSquare: Boolean = false,
    val cornerRadius: Int = 28,
    /** Optional background image (URL or HA path); drawn behind the card content. */
    val backgroundUrl: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL
) : HKIRoomWidget()

/** History graph for one or more (numeric) sensors, drawn as lines or bars. */
@Serializable
@SerialName("sensor_graph")
data class HKISensorGraphWidget(
    override val id: String,
    override val width: String = "full",
    val entityIds: List<String> = emptyList(),
    val title: String? = null,
    val icon: String? = null,
    /** "line" = temperature-style line graph, "bar" = energy-style bars. */
    val style: String = "line",
    /** History window in hours (see HistoryRangeOptions). */
    val hours: Int = 24,
    val isSquare: Boolean = false,
    val cornerRadius: Int = 28,
    val backgroundUrl: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    /** Per-line visibility (hide/schedule/condition), keyed by entity id — same rule shape and
     * evaluator as [HKIButtonStack.buttonConfigs]. */
    val itemConfigs: Map<String, HKIButtonConfig> = emptyMap()
) : HKIRoomWidget()

/** A collapsible stack of sensor graphs, like the energy/climate stacks. */
@Serializable
@SerialName("sensor_graph_stack")
data class HKISensorGraphStack(
    override val id: String,
    override val width: String = "full",
    val title: String? = null,
    val icon: String? = null,
    val graphs: List<HKISensorGraphWidget> = emptyList(),
    val cornerRadius: Int = 28,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    val collapsible: Boolean = true,
    val defaultCollapsed: Boolean = false,
    val isCollapsed: Boolean? = null
) : HKIRoomWidget()

/** Free-form card whose contents are written in markdown (headings, lists, bold, links, ...). */
@Serializable
@SerialName("markdown")
data class HKIMarkdownWidget(
    override val id: String,
    override val width: String = "full",
    val content: String = "",
    val isSquare: Boolean = false,
    val cornerRadius: Int = 28,
    val backgroundUrl: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL
) : HKIRoomWidget()

/**
 * A clock face, analog or digital, in one of seven styles each.
 *
 * The styles are deliberately data rather than separate widget types: they change how the same
 * time is drawn and nothing else, so a user switching from Roman to Minimal keeps every other
 * setting they had chosen.
 */
@Serializable
@SerialName("clock")
data class HKIClockWidget(
    override val id: String,
    override val width: String = "full",
    val title: String? = null,
    /** "analog" or "digital". */
    val mode: String = CLOCK_MODE_ANALOG,
    /** One of [CLOCK_ANALOG_STYLES] or [CLOCK_DIGITAL_STYLES], depending on [mode]. */
    val analogStyle: String = "classic",
    val digitalStyle: String = "plain",
    /** Digital only; analog faces have no am/pm to show. */
    val use24Hour: Boolean = true,
    val showSeconds: Boolean = false,
    val showDate: Boolean = true,
    val showDayName: Boolean = true,
    val showYear: Boolean = false,
    /** Blank means the device's own zone. An IANA id ("Europe/Amsterdam") otherwise. */
    val timeZoneId: String? = null,
    /**
     * Package of the app the alarm dialog opens. Null asks the system for whichever app handles
     * ACTION_SHOW_ALARMS — which on some phones is nothing at all, so it can be pinned to a real
     * installed app instead.
     */
    val clockAppPackage: String? = null,
    val isSquare: Boolean = true,
    val cornerRadius: Int = 28,
    val backgroundUrl: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL
) : HKIRoomWidget()

const val CLOCK_MODE_ANALOG = "analog"
const val CLOCK_MODE_DIGITAL = "digital"

/** Face designs, in the order the settings dialog offers them. */
val CLOCK_ANALOG_STYLES = listOf(
    "classic", "minimal", "roman", "railway", "bauhaus", "neon", "skeleton"
)
val CLOCK_DIGITAL_STYLES = listOf(
    "plain", "segment", "mono", "flip", "outline", "stacked", "dots"
)

@Serializable
@SerialName("iframe")
data class HKIIframeWidget(
    override val id: String,
    override val width: String = "full",
    val url: String = "",
    val title: String? = null,
    val icon: String? = null,
    /** Widget height as an aspect ratio of its width, like the camera widget (1:1, 4:3, 16:9, tall). */
    val aspectRatio: Float = 16f / 9f,
    val cornerRadius: Int = 28,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL
) : HKIRoomWidget()

@Serializable
@SerialName("weather")
data class HKIWeatherWidget(
    override val id: String,
    override val width: String = "full",
    val entityId: String? = null,   // null = use the app's default weather entity
    val style: String = "current",  // "current" | "forecast" | "hourly" | "horizon" | "wind" | "rainmap"
    val imageUrl: String? = null,   // rainmap style: external radar/rain map image URL
    val title: String? = null,
    val icon: String? = null,
    val cornerRadius: Int = 28,
    val backgroundUrl: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL
) : HKIRoomWidget()

@Serializable
@SerialName("calendar")
data class HKICalendarWidget(
    override val id: String,
    override val width: String = "full",
    val entityIds: List<String> = emptyList(),
    val view: String = "agenda",       // "agenda" | "week" | "month"
    val isSquare: Boolean = false,
    val title: String? = null,
    val icon: String? = "calendar-month",
    val cornerRadius: Int = 28,
    val backgroundUrl: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    /** Per-calendar visibility (hide/schedule/condition), keyed by entity id. */
    val itemConfigs: Map<String, HKIButtonConfig> = emptyMap()
) : HKIRoomWidget()

/** Waste collection widget (e.g. Afvalbeheer): waste-type sensors whose state/attributes hold the
 *  next pickup date. The card shows the next collection; tapping opens a dialog with every category
 *  and an optional week-calendar overview. */
@Serializable
@SerialName("waste_collection")
data class HKIWasteCollectionWidget(
    override val id: String,
    override val width: String = "full",
    val entityIds: List<String> = emptyList(),
    /** Optional calendar entity shown as a week overview inside the dialog. */
    val calendarEntityId: String? = null,
    /** How far the dialog's week calendar looks ahead: 7, 14, or 28 days. */
    val calendarDaysAhead: Int = 7,
    val title: String? = "Waste Collection",
    val icon: String? = "trash-can-outline",
    /** "icon" = waste-type MDI icon; "picture" = the sensor's entity_picture. */
    val imageStyle: String = "icon",
    val isSquare: Boolean = false,
    val cornerRadius: Int = 28,
    val backgroundUrl: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    /** Per-category visibility (hide/schedule/condition), keyed by sensor entity id. */
    val itemConfigs: Map<String, HKIButtonConfig> = emptyMap()
) : HKIRoomWidget()

/**
 * "Find my devices": a map of trackable things — phones, watches, tags, cars — built from Home
 * Assistant `device_tracker` (and `person`) entities that report GPS coordinates.
 */
@Serializable
@SerialName("find_devices")
data class HKIFindDevicesWidget(
    override val id: String,
    override val width: String = "full",
    /** `device_tracker.*` / `person.*` entities to plot. */
    val entityIds: List<String> = emptyList(),
    val title: String? = "Find my devices",
    val icon: String? = "map-marker",
    val isSquare: Boolean = false,
    val cornerRadius: Int = 28,
    val backgroundUrl: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    /** Per-device visibility (hide/schedule/condition), keyed by entity id. */
    val itemConfigs: Map<String, HKIButtonConfig> = emptyMap()
) : HKIRoomWidget()

/**
 * Formula 1 race weekend, standings and results, read from the `f1_sensor` custom integration
 * (github.com/Nicxe/f1_sensor).
 *
 * Deliberately stores no entity ids: that integration lets the user pick localized or legacy entity
 * names, so its entity ids are not predictable and can be renamed. The widget finds its sensors
 * through the entity registry by platform and `translation_key`, which is integration-defined and
 * stable. [deviceId] only matters when more than one F1 config entry exists.
 */
@Serializable
@SerialName("f1")
data class HKIF1Widget(
    override val id: String,
    override val width: String = "full",
    /**
     * No longer used. The widget reads every F1 sensor it can find, whichever config entry owns it,
     * because narrowing to one only ever hid data the dialog is there to show. Kept so widgets
     * saved by an earlier build still deserialize.
     */
    @Deprecated("The widget reads all F1 entities; this is ignored.")
    val deviceId: String? = null,
    val title: String? = null,
    val icon: String? = "flag-checkered",
    val isSquare: Boolean = false,
    val cornerRadius: Int = 28,
    val backgroundUrl: String? = null,
    /** Which dialog tab opens first: "next" | "calendar" | "standings" | "grid" | "results" | "live". */
    val defaultTab: String = "next",
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL
) : HKIRoomWidget()

/**
 * A home-lab service card: downloads (SABnzbd, NZBGet, qBittorrent, Transmission), upcoming and
 * recently added media (Sonarr, Radarr, Plex), AdGuard Home or Ombi, picked by [kind].
 *
 * Like [HKIF1Widget] it stores no entity ids. Each kind finds its entities through the entity
 * registry by integration (platform), so renaming an entity or adding a second download client
 * never needs the card to be set up again.
 */
@Serializable
@SerialName("homelab")
data class HKIHomelabWidget(
    override val id: String,
    override val width: String = "full",
    /** [HOMELAB_KIND_DOWNLOADS] | [HOMELAB_KIND_MEDIA] | [HOMELAB_KIND_ADGUARD] | [HOMELAB_KIND_OMBI] |
     *  [HOMELAB_KIND_PLEX_RECENT] | [HOMELAB_KIND_UNIFI] | [HOMELAB_KIND_UNRAID] | [HOMELAB_KIND_NZBHYDRA] | [HOMELAB_KIND_IMMICH]. */
    val kind: String = HOMELAB_KIND_DOWNLOADS,
    val title: String? = null,
    val isSquare: Boolean = false,
    val cornerRadius: Int = 28,
    val backgroundUrl: String? = null,
    /** Integrations (platform names) the user switched off for this card; empty shows all. */
    val hiddenSources: List<String> = emptyList(),
    /** What the card shows, for kinds that offer a choice (UniFi: overview, wifi, devices,
     *  clients, traffic). Null is the kind's default. */
    val displayMode: String? = null,
    /** The item [displayMode] is about, by name (UniFi wifi: the WLAN). Null picks the first. */
    val displayTarget: String? = null,
    /** Kind-specific settings (Immich: source, album or person id, slideshow interval). */
    val options: Map<String, String> = emptyMap(),
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL
) : HKIRoomWidget()

const val HOMELAB_KIND_DOWNLOADS = "downloads"
const val HOMELAB_KIND_MEDIA = "media"
const val HOMELAB_KIND_ADGUARD = "adguard"
const val HOMELAB_KIND_OMBI = "ombi"
const val HOMELAB_KIND_PLEX_RECENT = "plex_recent"
const val HOMELAB_KIND_UNIFI = "unifi"
const val HOMELAB_KIND_UNRAID = "unraid"
const val HOMELAB_KIND_NZBHYDRA = "nzbhydra"
const val HOMELAB_KIND_IMMICH = "immich"
const val HOMELAB_KIND_METUBE = "metube"
const val HOMELAB_KIND_TAUTULLI = "tautulli"
const val HOMELAB_KIND_DUPLICACY = "duplicacy"
const val HOMELAB_KIND_SPOTIFY = "your_spotify"
const val HOMELAB_KIND_STASH = "stash"
const val HOMELAB_KIND_OPENBOOKS = "openbooks"
const val HOMELAB_KIND_CALIBRE_WEB = "calibre_web"
const val HOMELAB_KIND_GITHUB = "github"
/** Uptime Kuma and UptimeRobot monitors. */
const val HOMELAB_KIND_UPTIME = "uptime"
const val HOMELAB_KIND_XBOX = "xbox"
const val HOMELAB_KIND_SPEEDTEST = "speedtest"
/** APC UPS Daemon and Network UPS Tools. */
const val HOMELAB_KIND_UPS = "ups"
const val HOMELAB_KIND_RADIO_BROWSER = "radio_browser"

@Serializable
@SerialName("battery_card")
data class HKIBatteryCardWidget(
    override val id: String,
    override val width: String = "full",
    val title: String? = "Battery Levels",
    val icon: String? = "battery-alert",
    val lowThreshold: Int = 30,
    val useBatteryNotes: Boolean = false,
    val isSquare: Boolean = false,
    val cornerRadius: Int = 28,
    val backgroundUrl: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL
) : HKIRoomWidget()

/** Carrier-agnostic parcel widget for PostNL, DHL NL, DPD and GLS integration devices. */
@Serializable
@SerialName("parcels")
data class HKIParcelsWidget(
    override val id: String,
    override val width: String = "full",
    val deviceIds: List<String> = emptyList(),
    /** Optional carrier artwork override per HA device; accepts absolute URLs and HA/local paths. */
    val carrierImageUrls: Map<String, String> = emptyMap(),
    /** Optional display-name override per carrier device. */
    val carrierNames: Map<String, String> = emptyMap(),
    /** Merge selected accounts belonging to the same detected carrier into one carrier tab. */
    val aggregateCarriers: Boolean = false,
    val title: String? = "Parcels",
    val icon: String? = "package-variant-closed",
    val isSquare: Boolean = false,
    val cornerRadius: Int = 28,
    val backgroundUrl: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL,
    /** Per-carrier-account visibility (hide/schedule/condition), keyed by HA device id. */
    val itemConfigs: Map<String, HKIButtonConfig> = emptyMap()
) : HKIRoomWidget()

/** Who may add, check off, edit, or delete items on a [HKITodoWidget]. */
const val TODO_EDIT_EVERYONE = "everyone"
const val TODO_EDIT_SPECIFIC = "specific"
const val TODO_EDIT_ADMIN_ONLY = "admin_only"

/** Items live on the widget and travel with the dashboard, as they always have. */
const val TODO_SYNC_LOCAL = "local"

/** Items come from a TidyShop family connector this device is enrolled with. */
const val TODO_SYNC_TIDYSHOP = "tidyshop"

/** One line item on a [HKITodoWidget]. */
@Serializable
data class HKITodoItem(
    val id: String,
    val text: String,
    val checked: Boolean = false,
    /** Optional free-text note, e.g. a brand or size for a shopping item. */
    val note: String? = null,
    /** Optional quantity label shown beside the text, e.g. "2x" or "1kg". */
    val quantity: String? = null,
    /** Optional grouping label, e.g. a shopping-list aisle ("Produce", "Dairy"). */
    val category: String? = null,
    val priority: String = TODO_ITEM_PRIORITY_NORMAL,
    /** Optional ISO-8601 local date (yyyy-MM-dd) this item is due/needed by. */
    val dueDate: String? = null,
    val addedByUserId: String? = null,
    val addedByName: String? = null,
    val checkedByUserId: String? = null,
    val checkedByName: String? = null
)

const val TODO_ITEM_PRIORITY_LOW = "low"
const val TODO_ITEM_PRIORITY_NORMAL = "normal"
const val TODO_ITEM_PRIORITY_HIGH = "high"

/**
 * Shared todo/shopping list. Items live on the widget itself and sync the same way every other
 * widget does — through the normal dashboard save path, and across devices via the existing
 * shared-dashboard publish/import flow (`HaDashboardSharing`) rather than a bespoke live channel.
 *
 * Editing can be restricted: [editPermission] gates whether a signed-in family member may add,
 * check off, or remove items, evaluated against the [Hki7Identity] the `hki7` companion component
 * reports for the signed-in user. Admins/owners can always edit, matching how every other
 * admin-only feature in this app treats them (see `HaParentalControls`).
 */
@Serializable
@SerialName("todo")
data class HKITodoWidget(
    override val id: String,
    override val width: String = "full",
    val title: String? = null,
    val icon: String? = "format-list-checks",
    /** "todo" | "shopping" — only changes the default title/icon suggested in settings. */
    val listMode: String = "todo",
    val items: List<HKITodoItem> = emptyList(),
    /** User-defined tabs (e.g. "Groceries", "Chores"), in display order. An item's own [HKITodoItem.category]
     *  needs to case-insensitively match one of these to show under that tab; items whose category isn't
     *  in this list any more (its tab was removed) still show under "All". */
    val categories: List<String> = emptyList(),
    /** Which [categories] entry (case-insensitively) is featured on the square hero card — its own
     *  open items show there instead of the plain remaining-count pill. Null shows no hero list;
     *  cleared automatically if that category is removed. */
    val heroCategory: String? = null,
    /** [TODO_EDIT_EVERYONE], [TODO_EDIT_SPECIFIC], or [TODO_EDIT_ADMIN_ONLY]. */
    val editPermission: String = TODO_EDIT_EVERYONE,
    /** HA user ids allowed to edit when [editPermission] is [TODO_EDIT_SPECIFIC]. */
    val editableMemberIds: List<String> = emptyList(),
    /** [TODO_SYNC_LOCAL] (the default) or [TODO_SYNC_TIDYSHOP].
     *
     *  A TidyShop widget renders the family connector's own lists rather than [items], and its
     *  edits go straight to that server. Nothing it shows is stored here, which is deliberate:
     *  shared household data must not be copied into a dashboard that gets published to other
     *  people, and the connector — not this dashboard — owns who may see and change each list. */
    val syncSource: String = TODO_SYNC_LOCAL,
    /** Which TidyShop lists this widget shows, by connector list id. Empty means every list the
     *  enrolled member can reach, so a list added on another phone simply appears. */
    val tidyShopListIds: List<String> = emptyList(),
    /** "manual" (list order) | "alphabetical" | "priority" | "newest". */
    val sortMode: String = "manual",
    val showCompleted: Boolean = true,
    val isSquare: Boolean = false,
    val cornerRadius: Int = 28,
    val backgroundUrl: String? = null,
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL
) : HKIRoomWidget()

/** Fallback for a widget `type` this app build doesn't recognize — e.g. a family dashboard shared by
 *  someone on a newer app version that added a widget type this build predates. The polymorphic
 *  decoder (see the `appJson` default deserializer in PreferencesManager.kt) substitutes this instead
 *  of failing to decode the whole dashboard, so the rest of a shared dashboard still loads on an older
 *  app; this widget itself is simply skipped everywhere it would be rendered, until the app updates. */
@Serializable
@SerialName("unknown")
data class HKIUnknownWidget(
    override val id: String = "",
    override val width: String = "full",
    override val isHidden: Boolean = false,
    override val visibilityStart: String? = null,
    override val visibilityEnd: String? = null,
    override val visibilityRangeMode: String = "show",
    override val visibilityRecurrence: String = "none",
    override val visibilityConditionEntityId: String? = null,
    override val visibilityConditionState: String? = null,
    override val visibilityConditionNegate: Boolean = false,
    override val visibilityConditions: List<HKIVisibilityCondition> = emptyList(),
    override val visibilityMatch: String = VISIBILITY_MATCH_ALL
) : HKIRoomWidget()

/** Whether [userId] (already known non-admin) may add/check/remove items on [this] list. Admins and
 *  owners should be passed as [isAdmin] = true, which always grants edit access. */
fun HKITodoWidget.canEdit(userId: String?, isAdmin: Boolean): Boolean {
    return isAdmin || when (editPermission) {
        TODO_EDIT_ADMIN_ONLY -> false
        TODO_EDIT_SPECIFIC -> userId != null && userId in editableMemberIds
        else -> true
    }
}

/** Identity of the current HA user, as reported by the `hki7/whoami` companion command.
 *  [componentVersion] is null against a component old enough to predate reporting it (0.6.1 or
 *  earlier) — not the same as the component being absent entirely, which is `whoami` returning
 *  null outright. */
data class Hki7Identity(
    val userId: String,
    val name: String,
    val isAdmin: Boolean,
    val isOwner: Boolean,
    val componentVersion: String? = null,
)

/** Metadata for one HA-local backup stored by the `hki7` companion component. */
data class Hki7BackupMeta(
    val id: String,
    val created: String,
    val label: String,
    val size: Int,
)

/** A Home Assistant user, as reported by `hki7/users/list` (admin only). */
data class Hki7User(
    val id: String,
    val name: String,
    val isAdmin: Boolean,
)

/** One HKI install as reported to the `hki7` companion component and read back by an admin.
 *  [userId]/[userName] are the Home Assistant account that device is signed in as, decided by the
 *  component from the authenticated connection rather than by anything the device claims. */
data class Hki7FamilyDevice(
    val userId: String,
    val userName: String,
    val deviceId: String,
    val deviceName: String,
    val appVersion: String,
    val appVersionCode: Int?,
    val osVersion: String?,
    val model: String?,
    val reported: String,
    /** A pending "please update this phone" request from an admin, cleared by the component as
     *  soon as the device reports a version that satisfies it. */
    val nudgeVersionCode: Int? = null,
    val nudgeVersionName: String = "",
)

/** The household's minimum app version, as set by an admin. A null [minVersionCode] means no
 *  requirement — nobody is prompted to update. */
data class Hki7AppUpdatePolicy(
    val minVersionCode: Int?,
    val minVersionName: String,
    val setAt: String,
)

/** What `hki7/device/report` tells a device about the version it is expected to be on. Every field
 *  is null/blank against component 0.7.0, which stored the report but answered with the record
 *  alone — absence therefore means "nothing is being asked of this device". */
data class Hki7DeviceReportResult(
    val requiredVersionCode: Int? = null,
    val requiredVersionName: String = "",
    val nudgeVersionCode: Int? = null,
    val nudgeVersionName: String = "",
)

/** Metadata for a shared dashboard stored by the `hki7` companion component. */
data class Hki7SharedDashboardMeta(
    val id: String,
    val ownerId: String,
    val name: String,
    val updated: String,
    val sharedWith: List<String>,
)

/** A parental-control policy: the view/room identifiers hidden from a given user. */
data class Hki7Policy(
    val hiddenViews: List<String> = emptyList(),
    val hiddenRooms: List<String> = emptyList(),
    /** Individual button entity ids and badge/widget ids hidden from this user, on top of
     * [hiddenViews]/[hiddenRooms]. A button's id is its entity id; a badge's or widget's id is its
     * own [HKIBadge.id]/[HKIRoomWidget.id] (visible in its Appearance settings). */
    val hiddenItemIds: List<String> = emptyList(),
    /** Search allow-list. When either list contains entries, global search only exposes entities
     * matching one of these domains or exact entity ids. Empty lists retain the unrestricted
     * default. */
    val visibleSearchDomains: List<String> = emptyList(),
    val visibleSearchEntityIds: List<String> = emptyList(),
    /** Search deny-list. These matches always win over the allow-list. */
    val hiddenSearchDomains: List<String> = emptyList(),
    val hiddenSearchEntityIds: List<String> = emptyList(),
    /** Whether this user may enter dashboard edit mode at all. */
    val allowEdit: Boolean = true,
    /** When editing is allowed, restrict this user to aesthetic changes (theme, colors, icons,
     * names, wallpaper) and block adding/removing widgets, buttons, and rooms. */
    val aestheticsOnly: Boolean = false,
    /** Whether this user sees the global search action. */
    val showGlobalSearch: Boolean = true,
    /** Whether this user sees the flows (automations) action. */
    val showFlows: Boolean = true,
    /** Whether a family-dashboard subscriber may load a different existing dashboard. */
    val allowDashboardSwitch: Boolean = true,
    /** Whether a family-dashboard subscriber may create or duplicate a dashboard. */
    val allowDashboardCreate: Boolean = true,
    /** Whether this user may manually re-import or clear view data from Home Assistant. */
    val allowReimport: Boolean = true,
    /** This person's room-following settings (see [Hki7RoomFollow]). */
    val roomFollow: Hki7RoomFollow = Hki7RoomFollow(),
    /** Entities and whole domains taken out of this person's event timeline. Subtractive against
     * the household roster an admin curates once for everybody, rather than a per-person
     * allow-list. The component applies these itself before answering `hki7/events/roster`, so a
     * restricted account is never told which ids it is being kept away from. */
    val hiddenEventEntityIds: List<String> = emptyList(),
    val hiddenEventDomains: List<String> = emptyList(),
) {
    val isEmpty: Boolean
        get() = hiddenViews.isEmpty() && hiddenRooms.isEmpty() && hiddenItemIds.isEmpty() &&
            visibleSearchDomains.isEmpty() && visibleSearchEntityIds.isEmpty() &&
            hiddenSearchDomains.isEmpty() && hiddenSearchEntityIds.isEmpty() &&
            allowEdit && !aestheticsOnly && showGlobalSearch && showFlows &&
            allowDashboardSwitch && allowDashboardCreate && allowReimport &&
            roomFollow == Hki7RoomFollow() &&
            hiddenEventEntityIds.isEmpty() && hiddenEventDomains.isEmpty()
}

/**
 * One person's room following, configured by an admin in Family Sharing.
 *
 * [sensorEntityId] is the room-presence sensor tracking that person's phone. ESPresense and HA's
 * `mqtt_room` platform both publish the room name as the sensor's *state*, which is all this needs
 * — no MQTT client, just an ordinary entity read.
 *
 * [stateRooms] holds overrides only. States are matched against the area names first (see
 * `resolveFollowedArea`), so a household whose ESPresense rooms are named after its areas needs no
 * mapping at all.
 */
@Serializable
data class Hki7RoomFollow(
    val sensorEntityId: String? = null,
    val enabled: Boolean = false,
    /** Open the resolved room as soon as the app launches. */
    val openOnLaunch: Boolean = true,
    /** Keep tracking room moves after that initial placement. False means [openOnLaunch] is the
     *  only thing this person's following ever does — no prompts, no silent moves once the app
     *  is already open, matching someone who only wants to be placed in the right room on launch. */
    val continueAfterLaunch: Boolean = true,
    /** Offer to switch views when this person moves to another room. Only consulted while
     *  [continueAfterLaunch] is true. */
    val promptOnMove: Boolean = true,
    /**
     * How long the new room must hold before it counts as a real move. Room-presence sensors flap
     * between adjacent rooms, so without a dwell window the move prompt would fire constantly.
     */
    val dwellSeconds: Int = DEFAULT_DWELL_SECONDS,
    /** Sensor state -> area id, for the states that don't match an area by name. */
    val stateRooms: Map<String, String> = emptyMap()
) {
    /** Following without a sensor is meaningless; the component enforces the same rule. */
    val isActive: Boolean get() = enabled && !sensorEntityId.isNullOrBlank()

    companion object {
        const val DEFAULT_DWELL_SECONDS = 20
        const val MAX_DWELL_SECONDS = 600

        /**
         * Below this a dwell window stops doing its job: the first reading of a new room counts as
         * a move, so the view flips on every flap between adjacent rooms. Enforced when the tracker
         * is built as well as in the settings slider, because a policy written by an older build
         * (or by hand through the component) can still carry a smaller value.
         */
        const val MIN_DWELL_SECONDS = 5
    }
}

/** Outcome of writing a policy through the companion component. */
enum class Hki7PolicySaveResult {
    /** Everything in the policy was stored. */
    SAVED,

    /** The permissions were stored, but the installed component is older than the Visible/Invisible
     *  lists and per-item hiding, so those parts were dropped. Updating HKI 7 Cloud restores them. */
    SAVED_WITHOUT_SEARCH_ACCESS,

    /** Everything else was stored, but the installed component predates room following, so those
     *  settings were dropped. Updating HKI 7 Cloud restores them. */
    SAVED_WITHOUT_ROOM_FOLLOW,

    /** Everything else was stored, but the installed component predates per-person event
     *  visibility, so this person would see the whole household roster. Updating HKI 7 Cloud
     *  restores the restriction. */
    SAVED_WITHOUT_EVENT_ACCESS,

    /** Nothing was stored (not an admin, component absent, or offline). */
    FAILED;

    val isSaved: Boolean get() = this != FAILED
}

/** Whether an entity may appear in global search for this policy. An explicit invisible match
 * takes precedence over a visible match.
 *
 * This governs entity **lists** only — global search and the pickers built on it. Dashboard buttons
 * and badges are never hidden by it: an item disappears for a person only when it is named in
 * [Hki7Policy.hiddenItemIds] or by that item's own per-person visibility rule. */
fun Hki7Policy.canSearchEntity(entityId: String): Boolean {
    val domain = entityId.substringBefore('.')
    val hasAllowList = visibleSearchDomains.isNotEmpty() || visibleSearchEntityIds.isNotEmpty()
    val allowed = !hasAllowList || domain in visibleSearchDomains || entityId in visibleSearchEntityIds
    return allowed && domain !in hiddenSearchDomains && entityId !in hiddenSearchEntityIds
}
