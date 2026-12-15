package com.ta3.downloader

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * The quick check in the background: reads only the head of markiza.sk's episode list ([MarkizaScraper.fetchLatest])
 * and, when something broadcast since the last known list, merges it into the saved newest list, so the next app
 * open already shows it. No downloads, no notification — telling the user is a later step; this only keeps the
 * list current. A full sync (all pages, channel pages, the show archive) still happens in the app.
 *
 * WorkManager's periodic floor is 15 minutes, so that is the background cadence; while the app is open the
 * ViewModel polls the same check every five minutes.
 */
class MarkizaQuickWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        AppLogger.init(applicationContext)
        MarkizaScraper.init(applicationContext)
        return try {
            val known = ShowLists.of(applicationContext, MarkizaQuickWorkerKey) ?: run {
                AppLogger.d(TAG, "No saved Markíza list to compare against — the next full sync lays the baseline")
                return Result.success()
            }
            val fresh = MarkizaFeed.quickNew(known.map { it.url }.toSet())
            if (fresh.isEmpty()) return Result.success()
            val merged = inOrder(ShowLists.keepKnown(fresh, known) + known).distinctBy { it.url to it.showName }
            ShowLists.save(applicationContext, MarkizaQuickWorkerKey, merged)
            AppLogger.i(TAG, "Merged ${fresh.size} new episode(s) into the saved list (${merged.size} total)")
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // a missed check is picked up by the next period (or the next app open); never storm the site
            AppLogger.w(TAG, "Quick check failed, next period retries: ${e.message}")
            Result.success()
        }
    }

    companion object {
        private const val TAG = "MarkizaQuickWorker"
        const val WORK_NAME = "markiza_quick_check"

        /** Kept in step with the ViewModel's newest key for the Markíza feed. */
        fun sync(context: Context) {
            val request = PeriodicWorkRequestBuilder<MarkizaQuickWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request
            )
        }
    }
}

/** The saved newest list of the Markíza feed, as the ViewModel keeps it. */
internal const val MarkizaQuickWorkerKey = "newest:markiza"
