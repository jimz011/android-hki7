package com.jimz011apps.hki7.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Re-arms background presence after a reboot. Geofences don't survive a reboot, so we re-register
 * them and re-schedule the periodic telemetry job via WorkManager. No foreground service is started
 * (normal mode doesn't use one); the worker and geofence sync both no-op when the user is logged out.
 * High Accuracy continuous tracking resumes the next time the app is opened.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON" -> {
                LocationWork.schedule(context)
                LocationWork.syncNow(context)
                // Fused-location requests don't survive a reboot either; re-arm right away so
                // geofence detection is responsive before the first worker run.
                BackgroundLocationReceiver.register(context)
                // No foreground service may start from here: Android 15+ crashes an app that starts
                // a dataSync one (the push connection) from BOOT_COMPLETED, Play rejects code that
                // could, and 12+ refuses a camera one. Both come up when the app is opened.
            }
        }
    }
}
