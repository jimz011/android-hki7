package com.jimz011apps.hki7.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.jimz011apps.hki7.R

/**
 * Debug builds only: a dataSync foreground service doing nothing, started with
 * `--ez hold true` on [DebugPushReceiver]'s broadcast and stopped with `--ez hold false`. While it
 * runs the app is in the process state [PushForegroundService] gives it in real use, which is what
 * Android's background-audio rules look at.
 */
class DebugHoldService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("debug_hold", "Debug hold", NotificationManager.IMPORTANCE_MIN))
        val notification = Notification.Builder(this, "debug_hold")
            .setSmallIcon(R.drawable.ic_stat_hki)
            .setContentTitle("Debug: push service state")
            .build()
        startForeground(4799, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        return START_NOT_STICKY
    }
}
