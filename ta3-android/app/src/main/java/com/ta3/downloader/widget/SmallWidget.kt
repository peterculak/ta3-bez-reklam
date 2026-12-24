package com.ta3.downloader.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.MainActivity
import com.ta3.downloader.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmallWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val items = WidgetData.items(context)
                for (id in appWidgetIds) update(context, appWidgetManager, id, items, delta = 0)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_PAGE) {
            val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            val delta = intent.getIntExtra(EXTRA_DELTA, 0)
            if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    update(context, AppWidgetManager.getInstance(context), id, WidgetData.items(context), delta)
                } finally {
                    pending.finish()
                }
            }
            return
        }
        super.onReceive(context, intent)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        prefs(context).edit().apply { appWidgetIds.forEach { remove("page_$it") } }.apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    private fun update(context: Context, manager: AppWidgetManager, id: Int, items: List<DownloadedFile>, delta: Int) {
        val pages = maxOf(1, (items.size + SLOTS - 1) / SLOTS)
        val page = (prefs(context).getInt("page_$id", 0) + delta).coerceIn(0, pages - 1)
        prefs(context).edit().putInt("page_$id", page).apply()

        val views = RemoteViews(context.packageName, R.layout.widget_small)
        if (items.isEmpty()) {
            views.setViewVisibility(R.id.row, View.GONE)
            views.setViewVisibility(R.id.empty, View.VISIBLE)
            views.setOnClickPendingIntent(
                R.id.empty,
                PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PendingIntent.FLAG_IMMUTABLE)
            )
            manager.updateAppWidget(id, views)
            return
        }
        views.setViewVisibility(R.id.row, View.VISIBLE)
        views.setViewVisibility(R.id.empty, View.GONE)
        views.setViewVisibility(R.id.prev, if (page > 0) View.VISIBLE else View.INVISIBLE)
        views.setViewVisibility(R.id.next, if (page < pages - 1) View.VISIBLE else View.INVISIBLE)
        views.setOnClickPendingIntent(R.id.prev, pagePending(context, id, -1))
        views.setOnClickPendingIntent(R.id.next, pagePending(context, id, 1))

        val slotIds = intArrayOf(R.id.slot0, R.id.slot1, R.id.slot2)
        val pictureIds = intArrayOf(R.id.picture0, R.id.picture1, R.id.picture2)
        val playIds = intArrayOf(R.id.play0, R.id.play1, R.id.play2)
        val titleIds = intArrayOf(R.id.title0, R.id.title1, R.id.title2)
        val iconIds = intArrayOf(R.id.play_icon0, R.id.play_icon1, R.id.play_icon2)
        for (n in 0 until SLOTS) {
            val file = items.getOrNull(page * SLOTS + n)
            if (file == null) {
                views.setViewVisibility(slotIds[n], View.INVISIBLE)
                continue
            }
            views.setViewVisibility(slotIds[n], View.VISIBLE)
            WidgetData.picture(context, file, 320, 180)?.let { views.setImageViewBitmap(pictureIds[n], it) }
            views.setTextViewText(titleIds[n], file.title)
            views.setImageViewResource(iconIds[n], if (Widgets.isPlaying(file.localPath)) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
            views.setOnClickPendingIntent(slotIds[n], actionPending(context, id * 100 + n * 2, WidgetActionActivity.ACTION_OPEN, file))
            views.setOnClickPendingIntent(playIds[n], actionPending(context, id * 100 + n * 2 + 1, WidgetActionActivity.ACTION_PLAY, file))
        }
        manager.updateAppWidget(id, views)
    }

    private fun actionPending(context: Context, requestCode: Int, action: String, file: DownloadedFile): PendingIntent {
        val intent = Intent(context, WidgetActionActivity::class.java)
            .putExtra(WidgetActionActivity.EXTRA_PATH, file.localPath)
            .putExtra(WidgetActionActivity.EXTRA_ACTION, action)
            .setData(WidgetActionActivity.uri(action, file.localPath))
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun pagePending(context: Context, id: Int, delta: Int): PendingIntent {
        val intent = Intent(context, SmallWidgetProvider::class.java).setAction(ACTION_PAGE)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).putExtra(EXTRA_DELTA, delta)
            .setData(android.net.Uri.parse("ta3widget://page/$id/$delta"))
        return PendingIntent.getBroadcast(context, id * 100 + (if (delta < 0) 90 else 91), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        const val ACTION_PAGE = "com.ta3.downloader.WIDGET_PAGE"
        const val EXTRA_DELTA = "delta"
        private const val SLOTS = 3
    }
}
