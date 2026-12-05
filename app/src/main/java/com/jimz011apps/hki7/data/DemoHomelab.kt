package com.jimz011apps.hki7.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * The demo home's homelab: SABnzbd, qBittorrent, Sonarr, Radarr, Plex, AdGuard Home, Ombi, a UniFi
 * network and an Unraid server, registered under their real integration platforms and keys so
 * the download, media, AdGuard and Ombi cards and the UniFi and Unraid pages find them exactly as
 * they would on a real Home Assistant. Kept apart from [DemoHomeAssistantClient]'s own sample
 * home, which only adds these through a handful of hooks.
 */
internal object DemoHomelab {

    private data class Def(
        val entityId: String,
        val state: String,
        val platform: String,
        val configEntry: String?,
        val device: String?,
        val translationKey: String? = null,
        val uniqueId: String? = null,
        val attributes: JsonObject? = null,
        val minutesAgo: Long = 20,
    )

    private val defs = mutableListOf<Def>()
    private val deviceList = mutableListOf<HADeviceRegistryEntry>()

    private fun device(id: String, name: String, manufacturer: String, model: String?, sw: String? = null) {
        deviceList += HADeviceRegistryEntry(id = id, name = name, manufacturer = manufacturer, model = model, sw_version = sw)
    }

    private fun attrs(name: String, unit: String? = null, deviceClass: String? = null, extra: JsonObjectBuilderScope = {}): JsonObject =
        buildJsonObject {
            put("friendly_name", name)
            unit?.let { put("unit_of_measurement", it) }
            deviceClass?.let { put("device_class", it) }
            extra()
        }

    private fun add(
        entityId: String, state: String, platform: String, configEntry: String?, device: String?,
        name: String, unit: String? = null, deviceClass: String? = null,
        tk: String? = null, uid: String? = null, extra: JsonObjectBuilderScope = {}, minutesAgo: Long = 20
    ) {
        defs += Def(entityId, state, platform, configEntry, device, tk, uid ?: "${configEntry ?: platform}_${tk ?: entityId.substringAfter('.')}", attrs(name, unit, deviceClass, extra), minutesAgo)
    }

    private val now: OffsetDateTime = OffsetDateTime.now(ZoneOffset.UTC)
    private fun ago(minutes: Long) = now.minusMinutes(minutes).toString()

    init {
        sabnzbd()
        qbittorrent()
        arrAndPlex()
        adguard()
        ombi()
        unifi()
        unraid()
    }

    // ── SABnzbd ────────────────────────────────────────────────────────────────
    private fun sabnzbd() {
        val ce = "demo_ce_sabnzbd"
        val dev = "demo_dev_sabnzbd"
        device(dev, "SABnzbd", "SABnzbd", "SABnzbd", "4.4.1")
        fun s(id: String, state: String, name: String, tk: String, unit: String? = null, dc: String? = null) =
            add(id, state, "sabnzbd", ce, dev, name, unit, dc, tk)
        s("sensor.sabnzbd_status", "Downloading", "SABnzbd Status", "status")
        s("sensor.sabnzbd_speed", "42.6", "SABnzbd Speed", "speed", "MB/s", "data_rate")
        s("sensor.sabnzbd_queue", "18.4", "SABnzbd Queue", "queue", "GB", "data_size")
        s("sensor.sabnzbd_left", "11.2", "SABnzbd Left", "left", "GB", "data_size")
        s("sensor.sabnzbd_queue_count", "6", "SABnzbd Queue count", "queue_count")
        s("sensor.sabnzbd_free_disk_space", "3420", "SABnzbd Free disk space", "free_disk_space", "GB", "data_size")
        s("sensor.sabnzbd_overall_total", "18900", "SABnzbd Overall total", "overall_total", "GB", "data_size")
        add("binary_sensor.sabnzbd_warnings", "off", "sabnzbd", ce, dev, "SABnzbd Warnings", deviceClass = "problem", tk = "warnings")
        add("button.sabnzbd_pause", ago(600), "sabnzbd", ce, dev, "SABnzbd Pause", tk = "pause")
        add("button.sabnzbd_resume", ago(590), "sabnzbd", ce, dev, "SABnzbd Resume", tk = "resume")
        add("number.sabnzbd_speedlimit", "100", "sabnzbd", ce, dev, "SABnzbd Speedlimit", "%", tk = "speedlimit",
            extra = { put("min", 0); put("max", 100); put("step", 1) })
    }

    // ── qBittorrent ────────────────────────────────────────────────────────────
    private fun qbittorrent() {
        val ce = "demo_ce_qbittorrent"
        val dev = "demo_dev_qbittorrent"
        device(dev, "qBittorrent", "QBittorrent", "qBittorrent", "5.0.4")
        fun s(id: String, state: String, name: String, tk: String, unit: String? = null, dc: String? = null) =
            add(id, state, "qbittorrent", ce, dev, name, unit, dc, tk)
        s("sensor.qbittorrent_status", "downloading", "qBittorrent Status", "current_status")
        s("sensor.qbittorrent_download_speed", "8.4", "qBittorrent Download speed", "download_speed", "MB/s", "data_rate")
        s("sensor.qbittorrent_upload_speed", "1.2", "qBittorrent Upload speed", "upload_speed", "MB/s", "data_rate")
        s("sensor.qbittorrent_alltime_download", "6.12", "qBittorrent All-time download", "alltime_download", "TB", "data_size")
        s("sensor.qbittorrent_all_torrents", "24", "qBittorrent All torrents", "all_torrents")
        s("sensor.qbittorrent_active_torrents", "3", "qBittorrent Active torrents", "active_torrents")
        s("sensor.qbittorrent_inactive_torrents", "21", "qBittorrent Inactive torrents", "inactive_torrents")
        s("sensor.qbittorrent_paused_torrents", "2", "qBittorrent Paused torrents", "paused_torrents")
        s("sensor.qbittorrent_seeding_torrents", "14", "qBittorrent Seeding torrents", "seeding_torrents")
        add("switch.qbittorrent_alternative_speed", "off", "qbittorrent", ce, dev, "qBittorrent Alternative speed", tk = "alternative_speed")
    }

    // ── Sonarr, Radarr, Plex ───────────────────────────────────────────────────
    private fun arrAndPlex() {
        device("demo_dev_sonarr", "Sonarr", "Sonarr", "Sonarr", "4.0.14")
        add("sensor.sonarr_upcoming", "5", "sonarr", "demo_ce_sonarr", "demo_dev_sonarr", "Sonarr Upcoming", "episodes", tk = "upcoming")
        add("sensor.sonarr_queue", "2", "sonarr", "demo_ce_sonarr", "demo_dev_sonarr", "Sonarr Queue", "episodes", tk = "queue")
        add("calendar.sonarr", "off", "sonarr", "demo_ce_sonarr", "demo_dev_sonarr", "Sonarr")
        device("demo_dev_radarr", "Radarr", "Radarr", "Radarr", "5.21.1")
        add("sensor.radarr_movies", "412", "radarr", "demo_ce_radarr", "demo_dev_radarr", "Radarr Movies", "movies", tk = "movies")
        add("sensor.radarr_queue", "1", "radarr", "demo_ce_radarr", "demo_dev_radarr", "Radarr Queue", "movies", tk = "queue")
        add("calendar.radarr", "off", "radarr", "demo_ce_radarr", "demo_dev_radarr", "Radarr")

        device("demo_dev_plex", "Plex Media Server", "Plex", "Plex Media Server", "1.41.6")
        add("sensor.plex_movies", "1243", "plex", "demo_ce_plex", "demo_dev_plex", "Plex Library - Movies", "Movies",
            extra = { put("last_added_item", "The Glass Harbour (2025)"); put("last_added_timestamp", ago(95)); put("library_type", "movie") })
        add("sensor.plex_tv_shows", "8721", "plex", "demo_ce_plex", "demo_dev_plex", "Plex Library - TV Shows", "Episodes",
            extra = { put("last_added_item", "Northern Lines - S02E07 - The Long Night"); put("last_added_timestamp", ago(40)); put("library_type", "show") })
        add("sensor.plex_music", "15320", "plex", "demo_ce_plex", "demo_dev_plex", "Plex Library - Music", "Tracks",
            extra = { put("last_added_item", "Paper Moons - Quiet Static"); put("last_added_timestamp", ago(60 * 26)); put("library_type", "artist") })
        add("sensor.plex_media_server", "1", "plex", "demo_ce_plex", "demo_dev_plex", "Plex Media Server", "Watching",
            extra = { put("Demo - Living Room TV", "Northern Lines - S02E06 - Signal Fire") })
    }

    // ── AdGuard Home ───────────────────────────────────────────────────────────
    private fun adguard() {
        val ce = "demo_ce_adguard"
        val dev = "demo_dev_adguard"
        device(dev, "AdGuard Home", "AdGuard Team", "AdGuard Home", "v0.107.62")
        fun s(id: String, state: String, name: String, tk: String, unit: String? = null) = add(id, state, "adguard", ce, dev, name, unit, tk = tk)
        s("sensor.adguard_home_dns_queries", "48213", "AdGuard Home DNS queries", "dns_queries", "queries")
        s("sensor.adguard_home_dns_queries_blocked", "7342", "AdGuard Home DNS queries blocked", "dns_queries_blocked", "queries")
        s("sensor.adguard_home_dns_queries_blocked_ratio", "15.23", "AdGuard Home DNS queries blocked ratio", "dns_queries_blocked_ratio", "%")
        s("sensor.adguard_home_parental_control_blocked", "12", "AdGuard Home Parental control blocked", "parental_control_blocked", "requests")
        s("sensor.adguard_home_safe_browsing_blocked", "3", "AdGuard Home Safe browsing blocked", "safe_browsing_blocked", "requests")
        s("sensor.adguard_home_safe_searches_enforced", "214", "AdGuard Home Safe searches enforced", "safe_searches_enforced", "requests")
        s("sensor.adguard_home_average_processing_speed", "4.82", "AdGuard Home Average processing speed", "average_processing_speed", "ms")
        s("sensor.adguard_home_rules_count", "182344", "AdGuard Home Rules count", "rules_count", "rules")
        listOf("protection" to "Protection", "filtering" to "Filtering", "safe_browsing" to "Safe browsing",
            "parental" to "Parental control", "safe_search" to "Safe search", "query_log" to "Query log").forEach { (key, label) ->
            add("switch.adguard_home_$key", if (key == "parental") "off" else "on", "adguard", ce, dev, "AdGuard Home $label", tk = key)
        }
        add("update.adguard_home", "off", "adguard", ce, dev, "AdGuard Home", extra = { put("installed_version", "v0.107.62"); put("latest_version", "v0.107.62") })
    }

    // ── Ombi (YAML-only: sensors without registry entries) ─────────────────────
    private val ombiStates = listOf(
        "sensor.ombi_movie_requests" to ("128" to "Ombi Movie requests"),
        "sensor.ombi_tv_show_requests" to ("96" to "Ombi TV show requests"),
        "sensor.ombi_music_requests" to ("14" to "Ombi Music requests"),
        "sensor.ombi_pending_requests" to ("3" to "Ombi Pending requests"),
        "sensor.ombi_approved_requests" to ("231" to "Ombi Approved requests"),
        "sensor.ombi_available_requests" to ("209" to "Ombi Available requests"),
        "sensor.ombi_declined_requests" to ("4" to "Ombi Declined requests"),
    )

    private fun ombi() = Unit

    // ── UniFi Network ──────────────────────────────────────────────────────────
    private fun unifi() {
        val ce = "demo_ce_unifi"
        fun u(entityId: String, state: String, deviceId: String?, name: String, key: String, suffix: String, unit: String? = null, dc: String? = null, extra: JsonObjectBuilderScope = {}) =
            add(entityId, state, "unifi", ce, deviceId, name, unit, dc, uid = "$key-$suffix", extra = extra)

        fun networkDevice(id: String, slug: String, name: String, model: String, mac: String, fw: String, cpu: String, mem: String, temp: String?, clients: String, updateOn: Boolean) {
            device(id, name, "Ubiquiti Networks", model, fw)
            u("sensor.${slug}_state", "connected", id, "$name State", "device_state", mac, dc = "enum")
            u("sensor.${slug}_uptime", ago(60L * 24 * (3 + slug.length % 9)), id, "$name Uptime", "device_uptime", mac, dc = "timestamp")
            u("sensor.${slug}_cpu_utilization", cpu, id, "$name CPU utilization", "cpu_utilization", mac, "%")
            u("sensor.${slug}_memory_utilization", mem, id, "$name Memory utilization", "memory_utilization", mac, "%")
            temp?.let { u("sensor.${slug}_temperature", it, id, "$name Temperature", "device_temperature", mac, "°C", "temperature") }
            u("sensor.${slug}_clients", clients, id, "$name Clients", "device_clients", mac)
            u("update.$slug", if (updateOn) "on" else "off", id, name, "device_update", mac, extra = {
                put("installed_version", fw); put("latest_version", if (updateOn) "6.7.31" else fw)
            })
            u("button.${slug}_restart", ago(60L * 24 * 12), id, "$name Restart", "device_restart", mac, dc = "restart")
            u("light.${slug}_led", "on", id, "$name LED", "led", mac)
        }

        networkDevice("demo_unifi_udm", "dream_machine_pro", "Dream Machine Pro", "UDM-Pro", "74:ac:b9:00:00:01", "4.1.13", "14", "61", "52", "38", false)
        u("sensor.dream_machine_pro_rx", "23.5", "demo_unifi_udm", "Dream Machine Pro RX", "rx", "74:ac:b9:00:00:01", "MB/s", "data_rate")
        u("sensor.dream_machine_pro_tx", "4.1", "demo_unifi_udm", "Dream Machine Pro TX", "tx", "74:ac:b9:00:00:01", "MB/s", "data_rate")

        networkDevice("demo_unifi_switch", "usw_pro_24_poe", "Rack Switch", "USW-Pro-24-PoE", "74:ac:b9:00:00:02", "7.1.26", "9", "38", "44", "17", false)
        val poeOn = setOf(1, 2, 3, 5, 6, 8)
        (1..8).forEach { port ->
            u("switch.rack_switch_port_${port}_poe", if (port in poeOn) "on" else "off", "demo_unifi_switch", "Rack Switch Port $port PoE", "poe", "74:ac:b9:00:00:02_$port")
            if (port in poeOn) u("sensor.rack_switch_port_${port}_poe_power", listOf("4.2", "6.8", "3.1", "0", "7.4", "5.0", "0", "2.6")[port - 1], "demo_unifi_switch", "Rack Switch Port $port PoE power", "poe_power", "74:ac:b9:00:00:02_$port", "W", "power")
            u("button.rack_switch_port_${port}_power_cycle", ago(60L * 24 * 30), "demo_unifi_switch", "Rack Switch Port $port Power cycle", "power_cycle", "74:ac:b9:00:00:02_$port", dc = "restart")
        }

        networkDevice("demo_unifi_ap_living", "living_room_ap", "Living Room AP", "U6-Pro", "74:ac:b9:00:00:03", "6.6.77", "6", "52", null, "14", true)
        networkDevice("demo_unifi_ap_office", "office_ap", "Office AP", "U6-Lite", "74:ac:b9:00:00:04", "6.6.77", "4", "47", null, "9", false)

        fun wlan(id: String, slug: String, name: String, on: Boolean, clients: String) {
            device(id, name, "Ubiquiti Networks", "UniFi WLAN")
            u("switch.$slug", if (on) "on" else "off", id, name, "wlan", id)
            u("sensor.$slug", clients, id, name, "wlan_clients", id)
            u("image.${slug}_qr_code", ago(60), id, "$name QR Code", "qr_code", id)
            u("button.${slug}_regenerate_password", ago(60L * 24 * 90), id, "$name Regenerate password", "regenerate_password", id)
        }
        wlan("demo_unifi_wlan_home", "home_wifi", "Home", true, "21")
        wlan("demo_unifi_wlan_iot", "iot_wifi", "IoT", true, "16")
        wlan("demo_unifi_wlan_guest", "guest_wifi", "Guest", false, "0")

        data class C(val slug: String, val name: String, val maker: String, val ip: String, val essid: String?, val home: Boolean, val rx: String? = null, val tx: String? = null)
        listOf(
            C("demo_phone", "Demo Phone", "Google", "192.168.1.42", "Home", true, "1.8", "0.3"),
            C("living_room_tv", "Living Room TV", "LG Electronics", "192.168.1.31", null, true, "6.2", "0.1"),
            C("office_laptop", "Office Laptop", "Apple", "192.168.1.55", "Home", true, "0.4", "0.2"),
            C("nas", "NAS", "Lime Technology", "192.168.1.10", null, true, "12.4", "3.6"),
            C("kitchen_speaker", "Kitchen Speaker", "Sonos", "192.168.20.14", "IoT", true),
            C("robot_vacuum", "Robot Vacuum", "Roborock", "192.168.20.22", "IoT", true),
            C("printer", "Printer", "Brother", "192.168.1.60", "Home", false),
            C("tablet", "Kids Tablet", "Samsung", "192.168.1.77", "Home", true, "0.9", "0.1"),
        ).forEachIndexed { i, c ->
            val id = "demo_unifi_client_${c.slug}"
            val mac = "3c:22:fb:00:00:%02x".format(i + 1)
            device(id, c.name, c.maker, null)
            u("device_tracker.${c.slug}", if (c.home) "home" else "not_home", id, c.name, "client", mac, extra = {
                put("ip", c.ip); put("mac", mac); put("host_name", c.slug.replace('_', '-'))
                put("source_type", "router"); c.essid?.let { put("essid", it) }
                put("is_wired", c.essid == null)
            })
            u("switch.${c.slug}", "on", id, c.name, "block", mac)
            c.rx?.let { u("sensor.${c.slug}_rx", it, id, "${c.name} RX", "rx", mac, "MB/s", "data_rate") }
            c.tx?.let { u("sensor.${c.slug}_tx", it, id, "${c.name} TX", "tx", mac, "MB/s", "data_rate") }
        }

        u("switch.port_forward_plex", "on", "demo_unifi_udm", "Plex", "port_forward", "pf1")
        u("switch.port_forward_game_server", "off", "demo_unifi_udm", "Game server", "port_forward", "pf2")
        u("switch.traffic_rule_block_social_at_night", "on", "demo_unifi_udm", "Block social at night", "traffic_rule", "tr1")
        u("switch.dpi_restriction_kids_gaming", "on", "demo_unifi_udm", "Kids gaming", "dpi_restriction", "dpi1")
        listOf(
            Triple("switch.unr_network_iot", "unr_network_iot", "IoT VLAN"),
            Triple("switch.unr_network_guest", "unr_network_guest", "Guest VLAN"),
            Triple("switch.unr_vpn_wireguard_home", "unr_vpn_wireguard_home", "WireGuard Home"),
        ).forEach { (entityId, uid, name) ->
            defs += Def(entityId, "on", "unifi_network_rules", "demo_ce_unr", null, null, uid, attrs(name))
        }
    }

    // ── Unraid ─────────────────────────────────────────────────────────────────
    private fun unraid() {
        val ce = "demo_ce_unraid"
        val dev = "demo_dev_unraid"
        device(dev, "Tower", "Lime Technology", "Unraid Server", "7.1.2")
        fun r(entityId: String, state: String, name: String, unit: String? = null, dc: String? = null, extra: JsonObjectBuilderScope = {}) =
            add(entityId, state, "unraid", ce, dev, name, unit, dc, uid = "demo_unraid_${entityId.substringAfter('.')}", extra = extra)
        r("sensor.tower_cpu_usage", "23", "Tower CPU usage", "%")
        r("sensor.tower_ram_usage", "58", "Tower RAM usage", "%")
        r("sensor.tower_cpu_temperature", "47", "Tower CPU temperature", "°C", "temperature")
        r("sensor.tower_motherboard_temperature", "38", "Tower Motherboard temperature", "°C", "temperature")
        r("sensor.tower_uptime", ago(60L * 24 * 23 + 300), "Tower Uptime", dc = "timestamp")
        r("sensor.tower_os_version", "7.1.2", "Tower OS version")
        r("sensor.tower_array_status", "Started", "Tower Array status")
        r("sensor.tower_array_usage", "71.4", "Tower Array usage", "%")
        r("sensor.tower_array_used_space", "28.6", "Tower Array used space", "TB", "data_size")
        r("sensor.tower_array_free_space", "11.4", "Tower Array free space", "TB", "data_size")
        r("sensor.tower_array_total_space", "40.0", "Tower Array total space", "TB", "data_size")
        r("sensor.tower_parity_check_status", "Completed", "Tower Parity check status")
        r("sensor.tower_parity_check_progress", "0", "Tower Parity check progress", "%")
        r("sensor.tower_parity_last_check", now.minusDays(9).toString(), "Tower Parity last check", dc = "timestamp")
        r("sensor.tower_parity_check_errors", "0", "Tower Parity check errors")

        data class D(val key: String, val usage: String?, val temp: String?, val free: String?, val spunDown: Boolean = false)
        listOf(
            D("parity", null, "36", null),
            D("disk1", "82.3", "37", "2.1"),
            D("disk2", "77.9", "38", "2.6"),
            D("disk3", "64.0", "35", "4.3"),
            D("disk4", "61.2", null, "2.4", spunDown = true),
            D("cache", "41.8", "42", "1.2"),
            D("flash", "12.0", null, "28.2"),
        ).forEach { d ->
            val label = d.key.replaceFirstChar { it.uppercase() }.replace(Regex("(\\d)"), " $1")
            d.usage?.let { r("sensor.tower_${d.key}_usage", it, "Tower $label usage", "%") }
            d.temp?.let { r("sensor.tower_${d.key}_temperature", it, "Tower $label temperature", "°C", "temperature") }
            d.free?.let { r("sensor.tower_${d.key}_free_space", it, "Tower $label free space", if (d.key == "flash") "GB" else "TB", "data_size") }
            if (d.key != "flash") {
                r("binary_sensor.tower_${d.key}_health", "off", "Tower $label health", dc = "problem")
                r("binary_sensor.tower_${d.key}_spin_state", if (d.spunDown) "off" else "on", "Tower $label spinning", dc = "running")
            }
        }
        listOf("appdata" to "18.2", "media" to "74.6", "backups" to "52.0", "isos" to "9.1", "domains" to "33.7").forEach { (share, usage) ->
            r("sensor.tower_share_${share}_usage", usage, "Tower Share $share usage", "%")
        }
        r("switch.tower_docker_service", "on", "Tower Docker service")
        listOf(
            Triple("plex", "Plex", true), Triple("home_assistant", "Home Assistant", true),
            Triple("sabnzbd", "SABnzbd", true), Triple("sonarr", "Sonarr", true), Triple("radarr", "Radarr", true),
            Triple("adguard_home", "AdGuard Home", true), Triple("nzbhydra2", "NZBHydra2", true), Triple("jellyfin", "Jellyfin", false)
        ).forEachIndexed { i, (slug, name, on) ->
            r("switch.tower_container_$slug", if (on) "on" else "off", "Tower Container $name")
            if (on) {
                r("sensor.tower_container_${slug}_cpu", listOf("6.1", "3.4", "11.8", "0.9", "1.2", "0.4", "0.7", "0")[i], "Tower Container $name CPU", "%")
                r("sensor.tower_container_${slug}_memory", listOf("1.8", "0.9", "0.6", "0.4", "0.5", "0.2", "0.7", "0")[i], "Tower Container $name memory", "GB", "data_size")
            }
        }
        r("switch.tower_vm_windows_11", "off", "Tower VM Windows 11")
        r("switch.tower_vm_ubuntu_server", "on", "Tower VM Ubuntu Server")
        r("sensor.tower_ups_load", "21", "Tower UPS load", "%")
        r("sensor.tower_ups_battery", "100", "Tower UPS battery", "%", "battery")
        r("sensor.tower_network_eth0_inbound", "12.4", "Tower Network eth0 inbound", "MB/s", "data_rate")
        r("sensor.tower_network_eth0_outbound", "3.6", "Tower Network eth0 outbound", "MB/s", "data_rate")
        r("sensor.tower_fan_1", "1150", "Tower Fan 1", "RPM")
        r("button.tower_start_parity_check", ago(60L * 24 * 9), "Tower Start parity check")
        r("button.tower_reboot", ago(60L * 24 * 23), "Tower Reboot", dc = "restart")
    }

    // ── What the demo client reads ─────────────────────────────────────────────

    val devices: List<HADeviceRegistryEntry> get() = deviceList

    fun registry(): List<HAEntityRegistryEntry> = defs.map {
        HAEntityRegistryEntry(
            entity_id = it.entityId,
            device_id = it.device,
            platform = it.platform,
            config_entry_id = it.configEntry,
            translation_key = it.translationKey,
            unique_id = it.uniqueId
        )
    }

    fun entities(): List<HAEntity> =
        defs.map { HAEntity(entity_id = it.entityId, state = it.state, attributes = it.attributes, last_changed = ago(it.minutesAgo)) } +
            ombiStates.map { (id, value) ->
                HAEntity(entity_id = id, state = value.first, attributes = attrs(value.second, "requests"), last_changed = ago(30))
            }

    private val upcomingShows = listOf(
        Triple("Northern Lines", "S02E08", "Cold Water") to (1L to 21),
        Triple("The Quiet Office", "S01E05", "Team Building") to (2L to 3),
        Triple("Northern Lines", "S02E09", "Driftwood") to (8L to 21),
        Triple("Saltmarsh", "S04E01", "Low Tide") to (4L to 22),
        Triple("Orbit Station", "S03E12", "Re-entry") to (6L to 2),
    )

    fun calendarEvents(entityId: String, startMillis: Long, endMillis: Long): List<HACalendarEvent> {
        val today = LocalDate.now()
        val offset = OffsetDateTime.now().offset
        val events = when (entityId) {
            "calendar.radarr" -> listOf(
                Triple(3L, "The Paper Kingdom (Digital)", "A cartographer finds a map of a city that does not exist."),
                Triple(9L, "Last Train to Avalon (Cinemas)", null),
                Triple(12L, "The Glass Harbour (Physical)", null),
            ).map { (day, title, description) ->
                HACalendarEvent(summary = title, start = HACalendarDateTime(date = today.plusDays(day).toString()),
                    end = HACalendarDateTime(date = today.plusDays(day + 1).toString()), description = description, entityId = entityId)
            }
            "calendar.sonarr" -> upcomingShows.map { (show, at) ->
                val start = today.plusDays(at.first).atTime(at.second, 0).atOffset(offset)
                HACalendarEvent(summary = "${show.first} - ${show.second} - ${show.third}", start = HACalendarDateTime(dateTime = start.toString()),
                    end = HACalendarDateTime(dateTime = start.plusMinutes(50).toString()), entityId = entityId)
            }
            else -> return emptyList()
        }
        return events.filter { e ->
            val start = (e.start?.dateTime ?: e.start?.date?.let { "${it}T00:00:00Z" })
                ?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
            start != null && start in startMillis..endMillis
        }
    }

    /** Answers for the services the homelab cards call with `return_response`. */
    fun serviceResponse(domain: String, service: String): JsonObject? = when ("$domain.$service") {
        "sonarr.get_upcoming" -> buildJsonObject {
            putJsonObject("episodes") {
                val today = LocalDate.now()
                upcomingShows.forEach { (show, at) ->
                    val air = today.plusDays(at.first).atTime(at.second, 0).atOffset(OffsetDateTime.now().offset)
                    putJsonObject("${show.first} ${show.second}") {
                        put("series_title", show.first)
                        put("episode_identifier", show.second)
                        put("title", show.third)
                        put("air_date_utc", air.withOffsetSameInstant(ZoneOffset.UTC).toString())
                        put("network", if (show.first.startsWith("Northern")) "BBC One" else "Apple TV+")
                        put("has_file", false)
                    }
                }
            }
        }
        "radarr.get_movies" -> buildJsonObject { putJsonObject("movies") {} }
        "sonarr.get_queue" -> buildJsonObject {
            putJsonObject("shows") {
                putJsonObject("Northern Lines S02E07") {
                    put("title", "Northern Lines"); put("episode_identifier", "S02E07")
                    put("progress", "67.65%"); put("size", 2_140_000_000); put("size_left", 692_000_000)
                    put("status", "downloading"); put("time_left", "0:02:41"); put("download_client", "SABnzbd")
                }
                putJsonObject("Saltmarsh S03E10") {
                    put("title", "Saltmarsh"); put("episode_identifier", "S03E10")
                    put("progress", "12.40%"); put("size", 1_620_000_000); put("size_left", 1_419_000_000)
                    put("status", "downloading"); put("time_left", "0:07:12"); put("download_client", "SABnzbd")
                }
            }
        }
        "radarr.get_queue" -> buildJsonObject {
            putJsonObject("movies") {
                putJsonObject("The Glass Harbour") {
                    put("title", "The Glass Harbour (2025)"); put("progress", "41.00%")
                    put("size", 8_400_000_000); put("size_left", 4_956_000_000)
                    put("status", "downloading"); put("time_left", "0:11:03"); put("download_client", "SABnzbd")
                }
            }
        }
        "qbittorrent.get_torrents" -> buildJsonObject {
            putJsonObject("torrents") {
                fun t(name: String, percent: String, status: String, eta: String?, ratio: String, minutesAgo: Long) = putJsonObject(name) {
                    put("id", name.hashCode().toString(16)); put("added_date", ago(minutesAgo))
                    put("percent_done", percent); put("status", status); eta?.let { put("eta", it) }; put("ratio", ratio)
                }
                t("ubuntu-24.04.2-desktop-amd64.iso", "73.20%", "downloading", "0:04:12", "0.12", 18)
                t("debian-12.10.0-amd64-DVD-1.iso", "35.80%", "downloading", "0:21:40", "0.03", 9)
                t("Blender 4.4 demo files", "100.00%", "seeding", null, "2.41", 60L * 30)
                t("archlinux-2025.06.01-x86_64.iso", "100.00%", "seeding", null, "5.87", 60L * 24 * 4)
                t("Big Buck Bunny (open movie)", "100.00%", "paused", null, "1.02", 60L * 24 * 12)
            }
        }
        else -> null
    }

    /**
     * State changes a demo service call makes beyond the generic on/off handling: SABnzbd's pause
     * and resume buttons change what its status and speed sensors report.
     */
    fun sideEffects(domain: String, service: String, entityId: String?): List<Pair<String, String>> = when {
        domain == "button" && entityId == "button.sabnzbd_pause" ->
            listOf("sensor.sabnzbd_status" to "Paused", "sensor.sabnzbd_speed" to "0")
        domain == "button" && entityId == "button.sabnzbd_resume" ->
            listOf("sensor.sabnzbd_status" to "Downloading", "sensor.sabnzbd_speed" to "42.6")
        domain == "switch" && entityId == "switch.qbittorrent_alternative_speed" ->
            listOf("sensor.qbittorrent_download_speed" to if (service == "turn_on") "1.0" else "8.4")
        else -> emptyList()
    }
}

private typealias JsonObjectBuilderScope = kotlinx.serialization.json.JsonObjectBuilder.() -> Unit
