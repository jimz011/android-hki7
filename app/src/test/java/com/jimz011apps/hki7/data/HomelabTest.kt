package com.jimz011apps.hki7.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class HomelabTest {

    private val registry = DemoHomelab.registry()
    private val devices = DemoHomelab.devices
    private val states = DemoHomelab.entities().associateBy { it.entity_id }

    @Test
    fun `rates and sizes convert to bytes`() {
        assertEquals(42_600_000.0, rateBytesPerSecond(42.6, "MB/s"), 0.1)
        assertEquals(1_048_576.0, rateBytesPerSecond(1.0, "MiB/s"), 0.1)
        assertEquals(125_000.0, rateBytesPerSecond(1.0, "Mbit/s"), 0.1)
        assertEquals(1_000.0, rateBytesPerSecond(1.0, "kB/s"), 0.1)
        assertEquals(3.42e12, sizeBytes(3420.0, "GB"), 1.0)
        assertEquals(1024.0 * 1024 * 1024, sizeBytes(1.0, "GiB"), 1.0)
        assertEquals(2e9, sizeBytes(2.0, null), 1.0)
    }

    @Test
    fun `durations parse from clock and day forms`() {
        assertEquals(161L, parseDurationSeconds("0:02:41"))
        assertEquals(86_400L + 3_600L, parseDurationSeconds("1 day, 1:00:00"))
        assertEquals(42L, parseDurationSeconds("42"))
        assertNull(parseDurationSeconds(""))
    }

    @Test
    fun `download clients are found by integration keys`() {
        val clients = discoverDownloadClients(registry, devices)
        assertEquals(listOf("sabnzbd", "qbittorrent"), clients.map { it.platform })
        val sab = clients.first()
        assertEquals("sensor.sabnzbd_speed", sab.downloadSpeedEntityId)
        assertEquals("sensor.sabnzbd_left", sab.remainingEntityId)
        assertEquals("sensor.sabnzbd_queue_count", sab.itemCountEntityId)
        assertEquals("button.sabnzbd_pause", sab.pauseButtonId)
        assertEquals("number.sabnzbd_speedlimit", sab.speedLimitNumberId)
        val qbit = clients.last()
        assertTrue(qbit.isTorrent)
        assertEquals("switch.qbittorrent_alternative_speed", qbit.altSpeedSwitchId)
        assertEquals("sensor.qbittorrent_upload_speed", qbit.uploadSpeedEntityId)
        assertEquals(setOf("all", "active", "inactive", "paused", "seeding"), qbit.torrentCountIds.keys)
    }

    @Test
    fun `a key does not match a longer key that ends differently`() {
        val queue = HAEntityRegistryEntry(entity_id = "sensor.sab_queue_count", unique_id = "x_queue_count")
        assertFalse(queue.isKey("queue"))
        assertTrue(queue.isKey("queue_count"))
    }

    @Test
    fun `torrent and arr queue responses become items`() {
        val torrents = parseTorrentItems(DemoHomelab.serviceResponse("qbittorrent", "get_torrents"), "qbittorrent")
        assertEquals(5, torrents.size)
        assertEquals("ubuntu-24.04.2-desktop-amd64.iso", torrents.first().name)
        assertEquals(73.2, torrents.first().percent!!, 0.01)
        assertEquals(252L, torrents.first().etaSeconds)

        val queue = parseArrQueue(DemoHomelab.serviceResponse("sonarr", "get_queue"), "sonarr")
        assertEquals(2, queue.size)
        assertTrue(queue.any { it.name == "Northern Lines S02E07" && it.extra == "SABnzbd" })
    }

    @Test
    fun `sonarr upcoming and radarr calendar events become media`() {
        val upcoming = parseSonarrUpcoming(DemoHomelab.serviceResponse("sonarr", "get_upcoming"), ZoneOffset.UTC)
        assertEquals(5, upcoming.size)
        assertEquals("Northern Lines", upcoming.first().title)
        assertTrue(upcoming.first().subtitle!!.startsWith("S02E08"))

        val events = listOf(
            HACalendarEvent(summary = "The Paper Kingdom (Digital)", start = HACalendarDateTime(date = "2026-12-08"), entityId = "calendar.radarr")
        )
        val movie = calendarEventsToMedia(events, HomelabPlatform.RADARR, zone = ZoneOffset.UTC).single()
        assertEquals("The Paper Kingdom", movie.title)
        assertEquals("Digital", movie.subtitle)
        assertTrue(movie.allDay)
    }

    @Test
    fun `plex libraries give recently added and now playing`() {
        val plex = states.values.filter { it.entity_id.startsWith("sensor.plex_") }
        val recent = plexRecentlyAdded(plex.filter { it.attrString("last_added_item") != null })
        assertEquals(3, recent.size)
        assertEquals("Northern Lines", recent.first().title)
        assertEquals(MediaKind.EPISODE, recent.first().kind)
        val playing = plexNowPlaying(states["sensor.plex_media_server"])
        assertEquals(listOf("Demo - Living Room TV" to "Northern Lines - S02E06 - Signal Fire"), playing)
    }

    @Test
    fun `unifi entities split into devices, wlans, clients and rules`() {
        val model = buildUnifiModel(registry, devices, states)
        assertEquals(listOf("Dream Machine Pro", "Rack Switch", "Living Room AP", "Office AP"), model.devices.map { it.name })
        assertEquals(UnifiDeviceType.GATEWAY, model.devices[0].type)
        assertEquals(UnifiDeviceType.SWITCH, model.devices[1].type)
        assertEquals(UnifiDeviceType.ACCESS_POINT, model.devices[2].type)
        assertEquals((1..8).toList(), model.devices[1].ports.map { it.index })
        assertEquals("update.living_room_ap", model.devices[2].updateId)
        assertEquals(listOf("Guest", "Home", "IoT"), model.wlans.map { it.name })
        assertEquals("image.home_wifi_qr_code", model.wlans[1].qrImageId)
        assertEquals(8, model.clients.size)
        assertTrue(model.clients.all { it.trackerId != null && it.blockSwitchId != null })
        val kinds = model.rules.groupBy { it.kind }.mapValues { it.value.size }
        assertEquals(2, kinds[UnifiRuleKind.PORT_FORWARD])
        assertEquals(1, kinds[UnifiRuleKind.TRAFFIC_RULE])
        assertEquals(1, kinds[UnifiRuleKind.DPI])
        assertEquals(2, kinds[UnifiRuleKind.NETWORK])
        assertEquals(1, kinds[UnifiRuleKind.VPN])
    }

    @Test
    fun `unifi device type comes from model codes`() {
        assertEquals(UnifiDeviceType.ACCESS_POINT, unifiDeviceType("U7-Pro", null))
        assertEquals(UnifiDeviceType.SWITCH, unifiDeviceType("USW-Lite-8-PoE", null))
        assertEquals(UnifiDeviceType.GATEWAY, unifiDeviceType("UDM-SE", null))
        assertTrue(unifiDeviceOnline(states["sensor.dream_machine_pro_state"], null) == true)
    }

    @Test
    fun `unraid entities are grouped like the unraid dashboard`() {
        val server = buildUnraidServer(registry, devices, states)
        assertEquals("sensor.tower_cpu_usage", server.system["cpu"])
        assertEquals("sensor.tower_ram_usage", server.system["ram"])
        assertEquals("sensor.tower_cpu_temperature", server.system["cpu_temp"])
        assertEquals("switch.tower_docker_service", server.system["docker"])
        assertEquals("sensor.tower_array_status", server.array["state"])
        assertEquals("sensor.tower_array_used_space", server.array["used"])
        assertEquals("sensor.tower_parity_check_progress", server.parity["progress"])
        assertEquals("sensor.tower_parity_last_check", server.parity["last"])
        assertEquals(listOf("parity", "disk1", "disk2", "disk3", "disk4", "cache", "flash"), server.disks.map { it.key })
        val disk4 = server.disks.first { it.key == "disk4" }
        assertEquals(UnraidDiskRole.DATA, disk4.role)
        assertEquals("binary_sensor.tower_disk4_spin_state", disk4.metrics["spin"])
        assertEquals("binary_sensor.tower_disk4_health", disk4.metrics["health"])
        assertEquals(5, server.shares.size)
        assertEquals(8, server.containers.size)
        assertEquals("Home Assistant", server.containers.first { it.key == "home_assistant" }.name)
        assertEquals("sensor.tower_container_plex_cpu", server.containers.first { it.key == "plex" }.metrics["cpu"])
        assertEquals(listOf("ubuntu_server", "windows_11"), server.vms.map { it.key }.sorted())
        assertEquals(2, server.ups.size)
        assertEquals(2, server.network.size)
        assertEquals(1, server.fans.size)
        assertEquals(2, server.buttons.size)
        assertTrue(server.other.isEmpty())
    }

    @Test
    fun `usage falls back to used and size`() {
        val used = HAEntity("sensor.a", "30", Json.parseToJsonElement("""{"unit_of_measurement":"TB"}""").jsonObject)
        val size = HAEntity("sensor.b", "40", Json.parseToJsonElement("""{"unit_of_measurement":"TB"}""").jsonObject)
        assertEquals(75.0, unraidUsagePercent(null, used, size, null)!!, 0.01)
        assertNull(unraidUsagePercent(null, null, null, null))
    }

    @Test
    fun `newznab xml parses into results`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:newznab="http://www.newznab.com/DTD/2010/feeds/attributes/">
              <channel>
                <newznab:response offset="0" total="2"/>
                <item>
                  <title>Some.Linux.Distro.2160p</title>
                  <guid>abc123</guid>
                  <link>http://hydra:5076/getnzb/api/abc123?apikey=x</link>
                  <pubDate>Mon, 01 Dec 2026 10:00:00 +0000</pubDate>
                  <enclosure url="http://hydra:5076/getnzb/api/abc123?apikey=x" length="4500000000" type="application/x-nzb"/>
                  <newznab:attr name="size" value="4500000000"/>
                  <newznab:attr name="category" value="2000"/>
                  <newznab:attr name="grabs" value="17"/>
                  <newznab:attr name="hydraIndexerName" value="IndexerOne"/>
                  <newznab:attr name="password" value="0"/>
                </item>
                <item>
                  <title>Other.Thing</title>
                  <link>http://hydra:5076/getnzb/api/def456?apikey=x</link>
                  <newznab:attr name="password" value="1"/>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        val page = parseNewznab(xml)
        assertEquals(2, page.total)
        assertEquals(2, page.results.size)
        val first = page.results.first()
        assertEquals("Some.Linux.Distro.2160p", first.title)
        assertEquals(4_500_000_000L, first.sizeBytes)
        assertEquals(17, first.grabs)
        assertEquals("IndexerOne", first.indexer)
        assertFalse(first.passworded)
        assertNotNull(first.publishedAt)
        assertTrue(page.results[1].passworded)
    }

    @Test
    fun `newznab error documents are reported`() {
        assertEquals("Incorrect user credentials", parseNewznabError("""<?xml version="1.0"?><error code="100" description="Incorrect user credentials"/>"""))
        assertNull(parseNewznabError("<rss><channel/></rss>"))
    }

    @Test
    fun `service urls are normalised`() {
        assertEquals("http://nas:5076", normalizeServiceUrl(" nas:5076/ "))
        assertEquals("https://hydra.example.test", normalizeServiceUrl("https://hydra.example.test/"))
        assertEquals("", normalizeServiceUrl("  "))
    }
}
