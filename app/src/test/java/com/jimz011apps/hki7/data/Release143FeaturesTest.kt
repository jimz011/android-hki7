package com.jimz011apps.hki7.data

import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.ui.components.parseHexRgb
import com.jimz011apps.hki7.ui.components.rgbToHexString
import com.jimz011apps.hki7.ui.utils.ColorSaturationTier
import com.jimz011apps.hki7.ui.utils.colorNameParts
import com.jimz011apps.hki7.ui.utils.colorTemperatureNameRes
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Release143FeaturesTest {

    @Test
    fun emptyUnraidSlotIsNotAProblem() {
        assertTrue(unraidSlotIsEmpty("DISK_NP_DSBL", null, null))
        assertTrue(unraidSlotIsEmpty("disk_np", "", null))
        // Assigned but gone: still a fault.
        assertFalse(unraidSlotIsEmpty("DISK_NP_MISSING", null, null))
        // A slot that names a disk holds one.
        assertFalse(unraidSlotIsEmpty("DISK_NP_DSBL", "sdb", null))
        assertFalse(unraidSlotIsEmpty("PASSED", null, null))
        assertFalse(unraidSlotIsEmpty(null, null, null))
    }

    @Test
    fun movedReordersAndIgnoresBadIndexes() {
        assertEquals(listOf("b", "c", "a"), listOf("a", "b", "c").moved(0, 2))
        assertEquals(listOf("c", "a", "b"), listOf("a", "b", "c").moved(2, 0))
        assertEquals(listOf("a", "b"), listOf("a", "b").moved(0, 5))
    }

    @Test
    fun colorNamesFollowHkiElements() {
        // The user's example: an orange-red at full saturation.
        val vivid = colorNameParts(hue = 25f, saturationPercent = 95f)
        assertEquals(ColorSaturationTier.Vivid, vivid.tier)
        assertEquals(R.string.color_hue_orange_red, vivid.hue)
        assertEquals(ColorSaturationTier.White, colorNameParts(200f, 2f).tier)
        assertEquals(ColorSaturationTier.LightGray, colorNameParts(200f, 10f).tier)
        assertEquals(ColorSaturationTier.Pale, colorNameParts(200f, 20f).tier)
        assertEquals(ColorSaturationTier.Plain, colorNameParts(200f, 60f).tier)
        assertEquals(ColorSaturationTier.Bright, colorNameParts(200f, 80f).tier)
        assertEquals(R.string.color_hue_rose, colorNameParts(350f, 100f).hue)
        assertEquals(R.string.color_hue_red, colorNameParts(360f, 100f).hue)
        assertEquals(R.string.color_temp_warm_white, colorTemperatureNameRes(2700))
        assertEquals(R.string.color_temp_cool_daylight, colorTemperatureNameRes(6500))
    }

    @Test
    fun hexParsingAcceptsShortAndLongForms() {
        assertEquals(listOf(255, 137, 14), parseHexRgb("#FF890E"))
        assertEquals(listOf(255, 137, 14), parseHexRgb("ff890e"))
        assertEquals(listOf(255, 255, 0), parseHexRgb("#ff0"))
        assertNull(parseHexRgb("#ff89"))
        assertNull(parseHexRgb("zzzzzz"))
        assertEquals("#FF890E", rgbToHexString(listOf(255, 137, 14)))
    }

    @Test
    fun persistentNotificationEventsAccumulate() {
        fun event(raw: String) = parsePersistentNotificationEvent(Json.parseToJsonElement(raw).jsonObject)!!
        val current = event(
            """{"type":"current","notifications":{
                "http-login":{"notification_id":"http-login","title":"Login attempt failed","message":"From 10.0.0.9","created_at":"2026-12-23T10:00:00+00:00"},
                "config_entry_reconfigure":{"notification_id":"config_entry_reconfigure","title":null,"message":"Hue needs attention","created_at":"2026-12-23T11:00:00+00:00"}}}"""
        )
        var list = emptyList<HaPersistentNotification>().applying(current)
        assertEquals(listOf("config_entry_reconfigure", "http-login"), list.map { it.id })
        assertNull(list.first().title)

        list = list.applying(event("""{"type":"removed","notifications":{"http-login":{"notification_id":"http-login"}}}"""))
        assertEquals(listOf("config_entry_reconfigure"), list.map { it.id })

        list = list.applying(event("""{"type":"added","notifications":{"x":{"notification_id":"x","message":"New","created_at":"2026-12-23T12:00:00Z"}}}"""))
        assertEquals(listOf("x", "config_entry_reconfigure"), list.map { it.id })
    }

    @Test
    fun systemLogParsesGroupedEntries() {
        val raw = Json.parseToJsonElement(
            """[{"name":"homeassistant.components.hue","message":["Connection lost","Retrying"],"level":"WARNING",
                "source":["components/hue/bridge.py",120],"timestamp":1766480000.5,"exception":"","count":3,"first_occurred":1766470000.0},
               {"name":"custom_components.foo","message":["Boom"],"level":"ERROR","source":["custom_components/foo/__init__.py",9],
                "timestamp":1766490000.0,"exception":"Traceback (most recent call last):\n  ValueError","count":1,"first_occurred":1766490000.0}]"""
        ).jsonArray
        val entries = parseSystemLog(raw)
        assertEquals(listOf("ERROR", "WARNING"), entries.map { it.level })
        assertEquals("components/hue/bridge.py:120", entries[1].source)
        assertEquals(3, entries[1].count)
        assertNull(entries[1].exception)
        assertTrue(entries[0].asText().contains("ValueError"))
        assertEquals(1766490000000L, entries[0].timestamp)
    }

    @Test
    fun rawLogKeepsTracebacksWithTheirRecord() {
        val text = """
            2026-12-23 10:00:00.123 INFO (MainThread) [homeassistant.core] Starting
            2026-12-23 10:00:01.000 ERROR (MainThread) [custom_components.foo] Setup failed
            Traceback (most recent call last):
              File "x.py", line 1
            ValueError: nope
            2026-12-23 10:00:02.000 WARNING (MainThread) [homeassistant.loader] Custom integration
        """.trimIndent()
        val records = parseRawHaLog(text)
        assertEquals(listOf("INFO", "ERROR", "WARNING"), records.map { it.level })
        assertTrue(records[1].text.contains("ValueError: nope"))
        assertEquals("ERROR", logLevelBucket("CRITICAL"))
        assertEquals(2, parseRawHaLog(text, maxRecords = 2).size)
    }

    @Test
    fun uptimeStatusFromEitherIntegration() {
        assertEquals(UptimeStatus.UP, uptimeStatusOf("up", null))
        assertEquals(UptimeStatus.DOWN, uptimeStatusOf("seems_down", "on"))
        assertEquals(UptimeStatus.PAUSED, uptimeStatusOf("pause", null))
        assertEquals(UptimeStatus.PENDING, uptimeStatusOf("not_checked_yet", null))
        assertEquals(UptimeStatus.MAINTENANCE, uptimeStatusOf("maintenance", null))
        // UptimeRobot's binary sensor alone.
        assertEquals(UptimeStatus.DOWN, uptimeStatusOf(null, "off"))
        assertEquals(UptimeStatus.UNKNOWN, uptimeStatusOf("unavailable", "unavailable"))
        assertTrue(UptimeStatus.DOWN.severity() < UptimeStatus.UP.severity())
    }

    @Test
    fun upsStateRuntimeAndFormatting() {
        assertEquals(UpsPowerState.ONLINE, upsPowerState("ONLINE"))
        assertEquals(UpsPowerState.CHARGING, upsPowerState("OL CHRG"))
        assertEquals(UpsPowerState.ON_BATTERY, upsPowerState("OB DISCHRG"))
        assertEquals(UpsPowerState.LOW_BATTERY, upsPowerState("OB LB"))
        assertEquals(UpsPowerState.ON_BATTERY, upsPowerState("On Battery"))
        assertEquals(UpsPowerState.OFFLINE, upsPowerState("COMMLOST"))
        assertEquals(UpsPowerState.UNKNOWN, upsPowerState("unavailable"))
        assertEquals(30.0, runtimeMinutes(1800.0, "s")!!, 0.001)
        assertEquals(42.0, runtimeMinutes(42.0, "min")!!, 0.001)
        assertNull(runtimeMinutes(null, "s"))
        assertEquals("42 min", formatRuntime(42.4))
        assertEquals("1 h 05 min", formatRuntime(65.0))
    }

    @Test
    fun integrationDevicesGroupByDeviceAndFindByKey() {
        val registry = listOf(
            HAEntityRegistryEntry("sensor.repo_stars", device_id = "d1", platform = "github", translation_key = "stargazers_count"),
            HAEntityRegistryEntry("sensor.repo_issues", device_id = "d1", platform = "github", translation_key = "issues_count"),
            HAEntityRegistryEntry("sensor.other", device_id = "d2", platform = "github", unique_id = "abc_forks_count"),
            HAEntityRegistryEntry("sensor.elsewhere", device_id = "d3", platform = "hue"),
        )
        val devices = listOf(HADeviceRegistryEntry("d1", name = "zeta/app"), HADeviceRegistryEntry("d2", name = "Alpha", name_by_user = "alpha/lib"))
        val found = integrationDevices(registry, devices, listOf("github"))
        assertEquals(listOf("alpha/lib", "zeta/app"), found.map { it.name })
        val zeta = found.last()
        assertEquals("sensor.repo_stars", zeta.find("sensor", "stargazers_count"))
        assertEquals("sensor.other", found.first().find("sensor", "forks_count"))
        assertNull(zeta.find("sensor", "forks_count"))
        assertFalse(zeta.isXboxConsole())
    }

    @Test
    fun radioStationsRoundTrip() {
        val list = listOf(RadioStationRef("uuid-1", "Radio 1", "https://x/logo.png"), RadioStationRef("uuid-2", "Jazz"))
        assertEquals(list, decodeRadioStations(encodeRadioStations(list)))
        assertTrue(decodeRadioStations(null).isEmpty())
        assertTrue(decodeRadioStations("not json").isEmpty())
    }
}
