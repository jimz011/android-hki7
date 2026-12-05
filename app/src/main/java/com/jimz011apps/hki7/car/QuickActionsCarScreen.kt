package com.jimz011apps.hki7.car

import android.util.Log
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HKIQuickAction
import com.jimz011apps.hki7.data.Hki7Endpoint
import com.jimz011apps.hki7.data.Hki7Policy
import com.jimz011apps.hki7.data.canSearchEntity
import com.jimz011apps.hki7.data.HomeAssistantClient
import com.jimz011apps.hki7.data.PreferencesManager
import com.jimz011apps.hki7.data.QuickActions
import com.jimz011apps.hki7.ui.components.defaultEntityIconSlug
import com.jimz011apps.hki7.ui.components.entityStateLabelRes
import com.jimz011apps.hki7.ui.components.rawEntityStateLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The whole Android Auto surface: one grid of the user's quick actions.
 *
 * Deliberately a single screen with no navigation into it. Android Auto limits how deep a task may
 * go and hides content past a host-defined limit while the car is moving, so anything that needed
 * a second tap to reach would be unreachable exactly when the car surface is being used. Choosing
 * *what* is on the grid happens on the phone, in Settings, where there is room to do it properly.
 *
 * State is pushed, not polled: one Home Assistant WebSocket subscription runs for as long as the
 * screen is started, and every `state_changed` for a watched entity redraws the grid. That is why
 * there is no refresh control — a light someone switched at the wall updates here on its own, and
 * a manual refresh button on a car screen is a control the driver should never have needed.
 * (The Wear OS app deliberately does the opposite and polls over REST: a watch cannot afford to
 * hold a socket open, whereas a phone driving a car screen is usually plugged in.)
 *
 * Every home on the phone is on the grid at once. Each shortcut belongs to the home it was made
 * on and talks to that home, with a connection and subscription per home. The car never switches
 * homes: that would be one more control to operate while driving, and it would quietly change
 * which home the phone has open. When more than one home is shown, each tile names its home.
 */
class QuickActionsCarScreen(carContext: CarContext) : Screen(carContext) {

    /** A quick action with everything the template needs already resolved. */
    private data class CarItem(
        val quickAction: HKIQuickAction,
        /** The home this tile belongs to and runs against. */
        val target: CarActionTarget,
        val title: String,
        val stateLabel: String?,
        val icon: CarIcon,
    )

    private sealed interface State {
        data object Loading : State

        /** No credentials stored: the user has not connected HKI 7 to Home Assistant yet. */
        data object NotConfigured : State

        /** Connected, but the curated list is empty. */
        data object Empty : State

        /** Credentials exist, but the current connection or refresh attempt failed. */
        data object Unavailable : State

        data class Ready(val items: List<CarItem>) : State
    }

    private var state: State = State.Loading

    /**
     * One per home on the grid, living as long as the screen does rather than one client per call.
     *
     * A subscription needs a connection that outlives the request that opened it, and reusing one
     * client also keeps the socket warm so a tap does not pay for a fresh TLS handshake.
     */
    private val clients = mutableMapOf<String, HomeAssistantClient>()

    /** The entities currently on the grid, by home, kept up to date by the subscriptions. */
    private val entities = mutableMapOf<CarEntityKey, HAEntity>()
    private var entries: List<QuickActions.HomeEntry> = emptyList()
    private var homeNames: Map<String, String> = emptyMap()
    private var renderedInstanceId: String? = null
    private var hasRenderedInstance = false

    /**
     * Everything that touches the state above runs here: one thread at a time, so the per-home
     * subscriptions can update [entities] side by side without a lock.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val worker = Dispatchers.Default.limitedParallelism(1)

    init {
        // Collected off the main thread, matching how MainViewModel runs the same subscription.
        lifecycleScope.launch(worker) {
            // Re-runs on every return to the foreground: the phone may have been used to edit the
            // list, or an admin may have restricted an entity, since the car last showed this.
            // Leaving the foreground cancels the block, which tears the subscription down with it.
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val prefs = PreferencesManager(carContext)
                prefs.ensureHomeAssistantInstanceStore()
                prefs.activeHomeAssistantInstanceId
                    .distinctUntilChanged()
                    .collectLatest(::loadAndSubscribe)
            }
        }
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                disposeClients()
            }
        })
    }

    /** [invalidate] is main-thread only, and everything here runs on [Dispatchers.Default]. */
    private suspend fun redraw() = withContext(Dispatchers.Main) { invalidate() }

    private fun disposeClients() {
        clients.values.forEach { runCatching { it.dispose() } }
        clients.clear()
    }

    /** Loads every home's shortcuts and keeps them live. Re-run when the active home changes,
     *  because entries saved before homes were recorded follow the active one. */
    private suspend fun loadAndSubscribe(activeId: String?) {
        // Only show the spinner when there is nothing to show. Coming back to the car screen with
        // items already rendered should not blank them while the sockets reconnect.
        if (state !is State.Ready || carInstanceChanged(
                hasRenderedInstance, renderedInstanceId, activeId
            )
        ) {
            state = State.Loading
            redraw()
        }

        disposeClients()
        entities.clear()
        if (activeId == null) {
            show(State.NotConfigured, activeId)
            return
        }
        val prefs = PreferencesManager(carContext)
        homeNames = prefs.homeAssistantInstances.first().associate { it.id to it.name }
        val candidates = QuickActions.forCar(carContext, activeId)
        if (candidates.isEmpty()) {
            show(State.Empty, activeId)
            return
        }

        // Connect to each home that has shortcuts, and ask it what this user may use there. A
        // home that cannot be reached right now simply contributes nothing; the others still work.
        var anyFailed = false
        val allowed = mutableMapOf<String, Hki7Policy>()
        for (home in candidates.map { it.instanceId }.distinct()) {
            val client = try {
                Hki7Endpoint.createVerifiedClient(carContext, home)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Car screen could not connect to a Home Assistant home", error)
                anyFailed = true
                null
            } ?: continue
            val policy = try {
                QuickActions.policyFor(carContext, home, client)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Unknown restrictions are treated as restrictive: leave this home off the grid.
                Log.w(TAG, "Car screen could not read a home's household policy", error)
                anyFailed = true
                client.dispose()
                continue
            }
            clients[home] = client
            allowed[home] = policy
        }
        if (clients.isEmpty()) {
            show(if (anyFailed) State.Unavailable else State.NotConfigured, activeId)
            return
        }

        entries = candidates
            .filter { entry ->
                allowed[entry.instanceId]?.canSearchEntity(entry.quickAction.entityId) == true
            }
            .take(gridLimit())
        if (entries.isEmpty()) {
            show(State.Empty, activeId)
            return
        }

        // Seed with a snapshot; the subscriptions only carry changes, so without this the grid
        // would stay blank until something in the house happened to move.
        val initialEntities = try {
            coroutineScope {
                entries.map { entry ->
                    async {
                        val client = clients[entry.instanceId] ?: return@async null
                        runCatching { client.getEntityState(entry.quickAction.entityId) }
                            .getOrNull()
                            ?.let { CarEntityKey(entry.instanceId, it.entity_id) to it }
                    }
                }.awaitAll().filterNotNull()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        initialEntities.forEach { (key, entity) -> entities[key] = entity }

        rebuild(activeId)

        // One subscription per home, each running until the screen stops, at which point
        // repeatOnLifecycle cancels them and the sockets are torn down with them.
        coroutineScope {
            clients.toMap().forEach { (home, client) ->
                launch {
                    val watched = entries.filter { it.instanceId == home }
                        .map { it.quickAction.entityId }
                        .toSet()
                    try {
                        client.subscribeStateChanges().collect { change ->
                            if (change.entityId !in watched) return@collect
                            val key = CarEntityKey(home, change.entityId)
                            val newState = change.newState
                            if (newState == null) entities.remove(key) else entities[key] = newState
                            rebuild(activeId)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Keep the last snapshot visible; a lifecycle restart will reconnect.
                    } finally {
                        if (clients[home] === client) {
                            client.dispose()
                            clients.remove(home)
                        }
                    }
                }
            }
        }
    }

    private suspend fun show(next: State, activeId: String?) {
        state = next
        renderedInstanceId = activeId
        hasRenderedInstance = true
        redraw()
    }

    /** Rebuilds the rendered items from the current entity states and redraws. */
    private suspend fun rebuild(activeId: String) {
        // Only worth naming the home when the grid mixes homes; with one it is just noise.
        val multipleHomes = entries.map { it.instanceId }.distinct().size > 1
        // Rasterising glyphs loads the icon-font tables on first use; this runs on [worker],
        // off the main thread.
        val items = entries.map { entry ->
            val quickAction = entry.quickAction
            val entity = entities[CarEntityKey(entry.instanceId, quickAction.entityId)]
            val stateLabel = entity
                ?.takeUnless { it.entity_id.substringBefore('.') in TIMESTAMP_STATE_DOMAINS }
                ?.let(::stateLabel)
            val homeName = homeNames[entry.instanceId]?.takeIf { multipleHomes }
            CarItem(
                quickAction = quickAction,
                target = CarActionTarget(entry.instanceId),
                title = title(quickAction, entity),
                stateLabel = listOfNotNull(stateLabel, homeName).joinToString(" · ").ifBlank { null },
                icon = icon(quickAction, entity),
            )
        }
        show(State.Ready(items), activeId)
    }

    override fun onGetTemplate(): Template = when (val current = state) {
        State.Loading -> GridTemplate.Builder()
            .setHeader(header())
            .setLoading(true)
            .build()

        State.NotConfigured -> message(carContext.getString(R.string.car_not_connected))
        State.Empty -> message(carContext.getString(R.string.car_no_quick_actions))
        State.Unavailable -> message(carContext.getString(R.string.car_action_failed))

        is State.Ready -> {
            val list = ItemList.Builder()
            current.items.forEach { item ->
                val grid = GridItem.Builder()
                    .setTitle(item.title)
                    .setImage(item.icon)
                    .setOnClickListener { run(item) }
                item.stateLabel?.let { grid.setText(it) }
                list.addItem(grid.build())
            }
            GridTemplate.Builder()
                .setHeader(header())
                .setSingleList(list.build())
                .build()
        }
    }

    private fun message(text: String): Template = MessageTemplate.Builder(text)
        .setHeader(header())
        .build()

    private fun header(): Header = Header.Builder()
        .setTitle(carContext.getString(R.string.car_quick_actions_title))
        .setStartHeaderAction(Action.APP_ICON)
        .build()

    /** How many items the host will actually show. Falls back to the API's own documented default
     *  when the car service is unavailable, rather than guessing an uncapped list. */
    private fun gridLimit(): Int =
        runCatching {
            carContext.getCarService(ConstraintManager::class.java)
                .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_GRID)
        }.getOrDefault(DEFAULT_GRID_LIMIT).coerceAtLeast(1)

    private fun title(quickAction: HKIQuickAction, entity: HAEntity?): String =
        quickAction.name?.takeIf { it.isNotBlank() }
            ?: entity?.friendlyName?.takeIf { it.isNotBlank() }
            ?: quickAction.entityId

    private fun stateLabel(entity: HAEntity): String =
        entityStateLabelRes(entity.state)?.let { carContext.getString(it) }
            ?: rawEntityStateLabel(entity.state)

    private fun icon(quickAction: HKIQuickAction, entity: HAEntity?): CarIcon {
        val slug = quickAction.icon?.takeIf { it.isNotBlank() }
            ?: entity?.let { defaultEntityIconSlug(it) }
        // A GridItem must carry an image, so every fallback has to end somewhere that cannot fail.
        return CarGlyphIcons.forSlug(carContext, slug)
            ?: CarGlyphIcons.forSlug(carContext, FALLBACK_ICON_SLUG)
            ?: CarIcon.APP_ICON
    }

    private fun run(item: CarItem) {
        lifecycleScope.launch {
            val result = QuickActions.run(carContext, item.quickAction, item.target.instanceId)
            val message = when (result) {
                QuickActions.Result.Success -> carContext.getString(R.string.car_action_sent)
                QuickActions.Result.NotConfigured -> carContext.getString(R.string.car_not_connected)
                QuickActions.Result.Unsupported -> carContext.getString(R.string.car_action_unavailable)
                is QuickActions.Result.Failed -> {
                    Log.w(TAG, "Car quick action ${item.quickAction.entityId} failed: ${result.message}")
                    carContext.getString(R.string.car_action_failed)
                }
            }
            CarToast.makeText(carContext, message, CarToast.LENGTH_SHORT).show()
            // No re-read on success: the subscription delivers the new state, which is also what
            // makes a change made anywhere else show up here.
        }
    }

    private companion object {
        const val TAG = "HKI7Car"
        /** The Car App Library's documented default grid limit, used when the service is missing. */
        const val DEFAULT_GRID_LIMIT = 6
        const val FALLBACK_ICON_SLUG = "lightning-bolt"
        /** Domains whose state is the time they last ran: printed raw it is an ISO timestamp,
         *  noise on a car tile, so these show their name only. */
        val TIMESTAMP_STATE_DOMAINS = setOf("scene", "button", "input_button")
    }
}

internal fun carInstanceChanged(
    hasRenderedInstance: Boolean,
    renderedInstanceId: String?,
    activeInstanceId: String?,
): Boolean = !hasRenderedInstance || renderedInstanceId != activeInstanceId

internal data class CarActionTarget(val instanceId: String)

/** An entity on one particular home: two homes can both have a `light.kitchen`. */
internal data class CarEntityKey(val instanceId: String, val entityId: String)
