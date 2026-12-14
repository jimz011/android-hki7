package com.jimz011apps.hki7

import android.app.Application
import android.content.Context
import android.os.Looper
import android.util.Log
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.jimz011apps.hki7.data.HomeAssistantCameraImageInterceptor
import com.jimz011apps.hki7.data.PreferencesManager
import com.jimz011apps.hki7.data.loadCameraImageCredentials
import com.jimz011apps.hki7.data.withStoredAppLocale
import okhttp3.OkHttpClient

class HKI7Application : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: Context): ImageLoader {
        val prefs = PreferencesManager(context.applicationContext)
        val client = OkHttpClient.Builder()
            .addInterceptor(HomeAssistantCameraImageInterceptor { url ->
                loadCameraImageCredentials(prefs, url)
            })
            // Immich widgets: the API key for the configured server, never in the URL.
            .addInterceptor(com.jimz011apps.hki7.data.ImmichImageInterceptor())
            // Tautulli posters: its key as a header, never in the URL.
            .addInterceptor(com.jimz011apps.hki7.data.ServiceAuthInterceptor())
            .build()
        return ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { client })) }
            .build()
    }

    // Below API 33 the platform has no per-app locale, so the stored choice has to be applied to
    // the application context too — otherwise anything built outside an Activity (notifications,
    // foreground-service text) would come out in the device language. A no-op on API 33+.
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base.withStoredAppLocale())
    }

    override fun onCreate() {
        super.onCreate()
        installBackgroundThreadSafetyNet()
        com.jimz011apps.hki7.data.refuseImplicitCookies()
        com.jimz011apps.hki7.data.AppPasswordAuth.start(this)
        // Commits any push a previous process stored but was killed before showing.
        com.jimz011apps.hki7.data.PushPipeline.get(this)
        // Puts back an alarm volume left at its maximum by a process killed mid-alarm.
        com.jimz011apps.hki7.data.NotificationAlarmSound.recoverVolume(this)
    }

    /** Last-resort net for an exception that slips past every try/catch in the reconnect/sync code
     *  — history keeps showing there's always one more unguarded call site, each surfacing as the
     *  whole app hard-crashing (including on the very first connection attempt after opening the
     *  app, which reads as "the app won't even open"). A background-thread exception is now logged
     *  in full — with the real stack trace, unlike a release build's obfuscated one — and swallowed
     *  instead of taking the process down; a main-thread exception still crashes normally, since
     *  that's almost always a real, UI-breaking bug that shouldn't be silently hidden. */
    private fun installBackgroundThreadSafetyNet() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        val mainThread = Looper.getMainLooper().thread
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            if (thread === mainThread) {
                previousHandler?.uncaughtException(thread, throwable)
                return@setDefaultUncaughtExceptionHandler
            }
            Log.e(
                "HKI7",
                "Unhandled exception on background thread '${thread.name}' — recovered instead of crashing",
                throwable
            )
        }
    }
}
