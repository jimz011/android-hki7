package com.jimz011apps.hki7.data

/** Entity domains for which Home Assistant registers a `<domain>.toggle` service. */
private val TOGGLE_SERVICE_DOMAINS = setOf(
    "light", "switch", "fan", "input_boolean", "media_player", "humidifier", "siren", "climate",
    "remote", "cover", "valve", "automation", "script",
)

/** Domains that are run rather than switched: they have one service and no `toggle`. */
private val RUN_SERVICES = mapOf(
    "scene" to "scene.turn_on",
    "button" to "button.press",
    "input_button" to "input_button.press",
)

/** Whether a tap on this entity can only mean "run it": a scene, a script or a button. */
fun isRunnableEntity(entityId: String): Boolean =
    entityId.substringBefore('.').let { it in RUN_SERVICES || it == "script" }

/**
 * The full service name (`domain.service`) a toggle of [entityId] calls, or null when Home Assistant
 * has none for it. `<domain>.toggle` cannot be assumed: calling one that does not exist fails without
 * anything happening on screen.
 *
 * Locks return null on purpose. "toggle" is stored for every dashboard button whose settings were
 * ever saved, so giving it a meaning here would let a plain tap unlock a door nobody chose to unlock.
 */
fun entityToggleService(entityId: String): String? {
    val domain = entityId.substringBefore('.', "")
    return when (domain) {
        in RUN_SERVICES -> RUN_SERVICES[domain]
        in TOGGLE_SERVICE_DOMAINS -> "$domain.toggle"
        // Groups have no service of their own for this; the generic one toggles their members.
        "group" -> "homeassistant.toggle"
        else -> null
    }
}

private val DIALOG_FIRST_DOMAINS = setOf(
    "sensor", "binary_sensor", "camera", "climate", "cover", "lock", "fan", "humidifier",
    "alarm_control_panel", "person", "vacuum",
)

/** What a `default` tap does on a dashboard: toggle or run what has a one-tap meaning, else open the dialog. */
fun dashboardDefaultTap(entityId: String): String =
    if (entityId.substringBefore('.') in DIALOG_FIRST_DOMAINS || entityToggleService(entityId) == null) "more_info"
    else "toggle"
