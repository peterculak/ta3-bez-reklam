package com.ta3.downloader

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

object NotificationHelper {

    private const val CHANNEL_ID = "ta3_downloads"
    private const val CHANNEL_NAME = "TA3 Downloads"
    private const val NOTIF_ID_DOWNLOAD_DONE = 1001
    private const val NOTIF_ID_UPDATE = 1003
    private const val NOTIF_ID_UPDATED = 1004

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifies when new TA3 episodes are downloaded"
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    fun notifyDownloadsComplete(context: Context, count: Int, showNames: List<String>) {
        val title = if (count == 1) "TA3: 1 new episode downloaded"
                    else "TA3: $count new episodes downloaded"
        val body = showNames.distinct().joinToString(", ")

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID_DOWNLOAD_DONE, notif)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted — silently skip
        }
    }

    fun notifyUpdateReady(context: Context, versionName: String, confirmIntent: android.app.PendingIntent) {
        createChannel(context)
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("TA3: update $versionName is ready")
            .setContentText("Tap to install")
            .setContentIntent(confirmIntent)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID_UPDATE, notif)
        } catch (_: SecurityException) {
        }
    }

    fun notifyAppUpdated(context: Context, versionName: String) {
        createChannel(context)
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            android.app.PendingIntent.getActivity(context, 0, it, android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        }
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("TA3 Downloader updated")
            .setContentText("Now running version $versionName")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID_UPDATED, notif)
        } catch (_: SecurityException) {
        }
    }

    fun createForegroundInfo(context: Context, title: String): androidx.work.ForegroundInfo {
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setOngoing(true)
            .build()
        
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            androidx.work.ForegroundInfo(1002, notif, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            androidx.work.ForegroundInfo(1002, notif)
        }
    }
}
