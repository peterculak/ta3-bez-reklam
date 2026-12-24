package com.ta3.downloader.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.MainActivity
import com.ta3.downloader.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class LargeWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (android.os.Build.VERSION.SDK_INT < 31) {
            update(context, appWidgetManager, appWidgetIds, null)
            return
        }
        // Android 12+: the cards go with the update itself. The launcher asks a RemoteViewsService for new cards only
        // now and then, so ⏸ never showed on the playing one.
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val items = WidgetData.items(context)
                val cards = android.widget.RemoteViews.RemoteCollectionItems.Builder()
                    .setHasStableIds(true)
                    .setViewTypeCount(1)
                    .apply { items.forEach { addItem(it.localPath.hashCode().toLong(), LargeCards.card(context, it)) } }
                    .build()
                update(context, appWidgetManager, appWidgetIds, cards)
            } catch (e: Exception) {
                android.util.Log.w("Widgets", "large widget update failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private fun update(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray, cards: RemoteViews.RemoteCollectionItems?) {
        for (id in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_large)
            if (cards != null && android.os.Build.VERSION.SDK_INT >= 31) {
                views.setRemoteAdapter(R.id.stack, cards)
            } else {
                val service = Intent(context, LargeWidgetService::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                service.data = Uri.parse(service.toUri(Intent.URI_INTENT_SCHEME))
                @Suppress("DEPRECATION") views.setRemoteAdapter(R.id.stack, service)
            }
            views.setEmptyView(R.id.stack, R.id.empty)
            val template = PendingIntent.getActivity(
                context, 0, Intent(context, WidgetActionActivity::class.java),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setPendingIntentTemplate(R.id.stack, template)
            views.setOnClickPendingIntent(
                R.id.empty,
                PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PendingIntent.FLAG_IMMUTABLE)
            )
            appWidgetManager.updateAppWidget(id, views)
        }
    }
}

class LargeWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Factory(applicationContext)

    private class Factory(private val context: Context) : RemoteViewsFactory {
        private var items: List<DownloadedFile> = emptyList()

        override fun onCreate() {}
        override fun onDataSetChanged() {
            items = runBlocking { WidgetData.items(context) }
        }
        override fun onDestroy() {}
        override fun getCount() = items.size

        override fun getViewAt(position: Int): RemoteViews =
            items.getOrNull(position)?.let { LargeCards.card(context, it) } ?: loadingView()

        private fun loadingView() = RemoteViews(context.packageName, R.layout.widget_large_loading)

        override fun getLoadingView(): RemoteViews = loadingView()
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int): Long = items.getOrNull(position)?.localPath?.hashCode()?.toLong() ?: position.toLong()
        override fun hasStableIds() = true
    }
}

/** One card of the large widget: picture, title, second line, ▶ or ⏸ (the video playing now). */
object LargeCards {
    fun card(context: Context, file: DownloadedFile): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_large_card)
        WidgetData.picture(context, file, 640, 360)?.let { views.setImageViewBitmap(R.id.picture, it) }
        views.setTextViewText(R.id.title, file.title)
        views.setTextViewText(R.id.line2, WidgetData.line2(file))
        views.setOnClickFillInIntent(R.id.card, fillIn(WidgetActionActivity.ACTION_OPEN, file))
        views.setOnClickFillInIntent(R.id.play, fillIn(WidgetActionActivity.ACTION_PLAY, file))
        views.setImageViewResource(R.id.play_icon, if (Widgets.isPlaying(file.localPath)) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
        return views
    }

    private fun fillIn(action: String, file: DownloadedFile) = Intent()
        .putExtra(WidgetActionActivity.EXTRA_PATH, file.localPath)
        .putExtra(WidgetActionActivity.EXTRA_ACTION, action)
        .setData(WidgetActionActivity.uri(action, file.localPath))
}
