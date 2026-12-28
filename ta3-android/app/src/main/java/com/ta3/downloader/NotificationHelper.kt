package com.ta3.downloader

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object NotificationHelper {

    const val CHANNEL_ID = "ta3_downloads"
    private const val CHANNEL_NAME = "Stiahnuté epizódy"
    private const val UPDATES_CHANNEL_ID = "app_updates"
    const val NOTIF_ID_FOREGROUND = 1002
    private const val NOTIF_ID_UPDATE = 1003
    private const val NOTIF_ID_UPDATED = 1004

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Keď sa stiahnu nové epizódy"
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    private fun notifyUpdate(context: Context, id: Int, title: String, text: String, action: String?) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(UPDATES_CHANNEL_ID, "Aktualizácie aplikácie", NotificationManager.IMPORTANCE_DEFAULT))
        val open = android.content.Intent(context, MainActivity::class.java).setAction(action ?: android.content.Intent.ACTION_MAIN)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val notif = NotificationCompat.Builder(context, UPDATES_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(android.app.PendingIntent.getActivity(
                context, id, open, android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            ))
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notif)
        } catch (_: SecurityException) {
        }
    }

    /** A new version waits for a tap; tapping this starts installing it. */
    fun notifyUpdateReady(context: Context) = notifyUpdate(
        context, NOTIF_ID_UPDATE, "Nová verzia aplikácie je pripravená", "Ťuknutím sa nainštaluje. Stiahnuté videá zostanú.", MainActivity.ACTION_UPDATE
    )

    /** The app closed for an update the user tapped: the way back into it. */
    fun notifyAppUpdated(context: Context) =
        notifyUpdate(context, NOTIF_ID_UPDATED, "Aplikácia je aktualizovaná", "Ťuknutím sa znova otvorí.", null)

    /** The app is open or updated: it says the rest itself. */
    fun clearUpdates(context: Context) = NotificationManagerCompat.from(context).run { cancel(NOTIF_ID_UPDATE); cancel(NOTIF_ID_UPDATED) }

    fun createForegroundInfo(context: Context, title: String, id: Int = NOTIF_ID_FOREGROUND): androidx.work.ForegroundInfo {
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setOngoing(true)
            .build()
        
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            androidx.work.ForegroundInfo(id, notif, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            androidx.work.ForegroundInfo(id, notif)
        }
    }
}

/** Whether the app's screen is open right now (set by MainActivity). While it is, downloads show their progress in the app and need no icon in the system tray. */
object AppVisible {
    @Volatile var isVisible = false
}

/**
 * The tray notification for a download/check run, but only while the app isn't on screen: the worker runs
 * quietly while the app is open and is promoted to foreground (icon in the tray) the moment the app closes
 * or the screen locks. [bar] gives what is downloading, shown live ([LiveProgress]); without it there is only [title].
 * Cancel the returned job when the run ends.
 */
fun CoroutineWorker.trayWatch(title: String, id: Int = NotificationHelper.NOTIF_ID_FOREGROUND, bar: () -> LiveProgress.Bar? = { null }): Job {
    val context = applicationContext
    NotificationHelper.createChannel(context)
    return kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default + kotlinx.coroutines.SupervisorJob()).launch {
        // a grace moment first: a worker started by the app opening (whose screen is about to resume) must not promote before it can tell
        delay(3_000)
        var promoted = false
        var shown: LiveProgress.Bar? = null
        while (isActive) {
            // also while the app is open, so that it knows how fast it goes
            val now = bar().takeIf { AppSettings(context).liveProgress }
            if (AppVisible.isVisible) shown = null
            else if (!promoted) {
                val info = if (now != null) LiveProgress.info(id, LiveProgress.notification(context, id, now)) else NotificationHelper.createForegroundInfo(context, title, id)
                runCatching { setForeground(info) }
                    .onFailure { AppLogger.w("NotificationHelper", "Tray promotion failed for '$title': ${it.message}"); return@launch }
                    .onSuccess { AppLogger.i("NotificationHelper", "Tray promoted for '$title'") }
                promoted = true
                shown = now
            } else if (now != shown) {
                if (now != null) LiveProgress.post(context, id, LiveProgress.notification(context, id, now))
                else LiveProgress.post(context, id, NotificationHelper.createForegroundInfo(context, title, id).notification)
                shown = now
            }
            delay(2_000)
        }
    }.also { job -> job.invokeOnCompletion { if (id != NotificationHelper.NOTIF_ID_FOREGROUND) LiveProgress.cancel(context, id) } }
}
