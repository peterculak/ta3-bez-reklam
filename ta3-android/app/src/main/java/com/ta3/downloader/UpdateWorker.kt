package com.ta3.downloader

import android.content.Context
import android.net.ConnectivityManager
import androidx.work.*
import java.util.concurrent.TimeUnit

/**
 * The automatic part of updating: looks for a newer release, downloads it over Wi-Fi and installs it once the app isn't
 * in use. With [KEY_INSTALL] it only does the last.
 */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        AppLogger.init(applicationContext)
        val settings = AppSettings(applicationContext)
        AppLogger.isEnabled = settings.loggingEnabled
        if (!settings.autoUpdateEnabled) return Result.success()
        if (!inputData.getBoolean(KEY_INSTALL, false)) {
            val info = UpdateManager.checkForUpdate(applicationContext)
            if (info != null && !UpdateManager.isReady(info)) {
                if (applicationContext.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) {
                    whenOnWifi(applicationContext)
                    return Result.success()
                }
                UpdateManager.prepare(applicationContext, info)
            }
        }
        // in use: leaving the app plans it (UpdateManager.start); playing or downloading: asked again in a while
        if (UpdateManager.installQuietly(applicationContext) == Busy.WORKING) installSoon(applicationContext, RETRY_MINUTES)
        return Result.success()
    }

    companion object {
        const val CHECK_INTERVAL_HOURS = 3L
        /** Opening the app looks for a new version, unless that was done so recently. */
        const val OPEN_INTERVAL_MINUTES = 15L
        private const val RETRY_MINUTES = 15L
        /** Away from the app this long: not just a look at something else. */
        private const val LEFT_MINUTES = 2L
        private const val KEY_INSTALL = "install_only"
        private const val PERIODIC = "ta3_update_periodic"
        private const val ONCE = "ta3_update_once"
        private const val ON_WIFI = "ta3_update_wifi"
        private const val INSTALL = "ta3_update_install"
        private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Enable or disable the periodic check according to the setting (cheap; safe to call on every start). */
        fun sync(context: Context) {
            val wm = WorkManager.getInstance(context)
            if (AppSettings(context).autoUpdateEnabled) {
                val req = PeriodicWorkRequestBuilder<UpdateWorker>(CHECK_INTERVAL_HOURS, TimeUnit.HOURS).setConstraints(constraints).build()
                // KEEP on normal starts (UPDATE would restart the period); UPDATE only when the interval changed,
                // so devices that had an older schedule queued (e.g. 24 h) pick up the new one.
                val prefs = context.getSharedPreferences("ta3_settings", Context.MODE_PRIVATE)
                val changed = prefs.getLong("update_periodic_hours", 0L) != CHECK_INTERVAL_HOURS
                wm.enqueueUniquePeriodicWork(PERIODIC, if (changed) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req)
                if (changed) prefs.edit().putLong("update_periodic_hours", CHECK_INTERVAL_HOURS).apply()
            } else {
                for (name in listOf(PERIODIC, ONCE, ON_WIFI, INSTALL)) wm.cancelUniqueWork(name)
            }
        }

        /** True when the last check is older than [OPEN_INTERVAL_MINUTES] (or there was none). */
        fun isCheckDue(lastCheckMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
            nowMs - lastCheckMs >= TimeUnit.MINUTES.toMillis(OPEN_INTERVAL_MINUTES)

        /** Check when the app is opened. No-op when auto-update is off. */
        fun runNow(context: Context) {
            val settings = AppSettings(context)
            if (!settings.autoUpdateEnabled || !isCheckDue(settings.lastUpdateCheckMs)) return
            val req = OneTimeWorkRequestBuilder<UpdateWorker>().setConstraints(constraints).build()
            WorkManager.getInstance(context).enqueueUniqueWork(ONCE, ExistingWorkPolicy.KEEP, req)
        }

        private fun whenOnWifi(context: Context) {
            val req = OneTimeWorkRequestBuilder<UpdateWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()).build()
            // a run that is this very one waits for Wi-Fi again
            WorkManager.getInstance(context).enqueueUniqueWork(ON_WIFI, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }

        /** The app was left: a downloaded version may go in, if the user stays away. */
        fun appLeft(context: Context) = installSoon(context, LEFT_MINUTES, ExistingWorkPolicy.REPLACE)
        fun appOpened(context: Context) { WorkManager.getInstance(context).cancelUniqueWork(INSTALL) }

        private fun installSoon(context: Context, minutes: Long, policy: ExistingWorkPolicy = ExistingWorkPolicy.APPEND_OR_REPLACE) {
            val req = OneTimeWorkRequestBuilder<UpdateWorker>().setInputData(workDataOf(KEY_INSTALL to true))
                .setInitialDelay(minutes, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniqueWork(INSTALL, policy, req)
        }
    }
}
