package com.ta3.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import java.util.concurrent.ConcurrentHashMap

/**
 * Downloads as Android 16's Live Updates: a bar on the locked screen and the percent by the clock, one for each download
 * in the phone and one for the Raspberry Pi. An older Android has them as ordinary notifications with a bar.
 */
object LiveProgress {
    private const val CHANNEL_ID = "live_downloads"
    private const val TAG = "LiveProgress"
    const val ID_PI = 1006
    private const val PHONE_COLOR = 0xFFFF0033.toInt()
    private const val PI_COLOR = 0xFF3EA6FF.toInt()

    /** [progress] is null until something has come. */
    data class Bar(val title: String, val progress: Float?, val text: String, val onPi: Boolean = false)

    /** Downloads whose own worker shows them; the automatic run shows the others. */
    val owned: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun idOf(url: String) = 0x60000000 or (url.hashCode() and 0xFFFFFF)

    /** How long is left, from how fast it went lately. */
    class Eta {
        private val seen = ArrayDeque<Pair<Long, Float>>()
        fun minutes(progress: Float, now: Long): Int? {
            if (seen.isNotEmpty() && progress < seen.last().second) seen.clear()
            seen.addLast(now to progress)
            while (now - seen.first().first > WINDOW_MS) seen.removeFirst()
            val (t, p) = seen.first()
            if (now - t < 20_000 || progress <= p) return null
            return Math.ceil((1.0 - progress) / (progress - p) * (now - t) / 60_000).toInt().coerceAtLeast(1)
        }
        private companion object { const val WINDOW_MS = 180_000L }
    }

    fun text(where: String, progress: Float?, minutes: Int?, waiting: Int = 0): String = listOfNotNull(
        where, progress?.let { "${(it * 100).toInt()} %" },
        minutes?.let { if (it < 60) "ešte $it min" else "ešte ${it / 60} h ${it % 60} min" },
        waiting.takeIf { it > 0 }?.let { "čaká: $it" }
    ).joinToString(" · ")

    /** The downloads of the phone that no worker of their own shows, together. */
    fun others(eta: Eta): Bar? {
        val all = DownloadStateTracker.activeDownloads.value.values.filter { it.status == DownloadStatus.DOWNLOADING && it.note == null && it.episode.url !in owned }
        if (all.isEmpty()) return null
        val p = all.map { it.progress }.average().toFloat()
        return Bar(all.singleOrNull()?.episode?.title ?: "Sťahujú sa videá: ${all.size}", p, text("V telefóne", p, eta.minutes(p, System.currentTimeMillis())))
    }

    /** What the Pi downloads; null when nothing does. */
    fun pi(films: List<PiLink.Film>, eta: Eta): Bar? {
        val running = films.filter { it.running }
        val f = running.firstOrNull { it.state == "downloading" } ?: running.firstOrNull() ?: return null
        val p = f.progress.takeIf { it > 0f }
        return Bar(com.ta3.downloader.ui.filmTitle(f), p, text("Na Raspberry", p, p?.let { eta.minutes(it, System.currentTimeMillis()) }, running.size - 1), onPi = true)
    }

    fun notification(context: Context, id: Int, bar: Bar): Notification {
        val nm = context.getSystemService(NotificationManager::class.java)
        // silent, but not of low importance: those can be hidden on the locked screen
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Priebeh sťahovania", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Ukazovateľ priebehu na zamknutej obrazovke"
            setSound(null, null); enableVibration(false); setShowBadge(false)
        })
        val open = Intent(context, MainActivity::class.java)
            .setAction(if (bar.onPi) MainActivity.ACTION_OPEN_RASPBERRY else MainActivity.ACTION_OPEN_DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val percent = ((bar.progress ?: 0f) * 100).toInt().coerceIn(0, 100)
        val color = if (bar.onPi) PI_COLOR else PHONE_COLOR
        if (Build.VERSION.SDK_INT < 36) return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(bar.title).setContentText(bar.text)
            .setProgress(100, percent, bar.progress == null).setContentIntent(tap).setColor(color)
            .setOngoing(true).setOnlyAlertOnce(true).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).build()
        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(bar.title).setContentText(bar.text)
            .setStyle(Notification.ProgressStyle().addProgressSegment(Notification.ProgressStyle.Segment(100).setColor(color))
                .setProgress(percent).setProgressIndeterminate(bar.progress == null))
            .setContentIntent(tap).setColor(color).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .apply { if (bar.progress != null) setShortCriticalText("$percent %") }
            // setRequestPromotedOngoing, which the SDK the app is built with doesn't have yet
            .addExtras(android.os.Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
            .build().also {
                if (!it.hasPromotableCharacteristics() || !nm.canPostPromotedNotifications())
                    AppLogger.w(TAG, "Not live: fits=${it.hasPromotableCharacteristics()} allowed=${nm.canPostPromotedNotifications()}")
            }
    }

    fun info(id: Int, n: Notification) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ForegroundInfo(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(id, n)

    fun post(context: Context, id: Int, n: Notification) = try {
        context.getSystemService(NotificationManager::class.java).notify(id, n)
    } catch (_: SecurityException) { }

    fun cancel(context: Context, id: Int) = context.getSystemService(NotificationManager::class.java).cancel(id)

    /** The app is on screen and shows all of it itself. */
    fun hide(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.activeNotifications.filter { it.notification.channelId == CHANNEL_ID }.forEach { nm.cancel(it.id) }
    }
}
