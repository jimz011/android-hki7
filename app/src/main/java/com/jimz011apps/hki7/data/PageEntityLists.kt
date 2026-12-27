package com.jimz011apps.hki7.data

/*
 * Security, Climate, Battery and Energy keep lists of the entities the user added. Removing an
 * entity used to add it to a "hidden" list instead, so picking it again later left it invisible.
 * Once a view has an explicit list (manualOnly, set by every import and by the first removal), a
 * removal deletes the entity from that list and the hidden list is no longer used. These helpers
 * apply that rule, and clean up hidden lists saved before it.
 */

/** [this] in the user's [order] (by [key]); items the order does not name follow in their
 *  original order. */
internal fun <T> List<T>.orderedBy(order: List<String>, key: (T) -> String): List<T> {
    if (order.isEmpty()) return this
    val rank = order.withIndex().associate { (i, k) -> k to i }
    return withIndex().sortedWith(compareBy({ rank[key(it.value)] ?: Int.MAX_VALUE }, { it.index })).map { it.value }
}

/** Every entity id the Security config lists in any group. */
internal fun HKISecurityConfig.listedEntityIds(): Set<String> =
    extraEntityIds.values.flatten().toSet()

/** Every entity id the Climate config lists, across sensors, devices and Outside. */
internal fun HKIClimateConfig.listedEntityIds(): Set<String> = buildSet {
    extraSensorIds.values.forEach(::addAll)
    addAll(extraClimateIds); addAll(purifierEntityIds); addAll(extraHumidifierIds); addAll(extraFanIds)
    addAll(outsideTemperatureIds); addAll(outsideHumidityIds); addAll(outsidePressureIds)
}

/** Drops [entityId] from every Security group. */
internal fun HKISecurityConfig.withoutEntity(entityId: String): HKISecurityConfig =
    copy(extraEntityIds = extraEntityIds.mapValues { (_, ids) -> ids - entityId })

/** Drops [entityId] from every Climate list. */
/** What clearing or re-importing the Climate view from scratch keeps: that rebuilds which entities the
 *  view shows, not the dialogs' setup or the buttons the user made. */
internal fun HKIClimateConfig?.userSetup(): HKIClimateConfig = HKIClimateConfig(
    dialogSettings = this?.dialogSettings.orEmpty(),
    thermostatButtons = this?.thermostatButtons.orEmpty(),
    dialogButtons = this?.dialogButtons.orEmpty()
)

internal fun HKIClimateConfig.withoutEntity(entityId: String): HKIClimateConfig = copy(
    extraSensorIds = extraSensorIds.mapValues { (_, ids) -> ids - entityId },
    extraClimateIds = extraClimateIds - entityId,
    purifierEntityIds = purifierEntityIds - entityId,
    extraHumidifierIds = extraHumidifierIds - entityId,
    extraFanIds = extraFanIds - entityId,
    outsideTemperatureIds = outsideTemperatureIds - entityId,
    outsideHumidityIds = outsideHumidityIds - entityId,
    outsidePressureIds = outsidePressureIds - entityId,
    humidifierFanEntityIds = humidifierFanEntityIds.filterValues { it != entityId }
)

/**
 * With an explicit list, hidden entries are folded into it: anything still both listed and hidden
 * (saved by the old remove) leaves the list, and the hidden list empties. Anything the user adds
 * again later is then simply listed and shown.
 */
internal fun HKISecurityConfig.normalizedRemovals(): HKISecurityConfig {
    if (!manualOnly || hiddenEntityIds.isEmpty()) return this
    val hidden = hiddenEntityIds.toSet()
    return copy(
        extraEntityIds = extraEntityIds.mapValues { (_, ids) -> ids.filterNot { it in hidden } },
        hiddenEntityIds = emptyList()
    )
}

internal fun HKIClimateConfig.normalizedRemovals(): HKIClimateConfig {
    if (!manualOnly || hiddenEntityIds.isEmpty()) return this
    return hiddenEntityIds.fold(this) { config, id -> config.withoutEntity(id) }
        .copy(hiddenEntityIds = emptyList())
}

/** Battery entities can also come from a listed device, so hidden ids that are not in the
 *  entity list stay hidden; only re-adding them shows them again. */
internal fun HKIBatteryConfig.normalizedRemovals(previous: HKIBatteryConfig?): HKIBatteryConfig {
    val added = extraEntityIds.toSet() - previous?.extraEntityIds.orEmpty().toSet()
    var hidden = hiddenEntityIds.filterNot { it in added }
    var listed = extraEntityIds
    if (manualOnly) {
        val hiddenSet = hidden.toSet()
        listed = listed.filterNot { it in hiddenSet }
        hidden = hidden.filterNot { it in extraEntityIds }
    }
    return copy(extraEntityIds = listed, hiddenEntityIds = hidden)
}

/** Energy device lists: picking a removed device again takes it off the matching hidden list. */
internal fun HKIEnergyConfig.normalizedRemovals(previous: HKIEnergyConfig?): HKIEnergyConfig {
    fun added(now: List<String>, before: List<String>?) = now.toSet() - before.orEmpty().toSet()
    return copy(
        hiddenPowerDeviceEntityIds = hiddenPowerDeviceEntityIds - added(deviceEntityIds, previous?.deviceEntityIds),
        hiddenEnergyDeviceEntityIds = hiddenEnergyDeviceEntityIds - added(energyDeviceEntityIds, previous?.energyDeviceEntityIds),
        hiddenWaterDeviceEntityIds = hiddenWaterDeviceEntityIds - added(waterDeviceEntityIds, previous?.waterDeviceEntityIds)
    )
}
