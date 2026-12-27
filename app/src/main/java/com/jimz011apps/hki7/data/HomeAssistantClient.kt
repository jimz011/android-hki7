package com.jimz011apps.hki7.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.get
import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import io.ktor.serialization.kotlinx.KotlinxWebsocketSerializationConverter
import io.ktor.serialization.kotlinx.json.json
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Length the `hki7` component caps its free-text fields at before storing them. */
private const val HKI7_TEXT_LIMIT = 128

private fun parseActionFieldDefinitions(fields: JsonObject): List<HAActionFieldDefinition> =
    fields.flatMap { (fieldKey, fieldElement) ->
        val field = fieldElement as? JsonObject ?: return@flatMap emptyList()
        val nestedFields = field["fields"] as? JsonObject
        if (nestedFields != null) {
            parseActionFieldDefinitions(nestedFields)
        } else {
            listOf(
                HAActionFieldDefinition(
                    key = fieldKey,
                    name = (field["name"] as? JsonPrimitive)?.contentOrNull
                        ?.takeIf(String::isNotBlank)
                        ?: fieldKey.replace('_', ' ').replaceFirstChar { it.uppercase() },
                    description = (field["description"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                    required = (field["required"] as? JsonPrimitive)?.booleanOrNull == true,
                    selector = field["selector"] as? JsonObject
                )
            )
        }
    }

/**
 * Whether [error] means Home Assistant (or a proxy in front of it) refused the source outright.
 *
 * Stayed with the phone client rather than moving to `:core` with the rest of the models: it reads
 * Ktor's exception types, and `:core` is shared with the Wear OS app, which deliberately carries
 * no HTTP stack beyond `HttpURLConnection`.
 */
fun isHomeAssistantForbidden(error: Throwable): Boolean =
    generateSequence(error) { it.cause }.take(8).any { cause ->
        cause is HomeAssistantForbiddenException ||
            (cause is ResponseException &&
                cause.response.status == HttpStatusCode.Forbidden)
    }

/** The parts of Home Assistant's `get_config` the app uses; null fields were unset or missing. */
data class HAConfigSummary(val country: String?, val version: String?)

open class HomeAssistantClient(
    serverUrl: String,
    private val accessToken: String
) {
    private val baseUrl = serverUrl.removeSuffix("/")
    @Volatile private var connectedAddress: InetAddress? = null
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    private val client = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(json)
        }
        // Ktor 3 defaults to expectSuccess=false, so plain-text 401/403 responses would otherwise
        // surface later as misleading JSON parse errors. Map authorized calls explicitly; webhook
        // POSTs are unauthenticated and inspect their status in DeviceTelemetryReporter.
        HttpResponseValidator {
            validateResponse { response ->
                if (response.call.request.headers.contains(HttpHeaders.Authorization)) {
                    when (response.status) {
                        HttpStatusCode.Unauthorized -> throw Exception("AUTH_EXPIRED")
                        HttpStatusCode.Forbidden -> throw HomeAssistantForbiddenException()
                        else -> Unit
                    }
                }
            }
        }
        install(WebSockets) {
            contentConverter = KotlinxWebsocketSerializationConverter(json)
        }
        engine {
            config {
                pingInterval(30, java.util.concurrent.TimeUnit.SECONDS)
                eventListener(object : okhttp3.EventListener() {
                    override fun connectionAcquired(call: okhttp3.Call, connection: okhttp3.Connection) {
                        connectedAddress =
                            (connection.socket().remoteSocketAddress as? InetSocketAddress)?.address
                    }
                })
            }
        }
    }

    /** One live websocket plus the response channels registered on it. Channels are scoped to the
     *  connection so a dying socket only unblocks its own waiters — never a newer connection's. */
    private class WsConnection(val session: DefaultClientWebSocketSession) {
        val channels = ConcurrentHashMap<Int, Channel<JsonObject>>()
    }

    private val connectMutex = Mutex()
    @Volatile private var connection: WsConnection? = null
    private val messageId = AtomicInteger(1)

    open suspend fun getEntities(): List<HAEntity> {
        return withAuthHandling {
            val responseText: String = client.get("$baseUrl/api/states") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }.body()
            json.decodeFromString(ListSerializer(HAEntity.serializer()), responseText)
        }
    }

    /**
     * One entity's current state, or null when Home Assistant does not know it (404).
     *
     * For a surface showing a handful of entities, this beats [getEntities]: a home with a couple
     * of thousand entities answers `/api/states` with megabytes, which is the wrong trade over a
     * phone's mobile data for a six-item car grid.
     */
    open suspend fun getEntityState(entityId: String): HAEntity? = withAuthHandling {
        val response = client.get("$baseUrl/api/states/$entityId") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        if (response.status == HttpStatusCode.NotFound) return@withAuthHandling null
        if (!response.status.isSuccess()) {
            throw Exception("State fetch failed: HTTP ${response.status.value}")
        }
        json.decodeFromString(HAEntity.serializer(), response.bodyAsText())
    }

    /** Lightweight Core lifecycle probe used while an expected restart is in progress. Unlike a
     * normal entity refresh, this remains useful while HA is stopping or still starting. */
    open suspend fun getCoreState(): HACoreState = withAuthHandling {
        val response = client.get("$baseUrl/api/core/state") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        if (!response.status.isSuccess()) {
            throw Exception(
                "Core-state probe failed: HTTP ${response.status.value} ${response.bodyAsText().take(200)}"
            )
        }
        val state = json.parseToJsonElement(response.bodyAsText())
            .jsonObject["state"]
            ?.jsonPrimitive
            ?.contentOrNull
        HACoreState.fromApiValue(state)
    }

    /** UI-managed automation YAML entry. A 404 means the automation is owned by another YAML
     * source and must not be written through this endpoint. */
    suspend fun getAutomationFileConfig(id: String): JsonObject? = withAuthHandling {
        val response = client.get("$baseUrl/api/config/automation/config/$id") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        when {
            response.status == HttpStatusCode.NotFound -> null
            !response.status.isSuccess() -> throw Exception(
                "Automation fetch failed: HTTP ${response.status.value} ${response.bodyAsText().take(200)}"
            )
            else -> json.parseToJsonElement(response.bodyAsText()).jsonObject
        }
    }

    /** Runtime copy works for both UI- and YAML-managed automations. Home Assistant restricts this
     * websocket command to administrators. */
    suspend fun getAutomationStateConfig(entityId: String): JsonObject = withWebSocket {
        val response = requireCommandSuccess(
            sendCommand("automation/config", mapOf("entity_id" to JsonPrimitive(entityId))),
            "automation/config"
        )
        response["result"]?.jsonObject?.get("config")?.jsonObject
            ?: throw Exception("Home Assistant returned no automation config")
    }

    suspend fun saveAutomationConfig(id: String, config: JsonObject) = withAuthHandling {
        val response = client.post("$baseUrl/api/config/automation/config/$id") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            setBody(config)
        }
        if (!response.status.isSuccess()) {
            throw Exception("Automation save failed: HTTP ${response.status.value} ${response.bodyAsText().take(300)}")
        }
    }

    suspend fun deleteAutomationConfig(id: String) = withAuthHandling {
        val response = client.delete("$baseUrl/api/config/automation/config/$id") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        if (!response.status.isSuccess()) {
            throw Exception("Automation delete failed: HTTP ${response.status.value} ${response.bodyAsText().take(200)}")
        }
    }

    /** Uses Home Assistant's own validators so HKI7 never guesses whether a native config is valid. */
    suspend fun validateAutomationConfig(config: JsonObject): List<String> = withWebSocket {
        // Current Home Assistant uses the same plural section keys here as the automation editor.
        val request = automationValidationPayload(config)
        val currentResponse = sendCommand("validate_config", request)
        // Older HA releases used singular command fields. Only retry when the command schema itself
        // rejected the request; invalid automation blocks are returned as a successful result.
        val response = if (currentResponse["success"]?.jsonPrimitive?.booleanOrNull == true) {
            currentResponse
        } else {
            val legacyRequest = AutomationSection.entries.associate { section ->
                section.legacyKey to JsonArray(automationElements(config, section))
            }
            sendCommand("validate_config", legacyRequest)
        }
        requireCommandSuccess(response, "validate_config")
        val result = response["result"]?.jsonObject ?: return@withWebSocket listOf("Validation returned no result")
        AutomationSection.entries.mapNotNull { section ->
            val validation = (result[section.pluralKey] ?: result[section.legacyKey])?.jsonObject
                ?: return@mapNotNull "${section.title}: validation returned no result"
            if (validation["valid"]?.jsonPrimitive?.booleanOrNull == true) null
            else validation["error"]?.jsonPrimitive?.contentOrNull
                ?.let { "${section.title}: $it" }
                ?: "${section.title}: invalid configuration"
        }
    }

    /** Live action metadata used by the visual automation action picker. */
    open suspend fun getActionDefinitions(): List<HAActionDefinition> = withWebSocket {
        val response = requireCommandSuccess(sendCommand("get_services"), "get_services")
        val domains = response["result"]?.jsonObject ?: return@withWebSocket emptyList()
        domains.flatMap { (domain, servicesElement) ->
            val services = servicesElement as? JsonObject ?: return@flatMap emptyList()
            services.mapNotNull { (service, definitionElement) ->
                val definition = definitionElement as? JsonObject ?: return@mapNotNull null
                val key = "$domain.$service"
                HAActionDefinition(
                    key = key,
                    name = (definition["name"] as? JsonPrimitive)?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                        ?: service.replace('_', ' ').replaceFirstChar { it.uppercase() },
                    description = (definition["description"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                    target = definition["target"] as? JsonObject,
                    fields = parseActionFieldDefinitions(
                        (definition["fields"] as? JsonObject) ?: JsonObject(emptyMap())
                    )
                )
            }
        }.sortedWith(compareBy<HAActionDefinition> { it.key.substringBefore('.') }.thenBy { it.name })
    }

    /** Lightweight authenticated probe used when deciding whether a local URL is reachable again. */
    open suspend fun checkConnection() {
        withAuthHandling {
            val response = client.get("$baseUrl/api/") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
            if (!response.status.isSuccess()) {
                throw Exception("Connection check failed: HTTP ${response.status.value}")
            }
        }
    }

    /** Whether the socket that served this client is connected to a private/link-local address. */
    open fun isConnectedViaLocalAddress(): Boolean? = connectedAddress?.let(::isLocalNetworkAddress)

    /** Registry lists must fail loudly. Treating a command error as an empty list lets a degraded
     *  response be imported as a dashboard with no rooms — and the onboarding takeover would then
     *  freeze that empty result permanently. */
    private fun requireCommandSuccess(response: JsonObject, command: String): JsonObject {
        if (response["success"]?.jsonPrimitive?.booleanOrNull == false) {
            val message = response["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
            throw Exception("$command failed: ${message ?: "unknown error"}")
        }
        return response
    }

    // ── HKI 7 Cloud companion component (hki7/*) ────────────────────────────
    // These talk to the optional `hki7` custom component. When it isn't installed
    // the websocket command is unknown and HA replies success=false, which we map
    // to null/empty so callers can degrade gracefully rather than throw.

    /** Current HA user's identity, or null if the companion component isn't installed. */
    open suspend fun hki7WhoAmI(): Hki7Identity? = withWebSocket {
        val response = sendCommand("hki7/whoami")
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket null
        val result = response["result"]?.jsonObject ?: return@withWebSocket null
        Hki7Identity(
            userId = result["user_id"]?.jsonPrimitive?.contentOrNull ?: return@withWebSocket null,
            name = result["name"]?.jsonPrimitive?.contentOrNull ?: "",
            isAdmin = result["is_admin"]?.jsonPrimitive?.booleanOrNull ?: false,
            isOwner = result["is_owner"]?.jsonPrimitive?.booleanOrNull ?: false,
            componentVersion = result["version"]?.jsonPrimitive?.contentOrNull,
        )
    }

    /** Stores a UI backup blob on the HA instance. [payload] is a parsed `exportUiBackup()` object. */
    open suspend fun hki7PutBackup(payload: JsonObject, label: String? = null): Boolean = withWebSocket {
        val data = buildMap {
            put("payload", payload)
            if (!label.isNullOrBlank()) put("label", JsonPrimitive(label))
        }
        val response = sendCommand("hki7/backup/put", data)
        response["success"]?.jsonPrimitive?.booleanOrNull == true
    }

    /** Metadata for the current user's HA-local backups, newest first (empty if unavailable). */
    open suspend fun hki7ListBackups(): List<Hki7BackupMeta> = withWebSocket {
        val response = sendCommand("hki7/backup/list")
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket emptyList()
        val arr = response["result"]?.jsonObject?.get("backups")?.jsonArray ?: return@withWebSocket emptyList()
        arr.mapNotNull { element ->
            val o = element.jsonObject
            Hki7BackupMeta(
                id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                created = o["created"]?.jsonPrimitive?.contentOrNull ?: "",
                label = o["label"]?.jsonPrimitive?.contentOrNull ?: "",
                size = o["size"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }
    }

    /** The raw JSON payload of one HA-local backup (ready for `restoreUiBackup`), or null. */
    open suspend fun hki7GetBackup(backupId: String): String? = withWebSocket {
        val response = sendCommand("hki7/backup/get", mapOf("backup_id" to JsonPrimitive(backupId)))
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket null
        response["result"]?.jsonObject?.get("payload")?.jsonObject?.toString()
    }

    /** Home Assistant users (admin only), for the "share with" picker. Empty if not permitted. */
    open suspend fun hki7ListUsers(): List<Hki7User> = withWebSocket {
        val response = sendCommand("hki7/users/list")
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket emptyList()
        val arr = response["result"]?.jsonObject?.get("users")?.jsonArray ?: return@withWebSocket emptyList()
        arr.mapNotNull { element ->
            val o = element.jsonObject
            Hki7User(
                id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                name = o["name"]?.jsonPrimitive?.contentOrNull ?: "",
                isAdmin = o["is_admin"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        }
    }

    /** Publishes (or updates, when [dashboardId] is given) a shared dashboard. Admin only.
     *  [sharedWith] is a list of HA user ids, or `["*"]` for everyone. Returns metadata or null. */
    open suspend fun hki7PublishDashboard(
        name: String,
        payload: JsonObject,
        sharedWith: List<String>,
        dashboardId: String? = null,
    ): Hki7SharedDashboardMeta? = withWebSocket {
        val data = buildMap {
            put("name", JsonPrimitive(name))
            put("payload", payload)
            put("shared_with", JsonArray(sharedWith.map { JsonPrimitive(it) }))
            if (!dashboardId.isNullOrBlank()) put("dashboard_id", JsonPrimitive(dashboardId))
        }
        val response = sendCommand("hki7/dashboard/publish", data)
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket null
        response["result"]?.jsonObject?.let(::parseDashboardMeta)
    }

    /** Removes a shared dashboard. Admin only. Returns true if it was removed. */
    open suspend fun hki7UnpublishDashboard(dashboardId: String): Boolean = withWebSocket {
        val response = sendCommand("hki7/dashboard/unpublish", mapOf("dashboard_id" to JsonPrimitive(dashboardId)))
        response["success"]?.jsonPrimitive?.booleanOrNull == true &&
            response["result"]?.jsonObject?.get("removed")?.jsonPrimitive?.booleanOrNull == true
    }

    /** Dashboards visible to the current user (metadata only), newest first. Empty if unavailable. */
    open suspend fun hki7ListSharedDashboards(): List<Hki7SharedDashboardMeta> = withWebSocket {
        val response = sendCommand("hki7/dashboard/list")
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket emptyList()
        val arr = response["result"]?.jsonObject?.get("dashboards")?.jsonArray ?: return@withWebSocket emptyList()
        arr.mapNotNull { element -> parseDashboardMeta(element.jsonObject) }
    }

    /** The raw JSON of one shared dashboard (a serialised HKIDashboard), or null if not permitted. */
    open suspend fun hki7GetDashboard(dashboardId: String): String? = withWebSocket {
        val response = sendCommand("hki7/dashboard/get", mapOf("dashboard_id" to JsonPrimitive(dashboardId)))
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket null
        response["result"]?.jsonObject?.get("payload")?.jsonObject?.toString()
    }

    /** Records this device's HKI version with the component (any authenticated user, for itself
     *  only — the component files it under the connection's account, not under anything sent here).
     *  Text is truncated to the component's field limit so an unusually long device name is stored
     *  rather than rejected outright. Requires component 0.7.0; false against anything older. */
    open suspend fun hki7ReportDevice(
        deviceId: String,
        deviceName: String,
        appVersion: String,
        appVersionCode: Int,
        osVersion: String,
        model: String,
    ): Hki7DeviceReportResult? = withWebSocket {
        val data = mapOf<String, JsonElement>(
            "device_id" to JsonPrimitive(deviceId.take(HKI7_TEXT_LIMIT)),
            "device_name" to JsonPrimitive(deviceName.take(HKI7_TEXT_LIMIT)),
            "app_version" to JsonPrimitive(appVersion.take(HKI7_TEXT_LIMIT)),
            "app_version_code" to JsonPrimitive(appVersionCode),
            "os_version" to JsonPrimitive(osVersion.take(HKI7_TEXT_LIMIT)),
            "model" to JsonPrimitive(model.take(HKI7_TEXT_LIMIT)),
        )
        val response = sendCommand("hki7/device/report", data)
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket null
        // 0.7.0 stored the report but answered with the record alone; the update fields arrived in
        // 0.8.0, so their absence means "no requirement", not "requirement of zero".
        val result = response["result"]?.jsonObject ?: return@withWebSocket Hki7DeviceReportResult()
        val required = result["required"]?.jsonObject
        Hki7DeviceReportResult(
            requiredVersionCode = required?.get("min_version_code")?.jsonPrimitive?.intOrNull,
            requiredVersionName = required?.get("min_version_name")?.jsonPrimitive?.contentOrNull.orEmpty(),
            nudgeVersionCode = result["nudge_version_code"]?.jsonPrimitive?.intOrNull,
            nudgeVersionName = result["nudge_version_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    /** The household's minimum app version (any authenticated user). Null when the component is
     *  older than 0.8.0, so the caller leaves whatever it already cached alone. */
    open suspend fun hki7GetAppUpdatePolicy(): Hki7AppUpdatePolicy? = withWebSocket {
        val response = sendCommand("hki7/app_update/get")
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket null
        val result = response["result"]?.jsonObject ?: return@withWebSocket null
        Hki7AppUpdatePolicy(
            minVersionCode = result["min_version_code"]?.jsonPrimitive?.intOrNull,
            minVersionName = result["min_version_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            setAt = result["set_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    /** Sets or clears (null) the household's minimum app version. Admin only. False when the
     *  component refuses it — including a version no device has reported, which it rejects so an
     *  admin can't demand something nobody is able to install. */
    open suspend fun hki7SetAppUpdatePolicy(minVersionCode: Int?, minVersionName: String): Boolean = withWebSocket {
        val data = mapOf<String, JsonElement>(
            "min_version_code" to (minVersionCode?.let(::JsonPrimitive) ?: JsonNull),
            "min_version_name" to JsonPrimitive(minVersionName.take(HKI7_TEXT_LIMIT)),
        )
        sendCommand("hki7/app_update/set", data)["success"]?.jsonPrimitive?.booleanOrNull == true
    }

    /** Asks one device to update, or clears that request with a null [versionCode]. Admin only. */
    open suspend fun hki7NudgeDevice(
        userId: String,
        deviceId: String,
        versionCode: Int?,
        versionName: String,
    ): Boolean = withWebSocket {
        val data = mapOf<String, JsonElement>(
            "user_id" to JsonPrimitive(userId),
            "device_id" to JsonPrimitive(deviceId),
            "version_code" to (versionCode?.let(::JsonPrimitive) ?: JsonNull),
            "version_name" to JsonPrimitive(versionName.take(HKI7_TEXT_LIMIT)),
        )
        sendCommand("hki7/device/nudge", data)["success"]?.jsonPrimitive?.booleanOrNull == true
    }

    /** Every HKI install reported in this household (admin only). Null — as opposed to an empty
     *  list — when the command isn't available, so the caller can tell "component too old" apart
     *  from "nobody has reported yet" and say which. */
    open suspend fun hki7ListDevices(): List<Hki7FamilyDevice>? = withWebSocket {
        val response = sendCommand("hki7/device/list")
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket null
        val arr = response["result"]?.jsonObject?.get("devices")?.jsonArray ?: return@withWebSocket emptyList()
        arr.mapNotNull { element ->
            val o = element.jsonObject
            Hki7FamilyDevice(
                userId = o["user_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                userName = o["user_name"]?.jsonPrimitive?.contentOrNull ?: "",
                deviceId = o["device_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                deviceName = o["device_name"]?.jsonPrimitive?.contentOrNull ?: "",
                appVersion = o["app_version"]?.jsonPrimitive?.contentOrNull ?: "",
                appVersionCode = o["app_version_code"]?.jsonPrimitive?.intOrNull,
                osVersion = o["os_version"]?.jsonPrimitive?.contentOrNull,
                model = o["model"]?.jsonPrimitive?.contentOrNull,
                reported = o["reported"]?.jsonPrimitive?.contentOrNull ?: "",
                nudgeVersionCode = o["nudge_version_code"]?.jsonPrimitive?.intOrNull,
                nudgeVersionName = o["nudge_version_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }

    /** Forgets one reported install (admin only). A device still in use reports itself again on
     *  its next app launch, so this only clears out phones that are genuinely gone. */
    open suspend fun hki7ForgetDevice(userId: String, deviceId: String): Boolean = withWebSocket {
        val data = mapOf<String, JsonElement>(
            "user_id" to JsonPrimitive(userId),
            "device_id" to JsonPrimitive(deviceId),
        )
        val response = sendCommand("hki7/device/forget", data)
        response["success"]?.jsonPrimitive?.booleanOrNull == true &&
            response["result"]?.jsonObject?.get("removed")?.jsonPrimitive?.booleanOrNull == true
    }

    /** The current user's own parental-control policy (empty if none set or component absent). */
    open suspend fun hki7GetMyPolicy(): Hki7Policy = withWebSocket {
        val response = sendCommand("hki7/policy/get")
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket Hki7Policy()
        response["result"]?.jsonObject?.let(::parsePolicy) ?: Hki7Policy()
    }

    /** Each Adaptive Lighting profile's light membership (config-entry id -> light entity ids), read
     * via the hki7 component so non-admins get it too. Null when the command is unavailable (older or
     * absent component), so the caller can fall back to the admin-only options flow. */
    open suspend fun hki7AdaptiveLightingLights(): Map<String, List<String>>? = withWebSocket {
        val response = sendCommand("hki7/adaptive_lighting/list")
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket null
        val profiles = response["result"]?.jsonObject?.get("profiles")?.jsonObject ?: return@withWebSocket null
        profiles.mapValues { (_, value) ->
            (value as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        }
    }

    /** Sets a user's full policy (hidden views/rooms plus edit and visibility permissions). Admin
     * only.
     *
     * Older companion components accept only the fields they shipped with and reject unknown keys
     * with a schema error, so this walks back through the generations. Whatever the component does
     * understand is still stored, and the result says whether anything had to be dropped — a
     * component that is merely out of date must not block every other permission from saving. */
    open suspend fun hki7SetPolicy(userId: String, policy: Hki7Policy): Hki7PolicySaveResult = withWebSocket {
        val base = mapOf(
            "user_id" to JsonPrimitive(userId),
            "hidden_views" to JsonArray(policy.hiddenViews.map { JsonPrimitive(it) }),
            "hidden_rooms" to JsonArray(policy.hiddenRooms.map { JsonPrimitive(it) }),
        )
        val legacyPermissions = base + mapOf<String, JsonElement>(
            "allow_edit" to JsonPrimitive(policy.allowEdit),
            "aesthetics_only" to JsonPrimitive(policy.aestheticsOnly),
            "show_global_search" to JsonPrimitive(policy.showGlobalSearch),
            "show_flows" to JsonPrimitive(policy.showFlows),
        )
        val dashboardPermissions = legacyPermissions + mapOf<String, JsonElement>(
            "allow_dashboard_switch" to JsonPrimitive(policy.allowDashboardSwitch),
            "allow_dashboard_create" to JsonPrimitive(policy.allowDashboardCreate),
            "allow_reimport" to JsonPrimitive(policy.allowReimport),
        )
        val searchAccess = dashboardPermissions + mapOf<String, JsonElement>(
            "hidden_item_ids" to JsonArray(policy.hiddenItemIds.map { JsonPrimitive(it) }),
            "visible_search_domains" to JsonArray(policy.visibleSearchDomains.map { JsonPrimitive(it) }),
            "visible_search_entity_ids" to JsonArray(policy.visibleSearchEntityIds.map { JsonPrimitive(it) }),
            "hidden_search_domains" to JsonArray(policy.hiddenSearchDomains.map { JsonPrimitive(it) }),
            "hidden_search_entity_ids" to JsonArray(policy.hiddenSearchEntityIds.map { JsonPrimitive(it) }),
        )
        val roomFollow = searchAccess + mapOf<String, JsonElement>(
            "room_follow" to buildJsonObject {
                put("sensor_entity_id", policy.roomFollow.sensorEntityId?.let(::JsonPrimitive) ?: JsonNull)
                put("enabled", policy.roomFollow.enabled)
                put("open_on_launch", policy.roomFollow.openOnLaunch)
                put("continue_after_launch", policy.roomFollow.continueAfterLaunch)
                put("prompt_on_move", policy.roomFollow.promptOnMove)
                put("dwell_seconds", policy.roomFollow.dwellSeconds)
                put("state_rooms", buildJsonObject {
                    policy.roomFollow.stateRooms.forEach { (state, areaId) -> put(state, areaId) }
                })
            }
        )
        val full = roomFollow + mapOf<String, JsonElement>(
            "hidden_event_entity_ids" to JsonArray(policy.hiddenEventEntityIds.map { JsonPrimitive(it) }),
            "hidden_event_domains" to JsonArray(policy.hiddenEventDomains.map { JsonPrimitive(it) }),
        )
        suspend fun send(payload: Map<String, JsonElement>): Boolean =
            sendCommand("hki7/policy/set", payload)["success"]?.jsonPrimitive?.booleanOrNull == true

        if (send(full)) return@withWebSocket Hki7PolicySaveResult.SAVED
        // Component 0.8.x and older reject the event-visibility lists. Only report the drop when
        // this policy actually restricts somebody's timeline.
        val usesEventAccess = policy.hiddenEventEntityIds.isNotEmpty() ||
            policy.hiddenEventDomains.isNotEmpty()
        if (usesEventAccess && send(roomFollow)) {
            return@withWebSocket Hki7PolicySaveResult.SAVED_WITHOUT_EVENT_ACCESS
        }
        if (send(roomFollow)) return@withWebSocket Hki7PolicySaveResult.SAVED
        // Component 0.5.x and older reject room_follow. Only report the drop when the policy
        // actually carries room-following settings.
        if (policy.roomFollow != Hki7RoomFollow() && send(searchAccess)) {
            return@withWebSocket Hki7PolicySaveResult.SAVED_WITHOUT_ROOM_FOLLOW
        }
        if (send(searchAccess)) return@withWebSocket Hki7PolicySaveResult.SAVED
        // Everything below drops the item/search lists, so only report a partial save when the
        // policy actually carries some.
        val usesSearchAccess = policy.hiddenItemIds.isNotEmpty() ||
            policy.visibleSearchDomains.isNotEmpty() || policy.visibleSearchEntityIds.isNotEmpty() ||
            policy.hiddenSearchDomains.isNotEmpty() || policy.hiddenSearchEntityIds.isNotEmpty()
        val degraded = if (usesSearchAccess) {
            Hki7PolicySaveResult.SAVED_WITHOUT_SEARCH_ACCESS
        } else {
            Hki7PolicySaveResult.SAVED
        }
        if (send(dashboardPermissions)) return@withWebSocket degraded
        // Component 0.4/0.5 understands the original permission set but not the dashboard fields.
        // Preserve those permissions instead of falling all the way back to hidden lists.
        if (send(legacyPermissions)) return@withWebSocket degraded
        if (send(base)) return@withWebSocket degraded
        Hki7PolicySaveResult.FAILED
    }

    /** Every stored policy keyed by user id (admin only). Empty if not permitted. */
    open suspend fun hki7ListPolicies(): Map<String, Hki7Policy> = withWebSocket {
        val response = sendCommand("hki7/policy/list")
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket emptyMap()
        val obj = response["result"]?.jsonObject?.get("policies")?.jsonObject ?: return@withWebSocket emptyMap()
        obj.mapValues { (_, v) -> parsePolicy(v.jsonObject) }
    }

    private fun parsePolicy(o: JsonObject): Hki7Policy = Hki7Policy(
        hiddenViews = o["hidden_views"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
        hiddenRooms = o["hidden_rooms"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
        hiddenItemIds = o["hidden_item_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
        visibleSearchDomains = o["visible_search_domains"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
        visibleSearchEntityIds = o["visible_search_entity_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
        hiddenSearchDomains = o["hidden_search_domains"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
        hiddenSearchEntityIds = o["hidden_search_entity_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
        allowEdit = o["allow_edit"]?.jsonPrimitive?.booleanOrNull ?: true,
        aestheticsOnly = o["aesthetics_only"]?.jsonPrimitive?.booleanOrNull ?: false,
        showGlobalSearch = o["show_global_search"]?.jsonPrimitive?.booleanOrNull ?: true,
        showFlows = o["show_flows"]?.jsonPrimitive?.booleanOrNull ?: true,
        allowDashboardSwitch = o["allow_dashboard_switch"]?.jsonPrimitive?.booleanOrNull ?: true,
        allowDashboardCreate = o["allow_dashboard_create"]?.jsonPrimitive?.booleanOrNull ?: true,
        allowReimport = o["allow_reimport"]?.jsonPrimitive?.booleanOrNull ?: true,
        roomFollow = (o["room_follow"] as? JsonObject)?.let { follow ->
            Hki7RoomFollow(
                sensorEntityId = follow["sensor_entity_id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                enabled = follow["enabled"]?.jsonPrimitive?.booleanOrNull ?: false,
                openOnLaunch = follow["open_on_launch"]?.jsonPrimitive?.booleanOrNull ?: true,
                continueAfterLaunch = follow["continue_after_launch"]?.jsonPrimitive?.booleanOrNull ?: true,
                promptOnMove = follow["prompt_on_move"]?.jsonPrimitive?.booleanOrNull ?: true,
                dwellSeconds = follow["dwell_seconds"]?.jsonPrimitive?.intOrNull
                    ?: Hki7RoomFollow.DEFAULT_DWELL_SECONDS,
                stateRooms = (follow["state_rooms"] as? JsonObject)
                    ?.mapNotNull { (state, area) -> area.jsonPrimitive.contentOrNull?.let { state to it } }
                    ?.toMap()
                    .orEmpty()
            )
        } ?: Hki7RoomFollow(),
        hiddenEventEntityIds = o["hidden_event_entity_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
        hiddenEventDomains = o["hidden_event_domains"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
    )

    /** The household's room-presence sensor ids, for the people-per-room counter. Readable by any
     *  user. Null when the command is unavailable (older or absent component), so the caller can
     *  tell "no sensors configured" apart from "this component can't answer". */
    open suspend fun hki7RoomFollowRoster(): List<String>? = withWebSocket {
        val response = sendCommand("hki7/room_follow/roster")
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket null
        response["result"]?.jsonObject?.get("sensors")?.jsonArray
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?: emptyList()
    }

    /** The household's event-timeline roster as it applies to *this* user.
     *
     * [Hki7EventsRoster.visible] is what the component decided the caller may see — it has already
     * subtracted this person's hidden entities and domains, so the app never has to be trusted to
     * apply the restriction itself, and a restricted account is never handed the ids it is being
     * kept away from. [Hki7EventsRoster.all] is the unfiltered roster and arrives for admins only,
     * because the roster editor is the one screen that has to show every entry.
     *
     * Null when the command is unavailable (older or absent component), so the caller can tell
     * "no roster configured" apart from "this component can't answer". Requires 0.9.0. */
    open suspend fun hki7EventsRoster(): Hki7EventsRoster? = withWebSocket {
        val response = sendCommand("hki7/events/roster")
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket null
        val result = response["result"]?.jsonObject ?: return@withWebSocket null
        fun ids(key: String) = result[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
        Hki7EventsRoster(
            visible = ids("entity_ids") ?: emptyList(),
            // A 0.9.0 component answers without domains at all, which is an empty list rather
            // than a missing capability — it simply had no way to store any.
            visibleDomains = ids("domains").orEmpty(),
            all = ids("all_entity_ids"),
            allDomains = ids("all_domains"),
        )
    }

    /** Replaces the household's event roster (admin only). Returns what was actually stored, which
     * may be shorter than what was sent — the component caps entities and domains separately.
     * Null when the command is unavailable or the caller is not an admin. */
    open suspend fun hki7SetEventsRoster(
        entityIds: List<String>,
        domains: List<String> = emptyList(),
    ): Hki7EventsRoster? = withWebSocket {
        val payload = mapOf<String, JsonElement>(
            "entity_ids" to JsonArray(entityIds.map { JsonPrimitive(it) }),
            "domains" to JsonArray(domains.map { JsonPrimitive(it) }),
        )
        val response = sendCommand("hki7/events/roster/set", payload)
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket null
        val result = response["result"]?.jsonObject
        fun ids(key: String) = result?.get(key)?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
        val stored = ids("entity_ids").orEmpty()
        val storedDomains = ids("domains").orEmpty()
        // The caller is an admin by definition here, so the full roster is the visible one.
        Hki7EventsRoster(
            visible = stored,
            visibleDomains = storedDomains,
            all = stored,
            allDomains = storedDomains,
        )
    }

    private fun parseDashboardMeta(o: JsonObject): Hki7SharedDashboardMeta? {
        val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return null
        return Hki7SharedDashboardMeta(
            id = id,
            ownerId = o["owner_id"]?.jsonPrimitive?.contentOrNull ?: "",
            name = o["name"]?.jsonPrimitive?.contentOrNull ?: "Shared dashboard",
            updated = o["updated"]?.jsonPrimitive?.contentOrNull ?: "",
            sharedWith = o["shared_with"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
        )
    }

    open suspend fun getAreas(): List<HAArea> {
        return withWebSocket {
            val response = requireCommandSuccess(sendCommand("config/area_registry/list"), "config/area_registry/list")
            val result = response["result"]?.jsonArray ?: return@withWebSocket emptyList()
            json.decodeFromJsonElement(ListSerializer(HAArea.serializer()), result)
        }
    }

    open suspend fun getFloors(): List<HAFloor> {
        return withWebSocket {
            val response = requireCommandSuccess(sendCommand("config/floor_registry/list"), "config/floor_registry/list")
            val result = response["result"]?.jsonArray ?: return@withWebSocket emptyList()
            json.decodeFromJsonElement(ListSerializer(HAFloor.serializer()), result)
        }
    }

    open suspend fun getEntityRegistry(): List<HAEntityRegistryEntry> {
        return withWebSocket {
            val response = requireCommandSuccess(sendCommand("config/entity_registry/list"), "config/entity_registry/list")
            val result = response["result"]?.jsonArray ?: return@withWebSocket emptyList()
            json.decodeFromJsonElement(ListSerializer(HAEntityRegistryEntry.serializer()), result)
        }
    }

    /** Config entries are separate from Energy preferences. Home Assistant uses this endpoint to
     * expose the Electricity Maps (`co2signal`) entry in Energy Settings. */
    open suspend fun getConfigEntries(domain: String? = null): List<HAConfigEntry> {
        return withWebSocket {
            val response = sendCommand(
                "config_entries/get",
                buildMap {
                    domain?.takeIf { it.isNotBlank() }?.let { put("domain", JsonPrimitive(it)) }
                }
            )
            if (response["success"]?.jsonPrimitive?.booleanOrNull != true) {
                return@withWebSocket emptyList()
            }
            val result = response["result"]?.jsonArray ?: return@withWebSocket emptyList()
            json.decodeFromJsonElement(ListSerializer(HAConfigEntry.serializer()), result)
        }
    }

    /** Opens an integration's options flow just long enough to read its current form values, then
     * aborts the transient flow. Home Assistant intentionally omits entry data/options from
     * `config_entries/get`; the options form is its supported representation of editable values. */
    suspend fun getConfigEntryOptionsForm(entryId: String): JsonObject? = withAuthHandling {
        var flowId: String? = null
        try {
            val response = client.post("$baseUrl/api/config/config_entries/options/flow") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                setBody(buildJsonObject { put("handler", entryId) })
            }
            if (!response.status.isSuccess()) return@withAuthHandling null
            val result = json.parseToJsonElement(response.bodyAsText()).jsonObject
            flowId = result["flow_id"]?.jsonPrimitive?.contentOrNull
            result.takeIf {
                it["type"]?.jsonPrimitive?.contentOrNull == "form" && it["data_schema"] is JsonArray
            }
        } finally {
            flowId?.let { id ->
                val _ = runCatching {
                    client.delete("$baseUrl/api/config/config_entries/options/flow/$id") {
                        header(HttpHeaders.Authorization, "Bearer $accessToken")
                    }
                }
            }
        }
    }

    /** Enables an entity the integration created disabled (UniFi's Wi-Fi QR code, say). HA reloads
     *  the integration about 30 s later, after which the entity has a state. Admin only. */
    open suspend fun enableEntity(entityId: String) {
        withWebSocket {
            requireCommandSuccess(
                sendCommand("config/entity_registry/update", mapOf("entity_id" to JsonPrimitive(entityId), "disabled_by" to JsonNull)),
                "config/entity_registry/update"
            )
        }
    }

    /** Disables an entity again, as the user would in HA's entity settings. Admin only. */
    open suspend fun disableEntity(entityId: String) {
        withWebSocket {
            requireCommandSuccess(
                sendCommand("config/entity_registry/update", mapOf("entity_id" to JsonPrimitive(entityId), "disabled_by" to JsonPrimitive("user"))),
                "config/entity_registry/update"
            )
        }
    }

    /**
     * An image entity's current picture (`/api/image_proxy/<entity_id>`), fetched with the session's
     * token instead of the short-lived token in its `entity_picture`. Null while HA has no image yet.
     */
    open suspend fun getImageEntityBytes(entityId: String): ByteArray? = withAuthHandling {
        val response = client.get("$baseUrl/api/image_proxy/$entityId") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        if (!response.status.isSuccess()) return@withAuthHandling null
        response.body<ByteArray>()
    }

    open suspend fun getDeviceRegistry(): List<HADeviceRegistryEntry> {
        return withWebSocket {
            val response = requireCommandSuccess(sendCommand("config/device_registry/list"), "config/device_registry/list")
            val result = response["result"]?.jsonArray ?: return@withWebSocket emptyList()
            json.decodeFromJsonElement(ListSerializer(HADeviceRegistryEntry.serializer()), result)
        }
    }

    /** Read-only copy of the entities configured in Home Assistant's Energy dashboard. */
    open suspend fun getEnergyPreferences(): JsonObject? {
        return withWebSocket {
            val response = sendCommand("energy/get_prefs")
            if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket null
            response["result"]?.jsonObject
        }
    }

    /** Hourly solar forecasts from providers configured in Home Assistant's Energy dashboard. */
    open suspend fun getEnergySolarForecasts(): JsonObject? {
        return withWebSocket {
            val response = sendCommand("energy/solar_forecast")
            if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket null
            response["result"]?.jsonObject
        }
    }

    /** Browses a media player's library (root when contentId is null). */
    open suspend fun browseMedia(entityId: String, contentId: String? = null, contentType: String? = null): HAMediaBrowseItem? {
        return withWebSocket {
            val data = buildMap<String, JsonElement> {
                put("entity_id", JsonPrimitive(entityId))
                if (contentId != null) put("media_content_id", JsonPrimitive(contentId))
                if (contentType != null) put("media_content_type", JsonPrimitive(contentType))
            }
            val response = sendCommand("media_player/browse_media", data)
            response["result"]?.let(::decodeMediaBrowseItem)
        }
    }

    /** Browses a media source (`media-source://unifiprotect/...`), independent of any player. */
    open suspend fun browseMediaSource(contentId: String): HAMediaBrowseItem? {
        return withWebSocket {
            val response = sendCommand("media_source/browse_media", mapOf("media_content_id" to JsonPrimitive(contentId)))
            if (response["success"]?.jsonPrimitive?.booleanOrNull == false) return@withWebSocket null
            response["result"]?.let(::decodeMediaBrowseItem)
        }
    }

    /** Resolves a playable media-source item to a (signed, relative) URL and its MIME type. */
    open suspend fun resolveMediaSource(contentId: String): Pair<String, String?>? {
        return withWebSocket {
            val response = sendCommand("media_source/resolve_media", mapOf("media_content_id" to JsonPrimitive(contentId)))
            val result = response["result"] as? JsonObject ?: return@withWebSocket null
            val url = result["url"]?.jsonPrimitive?.contentOrNull ?: return@withWebSocket null
            url to result["mime_type"]?.jsonPrimitive?.contentOrNull
        }
    }

    private fun decodeMediaBrowseItem(element: JsonElement): HAMediaBrowseItem? {
        val item = element as? JsonObject ?: return null
        val metadata = item["metadata"] as? JsonObject

        fun stringValue(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
            item[key]?.jsonPrimitive?.contentOrNull ?: metadata?.get(key)?.jsonPrimitive?.contentOrNull
        }
        fun artistValue(value: JsonElement?): String? = when (value) {
            is JsonPrimitive -> value.contentOrNull
            is JsonObject -> listOf("name", "title", "artist").firstNotNullOfOrNull { key ->
                value[key]?.jsonPrimitive?.contentOrNull
            }
            is JsonArray -> value.mapNotNull(::artistValue).distinct().joinToString(", ").ifBlank { null }
            else -> null
        }
        fun durationValue(value: JsonElement?): Double? {
            val primitive = value as? JsonPrimitive ?: return null
            primitive.doubleOrNull?.let { return it }
            val parts = primitive.contentOrNull?.split(':')?.mapNotNull(String::toDoubleOrNull).orEmpty()
            return when (parts.size) {
                2 -> parts[0] * 60 + parts[1]
                3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                else -> null
            }
        }

        val mediaClass = stringValue("media_class")
        val artist = sequenceOf(
            item["artist"], item["artists"], item["media_artist"], item["creator"],
            metadata?.get("artist"), metadata?.get("artists"), metadata?.get("media_artist"), metadata?.get("creator")
        ).mapNotNull(::artistValue)
            .firstOrNull { value -> !value.equals(mediaClass, ignoreCase = true) && !value.equals("track", ignoreCase = true) }
        val duration = sequenceOf(
            item["duration"], item["media_duration"], item["duration_seconds"],
            metadata?.get("duration"), metadata?.get("media_duration"), metadata?.get("duration_seconds")
        ).firstNotNullOfOrNull(::durationValue)
            ?: durationValue(item["duration_ms"] ?: metadata?.get("duration_ms"))?.div(1000.0)

        return HAMediaBrowseItem(
            title = stringValue("title", "name"),
            media_content_id = stringValue("media_content_id", "content_id"),
            media_content_type = stringValue("media_content_type", "content_type"),
            media_class = mediaClass,
            can_play = item["can_play"]?.jsonPrimitive?.booleanOrNull ?: false,
            can_expand = item["can_expand"]?.jsonPrimitive?.booleanOrNull ?: false,
            thumbnail = stringValue("thumbnail", "image", "image_url"),
            artist = artist,
            duration = duration,
            children = (item["children"] as? JsonArray).orEmpty().mapNotNull(::decodeMediaBrowseItem)
        )
    }

    open suspend fun getWeatherForecast(entityId: String, type: String = "daily"): List<HAWeatherForecast> {
        return withWebSocket {
            val response = sendCommand(
                "call_service",
                mapOf(
                    "domain" to JsonPrimitive("weather"),
                    "service" to JsonPrimitive("get_forecasts"),
                    "service_data" to buildJsonObject {
                        put("type", type)
                    },
                    "target" to buildJsonObject {
                        put("entity_id", entityId)
                    },
                    "return_response" to JsonPrimitive(true)
                )
            )
            val responseObject = response["result"]?.jsonObject?.get("response")?.jsonObject
                ?: response["result"]?.jsonObject
                ?: return@withWebSocket emptyList()
            val forecast = responseObject[entityId]?.jsonObject?.get("forecast")?.jsonArray
                ?: responseObject.values.firstNotNullOfOrNull { element ->
                    runCatching { element.jsonObject["forecast"]?.jsonArray }.getOrNull()
                }
                ?: return@withWebSocket emptyList()
            forecast.map { it.asHAWeatherForecast() }
        }
    }

    /**
     * Calls a service that answers with data (`return_response`), such as `sonarr.get_upcoming`
     * or `qbittorrent.get_torrents`, and returns the response object; null when it has none.
     */
    open suspend fun callServiceForResponse(
        domain: String,
        service: String,
        serviceData: JsonObject = JsonObject(emptyMap()),
        target: JsonObject? = null
    ): JsonObject? {
        return withWebSocket {
            val response = sendCommand(
                "call_service",
                buildMap {
                    put("domain", JsonPrimitive(domain))
                    put("service", JsonPrimitive(service))
                    put("service_data", serviceData)
                    if (target != null) put("target", target)
                    put("return_response", JsonPrimitive(true))
                }
            )
            if ((response["success"] as? JsonPrimitive)?.booleanOrNull == false) {
                val error = response["error"] as? JsonObject
                throw Exception(
                    (error?.get("message") as? JsonPrimitive)?.contentOrNull ?: "$domain.$service failed"
                )
            }
            val result = response["result"] as? JsonObject ?: return@withWebSocket null
            (result["response"] as? JsonObject) ?: result
        }
    }

    open suspend fun getCalendarEvents(
        entityIds: List<String>,
        startMillis: Long,
        endMillis: Long
    ): Map<String, List<HACalendarEvent>> {
        val start = Instant.ofEpochMilli(startMillis).atOffset(ZoneOffset.UTC)
        val end = Instant.ofEpochMilli(endMillis).atOffset(ZoneOffset.UTC)
        return entityIds.distinct().associateWith { entityId ->
            val responseText: String = withAuthHandling {
                client.get("$baseUrl/api/calendars/$entityId") {
                    header(HttpHeaders.Authorization, "Bearer $accessToken")
                    parameter("start", start.toString())
                    parameter("end", end.toString())
                }.body()
            }
            json.decodeFromString(ListSerializer(HACalendarEvent.serializer()), responseText)
                .map { it.copy(entityId = entityId) }
        }
    }

    open suspend fun getEntityHistory(entityId: String, hours: Long = 24, significantChangesOnly: Boolean = true): List<HAHistoryEntry> {
        val end = OffsetDateTime.now(ZoneOffset.UTC)
        val start = end.minusHours(hours.coerceAtLeast(1))
        val responseText: String = withAuthHandling {
            client.get("$baseUrl/api/history/period/${start}") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                parameter("filter_entity_id", entityId)
                parameter("end_time", end.toString())
                // Weather (and other attribute-graphed) entities rarely change their own `state`, so a
                // significant-changes filter starves attribute history; callers graphing an attribute
                // instead of the state ask for the full, unfiltered history.
                if (significantChangesOnly) parameter("significant_changes_only", "1")
            }.body()
        }

        val nestedList = json.decodeFromString<List<List<HAHistoryEntry>>>(responseText)
        val history = nestedList.flatten().reversed()
        val logbook = runCatching { getEntityLogbook(entityId, start, end) }.getOrDefault(emptyList())
        val userNamesById = getUserNamesById()
        // Parse each logbook entry's timestamp once instead of once per history entry. A quiet
        // entity never noticed, but a busy motion sensor can log thousands of changes a day, and
        // re-filtering + re-parsing the whole logbook for every one of them (an O(history x logbook)
        // datetime-string parse) pegged the CPU for long enough to ANR the app outright.
        val parsedLogbook = logbook
            .filter { it.entity_id == null || it.entity_id == entityId }
            .mapNotNull { entry -> parseHaInstant(entry.time)?.let { it to entry } }
        return history.map { entry: HAHistoryEntry -> entry.withActor(entityId, parsedLogbook, userNamesById) }
    }

    private suspend fun getEntityLogbook(
        entityId: String,
        start: OffsetDateTime,
        end: OffsetDateTime
    ): List<HALogbookEntry> {
        val responseText: String = withAuthHandling {
            client.get("$baseUrl/api/logbook/${start}") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                parameter("entity", entityId)
                parameter("end_time", end.toString())
            }.body()
        }
        return json.decodeFromString(ListSerializer(HALogbookEntry.serializer()), responseText)
    }

    /** What the app reads from Home Assistant's `get_config`: its country and version. */
    open suspend fun getConfigSummary(): HAConfigSummary? = withWebSocket {
        val result = sendCommand("get_config")["result"]?.jsonObject ?: return@withWebSocket null
        HAConfigSummary(
            country = result["country"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            version = result["version"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
        )
    }

    open suspend fun getCurrentUserName(): String? {
        return getCurrentUser()?.displayName
    }

    open suspend fun getCurrentUser(): HAUser? {
        return withWebSocket {
            val response = sendCommand("auth/current_user")
            val result = response["result"]?.jsonObject ?: return@withWebSocket null
            val id = result["id"]?.jsonPrimitive?.contentOrNull ?: return@withWebSocket null
            HAUser(
                id = id,
                name = result["name"]?.jsonPrimitive?.contentOrNull,
                username = result["username"]?.jsonPrimitive?.contentOrNull,
                is_admin = result["is_admin"]?.jsonPrimitive?.booleanOrNull
            )
        }
    }

    open suspend fun getUsers(): List<HAUser> {
        return withWebSocket {
            val response = sendCommand("config/auth/list")
            if (response["success"]?.jsonPrimitive?.booleanOrNull == false) {
                return@withWebSocket emptyList()
            }
            val result = response["result"]?.jsonArray ?: return@withWebSocket emptyList()
            json.decodeFromJsonElement(ListSerializer(HAUser.serializer()), result)
        }
    }

    private suspend fun <T> withWebSocket(block: suspend () -> T): T {
        ensureConnected()
        return block()
    }

    /** Establishes (or reuses) the single live websocket. Serialized so concurrent callers —
     *  realtime sync, the push channel, parallel registry fetches — share one connection instead
     *  of racing to create sockets that stomp on and leak each other. */
    private suspend fun ensureConnected(): WsConnection {
        connection?.takeIf { it.session.isActive }?.let { return it }
        connectMutex.withLock {
            connection?.takeIf { it.session.isActive }?.let { return it }
            dropConnection()

            val activeSession = withTimeout(10.seconds) {
                client.webSocketSession(webSocketUrl())
            }
            try {
                val authMsg = withTimeout(10.seconds) {
                    activeSession.incoming.receive()
                } as? Frame.Text
                    ?: throw Exception("WS connection failed")
                val authType = json.parseToJsonElement(authMsg.readText())
                    .jsonObject["type"]?.jsonPrimitive?.content

                if (authType == "auth_required") {
                    activeSession.send(buildJsonObject {
                        put("type", "auth")
                        put("access_token", accessToken)
                    }.toString())

                    val authResult = withTimeout(10.seconds) {
                        activeSession.incoming.receive()
                    } as? Frame.Text
                        ?: throw Exception("Auth failed")
                    val resultType = json.parseToJsonElement(authResult.readText())
                        .jsonObject["type"]?.jsonPrimitive?.content
                    if (resultType == "auth_invalid") throw Exception("AUTH_EXPIRED")
                    if (resultType != "auth_ok") throw Exception("Auth rejected: $resultType")
                }
            } catch (e: Exception) {
                val _ = runCatching { activeSession.close() }
                throw e
            }

            val conn = WsConnection(activeSession)
            connection = conn
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    for (frame in activeSession.incoming) {
                        if (frame is Frame.Text) {
                            val response = json.parseToJsonElement(frame.readText()).jsonObject
                            val id = response["id"]?.jsonPrimitive?.intOrNull
                            if (id != null) {
                                conn.channels[id]?.send(response)
                            }
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    if (connection === conn) connection = null
                    // Unblock this connection's request/subscription waiters so they can error out and reconnect.
                    conn.channels.values.forEach { val _ = runCatching { it.close() } }
                    conn.channels.clear()
                }
            }
            return conn
        }
    }

    /** Drops the current connection (if any): unblocks its waiters and closes the socket. */
    private fun dropConnection() {
        val current = connection ?: return
        connection = null
        current.channels.values.forEach { val _ = runCatching { it.close() } }
        current.channels.clear()
        CoroutineScope(Dispatchers.IO).launch { val _ = runCatching { current.session.close() } }
    }

    private fun webSocketUrl(): String {
        return when {
            baseUrl.startsWith("https://") -> baseUrl.replaceFirst("https://", "wss://")
            baseUrl.startsWith("http://") -> baseUrl.replaceFirst("http://", "ws://")
            else -> baseUrl
        } + "/api/websocket"
    }

    private suspend fun sendCommand(type: String, data: Map<String, JsonElement> = emptyMap()): JsonObject {
        var lastError: Exception? = null
        repeat(2) { attempt ->
            try {
                return sendCommandOnce(type, data)
            } catch (e: Exception) {
                lastError = e
                if (e.message == "AUTH_EXPIRED" || attempt == 1) throw e
                delay(150.milliseconds)
            }
        }
        throw lastError ?: Exception("WebSocket command failed")
    }

    private suspend fun sendCommandOnce(
        type: String,
        data: Map<String, JsonElement> = emptyMap()
    ): JsonObject {
        val conn = ensureConnected()
        val id = messageId.getAndIncrement()
        val command = buildJsonObject {
            put("id", id)
            put("type", type)
            data.forEach { (key, value) -> put(key, value) }
        }

        val channel = Channel<JsonObject>(1)
        conn.channels[id] = channel

        try {
            conn.session.send(command.toString())
            return withTimeout(5.seconds) {
                channel.receive()
            }
        } catch (e: Exception) {
            // A send failure or response timeout means this socket is suspect; drop it (if it is
            // still the current one) so the retry reconnects instead of reusing it.
            if (connection === conn) dropConnection()
            throw e
        } finally {
            conn.channels.remove(id)
        }
    }

    /** Streams live `state_changed` events from a single websocket subscription. The flow completes
     *  (rather than erroring) when the socket drops, so the caller can simply re-collect to reconnect. */
    open fun subscribeStateChanges(): Flow<HAStateChange> = flow {
        val conn = ensureConnected()
        val id = messageId.getAndIncrement()
        val channel = Channel<JsonObject>(Channel.UNLIMITED)
        conn.channels[id] = channel
        try {
            conn.session.send(buildJsonObject {
                put("id", id)
                put("type", "subscribe_events")
                put("event_type", "state_changed")
            }.toString())

            for (message in channel) {
                if (message["type"]?.jsonPrimitive?.contentOrNull != "event") continue
                val data = message["event"]?.jsonObject?.get("data")?.jsonObject ?: continue
                val entityId = data["entity_id"]?.jsonPrimitive?.contentOrNull ?: continue
                val newState = data["new_state"]
                    ?.takeUnless { it is JsonNull }
                    ?.let { runCatching { json.decodeFromJsonElement(HAEntity.serializer(), it) }.getOrNull() }
                val oldState = data["old_state"]
                    ?.takeUnless { it is JsonNull }
                    ?.let { runCatching { json.decodeFromJsonElement(HAEntity.serializer(), it) }.getOrNull() }
                emit(HAStateChange(entityId, newState, oldState))
            }
        } finally {
            conn.channels.remove(id)
            val _ = runCatching {
                conn.session.send(buildJsonObject {
                    put("id", messageId.getAndIncrement())
                    put("type", "unsubscribe_events")
                    put("subscription", id)
                }.toString())
            }
        }
    }

    /**
     * Streams logbook events for [entityIds] — everything since [sinceMillis] first, then live
     * events as they happen, over a single `logbook/event_stream` subscription.
     *
     * The backfill is why this is used rather than the app's own `state_changed` stream: the
     * recorder saw what happened while HKI was closed, and a timeline whose history starts when
     * you opened the app is missing exactly the events worth showing. Entities excluded from the
     * recorder never appear, and neither does anything at all when the recorder is disabled.
     *
     * Like [subscribeStateChanges], the flow completes rather than errors when the socket drops,
     * so a caller re-collects to reconnect. Emits nothing for an empty [entityIds]: Home Assistant
     * reads a missing filter as "every entity in the house", which is emphatically not the
     * intent when the roster happens to be empty.
     */
    open fun subscribeLogbook(entityIds: List<String>, sinceMillis: Long): Flow<HALogbookEvent> = flow {
        if (entityIds.isEmpty()) return@flow
        val conn = ensureConnected()
        val id = messageId.getAndIncrement()
        val channel = Channel<JsonObject>(Channel.UNLIMITED)
        conn.channels[id] = channel
        try {
            conn.session.send(buildJsonObject {
                put("id", id)
                put("type", "logbook/event_stream")
                put("start_time", Instant.ofEpochMilli(sinceMillis).toString())
                put("entity_ids", JsonArray(entityIds.map { JsonPrimitive(it) }))
            }.toString())

            for (message in channel) {
                if (message["type"]?.jsonPrimitive?.contentOrNull != "event") continue
                // Historic and live events arrive in the same shape; the stream sends them in
                // batches, so one message carries an array rather than a single event.
                val events = message["event"]?.jsonObject?.get("events")?.jsonArray ?: continue
                for (element in events) {
                    val event = runCatching {
                        json.decodeFromJsonElement(HALogbookEvent.serializer(), element)
                    }.getOrNull() ?: continue
                    emit(event)
                }
            }
        } finally {
            conn.channels.remove(id)
            val _ = runCatching {
                conn.session.send(buildJsonObject {
                    put("id", messageId.getAndIncrement())
                    put("type", "unsubscribe_events")
                    put("subscription", id)
                }.toString())
            }
        }
    }

    /**
     * Streams Home Assistant's persistent notifications (`persistent_notification/subscribe`): a
     * `current` event with the full set first, then `added`, `updated` and `removed`. Completes
     * when the socket drops, like [subscribeStateChanges], so the caller re-collects to reconnect.
     */
    open fun subscribePersistentNotifications(): Flow<HaPersistentNotificationEvent> = flow {
        val conn = ensureConnected()
        val id = messageId.getAndIncrement()
        val channel = Channel<JsonObject>(Channel.UNLIMITED)
        conn.channels[id] = channel
        try {
            conn.session.send(buildJsonObject {
                put("id", id)
                put("type", "persistent_notification/subscribe")
            }.toString())
            for (message in channel) {
                when (message["type"]?.jsonPrimitive?.contentOrNull) {
                    "result" -> if (message["success"]?.jsonPrimitive?.booleanOrNull == false) {
                        throw Exception(message["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull ?: "persistent_notification/subscribe failed")
                    }
                    "event" -> message["event"]?.jsonObject?.let(::parsePersistentNotificationEvent)?.let { emit(it) }
                }
            }
        } finally {
            conn.channels.remove(id)
            val _ = runCatching {
                conn.session.send(buildJsonObject {
                    put("id", messageId.getAndIncrement())
                    put("type", "unsubscribe_events")
                    put("subscription", id)
                }.toString())
            }
        }
    }

    /** Dismisses a persistent notification in Home Assistant, for every user and device. */
    open suspend fun dismissPersistentNotification(notificationId: String) {
        callServiceRaw("persistent_notification", "dismiss", buildJsonObject { put("notification_id", notificationId) })
    }

    /** Home Assistant's grouped core log (`system_log/list`). Administrators only. */
    open suspend fun getSystemLog(): List<HaSystemLogEntry> = withWebSocket {
        val response = requireCommandSuccess(sendCommand("system_log/list"), "system_log/list")
        parseSystemLog(response["result"]?.jsonArray ?: JsonArray(emptyList()))
    }

    /** The raw `home-assistant.log` text (`/api/error_log`). Administrators only; null when this
     *  installation doesn't serve it (logging to a file disabled). */
    open suspend fun getRawErrorLog(): String? = withAuthHandling {
        val response = client.get("$baseUrl/api/error_log") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        when {
            response.status == HttpStatusCode.NotFound -> null
            !response.status.isSuccess() -> throw Exception("HTTP ${response.status.value} ${response.bodyAsText().take(200)}")
            else -> response.bodyAsText()
        }
    }

    /** Emits the shared dashboard id whenever HKI 7 Cloud publishes or unpublishes a dashboard.
     * Access control remains enforced by the subsequent list/get calls; this event is only an
     * invalidation signal. Older components simply never emit it, while startup/foreground sync
     * remains the compatibility fallback. */
    open fun subscribeHki7DashboardUpdates(): Flow<String?> = flow {
        val conn = ensureConnected()
        val id = messageId.getAndIncrement()
        val channel = Channel<JsonObject>(Channel.UNLIMITED)
        conn.channels[id] = channel
        try {
            conn.session.send(buildJsonObject {
                put("id", id)
                put("type", "subscribe_events")
                put("event_type", "hki7_dashboard_updated")
            }.toString())

            for (message in channel) {
                if (message["type"]?.jsonPrimitive?.contentOrNull != "event") continue
                val data = message["event"]?.jsonObject?.get("data")?.jsonObject
                emit(data?.get("dashboard_id")?.jsonPrimitive?.contentOrNull)
            }
        } finally {
            conn.channels.remove(id)
            val _ = runCatching {
                conn.session.send(buildJsonObject {
                    put("id", messageId.getAndIncrement())
                    put("type", "unsubscribe_events")
                    put("subscription", id)
                }.toString())
            }
        }
    }

    /** Long-term statistics (recorder): pre-aggregated per-hour/per-day mean and change values —
     *  the same source HA's own energy dashboard uses. Tiny payloads compared to raw history,
     *  which for a per-second P1 meter can run into millions of rows over a month. */
    open suspend fun getStatistics(
        statisticIds: List<String>,
        startMillis: Long,
        period: String,   // "hour" | "day" | "month"
        endMillis: Long? = null
    ): Map<String, List<HAStatPoint>> {
        return withWebSocket {
            val args = buildMap {
                put("start_time", JsonPrimitive(Instant.ofEpochMilli(startMillis).toString()))
                endMillis?.let { put("end_time", JsonPrimitive(Instant.ofEpochMilli(it).toString())) }
                put("period", JsonPrimitive(period))
                put("statistic_ids", JsonArray(statisticIds.map { JsonPrimitive(it) }))
                put("types", JsonArray(listOf("mean", "change").map { JsonPrimitive(it) }))
            }
            val response = sendCommand("recorder/statistics_during_period", args)
            val result = response["result"] as? JsonObject ?: return@withWebSocket emptyMap()
            result.mapValues { (_, points) ->
                (points as? JsonArray)?.mapNotNull { el ->
                    val obj = el as? JsonObject ?: return@mapNotNull null
                    // "start" is epoch millis on current HA; older cores sent ISO strings.
                    val start = obj["start"]?.jsonPrimitive?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
                        ?: obj["start"]?.jsonPrimitive?.contentOrNull?.let { parseHaInstant(it)?.toEpochMilli() }
                        ?: return@mapNotNull null
                    HAStatPoint(
                        startMs = start,
                        mean = obj["mean"]?.jsonPrimitive?.doubleOrNull?.toFloat(),
                        change = obj["change"]?.jsonPrimitive?.doubleOrNull?.toFloat()
                    )
                } ?: emptyList()
            }
        }
    }

    /**
     * Holds HA's mobile_app websocket push channel, the official app's "local push" transport:
     * anything sent to `notify.mobile_app_<device>` arrives here while it runs. Returns when the
     * socket drops (call again to resubscribe) and throws if HA refuses the subscription.
     *
     * Each event is handed to [onEvent] and confirmed to HA once [onEvent] returns, so
     * [onEvent] must only store the event durably (see [PushPipeline.intake]) and never show it,
     * download anything or otherwise take time: HA gives each push 10 seconds to be confirmed,
     * then tears the channel down and falls back to cloud push, which HKI 7 doesn't register, and
     * the event after a slow one waits here unconfirmed. The confirmation's own reply is awaited
     * aside, so it doesn't hold up the next event either.
     *
     * HA keeps one channel per webhook: a second subscription silently replaces the first, which
     * then receives nothing more. [log] gets (stage, transport id, detail), all redacted.
     */
    open suspend fun runPushChannel(
        webhookId: String,
        onEvent: suspend (JsonObject) -> Unit,
        log: (stage: String, eventId: String?, detail: String) -> Unit = { _, _, _ -> }
    ) {
        val conn = ensureConnected()
        val id = messageId.getAndIncrement()
        val channel = Channel<JsonObject>(Channel.UNLIMITED)
        conn.channels[id] = channel
        try {
            coroutineScope {
                conn.session.send(buildJsonObject {
                    put("id", id)
                    put("type", "mobile_app/push_notification_channel")
                    put("webhook_id", webhookId)
                    put("support_confirm", true)
                }.toString())

                for (message in channel) {
                    when (message["type"]?.jsonPrimitive?.contentOrNull) {
                        "result" -> {
                            if (message["success"]?.jsonPrimitive?.booleanOrNull == false) {
                                val code = (message["error"] as? JsonObject)?.get("code")?.jsonPrimitive?.contentOrNull
                                log("channel.refused", null, "code=$code")
                                throw Exception("Push channel refused: $code")
                            }
                            log("channel.subscribed", null, "")
                        }
                        "event" -> {
                            val event = message["event"] as? JsonObject ?: continue
                            val confirmId = event["hass_confirm_id"]?.jsonPrimitive?.contentOrNull
                            log("channel.event", confirmId, "")
                            onEvent(event)
                            if (confirmId != null) confirmPush(conn, webhookId, confirmId, log)
                        }
                    }
                }
                log("channel.disconnected", null, "socket closed")
            }
        } finally {
            conn.channels.remove(id)
        }
    }

    /** Sends the confirmation for one push; its reply from HA is awaited without blocking the caller. */
    private suspend fun CoroutineScope.confirmPush(
        conn: WsConnection,
        webhookId: String,
        confirmId: String,
        log: (String, String?, String) -> Unit
    ) {
        val requestId = messageId.getAndIncrement()
        val reply = Channel<JsonObject>(1)
        conn.channels[requestId] = reply
        log("confirm.sent", confirmId, "")
        try {
            conn.session.send(buildJsonObject {
                put("id", requestId)
                put("type", "mobile_app/push_notification_confirm")
                put("webhook_id", webhookId)
                put("confirm_id", confirmId)
            }.toString())
        } catch (e: CancellationException) {
            conn.channels.remove(requestId)
            throw e
        } catch (e: Exception) {
            conn.channels.remove(requestId)
            // The socket is going; the event is stored already and the channel loop ends next.
            log("confirm.failed", confirmId, "send ${e::class.java.simpleName}")
            return
        }
        launch {
            try {
                val response = withTimeoutOrNull(10.seconds) { reply.receiveCatching().getOrNull() }
                when {
                    response == null -> log("confirm.failed", confirmId, "no reply")
                    response["success"]?.jsonPrimitive?.booleanOrNull == false -> log(
                        "confirm.failed", confirmId,
                        "code=${(response["error"] as? JsonObject)?.get("code")?.jsonPrimitive?.contentOrNull}"
                    )
                    else -> log("confirm.done", confirmId, "")
                }
            } finally {
                conn.channels.remove(requestId)
            }
        }
    }

    /** Closes the live websocket (used when sync stops). Safe to call from a non-suspend context. */
    open fun closeSession() {
        dropConnection()
    }

    /** Permanently releases this short-lived client and its HTTP connection pool. */
    open fun dispose() {
        dropConnection()
        client.close()
    }

    /** POSTs a payload to a mobile_app webhook URL (unauthenticated). Returns (httpStatus, bodyText);
     *  does not throw on non-2xx so callers can inspect the per-sensor response body. */
    suspend fun postWebhook(webhookUrl: String, payload: JsonObject): Pair<Int, String> {
        val response: HttpResponse = client.post(webhookUrl) {
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            setBody(payload.toString())
        }
        return response.status.value to response.bodyAsText()
    }

    /** Registers this device as a mobile_app integration so HA creates a device_tracker + sensors. */
    suspend fun registerMobileApp(body: JsonObject): MobileAppRegistration {
        return withAuthHandling {
            val response: HttpResponse = client.post("$baseUrl/api/mobile_app/registrations") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                setBody(body.toString())
            }
            if (!response.status.isSuccess()) {
                throw Exception("mobile_app registration HTTP ${response.status.value}: ${response.bodyAsText().take(200)}")
            }
            json.decodeFromString(MobileAppRegistration.serializer(), response.bodyAsText())
        }
    }

    open suspend fun toggleEntity(entityId: String) {
        val service = entityToggleService(entityId) ?: throw Exception("${entityId.substringBefore('.')} entities cannot be toggled")
        withAuthHandling {
            val response: HttpResponse = client.post("$baseUrl/api/services/${service.replace('.', '/')}") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                setBody(HAServiceCall(entity_id = entityId))
            }
            if (!response.status.isSuccess()) {
                throw Exception("Service call failed: ${response.status.value} ${response.bodyAsText().take(200)}")
            }
        }
    }

    open suspend fun callService(domain: String, service: String, serviceCall: HAServiceCall) {
        withAuthHandling {
            val response: HttpResponse = client.post("$baseUrl/api/services/$domain/$service") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                setBody(serviceCall)
            }
            if (!response.status.isSuccess()) {
                throw Exception("Service call failed: ${response.status.value} ${response.bodyAsText().take(200)}")
            }
        }
    }

    /**
     * Raw bytes of a camera entity's current frame. Needed for Valetudo map cameras, whose PNG is a
     * container for deflated map JSON rather than a picture — Coil would decode and cache the blank
     * pixels and throw the payload away.
     */
    open suspend fun getCameraImageBytes(entityId: String): ByteArray = withAuthHandling {
        val response = client.get("$baseUrl/api/camera_proxy/$entityId") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        if (!response.status.isSuccess()) {
            throw Exception("Camera image fetch failed: HTTP ${response.status.value}")
        }
        response.body<ByteArray>()
    }

    /**
     * The vacuum's segment-to-area mapping, as configured in Home Assistant's segment mapping
     * dialog: `{ area_id: [segment_id, …] }`. `vacuum.clean_area` targets Home Assistant areas
     * rather than robot segments, so this is what turns a tapped map segment into a callable area.
     *
     * Lives in the entity registry entry's `options`, which `config/entity_registry/list` omits —
     * only the per-entity `get` returns the extended dict.
     */
    open suspend fun getVacuumAreaMapping(entityId: String): Map<String, List<String>> = withWebSocket {
        val response = sendCommand(
            "config/entity_registry/get",
            mapOf("entity_id" to JsonPrimitive(entityId))
        )
        if (response["success"]?.jsonPrimitive?.booleanOrNull != true) return@withWebSocket emptyMap()
        val mapping = response["result"]?.jsonObject
            ?.get("options")?.jsonObject
            ?.get("vacuum")?.jsonObject
            ?.get("area_mapping")?.jsonObject
            ?: return@withWebSocket emptyMap()

        mapping.mapValues { (_, segments) ->
            runCatching {
                segments.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull }
            }.getOrDefault(emptyList())
        }.filterValues { it.isNotEmpty() }
    }

    /** Fires an event over REST. Home Assistant only lets administrators do this. */
    open suspend fun fireEvent(eventType: String, data: JsonObject) {
        withAuthHandling {
            val response: HttpResponse = client.post("$baseUrl/api/events/$eventType") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                setBody(data)
            }
            if (!response.status.isSuccess()) {
                throw Exception("Event failed: ${response.status.value} ${response.bodyAsText().take(200)}")
            }
        }
    }

    /** Calls an arbitrary service with a free-form JSON payload (target + service data), for
     *  user-configured custom actions where the fixed [HAServiceCall] fields aren't enough. */
    open suspend fun callServiceRaw(domain: String, service: String, payload: JsonObject) {
        withAuthHandling {
            val response: HttpResponse = client.post("$baseUrl/api/services/$domain/$service") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                setBody(payload)
            }
            if (!response.status.isSuccess()) {
                throw Exception("Service call failed: ${response.status.value} ${response.bodyAsText().take(200)}")
            }
        }
    }

    private suspend fun <T> withAuthHandling(block: suspend () -> T): T {
        try {
            return block()
        } catch (e: Exception) {
            if (e is ResponseException && e.response.status == HttpStatusCode.Unauthorized) {
                throw Exception("AUTH_EXPIRED")
            }
            if (e is ResponseException && e.response.status == HttpStatusCode.Forbidden) {
                throw HomeAssistantForbiddenException(e)
            }
            throw e
        }
    }

    private suspend fun getUserNamesById(): Map<String, String> {
        val userNames = mutableMapOf<String, String>()
        val currentUser = runCatching { getCurrentUser() }.getOrNull()
        currentUser?.let { user ->
            userNames[user.id] = user.displayName
        }
        if (currentUser?.is_admin != false) {
            runCatching { getUsers() }.getOrDefault(emptyList()).forEach { user ->
                userNames[user.id] = user.displayName
            }
        }
        return userNames
    }

    private fun HAHistoryEntry.withActor(
        entityId: String,
        parsedLogbook: List<Pair<Instant, HALogbookEntry>>,
        userNamesById: Map<String, String>
    ): HAHistoryEntry {
        val historyTime = parseHaInstant(last_changed)
        val matchingLogbook = historyTime?.let { target ->
            parsedLogbook
                .mapNotNull { (logTime, logbook) ->
                    val delta = abs(Duration.between(target, logTime).toMillis())
                    if (delta <= 5000) logbook to delta else null
                }
                .minByOrNull { pair -> pair.second }
                ?.first
        }

        val userId = context_user_id
            ?: context?.user_id
            ?: attributes?.get("context_user_id")?.jsonPrimitive?.contentOrNull
            ?: matchingLogbook?.context_user_id

        val actorName = userId?.let { userNamesById[it] ?: "User ${it.take(8)}" }
            ?: matchingLogbook?.sourceName(entityId)

        return copy(actorId = userId, actorName = actorName)
    }

    private fun HALogbookEntry.sourceName(entityId: String): String? {
        val entityDomain = entityId.substringBefore(".")
        val sourceDomain = domain?.takeIf { it.isNotBlank() && it != entityDomain } ?: return null
        return name?.takeIf { it.isNotBlank() }
            ?: sourceDomain.replace("_", " ").replaceFirstChar { it.uppercase() }
    }

    private fun parseHaInstant(value: String): Instant? {
        return runCatching { OffsetDateTime.parse(value).toInstant() }
            .recoverCatching { Instant.parse(value) }
            .getOrNull()
    }

    private val HAUser.displayName: String
        get() = name?.takeIf { it.isNotBlank() }
            ?: username?.takeIf { it.isNotBlank() }
            ?: "User ${id.take(8)}"

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val client = HttpClient(OkHttp) {
            install(ContentNegotiation) { json(json) }
        }

        suspend fun getAccessToken(serverUrl: String, code: String): HATokenResponse {
            val response: HttpResponse = client.submitForm(
                url = "${serverUrl.removeSuffix("/")}/auth/token",
                formParameters = parameters {
                    append("grant_type", "authorization_code")
                    append("code", code)
                    append("client_id", "https://home-assistant.io/android")
                }
            )
            return decodeTokenResponse(response)
        }

        /** Best-effort server-side logout: invalidates the refresh token so the session doesn't
         *  linger in Home Assistant's list of active sessions. HA returns 200 even for unknown
         *  tokens, so callers only need to guard against network failures. */
        suspend fun revokeRefreshToken(serverUrl: String, refreshToken: String) {
            client.submitForm(
                url = "${serverUrl.removeSuffix("/")}/auth/token",
                formParameters = parameters {
                    append("action", "revoke")
                    append("token", refreshToken)
                }
            )
        }

        suspend fun refreshAccessToken(serverUrl: String, refreshToken: String): HATokenResponse {
            val response: HttpResponse = client.submitForm(
                url = "${serverUrl.removeSuffix("/")}/auth/token",
                formParameters = parameters {
                    append("grant_type", "refresh_token")
                    append("refresh_token", refreshToken)
                    append("client_id", "https://home-assistant.io/android")
                }
            )
            if (response.status.isSuccess()) return response.body()
            val bodyText = runCatching { response.bodyAsText() }.getOrDefault("")
            // The server only returns 400 invalid_grant when the refresh token is truly dead; treat
            // everything else (5xx, timeouts surfaced as other statuses) as transient and retryable.
            val invalidGrant = response.status == HttpStatusCode.BadRequest &&
                bodyText.contains("invalid_grant", ignoreCase = true)
            throw TokenRefreshException(
                invalidGrant = invalidGrant,
                statusCode = response.status.value,
                message = "Token refresh failed: ${response.status.value} ${bodyText.take(200)}"
            )
        }

        private suspend fun decodeTokenResponse(response: HttpResponse): HATokenResponse {
            val bodyText = runCatching { response.bodyAsText() }.getOrDefault("")
            if (response.status.isSuccess()) {
                return runCatching { json.decodeFromString<HATokenResponse>(bodyText) }
                    .getOrElse { cause ->
                        throw IllegalStateException("Login returned an invalid token response", cause)
                    }
            }
            val error = runCatching { json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
            val description = error?.get("error_description")?.jsonPrimitive?.contentOrNull
                ?: error?.get("message")?.jsonPrimitive?.contentOrNull
                ?: error?.get("error")?.jsonPrimitive?.contentOrNull
                ?: bodyText.take(200).takeIf { it.isNotBlank() }
                ?: "HTTP ${response.status.value}"
            throw IllegalStateException("Login failed: $description")
        }
    }
}
