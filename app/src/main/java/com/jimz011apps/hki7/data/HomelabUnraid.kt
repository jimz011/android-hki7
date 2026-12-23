package com.jimz011apps.hki7.data

import java.util.Locale

/**
 * An Unraid server as its Home Assistant integration reports it, grouped into the parts Unraid's
 * own dashboard has: system, array and disks, parity, shares, Docker, VMs, UPS and network.
 *
 * Three integrations are in use (domalab's ha-unraid and its management-agent successor, and
 * chris-mc1's `unraid_api`) and none of them shares a key scheme with another, so classification
 * works on the object ids, which all three build the same way: `<server>_<part>_<metric>`. The
 * server prefix is found as the longest prefix every id shares and dropped first. With several of
 * them installed each is read on its own and the results are merged, see [mergeUnraidServers].
 */
enum class UnraidDiskRole { PARITY, DATA, CACHE, POOL, FLASH, OTHER }

data class UnraidDisk(
    val key: String,
    val name: String,
    val role: UnraidDiskRole,
    /** metric ("usage", "temperature", "health", "free", "used", "size", "spin", "status") → entity id. */
    val metrics: Map<String, String>,
) {
    val entityIds get() = metrics.values.toList()
}

data class UnraidShare(val key: String, val name: String, val metrics: Map<String, String>) {
    val entityIds get() = metrics.values.toList()
}

/** A Docker container or VM: its on/off switch plus any readings. */
data class UnraidWorkload(
    val key: String,
    val name: String,
    val switchId: String?,
    val metrics: Map<String, String>,
) {
    val entityIds get() = listOfNotNull(switchId) + metrics.values
}

data class UnraidServer(
    val system: Map<String, String>,
    val array: Map<String, String>,
    val parity: Map<String, String>,
    val disks: List<UnraidDisk>,
    val shares: List<UnraidShare>,
    val containers: List<UnraidWorkload>,
    val vms: List<UnraidWorkload>,
    val ups: List<String>,
    val network: List<String>,
    val temperatures: List<String>,
    val fans: List<String>,
    val buttons: List<String>,
    val other: List<String>,
) {
    val entityIds: List<String>
        get() = system.values + array.values + parity.values + disks.flatMap { it.entityIds } + shares.flatMap { it.entityIds } +
            containers.flatMap { it.entityIds } + vms.flatMap { it.entityIds } + ups + network + temperatures + fans + buttons + other
    val isEmpty get() = entityIds.isEmpty()
}

private val DISK_RE = Regex("""^(parity\d*|disk\d+|cache\w*?|pool\w*?|flash|boot|nvme\d*n?\d*|sd[a-z]{1,2})(?:_|$)""")

/** A disk metric's name from the rest of its id ("usage", "temperature", …). */
private fun diskMetric(rest: String, domain: String): String = when {
    domain == "binary_sensor" && ("health" in rest || "smart" in rest || "problem" in rest) -> "health"
    "spin" in rest || "standby" in rest || "sleep" in rest || "active" in rest -> "spin"
    "temp" in rest -> "temperature"
    "free" in rest -> "free"
    "used" in rest -> "used"
    "size" in rest || "total" in rest || "capacity" in rest -> "size"
    "usage" in rest || "utili" in rest || "percent" in rest -> "usage"
    "health" in rest || "smart" in rest -> "health"
    "status" in rest || "state" in rest -> "status"
    "read" in rest -> "read"
    "write" in rest -> "write"
    "error" in rest -> "errors"
    rest.isEmpty() -> if (domain == "binary_sensor") "health" else "usage"
    else -> rest
}

private fun prettify(raw: String): String =
    raw.replace('_', ' ').trim().split(' ').filter { it.isNotEmpty() }.joinToString(" ") { word ->
        if (word.length <= 3 && word.any(Char::isDigit).not() && word.lowercase() in setOf("vm", "ups", "cpu", "ram")) word.uppercase()
        else word.replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }

/** The Unraid integrations in use, in the order their readings are preferred. */
fun unraidPlatforms(registry: List<HAEntityRegistryEntry>): List<String> =
    HomelabPlatform.UNRAID.filter { p -> registry.any { it.platform == p && it.disabled_by == null } }

/** What an Unraid integration is called; they are product names, so not translated. */
fun unraidPlatformName(platform: String): String = when (platform) {
    "unraid_api" -> "Unraid API"
    "unraid_management_agent" -> "Unraid Management Agent"
    "unraid_connect" -> "Unraid Connect"
    else -> "Unraid"
}

/** Page-settings visibility key that switches one integration off. */
fun unraidPlatformKey(platform: String) = "integration:$platform"

/**
 * The server from every integration whose [unraidPlatformKey] isn't in [hidden]; parts that more
 * than one of them reports appear once. Hiding all of them counts as hiding none.
 */
fun buildUnraidServer(
    registry: List<HAEntityRegistryEntry>,
    devices: List<HADeviceRegistryEntry>,
    states: Map<String, HAEntity>,
    hidden: Collection<String> = emptyList(),
): UnraidServer {
    val all = unraidPlatforms(registry)
    val used = all.filter { unraidPlatformKey(it) !in hidden }.ifEmpty { all }
    val platformById = registry.associate { it.entity_id to it.platform }
    val parts = used.map { platform ->
        val rests = mutableMapOf<String, String>()
        buildUnraidServer(registry.filter { it.platform == platform }, devices, states, platformById, rests) to rests
    }
    if (parts.size <= 1) return parts.firstOrNull()?.first
        ?: buildUnraidServer(emptyList(), devices, states, platformById, mutableMapOf())
    val rests = parts.fold(emptyMap<String, String>()) { acc, p -> acc + p.second }
    return parts.map { it.first }.reduce { a, b -> mergeUnraidServers(a, b) { rests[it] ?: it } }
}

/**
 * [a] with what only [b] knows added: the same disk, share, container, VM or reading from both
 * appears once, as [a] has it. [rest] is an entity's id without the server's name.
 */
private fun mergeUnraidServers(a: UnraidServer, b: UnraidServer, rest: (String) -> String): UnraidServer {
    fun norm(key: String) = key.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
    fun <T> merge(left: List<T>, right: List<T>, key: (T) -> String, join: (T, T) -> T): List<T> {
        val extra = right.toMutableList()
        val joined = left.map { l ->
            val match = extra.firstOrNull { norm(key(it)) == norm(key(l)) } ?: return@map l
            extra.remove(match)
            join(l, match)
        }
        return joined + extra
    }
    fun ids(left: List<String>, right: List<String>, key: (String) -> String): List<String> {
        val known = left.mapTo(mutableSetOf(), key)
        return left + right.filter { known.add(key(it)) }
    }
    fun workloads(left: List<UnraidWorkload>, right: List<UnraidWorkload>) =
        merge(left, right, { it.key }) { l, r -> l.copy(switchId = l.switchId ?: r.switchId, metrics = r.metrics + l.metrics) }
            .sortedBy { it.name.lowercase() }
    // One says network_br0_inbound, another network_br0_rx; ups_<model>_battery, ups_battery.
    fun networkKey(id: String) = rest(id).replace("inbound", "rx").replace("outbound", "tx")
    fun lastWord(id: String) = rest(id).substringAfterLast('_')
    return UnraidServer(
        system = b.system + a.system,
        array = b.array + a.array,
        parity = b.parity + a.parity,
        disks = merge(a.disks, b.disks, { it.key }) { l, r -> l.copy(metrics = r.metrics + l.metrics) }.sortedWith(DISK_ORDER),
        shares = merge(a.shares, b.shares, { it.key }) { l, r -> l.copy(metrics = r.metrics + l.metrics) }.sortedBy { it.name.lowercase() },
        containers = workloads(a.containers, b.containers),
        vms = workloads(a.vms, b.vms),
        ups = ids(a.ups, b.ups, ::lastWord),
        network = ids(a.network, b.network, ::networkKey),
        temperatures = ids(a.temperatures, b.temperatures, rest),
        fans = ids(a.fans, b.fans, rest),
        buttons = ids(a.buttons, b.buttons, rest),
        other = ids(a.other, b.other, rest),
    )
}

private val DISK_ORDER = compareBy<UnraidDisk>({ it.role.ordinal }, { it.key.filter(Char::isDigit).toIntOrNull() ?: 0 }, { it.key })

/** One integration's view of the server. [rests] receives each entity's id without the server's name. */
private fun buildUnraidServer(
    registry: List<HAEntityRegistryEntry>,
    devices: List<HADeviceRegistryEntry>,
    states: Map<String, HAEntity>,
    platformById: Map<String, String?>,
    rests: MutableMap<String, String>,
): UnraidServer {
    // HA numbers an id another integration already took ("sensor.tower_cpu_usage_2").
    fun objectId(e: HAEntityRegistryEntry): String {
        val plain = e.entity_id.replace(Regex("_\\d$"), "")
        val owner = platformById[plain]
        return (if (plain != e.entity_id && owner != null && owner != e.platform) plain else e.entity_id).substringAfter('.')
    }
    // Only entities HA is actually running: a registry entry with no state (or one HA restored
    // from storage because the integration stopped providing it) is a container or disk that has
    // since gone away.
    val entries = registry.filter {
        it.platform in HomelabPlatform.UNRAID && it.disabled_by == null &&
            (states.isEmpty() || states[it.entity_id]?.let { s -> s.attributes?.get("restored")?.toString() != "true" } == true)
    }
    val devicesById = devices.associateBy { it.id }
    val objectIds = entries.map(::objectId)
    // Common `<server>_` prefix (e.g. "tower_" or "unraid_"), dropped before classifying.
    val prefix = objectIds.takeIf { it.size > 1 }?.reduce { acc, s -> acc.commonPrefixWith(s) }
        ?.let { it.substring(0, it.lastIndexOf('_') + 1) }.orEmpty()

    val system = linkedMapOf<String, String>()
    val array = linkedMapOf<String, String>()
    val parity = linkedMapOf<String, String>()
    val disks = linkedMapOf<String, MutableMap<String, String>>()
    val diskNames = mutableMapOf<String, String>()
    val shares = linkedMapOf<String, MutableMap<String, String>>()
    val containers = linkedMapOf<String, Pair<String?, MutableMap<String, String>>>()
    val vms = linkedMapOf<String, Pair<String?, MutableMap<String, String>>>()
    val ups = mutableListOf<String>()
    val network = mutableListOf<String>()
    val temperatures = mutableListOf<String>()
    val fans = mutableListOf<String>()
    val buttons = mutableListOf<String>()
    val other = mutableListOf<String>()

    fun workload(map: LinkedHashMap<String, Pair<String?, MutableMap<String, String>>>, name: String, domain: String, entityId: String, metric: String) {
        val current = map.getOrPut(name) { null to mutableMapOf() }
        if (domain == "switch" && current.first == null) map[name] = entityId to current.second
        else current.second[metric] = entityId
    }

    entries.forEach { e ->
        val domain = e.entity_id.substringBefore('.')
        val rest = objectId(e).removePrefix(prefix).removePrefix("unraid_")
        rests[e.entity_id] = rest
        val device = e.device_id?.let(devicesById::get)
        val deviceModel = device?.model.orEmpty().lowercase()
        val deviceName = device?.name_by_user ?: device?.name
        val friendly = states[e.entity_id]?.friendlyName.orEmpty().lowercase()
        val containerish = rest.startsWith("container_") || rest.startsWith("docker_") || "docker" in deviceModel || "container" in deviceModel
        when {
            // A container's own restart / start / stop buttons belong with that container.
            domain == "button" && containerish && listOf("restart", "start", "stop", "pause", "resume", "unpause").any { rest.endsWith("_$it") } -> {
                val verb = rest.substringAfterLast('_')
                val name = if ("docker" in deviceModel || "container" in deviceModel) deviceName ?: rest
                    else rest.removePrefix("container_").removePrefix("docker_").removeSuffix("_$verb")
                workload(containers, name, domain, e.entity_id, "button_$verb")
            }
            domain == "button" -> buttons += e.entity_id
            rest.startsWith("container_") || rest.startsWith("docker_") || "docker" in deviceModel || "container" in deviceModel -> {
                val name = when {
                    "docker" in deviceModel || "container" in deviceModel -> deviceName ?: rest
                    else -> rest.removePrefix("container_").removePrefix("docker_")
                }
                val base = name.substringBeforeLast("_cpu").substringBeforeLast("_memory").substringBeforeLast("_state").substringBeforeLast("_status")
                if (rest == "docker_service" || rest == "docker" || rest == "docker_containers" || rest.startsWith("docker_service")) system["docker"] = e.entity_id
                else workload(containers, base, domain, e.entity_id, rest.substringAfterLast('_'))
            }
            rest.startsWith("vm_") || "virtual machine" in deviceModel || " vm" in friendly && domain == "switch" -> {
                val name = if ("virtual machine" in deviceModel) deviceName ?: rest else rest.removePrefix("vm_")
                val base = name.substringBeforeLast("_cpu").substringBeforeLast("_memory").substringBeforeLast("_state")
                if (rest == "vm_service" || rest == "vms") system["vms"] = e.entity_id
                else workload(vms, base, domain, e.entity_id, rest.substringAfterLast('_'))
            }
            "parity_check" in rest || "parity_status" in rest || "parity_sync" in rest || rest.startsWith("parity_last") ||
                rest.startsWith("parity_history") || rest == "parity_progress" || rest == "parity_speed" -> {
                val metric = when {
                    "progress" in rest -> "progress"
                    "speed" in rest -> "speed"
                    "error" in rest -> "errors"
                    "last" in rest || "history" in rest || "date" in rest -> "last"
                    "duration" in rest || "elapsed" in rest -> "duration"
                    "eta" in rest || "remaining" in rest -> "eta"
                    domain == "binary_sensor" || "running" in rest -> "running"
                    else -> "status"
                }
                parity[metric] = e.entity_id
            }
            // domalab's current scheme: `disk_<name>_<metric>`, where the name is whatever Unraid
            // calls the device ("disk1", "parity", "cache", "data_ssd", "flash").
            rest.startsWith("disk_") -> {
                val (diskKey, metric) = splitDiskMetric(rest.removePrefix("disk_"), domain)
                val map = disks.getOrPut(diskKey) { mutableMapOf() }
                if (metric !in map) map[metric] = e.entity_id
            }
            DISK_RE.containsMatchIn(rest) && !rest.startsWith("disks_") -> {
                val diskKey = DISK_RE.find(rest)!!.groupValues[1]
                val metric = diskMetric(rest.removePrefix(diskKey).trim('_'), domain)
                val map = disks.getOrPut(diskKey) { mutableMapOf() }
                if (metric !in map) map[metric] = e.entity_id
                deviceName?.takeIf { "disk" in deviceModel || deviceModel.isBlank() }?.let { diskNames.putIfAbsent(diskKey, it) }
            }
            rest.startsWith("share_") || rest.endsWith("_share_usage") || "share" in deviceModel -> {
                val name = if ("share" in deviceModel && deviceName != null) deviceName.lowercase().replace(' ', '_')
                else rest.removePrefix("share_").substringBeforeLast("_usage").substringBeforeLast("_free").substringBeforeLast("_used").substringBeforeLast("_size")
                val metric = diskMetric(rest.removePrefix("share_").removePrefix(name).trim('_'), domain)
                // The management agent calls it "<share>_storage_usage".
                shares.getOrPut(name.removeSuffix("_storage").ifEmpty { name }) { mutableMapOf() }.putIfAbsent(metric, e.entity_id)
            }
            rest.startsWith("array") -> {
                val metric = when {
                    "usage" in rest || "utili" in rest || "percent" in rest -> "usage"
                    "free" in rest -> "free"
                    "used" in rest -> "used"
                    "size" in rest || "total" in rest -> "size"
                    "disk" in rest && "count" in rest -> "disks"
                    else -> "state"
                }
                array.putIfAbsent(metric, e.entity_id)
            }
            rest.startsWith("ups") || "_ups_" in rest -> ups += e.entity_id
            rest.startsWith("network") || rest.startsWith("eth") || rest.startsWith("bond") || rest.startsWith("br0") ||
                "_inbound" in rest || "_outbound" in rest -> network += e.entity_id
            "fan" in rest -> fans += e.entity_id
            rest.startsWith("cpu") && ("usage" in rest || "load" in rest || "utili" in rest || rest == "cpu") -> system.putIfAbsent("cpu", e.entity_id)
            (rest.startsWith("ram") || rest.startsWith("memory")) && ("usage" in rest || "used" in rest || "utili" in rest || rest == "ram" || rest == "memory") -> system.putIfAbsent("ram", e.entity_id)
            "temp" in rest -> {
                if (rest.startsWith("cpu")) system.putIfAbsent("cpu_temp", e.entity_id)
                else if ("motherboard" in rest || "board" in rest || "mb_" in rest) system.putIfAbsent("board_temp", e.entity_id)
                temperatures += e.entity_id
            }
            "uptime" in rest -> system.putIfAbsent("uptime", e.entity_id)
            "version" in rest || rest == "os" -> system.putIfAbsent("version", e.entity_id)
            rest == "server_power" || rest == "power" || rest == "server_status" || rest == "status" || rest == "server" -> system.putIfAbsent("status", e.entity_id)
            "load" in rest -> system.putIfAbsent("load", e.entity_id)
            else -> other += e.entity_id
        }
    }

    // A container's readings ("<name>_update", "<name>_cpu") are separate entities; fold each into
    // the container whose switch carries its name.
    fun mergeReadings(map: LinkedHashMap<String, Pair<String?, MutableMap<String, String>>>) {
        val owners = map.filter { it.value.first != null }.keys.sortedByDescending { it.length }
        map.keys.toList().forEach { key ->
            val entry = map[key] ?: return@forEach
            if (entry.first != null) return@forEach
            val owner = owners.firstOrNull { key.startsWith(it + "_") } ?: return@forEach
            val suffix = key.removePrefix(owner + "_")
            entry.second.values.forEach { id -> map.getValue(owner).second.putIfAbsent(suffix, id) }
            map.remove(key)
        }
    }
    mergeReadings(containers)
    mergeReadings(vms)

    fun role(key: String) = when {
        key.startsWith("parity") -> UnraidDiskRole.PARITY
        key.startsWith("disk") -> UnraidDiskRole.DATA
        key.startsWith("cache") -> UnraidDiskRole.CACHE
        key.startsWith("pool") || key.startsWith("nvme") -> UnraidDiskRole.POOL
        key == "flash" || key == "boot" -> UnraidDiskRole.FLASH
        "cache" in key -> UnraidDiskRole.CACHE
        else -> UnraidDiskRole.POOL
    }
    val diskList = disks.map { (key, metrics) ->
        UnraidDisk(key, diskNames[key] ?: prettify(key.replace(Regex("([a-z])(\\d)"), "$1_$2")), role(key), metrics)
    }.sortedWith(DISK_ORDER)

    return UnraidServer(
        system = system,
        array = array,
        parity = parity,
        disks = diskList,
        shares = shares.map { (k, m) -> UnraidShare(k, prettify(k), m) }.sortedBy { it.name.lowercase() },
        containers = containers.map { (k, v) -> UnraidWorkload(k, states[v.first]?.friendlyName?.takeIf { v.first != null }?.let(::cleanWorkloadName) ?: prettify(k), v.first, v.second) }.sortedBy { it.name.lowercase() },
        vms = vms.map { (k, v) -> UnraidWorkload(k, states[v.first]?.friendlyName?.takeIf { v.first != null }?.let(::cleanWorkloadName) ?: prettify(k), v.first, v.second) }.sortedBy { it.name.lowercase() },
        ups = ups,
        network = network,
        temperatures = temperatures,
        fans = fans,
        buttons = buttons,
        other = other
    )
}

private val DISK_METRIC_SUFFIXES = listOf(
    "spin_status", "smart_status", "health", "usage", "temperature", "temp", "free", "used", "size", "total",
    "status", "state", "spin", "standby", "reads", "writes", "errors", "read", "write"
)

/**
 * Whether a disk's health reading describes an empty array slot rather than a disk. The Unraid
 * Management Agent creates a health sensor for every slot Unraid lists, and with no disk in it
 * (typically a second parity slot) Unraid's own status comes through: `DISK_NP` ("not present") or
 * `DISK_NP_DSBL` ("not present, disabled"). Neither is a fault. `DISK_NP_MISSING` is: an assigned
 * disk that has gone, so it still counts. A slot that names a device or serial holds a disk, so
 * its status is taken at face value.
 */
fun unraidSlotIsEmpty(healthState: String?, device: String?, serial: String?): Boolean {
    val state = healthState?.trim()?.uppercase() ?: return false
    if (!state.startsWith("DISK_NP") || state == "DISK_NP_MISSING") return false
    return device.isNullOrBlank() && serial.isNullOrBlank()
}

/** "data_ssd_usage" → ("data_ssd", "usage"); "parity_spin_status" → ("parity", "spin"). */
internal fun splitDiskMetric(rest: String, domain: String): Pair<String, String> {
    val suffix = DISK_METRIC_SUFFIXES.firstOrNull { rest.endsWith("_$it") }
    val name = if (suffix != null) rest.removeSuffix("_$suffix") else rest
    return name to diskMetric(suffix.orEmpty(), domain)
}

/** "Unraid Container Plex" / "Tower VM Windows 11" → "Plex" / "Windows 11". */
private fun cleanWorkloadName(name: String): String =
    name.replace(Regex("(?i)^.*?(container|docker|vm)\\s+"), "").ifBlank { name }

fun unraidUsagePercent(usage: HAEntity?, used: HAEntity?, size: HAEntity?, free: HAEntity?): Double? {
    usage?.numberValue?.let { if (usage.unit == "%" || usage.unit == null) return it }
    val usedBytes = used?.sizeOrNull()
    val sizeBytes = size?.sizeOrNull()
    val freeBytes = free?.sizeOrNull()
    return when {
        usedBytes != null && sizeBytes != null && sizeBytes > 0 -> usedBytes / sizeBytes * 100
        usedBytes != null && freeBytes != null && usedBytes + freeBytes > 0 -> usedBytes / (usedBytes + freeBytes) * 100
        freeBytes != null && sizeBytes != null && sizeBytes > 0 -> (1 - freeBytes / sizeBytes) * 100
        else -> null
    }
}
