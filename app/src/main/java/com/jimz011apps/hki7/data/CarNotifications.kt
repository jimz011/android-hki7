package com.jimz011apps.hki7.data

/** The most buttons Android Auto shows on a notification (see `CarAppExtender.Builder.addAction`). */
internal const val MAX_CAR_NOTIFICATION_ACTIONS = 2

/**
 * The buttons of a notification that Android Auto may show, with their index among all of its
 * buttons (the index keeps their PendingIntents the same as the phone's).
 *
 * Only buttons that just send Home Assistant an event: a reply needs typing, which the car does not
 * allow, and a `URI` button or web link opens a page on the phone, which a driver must not be sent
 * to. At most [MAX_CAR_NOTIFICATION_ACTIONS], the first ones in the order Home Assistant sent them.
 */
internal fun carNotificationActions(actions: List<HKINotificationAction>): List<IndexedValue<HKINotificationAction>> =
    actions.withIndex()
        .filter { (_, action) -> !action.isReply && !action.opensLink() }
        .take(MAX_CAR_NOTIFICATION_ACTIONS)

/** True for a button that opens something rather than firing an event (see `buildAction`). */
internal fun HKINotificationAction.opensLink(): Boolean = uri?.let { isUri || isWebLink(it) } == true

/** The heading of a notification in the car: like the phone's, the title, else the home's name. */
internal fun carNotificationTitle(title: String?, instanceName: String?): String =
    title?.takeIf { it.isNotBlank() } ?: instanceName?.takeIf { it.isNotBlank() } ?: "Home Assistant"
