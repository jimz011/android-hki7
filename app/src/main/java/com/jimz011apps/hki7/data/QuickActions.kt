package com.jimz011apps.hki7.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Runs the curated quick-action list on behalf of a phone-side surface with no view model of its
 * own — Android Auto today.
 *
 * The list itself and what each entry *means* live in `:core` ([HKIQuickAction],
 * [resolvedKind]), because the watch resolves them too and the two must never disagree. Only the
 * phone-side plumbing — preferences, credentials, the household policy cache — is here.
 *
 * Every call builds a short-lived client and disposes it, matching how [GeofenceManager] and
 * `TelemetryReporting` already reach Home Assistant from outside the UI.
 */
object QuickActions {
    sealed interface Result {
        /** The service call went through. */
        data object Success : Result

        /** No server or token stored — the user has not finished onboarding on the phone. */
        data object NotConfigured : Result

        /** Resolved to [QuickActionKind.UNSUPPORTED], or an admin has since hidden the entity. */
        data object Unsupported : Result

        data class Failed(val message: String?) : Result
    }

    /** One car entry and the home it runs against. */
    data class HomeEntry(val quickAction: HKIQuickAction, val instanceId: String)

    /**
     * Every entry the car may offer, from every home on the phone, in curated order.
     *
     * The car does not follow the active home: each entry stays attached to the home it was made
     * on, so a household with two homes sees both sets and every tile works, with nothing to
     * switch while driving. An entry whose home is not on this phone follows the active home.
     *
     * The household policy is *not* applied here, because it differs per home — the car applies
     * [policyFor] each home once it has a connection to it.
     */
    suspend fun forCar(context: Context, activeInstanceId: String): List<HomeEntry> {
        val prefs = PreferencesManager(context)
        val known = prefs.homeAssistantInstances.first().map { it.id }.toSet()
        return prefs.quickActionsOnce()
            .filter { it.showInCar }
            .filter { it.resolvedKind() != QuickActionKind.UNSUPPORTED }
            .mapNotNull { quickAction ->
                val home = quickAction.homeId(activeInstanceId, known) ?: return@mapNotNull null
                HomeEntry(quickAction, home)
            }
    }

    /**
     * The entries the watch may show: curated order, minus anything the household admin has
     * hidden from this user, minus anything that would do nothing.
     *
     * Only the active home's: the watch is handed that one home's credentials, so an entry of
     * another home would be a tile that can never work.
     *
     * The policy filter is re-applied on every read rather than only when the list is edited,
     * so revoking access to an entity takes effect without the owner of the watch having to
     * touch their list.
     */
    suspend fun forWatch(context: Context): List<HKIQuickAction> {
        val prefs = PreferencesManager(context)
        val activeId = prefs.activeHomeAssistantInstanceId.first()
        val known = prefs.homeAssistantInstances.first().map { it.id }.toSet()
        val policy = prefs.enforcedSearchPolicyNow()
        return prefs.quickActionsOnce()
            .filter { it.showOnWatch }
            .filter { it.homeId(activeId, known) == activeId }
            .filter { it.resolvedKind() != QuickActionKind.UNSUPPORTED }
            .filter { policy.canSearchEntity(it.entityId) }
    }

    /**
     * The household policy that applies to this user on [instanceId].
     *
     * The active home's is cached by the phone. Any other home's is asked for over [client],
     * a connection to that home: the cached one belongs to a different household and says
     * nothing about this one. Throws when that home cannot answer, so a caller never treats an
     * outage as "unrestricted".
     */
    suspend fun policyFor(
        context: Context,
        instanceId: String,
        client: HomeAssistantClient,
    ): Hki7Policy {
        val prefs = PreferencesManager(context)
        if (prefs.activeHomeAssistantInstanceId.first() == instanceId) return prefs.enforcedSearchPolicyNow()
        // No companion component means no household policy can exist on that server.
        val identity = client.hki7WhoAmI() ?: return Hki7Policy()
        if (identity.isAdmin || identity.isOwner) return Hki7Policy()
        return client.hki7GetMyPolicy()
    }

    /** Runs one entry against Home Assistant. Safe to call from any phone-side surface. */
    suspend fun run(context: Context, quickAction: HKIQuickAction): Result {
        val prefs = PreferencesManager(context)
        prefs.ensureHomeAssistantInstanceStore()
        val activeId = prefs.activeHomeAssistantInstanceId.first() ?: return Result.NotConfigured
        val known = prefs.homeAssistantInstances.first().map { it.id }.toSet()
        return run(context, quickAction, quickAction.homeId(activeId, known) ?: activeId)
    }

    suspend fun run(
        context: Context,
        quickAction: HKIQuickAction,
        instanceId: String,
    ): Result {
        val resolved = quickAction.resolvedAction()
        val kind = quickAction.resolvedKind()
        if (kind == QuickActionKind.UNSUPPORTED) return Result.Unsupported
        // Hki7Endpoint prefers the external URL, which is the right bias here — a phone driving a
        // car screen is by definition away from the home Wi-Fi the internal URL needs.
        // The call must throw out of the block rather than be caught inside it: that is how
        // Hki7Endpoint sees a rejected token and retries once with a refreshed one.
        return try {
            Hki7Endpoint.withClient(context, instanceId) { client ->
                // Re-check the household policy at the moment of the call: the list may have been
                // curated before an admin restricted this entity. Asked of the home the entry
                // belongs to, which is not necessarily the one the phone has open.
                if (!policyFor(context, instanceId, client).canSearchEntity(quickAction.entityId)) {
                    return@withClient Result.Unsupported
                }
                when (kind) {
                    QuickActionKind.TOGGLE -> client.toggleEntity(quickAction.targetEntityId()!!)
                    QuickActionKind.CALL_SERVICE -> {
                        val service = resolved.service!!
                        client.callServiceRaw(
                            service.substringBefore('.'),
                            service.substringAfter('.'),
                            buildHKIActionServicePayload(resolved, quickAction.entityId),
                        )
                    }
                    QuickActionKind.UNSUPPORTED -> Unit
                }
                Result.Success
            } ?: Result.NotConfigured
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.Failed(error.message)
        }
    }
}
