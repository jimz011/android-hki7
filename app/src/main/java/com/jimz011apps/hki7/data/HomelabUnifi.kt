package com.jimz011apps.hki7.data

import java.util.Locale

/**
 * The UniFi Network integration's entities, organised the way the network is: devices with their
 * ports, Wi-Fi networks, clients, and the rules (port forwards, traffic rules and routes, firewall
 * policies, DPI groups) it can switch.
 *
 * The integration names its unique ids `<key>-<object>`, e.g. `poe-<mac>_3`, `block-<mac>`,
 * `wlan_clients-<id>`; the key before the first dash is what classifies an entity, with the entity
 * id as a fallback for builds or add-ons that use other ids.
 */
enum class UnifiDeviceType { GATEWAY, SWITCH, ACCESS_POINT, PDU, UPS, CONSOLE, OTHER }

data class UnifiPort(
    val index: Int?,
    val label: String,
    val poeSwitchId: String? = null,
    val portSwitchId: String? = null,
    val poePowerId: String? = null,
    val powerCycleButtonId: String? = null,
    val rxId: String? = null,
    val txId: String? = null,
    val linkSpeedId: String? = null,
) {
    val entityIds get() = listOfNotNull(poeSwitchId, portSwitchId, poePowerId, powerCycleButtonId, rxId, txId, linkSpeedId)
}

data class UnifiDevice(
    val deviceId: String,
    val name: String,
    val model: String?,
    val firmware: String?,
    val type: UnifiDeviceType,
    val stateId: String?,
    val uptimeId: String?,
    val cpuId: String?,
    val memoryId: String?,
    val temperatureId: String?,
    val clientsId: String?,
    val updateId: String?,
    val restartButtonId: String?,
    val ledLightId: String?,
    val trackerId: String?,
    val rxId: String?,
    val txId: String?,
    /** The device's MAC, from its entities' unique ids; what other devices' uplink sensors name. */
    val mac: String? = null,
    val uplinkMacId: String? = null,
    /** The per-device client count sensor, which the integration creates disabled. */
    val disabledClientsId: String? = null,
    val ports: List<UnifiPort>,
    /** Outlets on PDUs and smart plugs: switch id → power sensor id. */
    val outlets: List<Pair<String, String?>>,
    /** Everything else the integration made for this device (UPS readings, latency, …). */
    val otherIds: List<String>,
) {
    val entityIds: List<String>
        get() = listOfNotNull(stateId, uptimeId, cpuId, memoryId, temperatureId, clientsId, updateId, restartButtonId, ledLightId, trackerId, rxId, txId, uplinkMacId) +
            ports.flatMap { it.entityIds } + outlets.flatMap { listOfNotNull(it.first, it.second) } + otherIds
}

data class UnifiWlan(
    val name: String,
    val switchId: String?,
    val clientsId: String?,
    val qrImageId: String?,
    val regenerateButtonId: String?,
    /** The integration creates the QR code and new-password entities disabled; the app can enable them. */
    val disabledQrImageId: String? = null,
    val disabledRegenerateButtonId: String? = null,
) {
    val entityIds get() = listOfNotNull(switchId, clientsId, qrImageId, regenerateButtonId)
}

data class UnifiClient(
    val key: String,
    val name: String,
    val trackerId: String?,
    val blockSwitchId: String?,
    val rxId: String?,
    val txId: String?,
    val uptimeId: String?,
    val linkSpeedId: String?,
    val manufacturer: String?,
) {
    val entityIds get() = listOfNotNull(trackerId, blockSwitchId, rxId, txId, uptimeId, linkSpeedId)
}

enum class UnifiRuleKind { NETWORK, VPN, WIFI, PORT_FORWARD, TRAFFIC_RULE, TRAFFIC_ROUTE, FIREWALL, DPI, OTHER }

data class UnifiRule(val kind: UnifiRuleKind, val entityId: String, val name: String?)

data class UnifiModel(
    val devices: List<UnifiDevice>,
    val wlans: List<UnifiWlan>,
    val clients: List<UnifiClient>,
    val rules: List<UnifiRule>,
    /** Integration-wide entities that fit nowhere else (e.g. the IPS engine update). */
    val otherIds: List<String>,
    /** Client trackers HA made but left disabled (the integration's default for new clients). */
    val disabledClientTrackerIds: List<String> = emptyList(),
) {
    val entityIds: List<String>
        get() = devices.flatMap { it.entityIds } + wlans.flatMap { it.entityIds } + clients.flatMap { it.entityIds } +
            rules.map { it.entityId } + otherIds
    val isEmpty get() = devices.isEmpty() && wlans.isEmpty() && clients.isEmpty() && rules.isEmpty()
}

/** The integration key of an entry: the unique id up to its first dash ("poe", "wlan_clients"). */
internal fun HAEntityRegistryEntry.unifiKey(): String? {
    val uid = unique_id ?: return translation_key
    val prefix = uid.substringBefore('-', "")
    return prefix.lowercase(Locale.ROOT).takeIf { it.isNotEmpty() && it.all { c -> c.isLetter() || c == '_' } }
        ?: translation_key
}

/** "U6-Pro", "UAL6", "USW-24-POE", "UDMPRO" … → what kind of thing it is. */
fun unifiDeviceType(model: String?, name: String?): UnifiDeviceType {
    val m = model.orEmpty().uppercase(Locale.ROOT).replace("-", "").replace(" ", "")
    val n = name.orEmpty().lowercase(Locale.ROOT)
    return when {
        m.contains("PDU") || m.startsWith("USPRPS") || m.startsWith("USPPDU") -> UnifiDeviceType.PDU
        m.contains("UPS") -> UnifiDeviceType.UPS
        m.startsWith("UCK") || m.startsWith("UNVR") || m.startsWith("UNAS") -> UnifiDeviceType.CONSOLE
        listOf("UDM", "UDR", "UXG", "UCG", "UGW", "USG", "UDW", "UX7", "UX", "EFG", "UDMA", "UDRULT").any { m.startsWith(it) } -> UnifiDeviceType.GATEWAY
        listOf("USW", "USL", "USM", "USF", "USC", "US8", "US16", "US24", "US48", "USPM", "USXG", "USAGG", "ECS").any { m.startsWith(it) } -> UnifiDeviceType.SWITCH
        listOf("UAP", "UAL", "UAE", "U6", "U7", "UK", "UMA", "UWB", "UBB", "UDB", "E7", "ULTE", "UACC").any { m.startsWith(it) } -> UnifiDeviceType.ACCESS_POINT
        n.contains("gateway") || n.contains("dream") || n.contains("router") || n.contains("udm") -> UnifiDeviceType.GATEWAY
        n.contains("switch") || n.contains("usw") -> UnifiDeviceType.SWITCH
        n.contains(" ap") || n.startsWith("ap ") || n.contains("access point") || n.contains("u6") || n.contains("u7") || n.contains("nanohd") -> UnifiDeviceType.ACCESS_POINT
        m.startsWith("US") -> UnifiDeviceType.SWITCH
        else -> UnifiDeviceType.OTHER
    }
}

private val DEVICE_KEYS = setOf(
    "device_state", "device_restart", "device_update", "device_temperature", "device_uptime", "cpu_utilization",
    "memory_utilization", "device_clients", "led", "ac_power_budget", "ac_power_consumption", "poe", "port",
    "poe_power", "power_cycle", "port_rx", "port_tx", "port_link_speed", "outlet", "outlet_power", "device_cpu_utilization",
    "device_memory_utilization", "wan_latency", "ups_battery", "ups_load"
)

private val MAC_RE = Regex("""(?i)^[0-9a-f]{2}(:[0-9a-f]{2}){5}$""")
/** `<mac>_<n>`: a port or outlet of the device with that MAC. */
private val SUB_DEVICE_RE = Regex("""(?i)^([0-9a-f]{2}(?::[0-9a-f]{2}){5})_\d+$""")

/** Port index from ids like `poe-<mac>_7` or `switch.office_switch_port_7_poe`. */
private fun portIndex(entry: HAEntityRegistryEntry): Int? {
    entry.unique_id?.substringAfterLast('_')?.toIntOrNull()?.let { return it }
    return Regex("""port_(\d+)""").find(entry.entity_id)?.groupValues?.get(1)?.toIntOrNull()
}

fun buildUnifiModel(
    registry: List<HAEntityRegistryEntry>,
    devices: List<HADeviceRegistryEntry>,
    states: Map<String, HAEntity>,
): UnifiModel {
    val core = registry.filter { it.platform == HomelabPlatform.UNIFI && it.disabled_by == null }
    val extras = registry.filter { it.platform in HomelabPlatform.UNIFI_EXTRAS && it.disabled_by == null }
    val devicesById = devices.associateBy { it.id }
    fun deviceName(id: String?) = id?.let(devicesById::get)?.let { it.name_by_user ?: it.name }

    // Ports and outlets are child devices of their switch / PDU (identifier `port-<mac>_<n>`,
    // linked by via_device_id), so grouping by device alone lists every port as a device of its
    // own. Fold an entity whose unique id is `<key>-<mac>_<n>` into the device owning that MAC.
    val macDevice = HashMap<String, String>()
    registry.filter { it.platform == HomelabPlatform.UNIFI }.forEach { e ->
        val rest = e.unique_id?.substringAfter('-', "").orEmpty()
        val owner = e.device_id; if (owner != null && MAC_RE.matches(rest)) macDevice.putIfAbsent(rest.lowercase(Locale.ROOT), owner)
    }
    fun ownerOf(e: HAEntityRegistryEntry): String? {
        val match = SUB_DEVICE_RE.find(e.unique_id?.substringAfter('-', "").orEmpty()) ?: return e.device_id
        return macDevice[match.groupValues[1].lowercase(Locale.ROOT)]
            ?: e.device_id?.let(devicesById::get)?.via_device_id
            ?: e.device_id
    }
    val byDevice = core.groupBy { ownerOf(it) }
    val disabledByDevice = registry.filter { it.platform == HomelabPlatform.UNIFI && it.disabled_by != null }.groupBy { ownerOf(it) }
    val networkDevices = mutableListOf<UnifiDevice>()
    val wlans = mutableListOf<UnifiWlan>()
    val clients = mutableListOf<UnifiClient>()
    val rules = mutableListOf<UnifiRule>()
    val other = mutableListOf<String>()

    byDevice.forEach { (deviceId, allEntries) ->
        // Rules can hang off the gateway's device or a device of their own; either way they are
        // rules, not readings of that device.
        val ruleKinds = mapOf(
            "port_forward" to UnifiRuleKind.PORT_FORWARD, "traffic_rule" to UnifiRuleKind.TRAFFIC_RULE,
            "traffic_route" to UnifiRuleKind.TRAFFIC_ROUTE, "firewall_policy" to UnifiRuleKind.FIREWALL,
            "policy" to UnifiRuleKind.FIREWALL, "dpi" to UnifiRuleKind.DPI, "dpi_restriction" to UnifiRuleKind.DPI
        )
        val (ruleEntries, entries) = allEntries.partition { e ->
            e.unifiKey() in ruleKinds && (e.entity_id.startsWith("switch.") || e.entity_id.startsWith("select."))
        }
        ruleEntries.forEach { e -> rules += UnifiRule(ruleKinds.getValue(e.unifiKey()!!), e.entity_id, states[e.entity_id]?.friendlyName) }
        if (entries.isEmpty()) return@forEach
        val device = deviceId?.let(devicesById::get)
        val keys = entries.map { it.unifiKey() }
        val isWlan = keys.any { it == "wlan" || it == "wlan_clients" || it == "qr_code" || it == "regenerate_password" }
        val isNetworkDevice = device != null && !isWlan && (
            keys.any { it in DEVICE_KEYS } ||
                (device.manufacturer?.contains("ubiquiti", ignoreCase = true) == true && device.model != null)
            )
        fun k(vararg wanted: String) = entries.firstOrNull { e -> e.unifiKey() in wanted }?.entity_id
        when {
            isWlan -> wlans += UnifiWlan(
                name = deviceName(deviceId) ?: entries.firstNotNullOfOrNull { states[it.entity_id]?.friendlyName } ?: "Wi-Fi",
                switchId = k("wlan"),
                clientsId = k("wlan_clients"),
                qrImageId = k("qr_code"),
                regenerateButtonId = k("regenerate_password"),
                disabledQrImageId = disabledByDevice[deviceId]?.firstOrNull { it.unifiKey() == "qr_code" }?.entity_id,
                disabledRegenerateButtonId = disabledByDevice[deviceId]?.firstOrNull { it.unifiKey() == "regenerate_password" }?.entity_id
            )
            deviceId == null -> entries.forEach { e -> other += e.entity_id }
            isNetworkDevice -> {
                val portEntries = entries.filter { it.unifiKey() in setOf("poe", "port", "poe_power", "power_cycle", "port_rx", "port_tx", "port_link_speed") }
                val ports = portEntries.groupBy { portIndex(it) }.map { (index, list) ->
                    fun pk(vararg wanted: String) = list.firstOrNull { it.unifiKey() in wanted }?.entity_id
                    // The port's own child device carries the name set on the controller.
                    val portName = list.firstNotNullOfOrNull { e -> e.device_id?.takeIf { it != deviceId }?.let(::deviceName) }
                    UnifiPort(
                        index = index,
                        label = portName ?: index?.let { "Port $it" } ?: (states[list.first().entity_id]?.friendlyName ?: "Port"),
                        poeSwitchId = pk("poe"),
                        portSwitchId = pk("port"),
                        poePowerId = pk("poe_power"),
                        powerCycleButtonId = pk("power_cycle"),
                        rxId = pk("port_rx"),
                        txId = pk("port_tx"),
                        linkSpeedId = pk("port_link_speed")
                    )
                }.sortedBy { it.index ?: Int.MAX_VALUE }
                val outletSwitches = entries.filter { it.unifiKey() == "outlet" && it.entity_id.startsWith("switch.") }
                val outletPower = entries.filter { it.unifiKey() == "outlet_power" }
                val outlets = outletSwitches.map { sw ->
                    sw.entity_id to outletPower.firstOrNull { portIndex(it) == portIndex(sw) }?.entity_id
                }
                val known = setOfNotNull(
                    k("device_state"), k("device_uptime", "uptime"), k("cpu_utilization", "device_cpu_utilization"),
                    k("memory_utilization", "device_memory_utilization"), k("device_temperature"), k("device_clients"),
                    k("device_update"), k("device_restart"), k("led"), k("rx"), k("tx"), k("device_uplink_mac")
                ) + ports.flatMap { it.entityIds } + outlets.flatMap { listOfNotNull(it.first, it.second) }
                val tracker = entries.firstOrNull { it.entity_id.startsWith("device_tracker.") }?.entity_id
                networkDevices += UnifiDevice(
                    deviceId = deviceId!!,
                    name = deviceName(deviceId) ?: "UniFi device",
                    model = device?.model,
                    firmware = device?.sw_version,
                    type = unifiDeviceType(device?.model, deviceName(deviceId)),
                    stateId = k("device_state"),
                    uptimeId = k("device_uptime", "uptime"),
                    cpuId = k("cpu_utilization", "device_cpu_utilization"),
                    memoryId = k("memory_utilization", "device_memory_utilization"),
                    temperatureId = k("device_temperature"),
                    clientsId = k("device_clients"),
                    updateId = k("device_update") ?: entries.firstOrNull { it.entity_id.startsWith("update.") }?.entity_id,
                    restartButtonId = k("device_restart"),
                    ledLightId = k("led") ?: entries.firstOrNull { it.entity_id.startsWith("light.") }?.entity_id,
                    trackerId = tracker,
                    rxId = k("rx"),
                    txId = k("tx"),
                    mac = entries.firstNotNullOfOrNull { e -> e.unique_id?.substringAfter('-', "")?.takeIf { MAC_RE.matches(it) } }
                        ?: entries.firstNotNullOfOrNull { e -> e.unique_id?.takeIf { MAC_RE.matches(it) } },
                    uplinkMacId = k("device_uplink_mac"),
                    disabledClientsId = disabledByDevice[deviceId]?.firstOrNull { it.unifiKey() == "device_clients" }?.entity_id,
                    ports = ports,
                    outlets = outlets,
                    otherIds = entries.map { it.entity_id }.filter { it !in known && it != tracker }
                )
            }
            else -> {
                // A client: its tracker plus whatever per-client entities are enabled.
                val tracker = entries.firstOrNull { it.entity_id.startsWith("device_tracker.") }
                clients += UnifiClient(
                    key = deviceId,
                    name = deviceName(deviceId) ?: tracker?.let { states[it.entity_id]?.friendlyName } ?: deviceId,
                    trackerId = tracker?.entity_id,
                    blockSwitchId = k("block"),
                    rxId = k("rx"),
                    txId = k("tx"),
                    uptimeId = k("uptime"),
                    linkSpeedId = k("wired_client_link_speed"),
                    manufacturer = device?.manufacturer
                )
            }
        }
    }

    // Clients whose tracker has no device of its own (older entries).
    core.filter { it.device_id == null && it.entity_id.startsWith("device_tracker.") }.forEach { e ->
        other.remove(e.entity_id)
        clients += UnifiClient(e.entity_id, states[e.entity_id]?.friendlyName ?: e.entity_id, e.entity_id, null, null, null, null, null, null)
    }

    // Community add-ons: networks, VPN servers and clients, WLANs and rules as switches.
    extras.filter { it.entity_id.startsWith("switch.") }.forEach { e ->
        val id = (e.unique_id.orEmpty() + " " + e.entity_id + " " + e.translation_key.orEmpty()).lowercase(Locale.ROOT)
        val kind = when {
            "vpn" in id || "wireguard" in id || "openvpn" in id -> UnifiRuleKind.VPN
            "network" in id || "vlan" in id || "lan" in id -> UnifiRuleKind.NETWORK
            "wlan" in id || "wifi" in id || "ssid" in id -> UnifiRuleKind.WIFI
            "port_forward" in id || "portforward" in id -> UnifiRuleKind.PORT_FORWARD
            "route" in id -> UnifiRuleKind.TRAFFIC_ROUTE
            "firewall" in id || "policy" in id -> UnifiRuleKind.FIREWALL
            "traffic" in id || "qos" in id -> UnifiRuleKind.TRAFFIC_RULE
            else -> UnifiRuleKind.OTHER
        }
        rules += UnifiRule(kind, e.entity_id, states[e.entity_id]?.friendlyName)
    }

    val typeOrder = listOf(UnifiDeviceType.GATEWAY, UnifiDeviceType.CONSOLE, UnifiDeviceType.SWITCH, UnifiDeviceType.ACCESS_POINT, UnifiDeviceType.PDU, UnifiDeviceType.UPS, UnifiDeviceType.OTHER)
    return UnifiModel(
        devices = networkDevices.sortedWith(compareBy({ typeOrder.indexOf(it.type) }, { it.name.lowercase() })),
        wlans = wlans.sortedBy { it.name.lowercase() },
        clients = clients.sortedBy { it.name.lowercase() },
        rules = rules.sortedWith(compareBy({ it.kind.ordinal }, { (it.name ?: it.entityId).lowercase() })),
        otherIds = other,
        disabledClientTrackerIds = registry.filter {
            it.platform == HomelabPlatform.UNIFI && it.disabled_by != null && it.entity_id.startsWith("device_tracker.") &&
                it.unique_id?.contains('-') == true
        }.map { it.entity_id }
    )
}

/** Whether a UniFi device's state sensor says it is up. */
fun unifiDeviceOnline(state: HAEntity?, tracker: HAEntity?): Boolean? {
    state?.state?.lowercase()?.let { s ->
        if (s == "unavailable" || s == "unknown") return null
        return s == "connected" || s == "online" || s == "on"
    }
    return tracker?.state?.let { it == "home" }
}
