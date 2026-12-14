package com.jimz011apps.hki7.car

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.car.app.notification.CarPendingIntent

private const val ACTION_CAR_NOTIFICATION = "com.jimz011apps.hki7.car.action.NOTIFICATION"
private const val EXTRA_CAR_NOTIFICATION_TITLE = "com.jimz011apps.hki7.car.extra.TITLE"
private const val EXTRA_CAR_NOTIFICATION_MESSAGE = "com.jimz011apps.hki7.car.extra.MESSAGE"

/** A Home Assistant notification as the car shows it once tapped: text only. */
internal data class CarNotificationContent(val title: String, val message: String) {
    companion object {
        /** The notification an intent from [carNotificationIntent] carries, or null for any other. */
        fun from(intent: Intent?): CarNotificationContent? {
            if (intent?.action?.startsWith(ACTION_CAR_NOTIFICATION) != true) return null
            val message = intent.getStringExtra(EXTRA_CAR_NOTIFICATION_MESSAGE) ?: return null
            return CarNotificationContent(intent.getStringExtra(EXTRA_CAR_NOTIFICATION_TITLE).orEmpty(), message)
        }
    }
}

/**
 * What tapping a notification on the car screen does: opens HKI 7's car app on [NotificationCarScreen].
 * A CarPendingIntent, since the car host only starts its own car app from a notification. [key]
 * keeps the intents of different notifications apart, since PendingIntent equality ignores extras.
 */
internal fun carNotificationIntent(context: Context, key: String, content: CarNotificationContent): PendingIntent {
    val intent = Intent("$ACTION_CAR_NOTIFICATION/$key")
        .setComponent(ComponentName(context, HKI7CarAppService::class.java))
        .putExtra(EXTRA_CAR_NOTIFICATION_TITLE, content.title)
        .putExtra(EXTRA_CAR_NOTIFICATION_MESSAGE, content.message)
    return CarPendingIntent.getCarApp(context, key.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT)
}

/** A tapped notification, read out in full. Back returns to the quick actions. */
class NotificationCarScreen internal constructor(
    carContext: CarContext,
    private val content: CarNotificationContent
) : Screen(carContext) {
    override fun onGetTemplate(): Template = MessageTemplate.Builder(content.message)
        .setHeader(
            Header.Builder()
                .setTitle(content.title)
                .setStartHeaderAction(Action.BACK)
                .build()
        )
        .build()
}
