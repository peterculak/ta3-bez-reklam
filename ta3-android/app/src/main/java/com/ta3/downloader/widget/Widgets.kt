package com.ta3.downloader.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.ta3.downloader.R

object Widgets {
    /** The file the player is on (its path) and whether it is playing: the widgets show ⏸ on that video. */
    @Volatile var nowPath: String? = null
        private set
    @Volatile var nowPlaying: Boolean = false
        private set

    /** True when [path] is the file playing right now. */
    fun isPlaying(path: String) = nowPlaying && nowPath == java.io.File(path).absolutePath

    /** The player reports what it is on; the widgets are redrawn only when that changes. */
    fun notePlayer(context: Context, path: String?, playing: Boolean) {
        if (path == nowPath && playing == nowPlaying) return
        nowPath = path
        nowPlaying = playing
        runCatching { refresh(context) }.onFailure { android.util.Log.w("Widgets", "refresh failed", it) }
    }

    /** Tells both widgets and the "new episodes" notification that the downloads or the player changed. Does nothing for those that aren't there. */
    fun refresh(context: Context) {
        DownloadNews.refresh(context)
        val manager = AppWidgetManager.getInstance(context)
        val large = manager.getAppWidgetIds(ComponentName(context, LargeWidgetProvider::class.java))
        if (large.isNotEmpty()) {
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                context.sendBroadcast(Intent(context, LargeWidgetProvider::class.java).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, large))
            } else {
                @Suppress("DEPRECATION") manager.notifyAppWidgetViewDataChanged(large, R.id.stack)
            }
        }
        val small = manager.getAppWidgetIds(ComponentName(context, SmallWidgetProvider::class.java))
        if (small.isNotEmpty()) {
            context.sendBroadcast(Intent(context, SmallWidgetProvider::class.java).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, small))
        }
    }
}
