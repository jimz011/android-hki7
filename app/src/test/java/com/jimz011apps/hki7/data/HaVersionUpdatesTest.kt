package com.jimz011apps.hki7.data

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HaVersionUpdatesTest {
    private fun sensor(id: String, state: String, name: String? = null) = HAEntity(
        entity_id = id,
        state = state,
        attributes = name?.let { buildJsonObject { put("friendly_name", it) } }
    )

    private fun registryEntry(id: String, platform: String, uniqueId: String) =
        HAEntityRegistryEntry(entity_id = id, platform = platform, unique_id = uniqueId)

    @Test
    fun `versions order like Home Assistant orders them`() {
        assertTrue(compareHaVersions("2026.12.3", "2026.12.2")!! > 0)
        assertTrue(compareHaVersions("2027.1.0", "2026.12.10")!! > 0)
        assertTrue(compareHaVersions("2026.12.0", "2026.12.0b5")!! > 0)
        assertTrue(compareHaVersions("2026.12.0b10", "2026.12.0b9")!! > 0)
        assertTrue(compareHaVersions("2027.1.0b0", "2027.1.0.dev202612120218")!! > 0)
        assertTrue(compareHaVersions("2027.1.0.dev202612130218", "2027.1.0.dev202612120218")!! > 0)
        assertEquals(0, compareHaVersions("2026.12.2", "2026.12.2"))
        assertNull(compareHaVersions("unavailable", "2026.12.2"))
    }

    @Test
    fun `the channel is read from the version`() {
        assertEquals(HaReleaseChannel.STABLE, haReleaseChannelOf("2026.12.2"))
        assertEquals(HaReleaseChannel.BETA, haReleaseChannelOf("2027.1.0b1"))
        assertEquals(HaReleaseChannel.DEV, haReleaseChannelOf("2027.1.0.dev202612120218"))
    }

    @Test
    fun `default entity ids name the channel when there is no registry`() {
        val readings = haVersionSensorReadings(
            listOf(
                sensor("sensor.home_assistant_versions", "2026.12.2"),
                sensor("sensor.home_assistant_versions_beta", "2026.12.2"),
                sensor("sensor.docker_hub_dev", "2027.1.0.dev202612120218"),
                sensor("sensor.current_version", "2026.12.1"),
                sensor("sensor.docker_hub", "unavailable"),
                sensor("sensor.living_room_temperature", "21.5"),
            ),
            registry = emptyList()
        )
        assertEquals(
            mapOf(
                "sensor.home_assistant_versions" to HaReleaseChannel.STABLE,
                "sensor.home_assistant_versions_beta" to HaReleaseChannel.BETA,
                "sensor.docker_hub_dev" to HaReleaseChannel.DEV,
            ),
            readings.associate { it.entityId to it.channel }
        )
    }

    @Test
    fun `the registry finds renamed sensors and leaves the local one out`() {
        val readings = haVersionSensorReadings(
            listOf(
                sensor("sensor.ha_latest", "2027.1.0b2", name = "HA latest"),
                sensor("sensor.ha_installed", "2026.12.1"),
                sensor("sensor.home_assistant_versions", "2026.12.2"),
            ),
            registry = listOf(
                registryEntry("sensor.ha_latest", "version", "abc_supervisor"),
                registryEntry("sensor.ha_installed", "version", "def_local"),
            )
        )
        // A renamed sensor whose value is a beta is on the beta channel; an unrelated sensor that
        // merely has a version-like id is ignored once the registry can tell.
        assertEquals(listOf(HaVersionReading("sensor.ha_latest", "2027.1.0b2", HaReleaseChannel.BETA)), readings)
    }

    @Test
    fun `a stable home uses its stable sensor even with a beta one installed`() {
        val readings = listOf(
            HaVersionReading("sensor.home_assistant_versions", "2026.12.2", HaReleaseChannel.STABLE),
            HaVersionReading("sensor.home_assistant_versions_beta", "2027.1.0b1", HaReleaseChannel.BETA),
        )
        assertEquals("2026.12.2", haUpdateVersion("2026.12.1", readings, null, emptyMap()))
        assertNull(haUpdateVersion("2026.12.2", readings, null, emptyMap()))
        // On a beta, the beta sensor decides.
        assertEquals("2027.1.0b1", haUpdateVersion("2027.1.0b0", readings, null, emptyMap()))
    }

    @Test
    fun `supervisor's update entity puts a home between betas on the beta channel`() {
        val readings = listOf(
            HaVersionReading("sensor.home_assistant_versions", "2026.12.2", HaReleaseChannel.STABLE),
            HaVersionReading("sensor.home_assistant_versions_beta", "2027.1.0b1", HaReleaseChannel.BETA),
        )
        assertEquals("2027.1.0b1", haUpdateVersion("2026.12.2", readings, "2027.1.0b1", emptyMap()))
    }

    @Test
    fun `the newest of several sensors on one channel wins`() {
        val readings = listOf(
            HaVersionReading("sensor.home_assistant_versions", "2026.12.2", HaReleaseChannel.STABLE),
            HaVersionReading("sensor.docker_hub", "2026.12.3", HaReleaseChannel.STABLE),
        )
        assertEquals("2026.12.3", latestHaVersionFromSensors(readings, HaReleaseChannel.STABLE))
    }

    @Test
    fun `without a sensor on its own channel the nearest one is used`() {
        val betaOnly = listOf(HaVersionReading("sensor.docker_hub_beta", "2027.1.0b1", HaReleaseChannel.BETA))
        assertEquals("2027.1.0b1", latestHaVersionFromSensors(betaOnly, HaReleaseChannel.STABLE))
    }

    @Test
    fun `without sensors the published version for the home's channel is used`() {
        val published = mapOf(
            HaReleaseChannel.STABLE to "2026.12.3",
            HaReleaseChannel.BETA to "2027.1.0b1",
        )
        assertEquals("2026.12.3", haUpdateVersion("2026.12.2", emptyList(), null, published))
        assertEquals("2027.1.0b1", haUpdateVersion("2027.1.0b0", emptyList(), null, published))
        assertNull(haUpdateVersion("2026.12.3", emptyList(), null, published))
        assertNull(haUpdateVersion("2026.12.2", emptyList(), null, emptyMap()))
    }

    @Test
    fun `supervisor's latest version is read from the core update entity`() {
        val entity = HAEntity(
            entity_id = "update.home_assistant_core_update",
            state = "on",
            attributes = buildJsonObject { put("latest_version", JsonPrimitive("2027.1.0b1")) }
        )
        assertEquals("2027.1.0b1", haCoreUpdateLatest(listOf(entity)))
        assertNull(haCoreUpdateLatest(emptyList()))
    }
}
