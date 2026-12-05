package com.ta3.downloader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Tells the user the app has just been updated (and clears any pending "update ready" notification). */
class AppUpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        AppLogger.init(context)
        AppLogger.i("AppUpdated", "Updated to ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        NotificationHelper.notifyAppUpdated(context, BuildConfig.VERSION_NAME)
    }
}
