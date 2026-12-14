package com.jimz011apps.hki7.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * Debug builds only. Feeds the service data of a `notify.mobile_app_*` call (the JSON with
 * `title`, `message` and `data`) into [PushPipeline] exactly as the local push channel would:
 *
 * `adb shell am broadcast -a com.jimz011apps.hki7.debug.TEST_PUSH -p com.jimz011apps.hki7.debug --es json '<payload>'`
 *
 * Everything after intake (history, Android notification, alarm stream sound) is the real code.
 */
class DebugPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.hasExtra("hold")) {
            val service = Intent(context, DebugHoldService::class.java)
            if (intent.getBooleanExtra("hold", false)) context.startForegroundService(service) else context.stopService(service)
            return
        }
        // `--ez stop true`: what opening the sounding notification in the app does.
        if (intent.getBooleanExtra("stop", false)) { NotificationAlarmSound.stopCurrent(); return }
        val payload = intent.getStringExtra("json") ?: return
        val pending = goAsync()
        scope.launch {
            try {
                val event = Json.parseToJsonElement(payload).jsonObject
                PushPipeline.get(context).intake(PushDelivery.from(event, intent.getStringExtra("instance"), "Debug"))
            } catch (e: Exception) {
                PushDiagnostics.record("debug.push", detail = "rejected ${PushDiagnostics.describe(e)}")
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
