package com.ta3.downloader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller

/** What Android says about an install session of [UpdateManager]. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
        val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        AppLogger.i("UpdateInstall", "session=$session status=$status message=$message")
        if (session != AppSettings(context).updateSession) return // one given up for a newer try
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                UpdateManager.needsTap(context, session, confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> { /* told to the new version: [AppUpdatedReceiver] */ }
            else -> UpdateManager.installFailed(context, message)
        }
    }
}
