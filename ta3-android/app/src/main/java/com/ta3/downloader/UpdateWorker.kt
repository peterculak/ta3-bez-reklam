package com.ta3.downloader

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

/** Periodically checks GitHub Releases and installs a newer version when auto-update is on. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        AppLogger.init(applicationContext)
        val settings = AppSettings(applicationContext)
        AppLogger.isEnabled = settings.loggingEnabled
        if (!settings.autoUpdateEnabled) return Result.success()
        UpdateManager.checkAndInstall(applicationContext)
        return Result.success()
    }

    companion object {
        const val CHECK_INTERVAL_HOURS = 24L
        private const val PERIODIC = "ta3_update_periodic"
        private const val ONCE = "ta3_update_once"
        private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Enable or disable the periodic check according to the setting (cheap; safe to call on every start). */
        fun sync(context: Context) {
            val wm = WorkManager.getInstance(context)
            if (AppSettings(context).autoUpdateEnabled) {
                val req = PeriodicWorkRequestBuilder<UpdateWorker>(CHECK_INTERVAL_HOURS, TimeUnit.HOURS).setConstraints(constraints).build()
                // KEEP on normal starts (UPDATE would restart the period); UPDATE only when the interval changed,
                // so devices that had an older schedule queued (e.g. 6 h) pick up the new one.
                val prefs = context.getSharedPreferences("ta3_settings", Context.MODE_PRIVATE)
                val changed = prefs.getLong("update_periodic_hours", 0L) != CHECK_INTERVAL_HOURS
                wm.enqueueUniquePeriodicWork(PERIODIC, if (changed) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req)
                if (changed) prefs.edit().putLong("update_periodic_hours", CHECK_INTERVAL_HOURS).apply()
            } else {
                wm.cancelUniqueWork(PERIODIC)
                wm.cancelUniqueWork(ONCE)
            }
        }

        /** True when the last check is older than the check interval (or there was none). */
        fun isCheckDue(lastCheckMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
            nowMs - lastCheckMs >= TimeUnit.HOURS.toMillis(CHECK_INTERVAL_HOURS)

        /** Check on app start, at most once per interval. No-op when auto-update is off. */
        fun runNow(context: Context) {
            val settings = AppSettings(context)
            if (!settings.autoUpdateEnabled || !isCheckDue(settings.lastUpdateCheckMs)) return
            val req = OneTimeWorkRequestBuilder<UpdateWorker>().setConstraints(constraints).build()
            WorkManager.getInstance(context).enqueueUniqueWork(ONCE, ExistingWorkPolicy.KEEP, req)
        }
    }
}
