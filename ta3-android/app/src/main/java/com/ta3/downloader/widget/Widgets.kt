package com.ta3.downloader.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.ta3.downloader.R

object Widgets {
    /** Tells both widgets the list of downloads changed. Does nothing when the user has no such widget. */
    fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val large = manager.getAppWidgetIds(ComponentName(context, LargeWidgetProvider::class.java))
        if (large.isNotEmpty()) manager.notifyAppWidgetViewDataChanged(large, R.id.stack)
        val small = manager.getAppWidgetIds(ComponentName(context, SmallWidgetProvider::class.java))
        if (small.isNotEmpty()) {
            context.sendBroadcast(Intent(context, SmallWidgetProvider::class.java).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, small))
        }
    }
}
