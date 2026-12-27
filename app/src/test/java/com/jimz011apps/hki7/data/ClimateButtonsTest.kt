package com.jimz011apps.hki7.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClimateButtonsTest {
    private val button = HKIActionButton(id = "a", entityId = "switch.boiler")

    @Test
    fun aClimateConfigSavedBeforeTheButtonsStillLoads() {
        val old = Json.decodeFromString<HKIClimateConfig>("""{"extraClimateIds":["climate.a"]}""")
        assertTrue(old.thermostatButtons.isEmpty() && old.dialogButtons.isEmpty())
    }

    @Test
    fun clearingTheViewKeepsTheUsersButtonsAndDialogs() {
        val config = HKIClimateConfig(
            extraClimateIds = listOf("climate.a"),
            dialogSettings = mapOf("climate.a" to HKIClimateDialogSettings(dialogControl = "dial")),
            thermostatButtons = listOf(button),
            dialogButtons = mapOf("climate.a" to listOf(button))
        )
        assertEquals(config.copy(extraClimateIds = emptyList()), config.userSetup())
        assertEquals(HKIClimateConfig(), null.userSetup())
    }

    @Test
    fun removingAThermostatFromTheViewKeepsItsDialogButtonsForWhenItReturns() {
        val config = HKIClimateConfig(extraClimateIds = listOf("climate.a"), dialogButtons = mapOf("climate.a" to listOf(button)))
        assertEquals(config.dialogButtons, config.withoutEntity("climate.a").dialogButtons)
    }
}
