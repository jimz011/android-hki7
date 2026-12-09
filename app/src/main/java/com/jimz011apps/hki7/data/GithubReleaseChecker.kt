package com.jimz011apps.hki7.data

import kotlin.time.Duration.Companion.milliseconds
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import com.jimz011apps.hki7.BuildConfig
import com.jimz011apps.hki7.R
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Watches the project's GitHub releases so a build that did not come from Play still learns there
 * is a newer one.
 *
 * Play's own update mechanism only reaches installs that came from Play. Everyone running a
 * sideloaded APK — which is most people who follow the repository — otherwise has no signal at all
 * short of checking the releases page by hand.
 */
object GithubReleaseChecker {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/jimz011/android-hki7/releases/latest"
    const val RELEASES_PAGE = "https://github.com/jimz011/android-hki7/releases/latest"
    private const val CHANNEL_ID = "hki7_app_updates"
    private const val NOTIFICATION_ID = 0x7C10

    private val json = Json { ignoreUnknownKeys = true }

    /** A release newer than this build, or null when this build is current. */
    data class Available(val versionName: String, val url: String, val notes: String?)

    /**
     * How this copy of the app arrived, which decides what "update now" is even allowed to do.
     *
     * Play forbids an app distributed through Play from updating itself by any other route, so the
     * install source is not a cosmetic preference — it is what keeps the Play build compliant.
     */
    enum class InstallSource { PLAY, SIDELOAD }

    fun installSource(context: Context): InstallSource {
        val installer = runCatching {
            context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
        }.getOrNull()
        return if (installer == "com.android.vending") InstallSource.PLAY else InstallSource.SIDELOAD
    }

    /**
     * Whether a GitHub release is worth announcing to this install.
     *
     * A sideloaded build can install any release the moment it appears. A Play build cannot: Play
     * forbids it updating by any other route, and a release reaches Play gradually, so for the
     * hours or days between a GitHub publish and Play offering it there is nothing a Play user can
     * do with the news. Announcing it anyway sends them to a listing still showing the version they
     * already have, which reads as a broken update rather than a rollout in progress.
     */
    internal fun shouldAnnounceGithubRelease(source: InstallSource, playHasUpdate: Boolean): Boolean =
        source == InstallSource.SIDELOAD || playHasUpdate

    /**
     * The update this install can actually act on, which is not always the newest one published.
     *
     * Play is asked first, so a Play install with nothing to install never calls GitHub at all.
     * Once Play does have the update ready, the GitHub release supplies the version name and notes
     * that Play's own API does not expose.
     *
     * A Play install whose Play Store is missing or disabled gets nothing, which is deliberate:
     * that build is not permitted to update from anywhere else regardless.
     */
    suspend fun checkForInstall(context: Context): Available? {
        val source = installSource(context)
        val playHasUpdate = source == InstallSource.PLAY && AppUpdateGate.hasUpdateAvailable(context)
        if (!shouldAnnounceGithubRelease(source, playHasUpdate)) return null
        return check()
    }

    /**
     * Asks GitHub for the latest release. Returns null when the network is unavailable, the
     * response cannot be parsed, or this build is already current — a failed check is never worth
     * surfacing, since the app works perfectly well without it.
     */
    suspend fun check(): Available? = withContext(Dispatchers.IO) {
        val body = withTimeoutOrNull(15_000.milliseconds) {
            runCatching {
                HttpClient(OkHttp).use { client ->
                    client.get(LATEST_RELEASE_API) {
                        header("Accept", "application/vnd.github+json")
                        // Unauthenticated requests are rate-limited by IP; one call per day per
                        // device sits far inside the 60/hour that allows.
                        header("User-Agent", "HKI7/${BuildConfig.VERSION_NAME}")
                    }.bodyAsText()
                }
            }.getOrNull()
        } ?: return@withContext null

        val release = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return@withContext null
        if (release["draft"]?.jsonPrimitive?.contentOrNull == "true") return@withContext null
        if (release["prerelease"]?.jsonPrimitive?.contentOrNull == "true") return@withContext null

        val tag = release["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val latest = tag.removePrefix("v").takeIf { it.isNotBlank() } ?: return@withContext null
        if (compareVersions(latest, BuildConfig.VERSION_NAME) <= 0) return@withContext null

        Available(
            versionName = latest,
            url = release["html_url"]?.jsonPrimitive?.contentOrNull ?: RELEASES_PAGE,
            notes = release["body"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        )
    }

    /**
     * Compares two dotted version strings numerically, so 1.1.10 correctly beats 1.1.9 where a
     * string comparison would not. A pre-release suffix ("1.2.0-beta.1") sorts *below* the release
     * it leads to, matching semver: anything after the first dash is stripped and, when the numeric
     * parts tie, the side carrying a suffix loses.
     *
     * Returns >0 when [a] is newer, <0 when older, 0 when they are the same release.
     */
    internal fun compareVersions(a: String, b: String): Int {
        fun parts(v: String) = v.substringBefore('-').split('.')
            .map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val left = parts(a)
        val right = parts(b)
        for (i in 0 until maxOf(left.size, right.size)) {
            val diff = (left.getOrElse(i) { 0 }) - (right.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        val leftPre = a.contains('-')
        val rightPre = b.contains('-')
        return when {
            leftPre == rightPre -> 0
            leftPre -> -1
            else -> 1
        }
    }

    /**
     * Posts the "update available" notification. No-op without the notification permission.
     *
     * Returns whether it actually reached the shade, because the caller records the version as
     * announced and must not do that for an attempt that silently failed — a run that could not
     * post has to be free to try again tomorrow rather than burning the one chance this version
     * gets.
     */
    fun notify(context: Context, available: Available): Boolean {
        if (!notificationsAllowed(context)) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.update_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = context.getString(R.string.update_channel_description) }
        )
        val intent = android.app.PendingIntent.getActivity(
            context,
            0,
            Intent(Intent.ACTION_VIEW, available.url.toUri()),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hki)
            .setContentTitle(context.getString(R.string.update_available_title, available.versionName))
            .setContentText(context.getString(R.string.update_available_body))
            .setContentIntent(intent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        // The permission can be revoked between the check above and this call.
        return try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * Mirrors an available update into HKI 7's own notification panel.
     *
     * The system notification is posted once per version and is gone once dismissed; this is the
     * copy that survives, and it carries a URI action so "see what changed" still works from the
     * panel days later. URI actions are repeatable by design, so the button keeps working however
     * often it is used.
     *
     * Safe to call on every check: the entry id is derived from the version, and
     * [recordUpdateNotification] leaves an already-listed version untouched rather than
     * resurrecting it. Pass [resurface] only for a check the reader asked for by hand.
     */
    suspend fun record(context: Context, available: Available, resurface: Boolean = false) {
        recordUpdateNotification(
            context,
            HKINotification(
                id = "hki7_update_${available.versionName}",
                title = context.getString(R.string.update_available_title, available.versionName),
                message = context.getString(R.string.update_available_body),
                timestamp = System.currentTimeMillis(),
                tag = UPDATE_NOTIFICATION_TAG,
                actions = listOf(
                    HKINotificationAction(
                        action = "URI",
                        title = context.getString(R.string.update_see_changes),
                        uri = available.url
                    )
                )
            ),
            resurface = resurface
        )
    }

    /** Drops the panel notice once this build is current again. See [clearUpdateNotifications]. */
    suspend fun clearRecorded(context: Context) = clearUpdateNotifications(context)

    /**
     * Sends the user wherever this install is allowed to update from: the Play listing for a Play
     * install, the GitHub release page otherwise.
     *
     * Deliberately does not download and launch an APK itself. That needs REQUEST_INSTALL_PACKAGES,
     * a permission Play restricts and which would apply to the Play build too — handing the release
     * page to the browser gets a sideloaded user to the same APK without putting the Play build at
     * risk.
     */
    fun openUpdate(context: Context, available: Available?) {
        when (installSource(context)) {
            InstallSource.PLAY -> AppUpdateGate.openPlayListing(context)
            InstallSource.SIDELOAD -> {
                val url = available?.url ?: RELEASES_PAGE
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, url.toUri())
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.onFailure { if (it is ActivityNotFoundException) AppUpdateGate.openPlayListing(context) }
            }
        }
    }
}
