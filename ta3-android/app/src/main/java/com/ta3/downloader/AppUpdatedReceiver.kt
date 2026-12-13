package com.ta3.downloader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The app has just been updated: tidies up, and offers the way back in if the user was in it and tapped to update. */
class AppUpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        AppLogger.init(context)
        AppLogger.i("AppUpdated", "Updated to ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        UpdateManager.updated(context)
    }
}
