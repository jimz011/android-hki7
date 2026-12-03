package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.data.orderedBy

import androidx.annotation.StringRes
import com.jimz011apps.hki7.R

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HKIButtonConfig
import com.jimz011apps.hki7.data.HKIButtonStack
import com.jimz011apps.hki7.data.HKIPageConfig
import com.jimz011apps.hki7.data.HKISecurityConfig
import com.jimz011apps.hki7.data.withDisplayName
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.localizedStateLabel
import com.jimz011apps.hki7.ui.components.*
import com.jimz011apps.hki7.ui.components.surfaceGradient
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale
import kotlin.math.min

private const val SECURITY_PAGE_KEY = "security"
private val SecurityBlue = Color(0xFF4A90E2)
private val SafeGreen = Color(0xFF43A047)
private val AlertRed = Color(0xFFEF5350)
private val WarningOrange = Color(0xFFFF9800)
private val PresencePurple = Color(0xFF7E57C2)
private val SecurityWindowWarm = Color(0xFFFFDF9E)

private data class SecurityGroup(
    val key: String,
    @param:StringRes val titleRes: Int,
    @param:StringRes val subtitleRes: Int,
    val icon: ImageVector,
    val color: Color,
    val domains: Set<String> = setOf("binary_sensor"),
    val deviceClasses: Set<String> = emptySet()
)

// HA's security/safety binary classes plus security-related controllable domains. Groups only
// appear when at least one matching entity exists.
private val securityGroups = listOf(
    // Door and window covers (motorised doors, roof windows) count as doors and windows.
    SecurityGroup("doors", R.string.security_group_doors, R.string.security_group_doors_subtitle, Icons.Default.DoorFront, SecurityBlue,
        domains = setOf("binary_sensor", "cover"), deviceClasses = setOf("door")),
    // Dishwashers, washing machines and fridges report their door as device_class=door too. They
    // are not entry points, so they get their own heading instead of counting as an open door.
    SecurityGroup("appliance_doors", R.string.security_group_appliance_doors, R.string.security_group_appliance_doors_subtitle, Icons.Default.LocalLaundryService, SecurityBlue, deviceClasses = setOf("door", "opening")),
    SecurityGroup("windows", R.string.security_group_windows, R.string.security_group_windows_subtitle, Icons.Default.Window, SecurityBlue,
        domains = setOf("binary_sensor", "cover"), deviceClasses = setOf("window")),
    // Thermostats (tado, Netatmo and others) guess an open window from a temperature drop and report
    // it as device_class=window. Useful, but not a contact on a window.
    SecurityGroup("window_detection", R.string.security_group_window_detection, R.string.security_group_window_detection_subtitle, Icons.Default.SensorWindow, SecurityBlue, deviceClasses = setOf("window")),
    SecurityGroup("openings", R.string.security_group_openings, R.string.security_group_openings_subtitle, Icons.Default.Garage, SecurityBlue,
        deviceClasses = setOf("garage_door", "opening")),
    // Covers get one group per Home Assistant "show as" type. A cover without a device class is
    // sorted by its name (see coverSecurityType); the old catch-all Covers group is gone.
    SecurityGroup("garage_doors", R.string.security_group_garage_doors, R.string.security_group_garage_doors_subtitle, Icons.Default.Garage, PresencePurple,
        domains = setOf("cover")),
    SecurityGroup("gates", R.string.security_group_gates, R.string.security_group_gates_subtitle, Icons.Default.Fence, PresencePurple,
        domains = setOf("cover")),
    SecurityGroup("shutters", R.string.security_group_shutters, R.string.security_group_shutters_subtitle, Icons.Default.RollerShadesClosed, PresencePurple,
        domains = setOf("cover")),
    SecurityGroup("blinds", R.string.security_group_blinds, R.string.security_group_blinds_subtitle, Icons.Default.Blinds, PresencePurple,
        domains = setOf("cover")),
    SecurityGroup("shades", R.string.security_group_shades, R.string.security_group_shades_subtitle, Icons.Default.RollerShades, PresencePurple,
        domains = setOf("cover")),
    SecurityGroup("curtains", R.string.security_group_curtains, R.string.security_group_curtains_subtitle, Icons.Default.Curtains, PresencePurple,
        domains = setOf("cover")),
    SecurityGroup("awnings", R.string.security_group_awnings, R.string.security_group_awnings_subtitle, Icons.Default.Deck, PresencePurple,
        domains = setOf("cover")),
    SecurityGroup("dampers", R.string.security_group_dampers, R.string.security_group_dampers_subtitle, Icons.Default.Air, PresencePurple,
        domains = setOf("cover")),
    SecurityGroup("locks", R.string.security_group_locks, R.string.security_group_locks_subtitle, Icons.Default.Lock, PresencePurple,
        domains = setOf("lock")),
    // Child locks on heaters, thermostats and appliances, exposed as a lock or a switch.
    SecurityGroup("child_locks", R.string.security_group_child_locks, R.string.security_group_child_locks_subtitle, Icons.Default.ChildCare, PresencePurple,
        domains = setOf("lock", "switch")),
    SecurityGroup("motion", R.string.security_group_motion, R.string.security_group_motion_subtitle, Icons.AutoMirrored.Filled.DirectionsWalk, WarningOrange,
        deviceClasses = setOf("motion")),
    SecurityGroup("presence", R.string.security_group_presence, R.string.security_group_presence_subtitle, Icons.Default.SensorOccupied, PresencePurple,
        deviceClasses = setOf("occupancy")),
    SecurityGroup("fire", R.string.security_group_fire, R.string.security_group_fire_subtitle, Icons.Default.LocalFireDepartment, AlertRed,
        deviceClasses = setOf("heat", "cold", "safety")),
    SecurityGroup("smoke", R.string.security_group_smoke, R.string.security_group_smoke_subtitle, Icons.Default.SmokeFree, AlertRed,
        deviceClasses = setOf("smoke")),
    SecurityGroup("gas", R.string.security_group_gas, R.string.security_group_gas_subtitle, Icons.Default.GasMeter, AlertRed,
        deviceClasses = setOf("gas")),
    SecurityGroup("co2", R.string.security_group_co2, R.string.security_group_co2_subtitle, Icons.Default.Co2, WarningOrange,
        domains = setOf("binary_sensor", "sensor"), deviceClasses = setOf("carbon_monoxide", "carbon_dioxide")),
    SecurityGroup("moisture", R.string.security_group_moisture, R.string.security_group_moisture_subtitle, Icons.Default.WaterDrop, SecurityBlue,
        deviceClasses = setOf("moisture")),
    SecurityGroup("sound", R.string.security_group_sound, R.string.security_group_sound_subtitle, Icons.Default.Hearing, WarningOrange,
        deviceClasses = setOf("sound")),
    SecurityGroup("light", R.string.security_group_light, R.string.security_group_light_subtitle, Icons.Default.LightMode, WarningOrange,
        deviceClasses = setOf("light")),
    SecurityGroup("alarms", R.string.security_group_alarms, R.string.security_group_alarms_subtitle, Icons.Default.Security, AlertRed,
        domains = setOf("alarm_control_panel")),
    SecurityGroup("cameras", R.string.security_group_cameras, R.string.security_group_cameras_subtitle, Icons.Default.Videocam, SecurityBlue,
        domains = setOf("camera"))
)

/**
 * Builds the Security tabs while treating explicit user assignments as authoritative. Automatic
 * discovery still places an entity in at most one group, but a manually selected entity may also
 * appear in any other group the user chose (for example, the same contact in Doors and Windows).
 */
internal fun groupSecurityEntities(
    entities: List<HAEntity>,
    config: HKISecurityConfig
): Map<String, List<HAEntity>> {
    val byId = entities.associateBy { it.entity_id }
    val hidden = config.hiddenEntityIds.toSet()
    val automaticallyClaimed = mutableSetOf<String>()
    return securityGroups.associate { group ->
        val automatic = if (config.manualOnly) emptyList() else entities
            .filter { it.entity_id !in automaticallyClaimed && it.isAutoSecurityEntityFor(group.key) }
            .also { list -> automaticallyClaimed += list.map(HAEntity::entity_id) }
        // `occupancy` was a separate group in older configs. Fold those saved manual imports into
        // Presence now that Presence is defined exclusively as device_class=occupancy.
        // The catch-all Covers group was split into one group per cover type; covers added to it
        // by hand show up in the group of their type.
        val legacyCovers = config.extraEntityIds["covers"].orEmpty()
            .filter { id -> byId[id]?.coverSecurityType() == group.key }
        val manualIds = if (group.key == "presence") {
            config.extraEntityIds[group.key].orEmpty() + config.extraEntityIds["occupancy"].orEmpty()
        } else {
            config.extraEntityIds[group.key].orEmpty() + legacyCovers
        }
        val manual = manualIds.mapNotNull(byId::get)
        group.key to (automatic + manual)
            .distinctBy(HAEntity::entity_id)
            .filterNot { it.entity_id in hidden }
            .securityOrder(config.entityOrder)
    }
}

/** The canonical group list used by both live discovery and frozen auto-imports. */
internal val AUTO_SECURITY_GROUP_KEYS: List<String> = securityGroups.map { it.key }

private fun SecurityGroup.autoMatches(entity: HAEntity): Boolean {
    val domain = entity.entity_id.substringBefore('.')
    if (key == "co2") {
        return (domain == "binary_sensor" && entity.deviceClass == "carbon_monoxide") ||
            (domain == "sensor" && entity.deviceClass == "carbon_dioxide")
    }
    if (domain !in domains) return false
    if (domain == "cover" && key in COVER_SECURITY_GROUP_KEYS) return entity.coverSecurityType() == key
    if (domain == "cover" && key !in setOf("doors", "windows")) return false
    if (deviceClasses.isNotEmpty() && entity.deviceClass !in deviceClasses) return false
    return when (key) {
        "doors", "openings" -> !entity.isApplianceDoor()
        "appliance_doors" -> entity.isApplianceDoor()
        "windows" -> !entity.isOpenWindowDetection()
        "window_detection" -> entity.isOpenWindowDetection()
        "locks" -> !entity.isChildLock()
        "child_locks" -> entity.isChildLock()
        else -> true
    }
}

/** The cover groups, one per Home Assistant cover type (doors and windows have their own groups). */
internal val COVER_SECURITY_GROUP_KEYS = setOf(
    "garage_doors", "gates", "shutters", "blinds", "shades", "curtains", "awnings", "dampers"
)

/**
 * The Security group a cover belongs to: its device class when it has a group of its own, else
 * a guess from its name, else Blinds. Door and window covers return "doors" / "windows".
 */
internal fun HAEntity.coverSecurityType(): String {
    when (deviceClass) {
        "door" -> return "doors"
        "window" -> return "windows"
        "garage", "garage_door" -> return "garage_doors"
        "gate" -> return "gates"
        "shutter" -> return "shutters"
        "blind" -> return "blinds"
        "shade" -> return "shades"
        "curtain" -> return "curtains"
        "awning" -> return "awnings"
        "damper" -> return "dampers"
    }
    val text = securityNameText()
    return when {
        listOf("garage").any { it in text } -> "garage_doors"
        listOf(" gate ", "poort", " hek ", " tor ", "portail").any { it in text } -> "gates"
        listOf("shutter", "rolluik", "rolladen", "rollladen", "volet").any { it in text } -> "shutters"
        listOf("curtain", "gordijn", "vorhang", "rideau").any { it in text } -> "curtains"
        listOf("awning", "zonnescherm", "markise", "store banne").any { it in text } -> "awnings"
        listOf("damper", "klep ", "valve").any { it in text } -> "dampers"
        listOf("shade", "screen", "plissé", "plisse", "rollo").any { it in text } -> "shades"
        else -> "blinds"
    }
}

/** entity_id and friendly name, lowercased, with `_`, `.` and `-` turned into spaces and padded
 *  with spaces, so callers can match whole words (" oven ") as well as substrings. */
private fun HAEntity.securityNameText(): String =
    " " + "${entity_id} ${friendlyName.orEmpty()}".lowercase(Locale.ROOT).replace(SECURITY_NAME_SEPARATORS, " ") + " "

private val SECURITY_NAME_SEPARATORS = Regex("[_.\\-]+")

// Distinctive enough to match anywhere, including inside compounds such as "vaatwasserdeur".
private val APPLIANCE_SUBSTRINGS = listOf(
    "dishwasher", "dish washer", "washing machine", "washingmachine", "tumble dryer", "refrigerator",
    "freezer", "microwave", "appliance",
    "vaatwasser", "wasmachine", "wasdroger", "koelkast", "vriezer", "magnetron",
    "geschirrspüler", "geschirrspuler", "spülmaschine", "spulmaschine", "waschmaschine", "trockner",
    "kühlschrank", "kuhlschrank", "gefrierschrank", "backofen",
    "lave vaisselle", "lave linge", "sèche linge", "seche linge", "congélateur", "congelateur",
    "lavastoviglie", "lavatrice", "lavavajillas", "lavadora", "secadora"
)

// Short words that also occur inside unrelated words ("oven" in Dutch "boven", upstairs), so they
// only count as whole words.
private val APPLIANCE_WORDS = listOf("oven", "washer", "dryer", "fridge", "droger", "frigo")

internal fun HAEntity.isApplianceDoor(): Boolean {
    val text = securityNameText()
    return APPLIANCE_SUBSTRINGS.any { it in text } || APPLIANCE_WORDS.any { " $it " in text }
}

private val OPEN_WINDOW_DETECTION_PHRASES = listOf(
    "open window", "openwindow", "window detection", "window open detection", "window open detected",
    "open raam", "raam open detectie", "fenster offen erkennung", "fensteroffenerkennung", "offenes fenster",
    "fenêtre ouverte", "fenetre ouverte", "finestra aperta", "ventana abierta"
)

internal fun HAEntity.isOpenWindowDetection(): Boolean {
    // The integration is the reliable signal: tado (and tado X / community forks) create these
    // as device_class=window with translation_key open_window, whatever the user renamed them to.
    EntityRegistryHints.byId[entity_id]?.let { entry ->
        val platform = entry.platform?.lowercase(Locale.ROOT).orEmpty()
        val key = "${entry.translation_key.orEmpty()} ${entry.unique_id.orEmpty()}".lowercase(Locale.ROOT)
        if (platform.startsWith("tado")) return true
        if ("open_window" in key || "window_open" in key || "openwindow" in key) return true
    }
    val text = securityNameText()
    return OPEN_WINDOW_DETECTION_PHRASES.any { it in text }
}

/**
 * The entity registry, by entity id, for classifications that need more than an entity's state:
 * which integration made it, and its stable translation key. Kept by [MainViewModel] whenever the
 * registry loads; empty before that, when the name-based checks still apply.
 */
object EntityRegistryHints {
    @Volatile
    var byId: Map<String, com.jimz011apps.hki7.data.HAEntityRegistryEntry> = emptyMap()
}

private val CHILD_LOCK_PHRASES = listOf(
    "child lock", "childlock", "child safety", "child protection", "kinderslot", "kinderbeveiliging",
    "kindersicherung", "kindersperre", "sécurité enfant", "securite enfant", "verrouillage enfant",
    "blocco bambini", "bloqueo infantil"
)

internal fun HAEntity.isChildLock(): Boolean {
    val text = securityNameText()
    return CHILD_LOCK_PHRASES.any { it in text }
}

internal fun HAEntity.isAutoSecurityEntityFor(groupKey: String): Boolean =
    securityGroups.firstOrNull { it.key == groupKey }?.autoMatches(this) == true

private fun List<HAEntity>.securityOrder(order: List<String>) = sortedWith(
    compareBy<HAEntity> { order.indexOf(it.entity_id).let { index -> if (index < 0) Int.MAX_VALUE else index } }
        .thenBy { it.friendlyName ?: it.entity_id }
)

private fun HAEntity.isSecurityActive(): Boolean = state.lowercase() in setOf(
    "on", "open", "detected", "home", "locked", "triggered", "unlocked", "opening", "closing"
)

internal enum class SecurityAlarmMode {
    TRIGGERED, PENDING, TRANSITIONING, ARMED_HOME, ARMED_AWAY, ARMED_NIGHT, ARMED_OTHER, DISARMED, NONE
}

internal data class SecuritySceneState(
    val total: Int,
    val cameras: Int,
    val onlineCameras: Int,
    val openingEntityCount: Int,
    val openDoors: Int,
    val openWindows: Int,
    val openGarageDoors: Int,
    val securityCoverCount: Int,
    val openCovers: Int,
    val lockCount: Int,
    val lockedLocks: Int,
    val unlockedLocks: Int,
    val jammedLocks: Int,
    val motionCount: Int,
    val sensorActivityCount: Int,
    val peopleHome: Int,
    val safetyAlerts: Int,
    val leakAlerts: Int,
    val unavailableCount: Int,
    val alarmCount: Int,
    val availableAlarmCount: Int,
    val alarmMode: SecurityAlarmMode
) {
    val openingCount: Int get() = openDoors + openWindows + openGarageDoors + openCovers
    val alertCount: Int get() = safetyAlerts + leakAlerts + jammedLocks + if (alarmMode == SecurityAlarmMode.TRIGGERED) 1 else 0
    val isArmed: Boolean get() = alarmMode in setOf(
        SecurityAlarmMode.ARMED_HOME,
        SecurityAlarmMode.ARMED_AWAY,
        SecurityAlarmMode.ARMED_NIGHT,
        SecurityAlarmMode.ARMED_OTHER
    )
}

private fun String.securityState() = trim().lowercase(Locale.ROOT).replace('-', '_').replace(' ', '_')

private fun HAEntity.isSecurityAvailable(): Boolean =
    state.securityState() !in setOf("unknown", "unavailable")

private fun HAEntity.isSecurityCameraOnline(): Boolean =
    isSecurityAvailable() && state.securityState() !in setOf("off", "disabled")

private fun HAEntity.isOpenSecurityEntity(): Boolean {
    if (!isSecurityAvailable()) return false
    val normalized = state.securityState()
    if (normalized in setOf("on", "open", "opening", "closing")) return true
    return attributes?.get("current_position")?.jsonPrimitive?.intOrNull?.let { it > 0 } == true
}

private fun HAEntity.isTriggeredSecurityEntity(): Boolean =
    isSecurityAvailable() && state.securityState() in setOf(
        "on", "active", "detected", "motion", "occupied",
        "triggered", "alarm", "alert", "unsafe", "problem",
        "wet", "leak", "leaking", "smoke", "fire", "gas"
    )

/** Build a semantic snapshot for the hero from the already filtered/configured Security groups. */
internal fun Map<String, List<HAEntity>>.toSecuritySceneState(): SecuritySceneState {
    fun entities(vararg keys: String): List<HAEntity> = keys.flatMap { this[it].orEmpty() }.distinctBy { it.entity_id }

    val cameras = entities("cameras")
    val nonCameraEntities = filterKeys { it != "cameras" }.values.flatten().distinctBy { it.entity_id }
    val genericOpenings = entities("openings")
    // Binary garage-door contacts are in the `openings` group, while controllable garage doors
    // have their own group. Keep both on the garage animation rather than treating the contact
    // as the illustrated front door.
    val garageDoorContacts = genericOpenings.filter { it.deviceClass == "garage_door" }
    val doors = (entities("doors") + genericOpenings.filterNot { it.deviceClass == "garage_door" })
        .distinctBy { it.entity_id }
    val windows = entities("windows")
    val garageDoorCovers = entities("garage_doors")
    // Blinds and ordinary shades are useful on the Security page but are not entry points. Only
    // door/gate covers participate in the hero's perimeter opening state.
    // "covers" is the pre-split group name, kept for configs saved before the split.
    val covers = (entities("gates") + entities("covers").filter { it.deviceClass in setOf("door", "gate") })
        .distinctBy { it.entity_id }
    val allLocks = entities("locks")
    val locks = allLocks.filter(HAEntity::isSecurityAvailable)
    val motion = entities("motion").count(HAEntity::isTriggeredSecurityEntity)
    val sensorActivity = entities("sound", "light").count(HAEntity::isTriggeredSecurityEntity)
    val occupancy = entities("occupancy").count(HAEntity::isTriggeredSecurityEntity)
    val presence = entities("presence").count {
        it.isSecurityAvailable() && it.state.securityState() in setOf("home", "on", "present", "occupied")
    }
    val safetyAlerts = entities("fire", "smoke", "gas").count(HAEntity::isTriggeredSecurityEntity)
    val leakAlerts = entities("moisture").count(HAEntity::isTriggeredSecurityEntity)
    val alarms = entities("alarms")
    val availableAlarms = alarms.filter(HAEntity::isSecurityAvailable)
    val alarmStates = availableAlarms.map { it.state.securityState() }
    val alarmMode = when {
        alarmStates.any { it == "triggered" } -> SecurityAlarmMode.TRIGGERED
        alarmStates.any { it == "pending" } -> SecurityAlarmMode.PENDING
        alarmStates.any { it in setOf("arming", "disarming") } -> SecurityAlarmMode.TRANSITIONING
        alarmStates.any { it == "armed_away" } -> SecurityAlarmMode.ARMED_AWAY
        alarmStates.any { it == "armed_night" } -> SecurityAlarmMode.ARMED_NIGHT
        alarmStates.any { it == "armed_home" } -> SecurityAlarmMode.ARMED_HOME
        alarmStates.any { it.startsWith("armed_") || it == "armed" } -> SecurityAlarmMode.ARMED_OTHER
        alarmStates.any { it == "disarmed" } -> SecurityAlarmMode.DISARMED
        else -> SecurityAlarmMode.NONE
    }
    val lockedLocks = locks.count { it.state.securityState() == "locked" }
    val jammedLocks = locks.count { it.state.securityState() in setOf("jammed", "fault", "problem") }
    // Keep faulted locks separate from unlocked ones: both need attention, but a jam is an alert
    // rather than an ordinary unlocked state. Unknown integration-specific states are not assumed
    // unsafe unless they explicitly describe an unsecured or transitional lock.
    val unlockedLocks = locks.count {
        it.state.securityState() in setOf("unlocked", "unlocking", "locking", "open", "opening", "not_locked")
    }
    // A garage often exposes both a cover and a binary contact for the same physical door. Using
    // the larger category count avoids presenting that common pair as two separate openings.
    val openGarageDoors = maxOf(
        garageDoorContacts.count(HAEntity::isOpenSecurityEntity),
        garageDoorCovers.count(HAEntity::isOpenSecurityEntity)
    )
    val garageDoorCount = maxOf(garageDoorContacts.size, garageDoorCovers.size)

    return SecuritySceneState(
        total = nonCameraEntities.size,
        cameras = cameras.size,
        onlineCameras = cameras.count(HAEntity::isSecurityCameraOnline),
        openingEntityCount = doors.size + windows.size + garageDoorCount + covers.size,
        openDoors = doors.count(HAEntity::isOpenSecurityEntity),
        openWindows = windows.count(HAEntity::isOpenSecurityEntity),
        openGarageDoors = openGarageDoors,
        securityCoverCount = covers.size,
        openCovers = covers.count(HAEntity::isOpenSecurityEntity),
        lockCount = allLocks.size,
        lockedLocks = lockedLocks,
        unlockedLocks = unlockedLocks,
        jammedLocks = jammedLocks,
        motionCount = motion,
        sensorActivityCount = sensorActivity,
        peopleHome = presence + occupancy,
        safetyAlerts = safetyAlerts,
        leakAlerts = leakAlerts,
        unavailableCount = (nonCameraEntities + cameras).distinctBy { it.entity_id }.count { !it.isSecurityAvailable() },
        alarmCount = alarms.size,
        availableAlarmCount = availableAlarms.size,
        alarmMode = alarmMode
    )
}

@Composable
fun SecurityScreen(viewModel: MainViewModel) {
    val pageConfigs by viewModel.pageConfigsMapping.collectAsState()
    val isEditMode by viewModel.isEditMode.collectAsState()
    val aestheticsOnly by viewModel.aestheticsOnlyEditing.collectAsState()
    val allowReimport by viewModel.allowReimport.collectAsState()
    val uiRevision by viewModel.uiRevision.collectAsState()
    val currentUrl by viewModel.currentUrl.collectAsState()
    val config = (pageConfigs[SECURITY_PAGE_KEY] ?: HKIPageConfig()).securityConfig ?: HKISecurityConfig()
    val dependencies = remember(config) { config.extraEntityIds.values.flatten().toSet() }
    val flow = remember(viewModel, dependencies) {
        viewModel.entitiesMatching { entity ->
            val domain = entity.entity_id.substringBefore('.')
            domain in setOf("binary_sensor", "sensor", "cover", "lock", "person", "device_tracker", "alarm_control_panel", "camera") ||
                entity.entity_id in dependencies
        }
    }
    val rawEntities by flow.collectAsState()
    val entities = remember(rawEntities, config.customNames) {
        rawEntities.map { it.withDisplayName(config.customNames[it.entity_id]) }
    }
    val allGrouped = remember(entities, config) { groupSecurityEntities(entities, config) }
    val hiddenSections = pageConfigs[SECURITY_PAGE_KEY]?.hiddenSections.orEmpty().toSet()
    // Groups hidden in page settings > Visibility drop out of the tiles, hero counts and cameras.
    val grouped = remember(allGrouped, hiddenSections) { allGrouped.filterKeys { it !in hiddenSections } }
    val visibilityGroups = securityGroups
        .filter { allGrouped[it.key].orEmpty().isNotEmpty() || it.key in hiddenSections }
        .map { it.key to stringResource(it.titleRes) }
    var page by rememberSaveable { mutableStateOf("security") }
    var entitySearch by rememberSaveable { mutableStateOf("") }
    var entitySort by rememberSaveable { mutableStateOf("custom") }
    BackHandler(page != "security") { page = "security" }
    // Tell the host a sub-page is open so a sideways swipe does not carry the user out of it into
    // an unrelated tab. Reported per route because the pager keeps neighbours composed.
    val subPageReporter = com.jimz011apps.hki7.ui.components.LocalSubPageReporter.current
    androidx.compose.runtime.DisposableEffect(subPageReporter, page) {
        subPageReporter?.invoke("security", page != "security")
        onDispose { subPageReporter?.invoke("security", false) }
    }
    LaunchedEffect(page) { entitySearch = "" }
    var cameraSettingsEntity by remember { mutableStateOf<HAEntity?>(null) }
    cameraSettingsEntity?.let { entity ->
        // Same settings dialog as camera widgets (name, refresh interval).
        ButtonConfigDialog(
            entity = entity,
            config = config.cameraConfigs[entity.entity_id] ?: HKIButtonConfig(),
            viewModel = viewModel,
            isCameraItem = true,
            allEntities = entities,
            onDismiss = { cameraSettingsEntity = null },
            onSave = { cfg ->
                viewModel.updateSecurityConfig(SECURITY_PAGE_KEY, config.copy(cameraConfigs = config.cameraConfigs + (entity.entity_id to cfg)))
                cameraSettingsEntity = null
            }
        )
    }
    var renameEntity by remember { mutableStateOf<HAEntity?>(null) }
    renameEntity?.let { entity ->
        SecurityCardSettingsDialog(
            currentName = config.customNames[entity.entity_id].orEmpty(),
            defaultName = entity.friendlyName ?: entity.entity_id,
            currentIcon = config.customIcons[entity.entity_id].orEmpty(),
            onDismiss = { renameEntity = null }
        ) { name, icon ->
            val names = if (name == null) config.customNames - entity.entity_id else config.customNames + (entity.entity_id to name)
            val icons = if (icon == null) config.customIcons - entity.entity_id else config.customIcons + (entity.entity_id to icon)
            viewModel.updateSecurityConfig(SECURITY_PAGE_KEY, config.copy(customNames = names, customIcons = icons))
            renameEntity = null
        }
    }

    fun remove(id: String) = viewModel.hideSecurityEntity(SECURITY_PAGE_KEY, id)
    fun reorder(items: List<HAEntity>, from: Int, to: Int) {
        val ids = items.map { it.entity_id }.toMutableList().apply { add(to, removeAt(from)) }
        viewModel.updateSecurityConfig(SECURITY_PAGE_KEY, config.copy(entityOrder = ids + config.entityOrder.filterNot(ids::contains)))
    }
    fun applyOrder(newIds: List<String>) {
        viewModel.updateSecurityConfig(SECURITY_PAGE_KEY, config.copy(entityOrder = newIds + config.entityOrder.filterNot(newIds::contains)))
    }
    var showReorderCameras by remember { mutableStateOf(false) }
    if (showReorderCameras) {
        val cams = grouped["cameras"].orEmpty()
        ReorderItemsDialog(
            title = stringResource(R.string.ui_reorder_cameras_b226c47),
            subtitle = stringResource(R.string.ui_drag_to_set_the_order_cameras_appear_on_the_7bcb4f5),
            items = cams.map { ReorderItem(it.entity_id, config.customNames[it.entity_id]?.takeIf(String::isNotBlank) ?: it.friendlyName ?: it.entity_id, "cctv") },
            onDismiss = { showReorderCameras = false },
            onSave = { applyOrder(it); showReorderCameras = false }
        )
    }

    val activeGroup = securityGroups.find { it.key == page }
    val pageScrollStates = rememberSaveableStateHolder()
    val securityListState = androidx.compose.foundation.lazy.rememberLazyListState()
    com.jimz011apps.hki7.ui.components.ScrollToTopOnTabReselect("security") { securityListState.animateScrollToItem(0) }
    fun filteredEntities(source: List<HAEntity>): List<HAEntity> {
        val needle = entitySearch.trim().lowercase()
        val filtered = if (needle.isBlank()) source else source.filter { entity ->
            (entity.friendlyName ?: entity.entity_id).lowercase().contains(needle)
        }
        return when (entitySort) {
            "name_asc" -> filtered.sortedBy { (it.friendlyName ?: it.entity_id).lowercase() }
            "name_desc" -> filtered.sortedByDescending { (it.friendlyName ?: it.entity_id).lowercase() }
            else -> filtered
        }
    }
    val settings: Pair<String, @Composable ColumnScope.(setBack: ((() -> Unit)?) -> Unit) -> Unit> =
        stringResource(R.string.security_entities) to { setBack ->
            SecurityEntitySettings(config, entities,
                onSave = { viewModel.updateSecurityConfig(SECURITY_PAGE_KEY, it) }, setBack = setBack)
        }
    var showSecurityReimport by remember { mutableStateOf(false) }
    var showClearSecurity by remember { mutableStateOf(false) }
    val importSettings: Pair<String, @Composable ColumnScope.(setBack: ((() -> Unit)?) -> Unit) -> Unit> =
        stringResource(R.string.widgets_reimport) to { _ ->
            Text(stringResource(R.string.ui_fetch_security_entities_from_home_assistant_again_577b666), color = LocalHKIAppColors.current.onMuted)
            Button(onClick = { showSecurityReimport = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.CloudDownload, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.ui_re_import_security_411e76d))
            }
            OutlinedButton(onClick = { showClearSecurity = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ui_clear_security_view_219e25b), color = MaterialTheme.colorScheme.error)
            }
        }
    if (showSecurityReimport) {
        AlertDialog(
            onDismissRequest = { showSecurityReimport = false },
            title = { Text(stringResource(R.string.ui_re_import_security_fcf0ad8)) },
            text = { Text(stringResource(R.string.ui_import_entities_that_have_not_been_edited_or_remove_9851b28)) },
            confirmButton = { Column(horizontalAlignment = Alignment.End) {
                Button(onClick = { viewModel.reimportSecurity(false); showSecurityReimport = false }) { Text(stringResource(R.string.ui_import_unedited_4a58143)) }
                TextButton(onClick = { viewModel.reimportSecurity(true); showSecurityReimport = false }) { Text(stringResource(R.string.ui_remove_edits_and_import_all_7f0b4a1), color = MaterialTheme.colorScheme.error) }
            } },
            dismissButton = { TextButton(onClick = { showSecurityReimport = false }) { Text(stringResource(R.string.ui_cancel_77dfd21)) } }
        )
    }
    if (showClearSecurity) {
        AlertDialog(
            onDismissRequest = { showClearSecurity = false },
            title = { Text(stringResource(R.string.ui_clear_security_view_48790f7)) },
            text = { Text(stringResource(R.string.ui_this_removes_all_imported_security_entities_from_this_view_6443e5c)) },
            confirmButton = { TextButton(onClick = { viewModel.clearSecurityImports(); showClearSecurity = false }) { Text(stringResource(R.string.ui_clear_719ea39), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { showClearSecurity = false }) { Text(stringResource(R.string.ui_cancel_77dfd21)) } }
        )
    }

    HKIPage(
        viewModel = viewModel,
        title = activeGroup?.let { stringResource(it.titleRes) } ?: stringResource(R.string.security_title),
        subtitle = activeGroup?.let { stringResource(it.subtitleRes) } ?: stringResource(R.string.security_subtitle),
        pageKey = SECURITY_PAGE_KEY,
        pageSettingsTitle = stringResource(R.string.security_settings),
        extraPageSettingsSection = settings.takeIf { !aestheticsOnly },
        additionalPageSettingsSections = listOfNotNull(importSettings.takeIf { !aestheticsOnly && allowReimport }),
        visibilityGroups = visibilityGroups,
        showBadgeBar = false,
        headerBar = if (activeGroup != null) ({
            SecurityEntitySearchBar(entitySearch, { entitySearch = it }, entitySort, { entitySort = it })
        }) else null,
        onBack = if (activeGroup != null) ({ page = "security" }) else null
    ) { padding -> key(uiRevision) {
        // Overview and group pages are separate composables, so leaving one disposed its scroll
        // position — the overview reopened at the top every time. Held per page, as Energy and
        // Settings do.
        pageScrollStates.SaveableStateProvider(page) {
        if (activeGroup != null) {
            SecurityGroupPage(activeGroup, filteredEntities(grouped[activeGroup.key].orEmpty()), viewModel, currentUrl, config.customIcons, config.cameraConfigs,
                isEditMode, ::remove,
                { if (it.entity_id.startsWith("camera.")) cameraSettingsEntity = it else renameEntity = it },
                { from, to -> reorder(filteredEntities(grouped[activeGroup.key].orEmpty()), from, to) }, padding)
        } else {
            SecurityOverview(grouped, viewModel, currentUrl, config.cameraConfigs, isEditMode, ::remove, { cameraSettingsEntity = it }, { page = it }, { showReorderCameras = true }, padding, securityListState,
                sectionOrder = pageConfigs[SECURITY_PAGE_KEY]?.sectionOrder.orEmpty())
        }
        }
    } }
}

@Composable
private fun SecurityEntitySearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    sortMode: String,
    onSortModeChange: (String) -> Unit
) {
    val appColors = LocalHKIAppColors.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val sortLabel = when (sortMode) { "name_asc" -> stringResource(R.string.ui_name_a_z_257c1c4); "name_desc" -> stringResource(R.string.ui_name_z_a_daabfb6); else -> stringResource(R.string.ui_custom_order_a7a5984) }
    val summary = buildList {
        if (query.isNotBlank()) add("\"${query.trim()}\"")
        if (sortMode != "custom") add(sortLabel)
    }.joinToString(" - ").ifBlank { stringResource(R.string.security_no_search_active, sortLabel) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(itemCornerShape()).clickable { expanded = !expanded }.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, null, tint = appColors.onSurface, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ui_search_sort_9fe6cb4), color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(summary, color = appColors.onMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = appColors.onMuted)
        }
        if (expanded) {
            OutlinedTextField(
                value = query, onValueChange = onQueryChange, label = { Text(stringResource(R.string.ui_search_by_name_28abc03)) },
                leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                listOf(
                    "custom" to stringResource(R.string.ui_custom_order_a7a5984),
                    "name_asc" to stringResource(R.string.ui_name_a_z_257c1c4),
                    "name_desc" to stringResource(R.string.ui_name_z_a_daabfb6)
                ).forEach { (value, label) ->
                    FilterChip(selected = sortMode == value, onClick = { onSortModeChange(value) }, label = { Text(label) }, shape = itemCornerShape())
                }
            }
            if (query.isNotBlank()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { onQueryChange("") }) { Text(stringResource(R.string.ui_clear_search_67300d0)) }
            }
        }
    }
}

@Composable
private fun SecurityOverview(
    grouped: Map<String, List<HAEntity>>, viewModel: MainViewModel, currentUrl: String,
    cameraConfigs: Map<String, HKIButtonConfig>, isEditMode: Boolean, onRemove: (String) -> Unit,
    onCameraSettings: (HAEntity) -> Unit, onOpen: (String) -> Unit, onReorderCameras: () -> Unit, padding: PaddingValues,
    listState: androidx.compose.foundation.lazy.LazyListState,
    sectionOrder: List<String> = emptyList()
) {
    val all = grouped.filterKeys { it != "cameras" }.values.flatten().distinctBy { it.entity_id }
    val cameras = grouped["cameras"].orEmpty()
    if (all.isEmpty() && cameras.isEmpty()) {
        EmptyEditHint(Modifier.fillMaxSize().padding(padding))
        return
    }
    val sceneState = remember(grouped) { grouped.toSecuritySceneState() }
    BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
        val dashboardColumns = responsiveDashboardColumnCount(maxWidth)
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp + LocalMediaPlayerBarInset.current)) {
        item { SecurityHero(sceneState) }
        item {
            // Cameras get their own full-width section below instead of a tile.
            val present = securityGroups.filter { it.key != "cameras" && grouped[it.key].orEmpty().isNotEmpty() }
                .orderedBy(sectionOrder) { it.key }
            if (isEditMode && present.size > 1) {
                com.jimz011apps.hki7.ui.components.ReorderCategoriesButton(
                    viewModel, SECURITY_PAGE_KEY,
                    present.map { ReorderItem(it.key, stringResource(it.titleRes)) },
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            BoxWithConstraints(Modifier.padding(horizontal = 16.dp)) {
                val tileColumns = responsiveDashboardTileCount(maxWidth)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    present.chunked(tileColumns).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { group ->
                                val items = grouped[group.key].orEmpty()
                                SecurityTile(group, items.size, items.count(HAEntity::isSecurityActive), Modifier.weight(1f)) { onOpen(group.key) }
                            }
                            repeat(tileColumns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        if (cameras.isNotEmpty()) {
            item { SecuritySectionHeader(cameras.size.toString()) }
            if (isEditMode && cameras.size > 1) {
                item {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        OutlinedButton(onClick = onReorderCameras, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.SwapVert, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.ui_reorder_cameras_b226c47))
                        }
                    }
                }
            }
            item(cameras.joinToString("|", prefix = "security-camera-masonry:") { it.entity_id }) {
                DashboardMasonryLayout(
                    columns = dashboardColumns,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalSpacing = 12.dp,
                    verticalSpacing = 12.dp,
                ) {
                    cameras.forEach { camera ->
                        key(camera.entity_id) {
                        Box(Modifier.fillMaxWidth()) {
                            SecurityCameraCard(camera, viewModel, currentUrl, cameraConfigs[camera.entity_id])
                            if (isEditMode) {
                                EditSettingsButton({ onCameraSettings(camera) }, Modifier.align(Alignment.Center))
                                EditRemoveBadge({ onRemove(camera.entity_id) }, Modifier.align(Alignment.TopEnd))
                            }
                        }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun SecurityHero(state: SecuritySceneState) {
    val colors = LocalHKIAppColors.current
    val hasData = state.total > 0 || state.cameras > 0
    val alarmUnavailable = state.alarmCount > 0 && state.availableAlarmCount == 0
    val needsAttention = state.openingCount > 0 || state.unlockedLocks > 0 ||
        (state.lockCount > 0 && state.lockedLocks < state.lockCount)
    val camerasNeedAttention = state.isArmed && state.cameras > state.onlineCameras
    val color = when {
        state.alertCount > 0 -> AlertRed
        state.alarmMode == SecurityAlarmMode.PENDING -> WarningOrange
        state.alarmMode == SecurityAlarmMode.TRANSITIONING -> WarningOrange
        needsAttention -> WarningOrange
        state.motionCount > 0 -> WarningOrange
        state.sensorActivityCount > 0 -> WarningOrange
        alarmUnavailable -> WarningOrange
        state.unavailableCount > 0 -> WarningOrange
        camerasNeedAttention -> WarningOrange
        state.isArmed -> SafeGreen
        state.alarmMode == SecurityAlarmMode.DISARMED -> SecurityBlue
        hasData -> SafeGreen
        else -> colors.onMuted
    }
    val status = when {
        state.alertCount > 0 -> stringResource(R.string.security_status_alert)
        state.alarmMode == SecurityAlarmMode.PENDING -> stringResource(R.string.security_status_alarm_pending)
        state.alarmMode == SecurityAlarmMode.TRANSITIONING -> stringResource(R.string.security_status_changing_alarm)
        needsAttention -> stringResource(R.string.security_status_needs_attention)
        state.motionCount > 0 -> stringResource(R.string.security_status_motion)
        state.sensorActivityCount > 0 -> stringResource(R.string.security_status_sensor_activity)
        alarmUnavailable -> stringResource(R.string.security_status_alarm_unavailable)
        state.unavailableCount > 0 -> stringResource(R.string.security_status_devices_unavailable)
        camerasNeedAttention -> stringResource(R.string.security_status_cameras_offline)
        state.isArmed -> stringResource(R.string.security_status_all_secure)
        state.alarmMode == SecurityAlarmMode.DISARMED -> stringResource(R.string.security_status_alarm_disarmed)
        hasData -> stringResource(R.string.security_status_all_clear)
        else -> stringResource(R.string.security_status_no_data)
    }
    val alarmLabel = when (state.alarmMode) {
        SecurityAlarmMode.TRIGGERED -> stringResource(R.string.ui_alarm_triggered_641ff6f)
        SecurityAlarmMode.PENDING -> stringResource(R.string.ui_alarm_pending_e2c04aa)
        SecurityAlarmMode.TRANSITIONING -> stringResource(R.string.ui_changing_mode_3da68b4)
        SecurityAlarmMode.ARMED_HOME -> stringResource(R.string.ui_armed_home_c8d0b44)
        SecurityAlarmMode.ARMED_AWAY -> stringResource(R.string.ui_armed_away_6834abf)
        SecurityAlarmMode.ARMED_NIGHT -> stringResource(R.string.ui_armed_night_80659bd)
        SecurityAlarmMode.ARMED_OTHER -> stringResource(R.string.ui_armed_32caa31)
        SecurityAlarmMode.DISARMED -> stringResource(R.string.ui_disarmed_aaa4d9e)
        SecurityAlarmMode.NONE -> if (alarmUnavailable) stringResource(R.string.ui_alarm_unavailable_867909b) else stringResource(R.string.ui_no_alarm_585ad82)
    }

    Column(
        // ClimateHero has 10dp on its default modifier plus 14dp on its inner scene column.
        // Keep the same total inset so both house scenes and metric baselines align exactly.
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.fillMaxWidth().height(252.dp)) {
            SecurityHouseScene(state = state, accent = color, modifier = Modifier.fillMaxSize())
            Column(
                modifier = Modifier.align(Alignment.TopStart)
                    .padding(start = 14.dp, top = 8.dp)
            ) {
                Text(stringResource(R.string.ui_home_security_aa534f2), style = MaterialTheme.typography.labelSmall, color = colors.onMuted, fontWeight = FontWeight.SemiBold)
                Text(
                    status,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 8.dp),
                color = color.copy(alpha = 0.16f),
                shape = itemCornerShape()
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(7.dp).background(color, androidx.compose.foundation.shape.CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(alarmLabel, color = colors.onSurface, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SecurityHeroStat(
                Icons.Default.SensorDoor,
                when {
                    state.openingEntityCount == 0 -> colors.onMuted
                    state.openingCount > 0 -> WarningOrange
                    else -> SafeGreen
                },
                state.openingCount.toString(),
                stringResource(R.string.security_metric_openings)
            )
            SecurityHeroStat(
                Icons.Default.Lock,
                when {
                    state.lockCount == 0 -> colors.onMuted
                    state.jammedLocks > 0 -> AlertRed
                    state.lockedLocks < state.lockCount -> WarningOrange
                    else -> SafeGreen
                },
                if (state.lockCount > 0) "${state.lockedLocks}/${state.lockCount}" else "—",
                stringResource(R.string.security_metric_locked)
            )
            SecurityHeroStat(
                Icons.Default.Videocam,
                when {
                    state.cameras == 0 -> colors.onMuted
                    state.onlineCameras < state.cameras -> WarningOrange
                    else -> SafeGreen
                },
                if (state.cameras > 0) "${state.onlineCameras}/${state.cameras}" else "—",
                stringResource(R.string.security_metric_cameras_online)
            )
        }
    }
}

@Composable
private fun SecurityHeroStat(
    icon: ImageVector,
    color: Color,
    value: String,
    label: String
) {
    val appColors = LocalHKIAppColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, tint = color, modifier = Modifier.size(15.dp))
            Text(value, color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
        Text(label, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun SecurityHouseScene(
    state: SecuritySceneState,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val appColors = LocalHKIAppColors.current
    val dark = appColors.background.luminance() < 0.5f
    val doorOpen by animateFloatAsState(
        if (state.openDoors > 0) 1f else 0f,
        animationSpec = tween(850, easing = FastOutSlowInEasing),
        label = "securityDoor"
    )
    val windowOpen by animateFloatAsState(
        if (state.openWindows > 0) 1f else 0f,
        animationSpec = tween(850, easing = FastOutSlowInEasing),
        label = "securityWindow"
    )
    val garageOpen by animateFloatAsState(
        if (state.openGarageDoors > 0) 1f else 0f,
        animationSpec = tween(1000, easing = FastOutSlowInEasing),
        label = "securityGarage"
    )
    val gateOpen by animateFloatAsState(
        if (state.openCovers > 0) 1f else 0f,
        animationSpec = tween(850, easing = FastOutSlowInEasing),
        label = "securityGate"
    )
    val infinite = rememberInfiniteTransition(label = "securityHouse")
    val phase by infinite.animateFloat(
        0f, 1f, infiniteRepeatable(tween(2800, easing = LinearEasing)), label = "securityPhase"
    )
    val pulse by infinite.animateFloat(
        0.58f, 1f,
        infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "securityPulse"
    )
    val scanSwing by infinite.animateFloat(
        -1f, 1f,
        infiniteRepeatable(tween(3300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "cameraScan"
    )

    Canvas(modifier) {
        val designWidth = 850f
        val designHeight = 620f
        val scale = min(size.width / designWidth, size.height / designHeight)
        if (scale <= 0f) return@Canvas
        // Match the Climate scene's composition: the house and its right-side fixtures share one
        // visual center, so the shell fills the hero without looking pinched or left-heavy.
        val originX = size.width / 2f - 470f * scale
        val originY = size.height - designHeight * scale
        fun point(x: Float, y: Float) = Offset(originX + x * scale, originY + y * scale)
        fun d(value: Float) = value * scale
        fun quad(a: Offset, b: Offset, c: Offset, d: Offset) = Path().apply {
            moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); lineTo(d.x, d.y); close()
        }
        fun pointAlong(points: List<Offset>, value: Float): Offset {
            if (points.size < 2) return points.firstOrNull() ?: Offset.Zero
            var total = 0f
            for (index in 0 until points.lastIndex) total += (points[index + 1] - points[index]).getDistance()
            if (total <= 0f) return points.first()
            var target = value.coerceIn(0f, 1f) * total
            for (index in 0 until points.lastIndex) {
                val length = (points[index + 1] - points[index]).getDistance()
                if (target <= length || index == points.lastIndex - 1) {
                    val fraction = if (length > 0f) (target / length).coerceIn(0f, 1f) else 0f
                    return points[index] + (points[index + 1] - points[index]) * fraction
                }
                target -= length
            }
            return points.last()
        }

        val leftWall = if (dark) Color(0xFF33424B) else Color(0xFFD9E3E8)
        val rightWall = if (dark) Color(0xFF40515B) else Color(0xFFF0F4F6)
        val gableFace = if (dark) Color(0xFF394952) else Color(0xFFE7EDF0)
        val roofFront = if (dark) Color(0xFF1D2930) else Color(0xFFAAB8C0)
        val roofBack = if (dark) Color(0xFF29363E) else Color(0xFFC1CBD1)
        val glass = if (dark) Color(0xFF162B34) else Color(0xFFAFC7D2)
        val frame = if (dark) Color(0xFF9AAAB2) else Color(0xFF687A83)
        val edge = if (dark) Color(0xFF82959F) else Color.White.copy(alpha = 0.82f)
        val doorColor = if (dark) Color(0xFF273840) else Color(0xFFB4C3CA)
        val garageColor = if (dark) Color(0xFF44545D) else Color(0xFFBCC8CE)
        val deep = if (dark) Color(0xFF111C21) else Color(0xFF596B74)
        val cameraBody = if (dark) Color(0xFF52636C) else Color(0xFFA9B8BF)

        val fc = point(500f, 530f)
        val leftAxis = Offset(d(-350f), d(-55f))
        val rightAxis = Offset(d(260f), d(-70f))
        val wallHeight = d(185f)
        val fcTop = fc + Offset(0f, -wallHeight)
        val leftBottom = fc + leftAxis
        val leftTop = fcTop + leftAxis
        val rightBottom = fc + rightAxis
        val rightTop = fcTop + rightAxis
        val apex = point(630f, 225f)
        val backApex = apex + leftAxis
        val backRightTop = rightTop + leftAxis
        fun leftFace(u: Float, v: Float) = fc + leftAxis * u + Offset(0f, -wallHeight * v)
        fun rightFace(u: Float, v: Float) = fc + rightAxis * u + Offset(0f, -wallHeight * v)
        fun roof(u: Float, v: Float) = fcTop + leftAxis * u + (apex - fcTop) * v

        drawCircle(
            brush = Brush.radialGradient(
                listOf(accent.copy(alpha = (if (dark) 0.10f else 0.07f) * pulse), Color.Transparent),
                center = point(500f, 365f), radius = d(390f)
            ),
            radius = d(390f), center = point(500f, 365f)
        )

        drawOval(
            Color.Black.copy(alpha = if (dark) 0.32f else 0.10f),
            topLeft = point(72f, 492f), size = Size(d(770f), d(92f))
        )

        val perimeter = listOf(
            point(70f, 490f), point(355f, 600f), point(875f, 515f),
            point(600f, 400f), point(70f, 490f)
        )
        val perimeterPath = Path().apply {
            moveTo(perimeter.first().x, perimeter.first().y)
            perimeter.drop(1).forEach { lineTo(it.x, it.y) }
        }
        val perimeterColor = when {
            state.alarmMode == SecurityAlarmMode.TRIGGERED || state.alertCount > 0 -> AlertRed
            state.alarmMode in setOf(SecurityAlarmMode.PENDING, SecurityAlarmMode.TRANSITIONING) -> WarningOrange
            state.alarmCount > 0 && state.availableAlarmCount == 0 -> WarningOrange
            state.isArmed -> SafeGreen
            else -> frame
        }
        val perimeterActive = state.isArmed ||
            state.alarmMode in setOf(SecurityAlarmMode.PENDING, SecurityAlarmMode.TRANSITIONING) ||
            state.alertCount > 0 ||
            (state.alarmCount > 0 && state.availableAlarmCount == 0)
        drawPath(
            perimeterPath,
            perimeterColor.copy(alpha = if (perimeterActive) 0.34f else 0.035f),
            style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round)
        )
        if (perimeterActive) {
            repeat(3) { index ->
                val head = (phase + index / 3f) % 1f
                repeat(3) { trail ->
                    val t = (head - trail * 0.025f).let { if (it < 0f) it + 1f else it }
                    drawCircle(
                        perimeterColor.copy(alpha = 0.88f - trail * 0.24f),
                        d(5f - trail * 0.8f),
                        pointAlong(perimeter, t)
                    )
                }
            }
        }

        // Main shell: softly graded planes give the same depth and material finish as the Climate
        // house while leaving enough contrast for live security fixtures to remain legible.
        drawPath(
            quad(apex, rightTop, backRightTop, backApex),
            Brush.linearGradient(
                listOf(roofBack.copy(alpha = 0.94f), roofFront.copy(alpha = 0.98f)),
                start = backApex,
                end = rightTop
            )
        )
        drawPath(
            quad(fc, leftBottom, leftTop, fcTop),
            Brush.linearGradient(
                listOf(
                    if (dark) Color(0xFF3B4C56) else Color(0xFFE4EBEE),
                    leftWall,
                    if (dark) Color(0xFF293840) else Color(0xFFCAD6DC)
                ),
                start = leftTop,
                end = leftBottom
            )
        )
        drawPath(
            quad(fc, rightBottom, rightTop, fcTop),
            Brush.linearGradient(
                listOf(
                    if (dark) Color(0xFF4A5C66) else Color(0xFFF7F9FA),
                    rightWall,
                    if (dark) Color(0xFF35454E) else Color(0xFFDDE6EA)
                ),
                start = rightTop,
                end = rightBottom
            )
        )
        val gablePath = Path().apply {
            moveTo(fcTop.x, fcTop.y); lineTo(apex.x, apex.y); lineTo(rightTop.x, rightTop.y); close()
        }
        drawPath(
            gablePath,
            Brush.linearGradient(
                listOf(gableFace, if (dark) Color(0xFF304049) else Color(0xFFD9E3E7)),
                start = apex,
                end = fcTop
            )
        )
        // Foundation and corner trim make the planes read as one built structure instead of flat
        // adjoining polygons.
        drawLine(if (dark) Color.Black.copy(alpha = 0.26f) else frame.copy(alpha = 0.34f), leftBottom, fc, 2.dp.toPx())
        drawLine(if (dark) Color.Black.copy(alpha = 0.23f) else frame.copy(alpha = 0.28f), fc, rightBottom, 2.dp.toPx())
        drawLine(edge.copy(alpha = 0.18f), leftTop, fcTop, 1.dp.toPx())
        drawLine(edge.copy(alpha = 0.16f), fcTop, rightTop, 1.dp.toPx())
        drawLine(frame.copy(alpha = 0.18f), fcTop, fc, 1.dp.toPx())

        // Very subtle siding courses add scale without turning the illustration into line art.
        listOf(0.18f, 0.40f, 0.62f, 0.84f).forEach { v ->
            drawLine(edge.copy(alpha = if (dark) 0.045f else 0.08f), leftFace(0f, v), leftFace(1f, v), 0.55.dp.toPx())
            drawLine(edge.copy(alpha = if (dark) 0.04f else 0.07f), rightFace(0f, v), rightFace(1f, v), 0.55.dp.toPx())
        }

        // Living-room window. Presence gives it a restrained warm, inhabited glow.
        val livingWindow = quad(
            leftFace(0.08f, 0.22f), leftFace(0.45f, 0.22f),
            leftFace(0.45f, 0.68f), leftFace(0.08f, 0.68f)
        )
        val occupiedWindow = state.peopleHome > 0
        drawPath(livingWindow, glass)
        if (occupiedWindow) {
            drawPath(
                livingWindow,
                Brush.linearGradient(
                    colors = listOf(
                        SecurityWindowWarm.copy(alpha = if (dark) 0.25f + 0.08f * pulse else 0.16f + 0.05f * pulse),
                        Color(0xFFD6B96E).copy(alpha = if (dark) 0.15f + 0.06f * pulse else 0.09f + 0.04f * pulse)
                    ),
                    start = leftFace(0.26f, 0.68f),
                    end = leftFace(0.26f, 0.22f)
                )
            )
        }
        drawPath(livingWindow, frame.copy(alpha = 0.76f), style = Stroke(1.3.dp.toPx()))
        drawLine(frame.copy(alpha = 0.58f), leftFace(0.265f, 0.22f), leftFace(0.265f, 0.68f), 1.dp.toPx())
        drawLine(frame.copy(alpha = 0.50f), leftFace(0.08f, 0.45f), leftFace(0.45f, 0.45f), 1.dp.toPx())
        // A sill, sofa, and lamp silhouette give the warm panes an inhabited interior.
        drawLine(frame.copy(alpha = 0.72f), leftFace(0.065f, 0.20f), leftFace(0.465f, 0.20f), 2.dp.toPx(), cap = StrokeCap.Round)
        drawPath(
            quad(leftFace(0.12f, 0.23f), leftFace(0.38f, 0.23f), leftFace(0.38f, 0.32f), leftFace(0.12f, 0.32f)),
            deep.copy(alpha = 0.54f)
        )
        drawPath(
            quad(leftFace(0.15f, 0.31f), leftFace(0.35f, 0.31f), leftFace(0.35f, 0.37f), leftFace(0.15f, 0.37f)),
            deep.copy(alpha = 0.32f)
        )
        drawLine(deep.copy(alpha = 0.48f), leftFace(0.405f, 0.23f), leftFace(0.405f, 0.37f), 1.2.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(deep.copy(alpha = 0.52f), d(6f), leftFace(0.405f, 0.39f))

        // Integrated garage. The slatted panel physically lifts when any configured garage opens.
        val garageBottom = 0.08f
        val garageTop = 0.70f
        val garageOpening = quad(
            leftFace(0.54f, garageBottom), leftFace(0.94f, garageBottom),
            leftFace(0.94f, garageTop), leftFace(0.54f, garageTop)
        )
        drawPath(garageOpening, deep.copy(alpha = 0.92f))
        drawPath(garageOpening, frame.copy(alpha = 0.72f), style = Stroke(1.3.dp.toPx()))
        // The vehicle lives inside the recess; drawing it before the moving panel lets the panel
        // naturally mask it until enough of the garage has lifted.
        if (garageOpen > 0.08f) {
            val reveal = garageOpen.coerceIn(0f, 1f)
            val carBody = quad(
                leftFace(0.61f, 0.10f), leftFace(0.88f, 0.10f),
                leftFace(0.84f, 0.28f), leftFace(0.66f, 0.28f)
            )
            drawPath(carBody, frame.copy(alpha = 0.24f * reveal))
            drawPath(
                quad(leftFace(0.68f, 0.25f), leftFace(0.82f, 0.25f), leftFace(0.79f, 0.32f), leftFace(0.70f, 0.32f)),
                glass.copy(alpha = 0.52f * reveal)
            )
            drawCircle(Color.Black.copy(alpha = 0.58f * reveal), d(7f), leftFace(0.66f, 0.09f))
            drawCircle(Color.Black.copy(alpha = 0.58f * reveal), d(7f), leftFace(0.85f, 0.09f))
        }
        val panelBottom = garageBottom + (garageTop - garageBottom) * garageOpen
        if (panelBottom < garageTop - 0.01f) {
            val panel = quad(
                leftFace(0.54f, panelBottom), leftFace(0.94f, panelBottom),
                leftFace(0.94f, garageTop), leftFace(0.54f, garageTop)
            )
            drawPath(panel, garageColor)
            val remaining = garageTop - panelBottom
            for (line in 1..4) {
                val v = panelBottom + remaining * line / 5f
                drawLine(deep.copy(alpha = 0.38f), leftFace(0.54f, v), leftFace(0.94f, v), 1.dp.toPx())
            }
            drawLine(
                frame.copy(alpha = 0.42f),
                leftFace(0.57f, panelBottom),
                leftFace(0.57f, garageTop),
                0.8.dp.toPx()
            )
            drawLine(
                deep.copy(alpha = 0.48f),
                leftFace(0.72f, panelBottom + remaining * 0.12f),
                leftFace(0.78f, panelBottom + remaining * 0.12f),
                1.4.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        // Stone path from the front door to the foreground.
        drawPath(
            quad(rightFace(0.10f, 0f), rightFace(0.34f, 0f), point(735f, 584f), point(615f, 604f)),
            if (dark) Color(0xFF45535B).copy(alpha = 0.70f) else Color(0xFFC5CED2).copy(alpha = 0.82f)
        )
        listOf(0.28f, 0.56f, 0.82f).forEach { t ->
            val left = rightFace(0.10f, 0f) + (point(615f, 604f) - rightFace(0.10f, 0f)) * t
            val right = rightFace(0.34f, 0f) + (point(735f, 584f) - rightFace(0.34f, 0f)) * t
            drawLine(frame.copy(alpha = 0.24f), left, right, 0.8.dp.toPx())
        }

        // Front door and smart lock. The leaf narrows and moves outward as it opens.
        val doorway = quad(
            rightFace(0.08f, 0.02f), rightFace(0.34f, 0.02f),
            rightFace(0.34f, 0.65f), rightFace(0.08f, 0.65f)
        )
        drawPath(doorway, deep.copy(alpha = 0.94f))
        val hingeBottom = rightFace(0.08f, 0.02f)
        val hingeTop = rightFace(0.08f, 0.65f)
        val farU = 0.34f - doorOpen * 0.17f
        val doorOffset = Offset(d(20f * doorOpen), d(8f * doorOpen))
        val doorLeaf = quad(
            hingeBottom, rightFace(farU, 0.02f) + doorOffset,
            rightFace(farU, 0.65f) + doorOffset, hingeTop
        )
        drawPath(doorLeaf, doorColor)
        drawPath(doorLeaf, frame.copy(alpha = 0.50f), style = Stroke(1.dp.toPx()))
        val doorPane = quad(
            rightFace(0.11f, 0.43f), rightFace(farU - 0.03f, 0.43f) + doorOffset,
            rightFace(farU - 0.03f, 0.58f) + doorOffset, rightFace(0.11f, 0.58f)
        )
        drawPath(doorPane, glass)
        if (occupiedWindow) drawPath(doorPane, SecurityWindowWarm.copy(alpha = if (dark) 0.22f else 0.13f))
        drawCircle(frame, d(3f), rightFace(farU - 0.015f, 0.27f) + doorOffset)
        drawLine(frame.copy(alpha = 0.66f), rightFace(0.065f, 0.01f), rightFace(0.355f, 0.01f), 2.dp.toPx(), cap = StrokeCap.Round)

        // Entry canopy and porch light visually anchor the door. The light responds to occupancy
        // or motion, while remaining a small physical fixture in the idle state.
        val canopyLeft = rightFace(0.045f, 0.69f)
        val canopyRight = rightFace(0.37f, 0.69f)
        drawLine(deep.copy(alpha = 0.38f), canopyLeft + Offset(0f, d(5f)), canopyRight + Offset(0f, d(5f)), 4.dp.toPx(), cap = StrokeCap.Round)
        drawLine(frame.copy(alpha = 0.72f), canopyLeft, canopyRight, 2.3.dp.toPx(), cap = StrokeCap.Round)
        val porchLight = rightFace(0.405f, 0.61f)
        val porchActive = state.peopleHome > 0 || state.motionCount > 0 || state.sensorActivityCount > 0
        if (porchActive) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(SecurityWindowWarm.copy(alpha = 0.22f * pulse), Color.Transparent),
                    center = porchLight,
                    radius = d(46f)
                ),
                radius = d(46f),
                center = porchLight
            )
        }
        drawLine(frame.copy(alpha = 0.72f), porchLight - Offset(0f, d(8f)), porchLight, 1.4.dp.toPx())
        drawCircle(
            if (porchActive) SecurityWindowWarm.copy(alpha = 0.72f + 0.22f * pulse) else frame.copy(alpha = 0.52f),
            d(5f),
            porchLight
        )

        val lockStateColor = when {
            state.jammedLocks > 0 -> AlertRed
            state.unlockedLocks > 0 || state.openDoors > 0 -> WarningOrange
            state.lockCount > 0 && state.lockedLocks == state.lockCount -> SafeGreen
            state.lockCount > 0 -> WarningOrange
            else -> frame
        }
        val keypad = rightFace(0.37f, 0.43f)
        drawRoundRect(
            deep.copy(alpha = 0.88f),
            topLeft = keypad - Offset(d(10f), d(14f)),
            size = Size(d(20f), d(28f)), cornerRadius = CornerRadius(d(4f), d(4f))
        )
        drawCircle(lockStateColor.copy(alpha = 0.55f + 0.45f * pulse), d(3.5f), keypad - Offset(0f, d(6f)))
        drawLine(frame.copy(alpha = 0.70f), keypad + Offset(d(-4f), d(3f)), keypad + Offset(d(4f), d(3f)), 1.dp.toPx())

        // Framed front window; one pane visibly cracks open when a window contact is open.
        val frontWindow = quad(
            rightFace(0.48f, 0.24f), rightFace(0.84f, 0.24f),
            rightFace(0.84f, 0.68f), rightFace(0.48f, 0.68f)
        )
        drawPath(frontWindow, glass)
        if (occupiedWindow) {
            drawPath(
                frontWindow,
                Brush.linearGradient(
                    colors = listOf(
                        SecurityWindowWarm.copy(alpha = if (dark) 0.23f + 0.08f * pulse else 0.15f + 0.05f * pulse),
                        Color(0xFFD1AD5A).copy(alpha = if (dark) 0.14f + 0.05f * pulse else 0.08f + 0.03f * pulse)
                    ),
                    start = rightFace(0.66f, 0.68f),
                    end = rightFace(0.66f, 0.24f)
                )
            )
        }
        drawPath(frontWindow, frame.copy(alpha = 0.76f), style = Stroke(1.3.dp.toPx()))
        drawLine(frame.copy(alpha = 0.58f), rightFace(0.66f, 0.24f), rightFace(0.66f, 0.68f), 1.dp.toPx())
        drawLine(frame.copy(alpha = 0.50f), rightFace(0.48f, 0.46f), rightFace(0.84f, 0.46f), 1.dp.toPx())
        drawLine(frame.copy(alpha = 0.72f), rightFace(0.465f, 0.22f), rightFace(0.855f, 0.22f), 2.dp.toPx(), cap = StrokeCap.Round)
        drawPath(
            quad(rightFace(0.52f, 0.25f), rightFace(0.79f, 0.25f), rightFace(0.79f, 0.32f), rightFace(0.52f, 0.32f)),
            deep.copy(alpha = 0.34f)
        )
        if (windowOpen > 0.01f) {
            val paneOffset = Offset(d(18f * windowOpen), d(4f * windowOpen))
            val openPane = quad(
                rightFace(0.66f, 0.24f), rightFace(0.84f, 0.24f) + paneOffset,
                rightFace(0.84f, 0.68f) + paneOffset, rightFace(0.66f, 0.68f)
            )
            drawPath(openPane, glass.copy(alpha = 0.76f))
            drawPath(openPane, WarningOrange.copy(alpha = 0.82f), style = Stroke(1.2.dp.toPx()))
        }

        // Layered landscaping and contact shadows ground the building without competing with its
        // security indicators.
        listOf(point(414f, 532f), point(447f, 539f), point(775f, 520f), point(808f, 527f)).forEachIndexed { index, center ->
            drawOval(
                Color.Black.copy(alpha = if (dark) 0.18f else 0.07f),
                center - Offset(d(19f), d(5f)),
                Size(d(40f), d(16f))
            )
            drawCircle(
                (if (dark) Color(0xFF29473A) else Color(0xFF7F9E86)).copy(alpha = 0.92f),
                d(if (index % 2 == 0) 17f else 13f), center
            )
            drawCircle(
                (if (dark) Color(0xFF3E6652) else Color(0xFFA4BBA8)).copy(alpha = 0.46f),
                d(if (index % 2 == 0) 8f else 6f),
                center - Offset(d(5f), d(6f))
            )
        }

        // Camera scan cone is tied to armed/motion state, never decorative idle motion.
        val cameraCenter = rightFace(0.87f, 0.76f)
        val cameraScanning = state.onlineCameras > 0 && (
            state.isArmed ||
                state.alarmMode == SecurityAlarmMode.PENDING ||
                state.motionCount > 0 ||
                state.sensorActivityCount > 0
            )
        if (cameraScanning) {
            val scanColor = if (state.motionCount > 0) WarningOrange else SecurityBlue
            val target = point(805f + scanSwing * 45f, 565f)
            val cone = Path().apply {
                moveTo(cameraCenter.x, cameraCenter.y)
                lineTo(target.x - d(58f), target.y + d(8f))
                lineTo(target.x + d(58f), target.y - d(8f))
                close()
            }
            drawPath(
                cone,
                Brush.linearGradient(
                    listOf(scanColor.copy(alpha = 0.16f), Color.Transparent),
                    start = cameraCenter, end = target
                )
            )
        }

        // Roof, eaves and chimney complete the silhouette after façade details.
        val frontRoof = quad(roof(-0.035f, -0.05f), roof(1.035f, -0.05f), roof(1.035f, 1.04f), roof(-0.035f, 1.04f))
        drawPath(
            frontRoof,
            Brush.linearGradient(
                listOf(
                    if (dark) Color(0xFF26343C) else Color(0xFFC0CBD1),
                    roofFront,
                    if (dark) Color(0xFF172229) else Color(0xFF96A7B0)
                ),
                start = roof(0.5f, 1.04f),
                end = roof(0.5f, -0.05f)
            )
        )
        listOf(0.25f, 0.50f, 0.75f).forEach { u ->
            drawLine(edge.copy(alpha = 0.17f), roof(u, 0.02f), roof(u, 0.98f), 0.8.dp.toPx())
        }
        drawLine(edge, roof(-0.035f, -0.05f), roof(-0.035f, 1.04f), 1.5.dp.toPx())
        drawLine(edge.copy(alpha = 0.84f), roof(-0.035f, 1.04f), roof(1.035f, 1.04f), 1.2.dp.toPx())
        drawLine(deep.copy(alpha = 0.42f), leftTop + Offset(0f, d(5f)), fcTop + Offset(0f, d(5f)), 3.dp.toPx(), cap = StrokeCap.Round)
        drawLine(deep.copy(alpha = 0.38f), fcTop + Offset(0f, d(5f)), rightTop + Offset(0f, d(5f)), 3.dp.toPx(), cap = StrokeCap.Round)
        val chimneyBase = roof(0.68f, 0.60f)
        val chimneyLeft = chimneyBase + Offset(d(-15f), 0f)
        val chimneyRight = chimneyBase + Offset(d(14f), d(2f))
        val chimneyUp = Offset(0f, d(-45f))
        drawPath(quad(chimneyLeft, chimneyRight, chimneyRight + chimneyUp, chimneyLeft + chimneyUp), if (dark) Color(0xFF46565F) else Color(0xFF82949D))
        drawPath(
            quad(
                chimneyLeft + chimneyUp + Offset(d(-4f), 0f),
                chimneyRight + chimneyUp + Offset(d(4f), 0f),
                chimneyRight + chimneyUp + Offset(d(1f), d(-7f)),
                chimneyLeft + chimneyUp + Offset(d(-7f), d(-7f))
            ),
            if (dark) Color(0xFF64747C) else Color(0xFF71828B)
        )

        val atticVent = Offset((fcTop.x + apex.x + rightTop.x) / 3f, (fcTop.y + apex.y + rightTop.y) / 3f)
        drawCircle(deep.copy(alpha = 0.58f), d(14f), atticVent)
        drawCircle(frame.copy(alpha = 0.58f), d(14f), atticVent, style = Stroke(1.dp.toPx()))
        listOf(-6f, 0f, 6f).forEach { offset ->
            drawLine(frame.copy(alpha = 0.54f), atticVent + Offset(d(-7f), d(offset)), atticVent + Offset(d(7f), d(offset)), 0.8.dp.toPx())
        }

        // Eave camera fixture and status LED.
        if (state.cameras > 0) {
            val cameraTopLeft = cameraCenter - Offset(d(18f), d(10f))
            drawLine(deep.copy(alpha = 0.82f), cameraCenter + Offset(d(-12f), d(-17f)), cameraCenter + Offset(d(-5f), d(-5f)), 4.dp.toPx(), cap = StrokeCap.Round)
            drawLine(frame.copy(alpha = 0.78f), cameraCenter + Offset(d(-12f), d(-17f)), cameraCenter + Offset(d(-5f), d(-5f)), 1.6.dp.toPx(), cap = StrokeCap.Round)
            drawRoundRect(
                deep.copy(alpha = 0.36f),
                topLeft = cameraTopLeft + Offset(d(2f), d(4f)),
                size = Size(d(38f), d(21f)),
                cornerRadius = CornerRadius(d(8f), d(8f))
            )
            drawRoundRect(
                cameraBody,
                topLeft = cameraTopLeft,
                size = Size(d(38f), d(20f)), cornerRadius = CornerRadius(d(8f), d(8f))
            )
            drawLine(
                edge.copy(alpha = 0.36f),
                cameraTopLeft + Offset(d(7f), d(4f)),
                cameraTopLeft + Offset(d(25f), d(4f)),
                0.9.dp.toPx(),
                cap = StrokeCap.Round
            )
            val lensCenter = cameraCenter + Offset(d(10f), 0f)
            drawCircle(deep, d(7f), lensCenter)
            drawCircle(frame.copy(alpha = 0.58f), d(7f), lensCenter, style = Stroke(0.8.dp.toPx()))
            drawCircle(glass.copy(alpha = 0.86f), d(3f), lensCenter - Offset(d(1f), d(1f)))
            val cameraLed = if (state.onlineCameras == state.cameras) SafeGreen else WarningOrange
            drawCircle(cameraLed.copy(alpha = 0.52f + 0.48f * pulse), d(2.5f), cameraCenter + Offset(d(-10f), d(-2f)))
            drawCircle(frame.copy(alpha = 0.52f), d(1.5f), cameraCenter + Offset(d(-3f), d(3f)))
        }

        // A configured door/gate cover belongs on the perimeter, not on the garage. Two leaves
        // swing inward when it opens, keeping generic blinds and shades out of the security count.
        if (state.securityCoverCount > 0) {
            val gateLeft = point(588f, 562f)
            val gateRight = point(708f, 542f)
            val gateMiddle = point(648f, 552f)
            val leftOpenEnd = point(604f, 526f)
            val rightOpenEnd = point(690f, 516f)
            val leftEnd = gateMiddle + (leftOpenEnd - gateMiddle) * gateOpen
            val rightEnd = gateMiddle + (rightOpenEnd - gateMiddle) * gateOpen
            val gateColor = if (state.openCovers > 0) WarningOrange else frame
            drawLine(deep.copy(alpha = 0.64f), gateLeft + Offset(d(3f), d(7f)), gateLeft - Offset(d(3f), d(31f)), d(5f), StrokeCap.Round)
            drawLine(deep.copy(alpha = 0.64f), gateRight + Offset(d(3f), d(7f)), gateRight - Offset(d(3f), d(31f)), d(5f), StrokeCap.Round)
            drawLine(gateColor, gateLeft - Offset(0f, d(8f)), leftEnd - Offset(0f, d(8f)), d(3f), StrokeCap.Round)
            drawLine(gateColor, gateRight - Offset(0f, d(8f)), rightEnd - Offset(0f, d(8f)), d(3f), StrokeCap.Round)
            drawLine(gateColor.copy(alpha = 0.68f), gateLeft - Offset(0f, d(22f)), leftEnd - Offset(0f, d(22f)), d(2f), StrokeCap.Round)
            drawLine(gateColor.copy(alpha = 0.68f), gateRight - Offset(0f, d(22f)), rightEnd - Offset(0f, d(22f)), d(2f), StrokeCap.Round)
        }

        // Motion is localized to the walkway with a radar ripple and subtle footprints.
        if (state.motionCount > 0) {
            val motionCenter = point(700f, 548f)
            repeat(3) { ring ->
                val t = (phase + ring / 3f) % 1f
                drawCircle(
                    WarningOrange.copy(alpha = (1f - t) * 0.55f),
                    d(15f + t * 48f), motionCenter,
                    style = Stroke(1.3.dp.toPx())
                )
            }
            drawOval(WarningOrange.copy(alpha = 0.72f), point(675f, 536f), Size(d(11f), d(20f)))
            drawOval(WarningOrange.copy(alpha = 0.60f), point(695f, 556f), Size(d(10f), d(18f)))
        }
        if (state.sensorActivityCount > 0) {
            val sensorCenter = leftFace(0.26f, 0.47f)
            repeat(3) { ring ->
                val t = (phase + ring / 3f) % 1f
                drawCircle(
                    WarningOrange.copy(alpha = (1f - t) * 0.48f),
                    d(8f + t * 32f),
                    sensorCenter,
                    style = Stroke(1.1.dp.toPx())
                )
            }
        }

        // Localized hazards: a roof beacon for safety/alarm and a puddle for leak sensors.
        if (state.safetyAlerts > 0 || state.alarmMode == SecurityAlarmMode.TRIGGERED) {
            val beacon = point(645f, 246f)
            repeat(3) { ring ->
                val t = (phase + ring / 3f) % 1f
                drawCircle(AlertRed.copy(alpha = (1f - t) * 0.56f), d(8f + t * 38f), beacon, style = Stroke(1.3.dp.toPx()))
            }
            drawCircle(AlertRed.copy(alpha = 0.42f + 0.58f * pulse), d(7f), beacon)
            drawCircle(Color.White.copy(alpha = 0.82f), d(2.5f), beacon)
        }
        if (state.leakAlerts > 0) {
            val puddle = point(405f, 538f)
            drawOval(SecurityBlue.copy(alpha = 0.28f + 0.12f * pulse), puddle - Offset(d(25f), d(6f)), Size(d(50f), d(15f)))
            repeat(3) { drop ->
                val t = (phase + drop / 3f) % 1f
                drawCircle(SecurityBlue.copy(alpha = (1f - t) * 0.80f), d(4.5f - t * 1.5f), puddle + Offset(d((drop - 1) * 9f), d(-30f + t * 27f)))
            }
        }
    }
}

@Composable
private fun SecurityTile(group: SecurityGroup, count: Int, active: Int, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalHKIAppColors.current
    Surface(modifier.clip(itemCornerShape()).background(surfaceGradient(c.elevated), itemCornerShape()).clickable(onClick = onClick), itemCornerShape(), color = Color.Transparent) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(34.dp).background(group.color.copy(.15f), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) { Icon(group.icon, null, tint = group.color, modifier = Modifier.size(18.dp)) }
            Column(Modifier.weight(1f)) { Text(stringResource(group.titleRes), color = c.onSurface, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1); Text(stringResource(R.string.ui_active_0af2854, count, active), color = c.onMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
            Icon(Icons.Default.ChevronRight, null, tint = c.onMuted, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun SecurityGroupPage(group: SecurityGroup, items: List<HAEntity>, viewModel: MainViewModel, currentUrl: String,
    customIcons: Map<String, String>, cameraConfigs: Map<String, HKIButtonConfig>,
    edit: Boolean, onRemove: (String) -> Unit, onRename: (HAEntity) -> Unit, onReorder: (Int, Int) -> Unit, padding: PaddingValues) {
    val detailWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val detailColumns = responsiveDashboardColumnCount(detailWidth)
    if (edit && items.isNotEmpty()) {
        ReorderableGrid(items, true, onReorder, { it.entity_id }, GridCells.Fixed(detailColumns),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 96.dp + LocalMediaPlayerBarInset.current),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            axis = ReorderAxis.Vertical) { entity, _ ->
            Box {
                SecurityEntityCard(entity, group, viewModel, currentUrl, edit, customIcons[entity.entity_id], cameraConfigs[entity.entity_id])
                EditSettingsButton({ onRename(entity) }, Modifier.align(Alignment.Center))
                EditRemoveBadge({ onRemove(entity.entity_id) }, Modifier.align(Alignment.TopEnd))
            }
        }
    } else if (items.isEmpty()) {
        EmptyEditHint(Modifier.fillMaxSize().padding(padding))
    } else LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 96.dp + LocalMediaPlayerBarInset.current), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SecurityGroupSummary(group, items) }
        item(items.joinToString("|", prefix = "security-group-detail:") { it.entity_id }) {
            DashboardMasonryLayout(
                columns = detailColumns,
                modifier = Modifier.fillMaxWidth(),
                horizontalSpacing = 10.dp,
                verticalSpacing = 10.dp,
            ) {
                items.forEach { entity ->
                    key(entity.entity_id) {
                        SecurityEntityCard(entity, group, viewModel, currentUrl, edit, customIcons[entity.entity_id], cameraConfigs[entity.entity_id])
                    }
                }
            }
        }
    }
}

/** Card settings for a security entity: rename plus an MDI icon override (same picker as buttons/badges). */
@Composable
private fun SecurityCardSettingsDialog(
    currentName: String,
    defaultName: String,
    currentIcon: String,
    onDismiss: () -> Unit,
    onSave: (name: String?, icon: String?) -> Unit
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    var icon by remember(currentIcon) { mutableStateOf(currentIcon) }
    var showIconPicker by remember { mutableStateOf(false) }
    if (showIconPicker) {
        MdiIconPickerDialog(
            current = icon,
            onDismiss = { showIconPicker = false },
            onSelect = { icon = it; showIconPicker = false }
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            ModernSettingsDialogTitle(
                stringResource(R.string.security_card_title),
                stringResource(R.string.security_card_subtitle)
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SettingsSubcategory(stringResource(R.string.ui_identity_7e5a975), stringResource(R.string.ui_optional_display_name_and_icon_override_f7a6cda))
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text(stringResource(R.string.ui_name_709a232)) }, placeholder = { Text(defaultName) }, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.ui_icon_716f63b), style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (icon.isNotBlank()) MdiIcon(icon, size = 24.dp)
                    Text(icon.ifBlank { stringResource(R.string.ui_auto_c614ba7) }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { showIconPicker = true }) { Text(stringResource(R.string.ui_change_64fbd99)) }
                    if (icon.isNotBlank()) TextButton(onClick = { icon = "" }) { Text(stringResource(R.string.ui_clear_719ea39)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim().takeIf { it.isNotEmpty() }, icon.trim().takeIf { it.isNotEmpty() }) }) { Text(stringResource(R.string.ui_save_efc007a)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onSave(null, null) }) { Text(stringResource(R.string.ui_reset_44c57ab)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_cancel_77dfd21)) }
            }
        }
    )
}

@Composable
private fun SecurityGroupSummary(group: SecurityGroup, items: List<HAEntity>) {
    val c = LocalHKIAppColors.current
    val active = items.count(HAEntity::isSecurityActive)
    Surface(Modifier.fillMaxWidth().background(surfaceGradient(c.elevated), itemCornerShape()), itemCornerShape(), color = Color.Transparent) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(34.dp).background(group.color.copy(.15f), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                    Icon(group.icon, null, tint = group.color, modifier = Modifier.size(18.dp))
                }
                Column {
                    Text(pluralStringResource(R.plurals.security_entity_count, items.size, items.size),
                        style = MaterialTheme.typography.titleSmall, color = c.onSurface, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(group.subtitleRes), style = MaterialTheme.typography.bodySmall, color = c.onMuted)
                }
            }
            Spacer(Modifier.height(14.dp))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryStat(group.icon, group.color, items.size.toString(), stringResource(R.string.security_stat_total))
                SummaryStat(Icons.Default.NotificationsActive, if (active > 0) WarningOrange else c.onMuted, active.toString(), stringResource(R.string.security_stat_active))
                SummaryStat(Icons.Default.VerifiedUser, SafeGreen, (items.size - active).toString(), stringResource(R.string.security_stat_clear))
            }
        }
    }
}

@Composable
private fun SummaryStat(icon: ImageVector, color: Color, value: String, label: String) {
    val c = LocalHKIAppColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, tint = color, modifier = Modifier.size(15.dp))
            Text(value, style = MaterialTheme.typography.titleSmall, color = c.onSurface, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = c.onMuted, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun SecurityEntityCard(entity: HAEntity, group: SecurityGroup, viewModel: MainViewModel, currentUrl: String, editMode: Boolean = false, iconOverride: String? = null, cameraConfig: HKIButtonConfig? = null) {
    if (entity.entity_id.startsWith("camera.")) { SecurityCameraCard(entity, viewModel, currentUrl, cameraConfig); return }
    val c = LocalHKIAppColors.current
    var dialog by remember { mutableStateOf(false) }
    val active = entity.isSecurityActive()
    Surface(Modifier.fillMaxWidth().clip(itemCornerShape()).background(surfaceGradient(c.elevated), itemCornerShape()).clickable(enabled = !editMode) { dialog = true }, itemCornerShape(), color = Color.Transparent) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).background((if (active) group.color else c.onMuted).copy(.15f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                if (iconOverride != null) MdiIcon(iconOverride, contentDescription = null, tint = if (active) group.color else c.onMuted, size = 24.dp)
                else Icon(group.icon, null, tint = if (active) group.color else c.onMuted)
            }
            Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(entity.friendlyName ?: entity.entity_id, color = c.onSurface, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(entity.localizedStateLabel(), color = if (active) group.color else c.onMuted, style = MaterialTheme.typography.bodySmall) }
            Icon(Icons.Default.ChevronRight, null, tint = c.onMuted)
        }
    }
    if (dialog) SecurityEntityDialog(entity, viewModel) { dialog = false }
}

@Composable
private fun SecurityEntityDialog(entity: HAEntity, viewModel: MainViewModel, onDismiss: () -> Unit) {
    when (entity.entity_id.substringBefore('.')) {
        "lock" -> HKILockDialog(
            entity = entity,
            viewModel = viewModel,
            titleOverrides = mapOf(entity.entity_id to entity.friendlyName),
            onDismiss = onDismiss
        )
        "cover" -> SecurityCoverDialog(entity, viewModel, onDismiss)
        "alarm_control_panel" -> HKIAlarmDialog(
            entity = entity,
            viewModel = viewModel,
            titleOverride = entity.friendlyName,
            onDismiss = onDismiss
        )
        "person" -> PersonDetailDialog(entity, viewModel, onDismiss)
        else -> GenericEntityDialog(
            entity = entity,
            viewModel = viewModel,
            titleOverride = entity.friendlyName,
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun SecurityCoverDialog(entity: HAEntity, viewModel: MainViewModel, onDismiss: () -> Unit) {
    val openLabel = stringResource(R.string.security_cover_open)
    val stopLabel = stringResource(R.string.security_cover_stop)
    val closeLabel = stringResource(R.string.security_cover_close)
    var selectedAction by remember(entity.entity_id, entity.state) {
        mutableStateOf(when (entity.state) { "open", "opening" -> openLabel; "closed", "closing" -> closeLabel; else -> stopLabel })
    }
    val tabs = listOf(
        Triple(openLabel, Icons.Default.ArrowUpward) { selectedAction = openLabel; viewModel.controlCover(entity.entity_id, "open_cover") },
        Triple(stopLabel, Icons.Default.Stop) { selectedAction = stopLabel; viewModel.controlCover(entity.entity_id, "stop_cover") },
        Triple(closeLabel, Icons.Default.ArrowDownward) { selectedAction = closeLabel; viewModel.controlCover(entity.entity_id, "close_cover") }
    )
    HKIDialog(
        entity = entity,
        viewModel = viewModel,
        onDismiss = onDismiss,
        icon = Icons.Default.Blinds,
        iconTint = PresencePurple,
        titleOverride = entity.friendlyName,
        statusText = entity.state.replace('_', ' ').uppercase(),
        tabs = tabs,
        currentTab = selectedAction
    ) {
        BlindControlContent(entity, viewModel, activeColor = PresencePurple)
    }
}

@Composable
private fun SecurityCameraCard(entity: HAEntity, viewModel: MainViewModel, currentUrl: String, config: HKIButtonConfig? = null) {
    val accessToken by viewModel.accessToken.collectAsState()
    val itemCornerRadius = LocalItemCornerRadius.current
    var dialog by remember { mutableStateOf(false) }
    // Reuse the regular camera stack widget (live stream, label overlay) as a single full-width card.
    val stack = remember(entity.entity_id, config, itemCornerRadius) {
        HKIButtonStack(
            id = "security_camera_${entity.entity_id}",
            entityIds = listOf(entity.entity_id),
            columns = 1,
            isSquare = false,
            cornerRadius = itemCornerRadius,
            stackType = "camera",
            cameraAspectRatio = 16f / 9f,
            buttonConfigs = config?.let { mapOf(entity.entity_id to it) } ?: emptyMap()
        )
    }
    CameraStackContent(
        stack = stack,
        entities = listOf(entity),
        currentUrl = currentUrl,
        accessToken = accessToken,
        isEditMode = false,
        onEntityClick = { dialog = true },
        onButtonSettings = {},
        onRemoveEntity = {},
        onReorderEntities = { _, _ -> }
    )
    if (dialog) {
        val live = resolveEntityCameraUrl(entity, currentUrl, preferLive = true)
        HKICameraDialog(config?.name ?: entity.friendlyName ?: entity.entity_id, live,
            liveWebUrl = live, authToken = accessToken, entity = entity, viewModel = viewModel, onDismiss = { dialog = false })
    }
}

@Composable
private fun SecurityEntitySettings(config: HKISecurityConfig, allEntities: List<HAEntity>, onSave: (HKISecurityConfig) -> Unit, setBack: ((() -> Unit)?) -> Unit) {
    val c = LocalHKIAppColors.current
    var cfg by remember(config) { mutableStateOf(config) }
    var category by remember { mutableStateOf<String?>(null) }
    var picker by remember { mutableStateOf(false) }
    LaunchedEffect(category) { setBack(if (category == null) null else {{ category = null }}) }
    fun save(next: HKISecurityConfig) { cfg = next; onSave(next) }
    val group = securityGroups.find { it.key == category }
    if (picker && group != null) AdvancedEntitySearchDialog(
        allEntities = allEntities,
        onDismiss = { picker = false },
        onEntitiesSelected = { ids -> save(cfg.copy(extraEntityIds = cfg.extraEntityIds + (group.key to ids))); picker = false },
        title = stringResource(R.string.ui_select_0fc8ec5, stringResource(group.titleRes)),
        singleSelect = false,
        preselectedIds = cfg.extraEntityIds[group.key].orEmpty().toSet()
    )
    if (category == null) {
        securityGroups.forEach { g ->
            Surface(Modifier.fillMaxWidth().clickable { category = g.key }, itemCornerShape(), color = c.subtleSurface) { Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) { Icon(g.icon, null, tint = g.color); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(stringResource(g.titleRes), color = c.onSurface, fontWeight = FontWeight.SemiBold); Text(if (cfg.extraEntityIds[g.key].orEmpty().isEmpty()) stringResource(R.string.ui_auto_discovered_e0643da) else stringResource(R.string.ui_auto_manual_342b68e, cfg.extraEntityIds[g.key].orEmpty().size), color = c.onMuted, style = MaterialTheme.typography.bodySmall) }; Icon(Icons.Default.ChevronRight, null, tint = c.onMuted) } }
        }
        // Removed entities only exist while the view still discovers entities live; once it has an
        // explicit list, removing deletes from that list.
        if (!cfg.manualOnly || cfg.hiddenEntityIds.isNotEmpty()) Surface(Modifier.fillMaxWidth().clickable { category = "hidden" }, itemCornerShape(), color = c.subtleSurface) { Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.VisibilityOff, null, tint = c.onMuted); Spacer(Modifier.width(12.dp)); Text(stringResource(R.string.ui_removed_entities_559c584, cfg.hiddenEntityIds.size), color = c.onSurface, modifier = Modifier.weight(1f)); Icon(Icons.Default.ChevronRight, null, tint = c.onMuted) } }
        return
    }
    if (category == "hidden") {
        if (cfg.hiddenEntityIds.isEmpty()) Text(stringResource(R.string.ui_nothing_removed_d67902f), color = c.onMuted)
        cfg.hiddenEntityIds.forEach { id -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(allEntities.find { it.entity_id == id }?.friendlyName ?: id, Modifier.weight(1f), color = c.onSurface, maxLines = 1); IconButton({ save(cfg.copy(hiddenEntityIds = cfg.hiddenEntityIds - id)) }) { Icon(Icons.Default.Close, stringResource(R.string.security_restore)) } } }
        return
    }
    if (group != null) {
        Text(stringResource(R.string.ui_matching_entities_are_added_automatically_by_home_assistan_07ebdac), color = c.onMuted, style = MaterialTheme.typography.bodySmall)
        cfg.extraEntityIds[group.key].orEmpty().forEach { id -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(allEntities.find { it.entity_id == id }?.friendlyName ?: id, Modifier.weight(1f), color = c.onSurface); IconButton({ save(cfg.copy(extraEntityIds = cfg.extraEntityIds + (group.key to (cfg.extraEntityIds[group.key].orEmpty() - id)))) }) { Icon(Icons.Default.Close, stringResource(R.string.action_remove)) } } }
        TextButton({ picker = true }) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.ui_add_or_edit_entities_b59919b)) }
    }
}

@Composable private fun SecuritySectionHeader(count: String) { val c = LocalHKIAppColors.current; Row(Modifier.fillMaxWidth().padding(20.dp, 22.dp, 20.dp, 10.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text(stringResource(R.string.ui_cameras_d3daff3), color = c.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text(count, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) } }

@Composable
fun EmptyEditHint(
    modifier: Modifier = Modifier,
    message: String? = null
) {
    val resolvedMessage = message ?: stringResource(R.string.security_empty)
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(resolvedMessage, color = Color.Gray, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}
