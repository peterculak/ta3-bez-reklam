package com.ta3.downloader

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
 * The feeds' quick checks in the background: each feed's head of its site ([NewestFeed.quickNew]) against the
 * saved newest list, merged back into it when something is new, so the next app open already shows it. No
 * downloads, no notification — telling the user is a later step; this only keeps the lists current. A full sync
 * (every page, the show archives) still happens in the app.
 *
 * WorkManager's periodic floor is 15 minutes, so that is the background cadence; while the app is open the
 * ViewModel polls the same checks every five minutes. Markíza's head is a page or two; the others read
 * more (STVR every archive chunk, ~100 reads, JOJ and JOJ24 each show), so on a metered connection they are skipped while
 * Wi-Fi-only downloading is on.
 */
class FeedQuickWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        AppLogger.init(applicationContext)
        MarkizaScraper.init(applicationContext)
        StvScraper.init(applicationContext)
        val settings = AppSettings(applicationContext)
        val metered = isMetered(applicationContext)
        for (feed in FEEDS) {
            try {
                val key = "newest:${feed.key}"
                val known = ShowLists.of(applicationContext, key)
                if (known == null) {
                    AppLogger.d(TAG, "No saved ${feed.title} list to compare against — the next full sync lays the baseline")
                    continue
                }
                if ((feed !== MarkizaFeed) && settings.wifiOnlyDownload && metered) {
                    AppLogger.d(TAG, "Metered connection and Wi-Fi-only is on — ${feed.title} quick check skipped")
                    continue
                }
                val fresh = feed.quickNew(known)
                if (fresh.isEmpty()) continue
                val merged = mergeQuick(feed, known, ShowLists.keepKnown(fresh, known))
                ShowLists.save(applicationContext, key, merged)
                AppLogger.i(TAG, "${feed.title}: merged ${fresh.size} new episode(s) into the saved list (${merged.size} total)")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // a missed check is picked up by the next period (or the next app open); never storm the site
                AppLogger.w(TAG, "${feed.title} quick check failed, next period retries: ${e.message}")
            }
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "FeedQuickWorker"
        const val WORK_NAME = "feed_quick_check"
        /** The Markíza-only predecessor's work, cancelled so it does not linger under a class that is gone. */
        private const val OLD_WORK_NAME = "markiza_quick_check"

        fun sync(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(OLD_WORK_NAME)
            val request = PeriodicWorkRequestBuilder<FeedQuickWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

/** Whether the active network is metered (a data bill) or Wi-Fi/unmetered. */
private fun isMetered(context: Context): Boolean {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}
