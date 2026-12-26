package com.ta3.downloader.widget

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.ta3.downloader.AppLogger
import com.ta3.downloader.DownloadManager
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.NotificationHelper
import com.ta3.downloader.R
import com.ta3.downloader.isCached
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The "new episodes" notification: a card with the episode's picture and ▶, and with more of them ‹ › to go through the
 * cards (a sideways swipe on a notification is Android's own: it dismisses it). Episodes that come while it is still
 * there join it, newest first.
 */
object DownloadNews {
    /** Not 1001: that is the player's own notification (media3's default), and they would replace each other. */
    private const val NOTIF_ID = 1010
    private const val MAX = 20
    private const val KEY_URLS = "urls"
    private const val KEY_AT = "at"
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val lock = Mutex()

    private fun prefs(context: Context) = context.getSharedPreferences("download_news", Context.MODE_PRIVATE)
    private fun urls(context: Context) = prefs(context).getString(KEY_URLS, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    private fun isShown(context: Context) =
        context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == NOTIF_ID }

    /** Announces the episodes just downloaded (their addresses). */
    suspend fun announce(context: Context, episodeUrls: List<String>) = lock.withLock {
        val before = if (isShown(context)) urls(context) else emptyList()
        prefs(context).edit().putString(KEY_URLS, join(episodeUrls, before).joinToString("\n")).putInt(KEY_AT, 0).apply()
        show(context, alert = true)
    }

    /** [fresh] before those already announced, each once. */
    internal fun join(fresh: List<String>, before: List<String>) = (fresh + before).distinctBy(DownloadManager::recordingKey).take(MAX)

    /** "Nová epizóda", "3 nové epizódy", "5 nových epizód". */
    internal fun countText(n: Int) = when (n) {
        1 -> "Nová epizóda"
        in 2..4 -> "$n nové epizódy"
        else -> "$n nových epizód"
    }

    /** Draws it again, silently, while it is there: the player started or stopped, or a file was deleted. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        if (urls(app).isEmpty()) return
        scope.launch { lock.withLock { if (isShown(app)) show(app, alert = false) else forget(app) } }
    }

    /** The episode was opened: announced on its own it is news no more; among others it stays, they are still to be seen. */
    fun opened(context: Context, file: DownloadedFile) {
        val app = context.applicationContext
        scope.launch {
            lock.withLock {
                val only = urls(app).singleOrNull() ?: return@withLock
                if (DownloadManager.recordingKey(only) != DownloadManager.recordingKey(file.episodeUrl)) return@withLock
                NotificationManagerCompat.from(app).cancel(NOTIF_ID)
                forget(app)
            }
        }
    }

    internal suspend fun page(context: Context, to: Int) = lock.withLock {
        prefs(context).edit().putInt(KEY_AT, to).apply()
        if (isShown(context)) show(context, alert = false)
    }

    internal fun forget(context: Context) = prefs(context).edit().clear().apply()

    private suspend fun show(context: Context, alert: Boolean) {
        val registry = DownloadManager(context).loadRegistry().filter { !it.isCached() }
        // by address, not by file: a sound file replaced by its video is still the same episode
        val files = urls(context).mapNotNull { url ->
            val key = DownloadManager.recordingKey(url)
            registry.firstOrNull { DownloadManager.recordingKey(it.episodeUrl) == key }
        }
        val manager = NotificationManagerCompat.from(context)
        if (files.isEmpty()) {
            manager.cancel(NOTIF_ID)
            forget(context)
            return
        }
        try {
            manager.notify(NOTIF_ID, build(context, files, prefs(context).getInt(KEY_AT, 0).coerceIn(files.indices), alert))
        } catch (_: SecurityException) {
            // notifications aren't allowed
        } catch (e: Exception) {
            AppLogger.w("DownloadNews", "Notification failed: ${e.message}")
        }
    }

    private fun build(context: Context, files: List<DownloadedFile>, at: Int, alert: Boolean): Notification {
        NotificationHelper.createChannel(context)
        val file = files[at]
        val several = files.size > 1
        val title = if (several) countText(files.size) else file.title
        val text = if (several) files.joinToString(", ") { it.title } else WidgetData.line2(file)
        return NotificationCompat.Builder(context, NotificationHelper.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_episode)
            .setColor(context.getColor(R.color.notification_accent))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(folded(context, title, text, file))
            .setCustomBigContentView(card(context, files, at))
            .setContentIntent(action(context, WidgetActionActivity.ACTION_OPEN, file))
            .setDeleteIntent(broadcast(context, DownloadNewsReceiver.ACTION_DISMISSED, 0))
            // with more of them the others are still to be seen
            .setAutoCancel(!several)
            .setOnlyAlertOnce(!alert)
            .build()
    }

    private fun folded(context: Context, title: String, text: String, file: DownloadedFile): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.notification_episode_small)
        views.setTextViewText(R.id.title, title)
        views.setTextViewText(R.id.line2, text)
        val picture = WidgetData.picture(context, file, 320, 180)
        if (picture != null) views.setImageViewBitmap(R.id.picture, picture) else views.setViewVisibility(R.id.picture, View.GONE)
        return views
    }

    private fun card(context: Context, files: List<DownloadedFile>, at: Int): RemoteViews {
        val file = files[at]
        val views = RemoteViews(context.packageName, R.layout.notification_episode)
        WidgetData.picture(context, file, 640, 360)?.let { views.setImageViewBitmap(R.id.picture, it) }
        views.setTextViewText(R.id.title, file.title)
        views.setTextViewText(R.id.line2, WidgetData.line2(file))
        views.setImageViewResource(R.id.play_icon, if (Widgets.isPlaying(file.localPath)) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
        views.setOnClickPendingIntent(R.id.card, action(context, WidgetActionActivity.ACTION_OPEN, file))
        views.setOnClickPendingIntent(R.id.play, action(context, WidgetActionActivity.ACTION_PLAY, file))
        if (files.size > 1) {
            views.setViewVisibility(R.id.pager, View.VISIBLE)
            views.setTextViewText(R.id.count, "${at + 1} / ${files.size}")
            // round and round, so neither arrow is ever dead
            views.setOnClickPendingIntent(R.id.prev, broadcast(context, DownloadNewsReceiver.ACTION_PAGE, (at - 1).mod(files.size)))
            views.setOnClickPendingIntent(R.id.next, broadcast(context, DownloadNewsReceiver.ACTION_PAGE, (at + 1).mod(files.size)))
        }
        return views
    }

    private fun action(context: Context, action: String, file: DownloadedFile): PendingIntent = PendingIntent.getActivity(
        context, NOTIF_ID,
        Intent(context, WidgetActionActivity::class.java)
            .putExtra(WidgetActionActivity.EXTRA_PATH, file.localPath)
            .putExtra(WidgetActionActivity.EXTRA_ACTION, action)
            .setData(WidgetActionActivity.uri(action, file.localPath)),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun broadcast(context: Context, action: String, to: Int): PendingIntent = PendingIntent.getBroadcast(
        context, to,
        Intent(context, DownloadNewsReceiver::class.java).setAction(action).putExtra(DownloadNewsReceiver.EXTRA_TO, to)
            // a tap waits for its card: ahead of the background broadcasts
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
}

/** ‹ › on the notification, and its dismissal. */
class DownloadNewsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_DISMISSED -> DownloadNews.forget(context)
            ACTION_PAGE -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        DownloadNews.page(context.applicationContext, intent.getIntExtra(EXTRA_TO, 0))
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_PAGE = "com.ta3.downloader.NEWS_PAGE"
        const val ACTION_DISMISSED = "com.ta3.downloader.NEWS_DISMISSED"
        const val EXTRA_TO = "to"
    }
}
