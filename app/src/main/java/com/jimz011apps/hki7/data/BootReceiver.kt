package com.jimz011apps.hki7.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Re-arms background work after a reboot or an app update. Geofences don't survive a reboot, so we
 * re-register them and re-schedule the periodic telemetry job via WorkManager; the worker and
 * geofence sync both no-op when the user is logged out. The push connection starts again if the user
 * has it on. High Accuracy continuous tracking resumes the next time the app is opened.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON" -> {
                LocationWork.schedule(context)
                LocationWork.syncNow(context)
                // Fused-location requests don't survive a reboot either; re-arm right away so
                // geofence detection is responsive before the first worker run.
                BackgroundLocationReceiver.register(context)
                // Android lets a remoteMessaging service start from these events. Never start a
                // dataSync or camera one here: 15+ and 12+ refuse those and Play rejects code that
                // could, so the tablet camera still waits for the app to be opened.
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val prefs = PreferencesManager(context.applicationContext)
                        if (prefs.shouldUsePushService.first()) {
                            PushDiagnostics.record("service.restart", detail = "from ${intent.action?.substringAfterLast('.')}")
                            PushForegroundService.start(context.applicationContext)
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
