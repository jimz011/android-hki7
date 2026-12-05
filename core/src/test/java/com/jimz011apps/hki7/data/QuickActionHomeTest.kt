package com.jimz011apps.hki7.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which home a quick action runs against — what lets the car show every home's shortcuts. */
class QuickActionHomeTest {

    private fun action(instanceId: String?) =
        HKIQuickAction(id = "test", entityId = "light.kitchen", instanceId = instanceId)

    @Test
    fun `an entry keeps its own home whichever home is active`() {
        assertEquals("cabin", action("cabin").homeId("house", setOf("house", "cabin")))
    }

    @Test
    fun `an entry saved before homes were recorded follows the active home`() {
        assertEquals("house", action(null).homeId("house", setOf("house", "cabin")))
    }

    @Test
    fun `an entry naming a home this phone does not have follows the active home`() {
        assertEquals("house", action("elsewhere").homeId("house", setOf("house", "cabin")))
    }

    @Test
    fun `no known homes means the stored home is trusted`() {
        assertEquals("cabin", action("cabin").homeId("house"))
    }

    @Test
    fun `nothing to run against without a home or an active one`() {
        assertNull(action(null).homeId(null))
    }
}
