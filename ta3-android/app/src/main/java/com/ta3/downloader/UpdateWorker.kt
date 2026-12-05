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
        private const val PERIODIC = "ta3_update_periodic"
        private const val ONCE = "ta3_update_once"
        private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Enable or disable the periodic check according to the setting (cheap; safe to call on every start). */
        fun sync(context: Context) {
            val wm = WorkManager.getInstance(context)
            if (AppSettings(context).autoUpdateEnabled) {
                val req = PeriodicWorkRequestBuilder<UpdateWorker>(6, TimeUnit.HOURS).setConstraints(constraints).build()
                wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
            } else {
                wm.cancelUniqueWork(PERIODIC)
                wm.cancelUniqueWork(ONCE)
            }
        }

        /** Run one check right now (app start). No-op when auto-update is off. */
        fun runNow(context: Context) {
            if (!AppSettings(context).autoUpdateEnabled) return
            val req = OneTimeWorkRequestBuilder<UpdateWorker>().setConstraints(constraints).build()
            WorkManager.getInstance(context).enqueueUniqueWork(ONCE, ExistingWorkPolicy.KEEP, req)
        }
    }
}
