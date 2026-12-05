package com.ta3.downloader

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller

/** Receives the result of the self-update install session. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
        val versionName = intent.getStringExtra("version_name") ?: ""
        AppLogger.i("UpdateInstall", "status=$status message=$message")
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android wants a tap (always for the first update, sometimes later). Open the dialog if the app is
                // on screen, otherwise leave a notification the user can tap.
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (UpdateManager.appVisible) {
                    context.startActivity(confirm)
                } else {
                    val pi = PendingIntent.getActivity(context, 0, confirm, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    NotificationHelper.notifyUpdateReady(context, versionName, pi)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> { /* the process is replaced by the new version */ }
            else -> UpdateManager.reportInstallFailure(message.ifBlank { "code $status" })
        }
    }
}
