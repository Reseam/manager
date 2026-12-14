package app.reseam.manager.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import app.reseam.manager.R
import app.reseam.manager.data.CrashReport
import app.reseam.manager.data.PatchedApp
import app.reseam.manager.resources.Res
import app.reseam.manager.resources.notify_crash_body
import app.reseam.manager.resources.notify_crash_title
import java.util.Locale
import org.jetbrains.compose.resources.getString

internal const val ProgressChannel = "progress"
internal const val ResultChannel = "runs"
internal const val UpdatesChannel = "updates"
internal const val CrashesChannel = "crashes"

internal const val ResultNotificationId = 1
internal const val ProgressNotificationId = 2
internal const val ManagerUpdateNotificationId = 3
internal const val AppUpdatesNotificationId = 4

/** Tagged with the build's package, so each app shows its latest crash. */
internal const val CrashNotificationId = 5

/** Patching shows progress quietly; results of the user's own runs, updates found in the background and crashes of patched apps can each be muted. */
fun createNotificationChannels(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    // The app's language can differ from the device's, which is all the context's own resources know.
    val localized = context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.getDefault()) })
    checkNotNull(context.getSystemService<NotificationManager>()).createNotificationChannels(
        listOf(
            NotificationChannel(ProgressChannel, localized.getString(R.string.notification_channel_progress), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(ResultChannel, localized.getString(R.string.notification_channel_runs), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(UpdatesChannel, localized.getString(R.string.notification_channel_updates), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CrashesChannel, localized.getString(R.string.notification_channel_crashes), NotificationManager.IMPORTANCE_DEFAULT),
        ),
    )
}

/** Opens Manager and starts every update it found. */
const val UpdateAppsAction = "app.reseam.manager.action.UPDATE_APPS"

internal fun updateApps(context: Context): PendingIntent = launchManager(context) { setAction(UpdateAppsAction) }

/** Opens Manager and installs the Manager update it downloaded. */
const val UpdateManagerAction = "app.reseam.manager.action.UPDATE_MANAGER"

internal fun updateManager(context: Context): PendingIntent = launchManager(context) { setAction(UpdateManagerAction) }

const val ShowCrashAction = "app.reseam.manager.action.SHOW_CRASH"
const val CrashIdExtra = "app.reseam.manager.extra.CRASH_ID"

internal fun showCrash(context: Context, id: String): PendingIntent =
    launchManager(context, id.hashCode()) { setAction(ShowCrashAction).putExtra(CrashIdExtra, id) }

internal fun openManager(context: Context): PendingIntent = launchManager(context) { this }

private fun launchManager(context: Context, requestCode: Int = 0, intent: Intent.() -> Intent): PendingIntent = PendingIntent.getActivity(
    context,
    requestCode,
    checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName)).intent(),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

internal suspend fun Context.notifyCrash(app: PatchedApp, report: CrashReport) {
    val notifications = NotificationManagerCompat.from(this)
    if (!notifications.areNotificationsEnabled()) return
    val notification = NotificationCompat.Builder(this, CrashesChannel)
        .setSmallIcon(R.drawable.ic_launcher_foreground)
        .setContentTitle(getString(Res.string.notify_crash_title, app.name))
        .setContentText(report.headline.ifEmpty { getString(Res.string.notify_crash_body) })
        .setContentIntent(showCrash(this, report.id))
        .setAutoCancel(true)
        .build()
    notifications.notify(app.packageName, CrashNotificationId, notification)
}
