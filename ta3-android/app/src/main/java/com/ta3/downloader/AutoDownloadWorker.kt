package com.ta3.downloader

import android.content.Context
import android.util.Log
import androidx.work.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.ExistingWorkPolicy

/**
 * WorkManager periodic worker.
 * Runs every N hours (configured in AppSettings), checks for new episodes on all
 * enabled shows, downloads any that haven't been downloaded yet, and fires a
 * notification summarising what was fetched.
 */
class AutoDownloadWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    private val settings = AppSettings(context)
    private val downloadManager = DownloadManager(context)

    override suspend fun doWork(): Result {
        val startMs = System.currentTimeMillis()
        AppLogger.init(applicationContext)
        AppLogger.isEnabled = settings.loggingEnabled
        AppLogger.i(TAG, "Worker START id=$id tags=$tags attempt=$runAttemptCount retryOnly=${inputData.getBoolean("is_retry_only", false)} network=${NetworkLogger.describe(applicationContext)}")
        val tray = trayWatch("TA3: Checking for new episodes...")
        try {
            if (runLock.isLocked) AppLogger.i(TAG, "Worker id=$id waiting for another run to finish")
            return runLock.withLock { doWorkInner() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            val reason = if (android.os.Build.VERSION.SDK_INT >= 31) " reason=$stopReason" else ""
            val inFlight = try { downloadManager.loadPendingDownloads().map { it.title } } catch (_: Exception) { emptyList() }
            AppLogger.w(TAG, "Worker STOPPED/cancelled (id=$id)$reason, ${inFlight.size} pending: $inFlight")
            // Killed mid-run: make sure the leftovers get retried without waiting for an app open.
            val cancelledByApp = android.os.Build.VERSION.SDK_INT >= 31 && stopReason == 1 // STOP_REASON_CANCELLED_BY_APP
            if (!cancelledByApp && inFlight.isNotEmpty()) { scheduleWifiRetry(applicationContext); scheduleVideosOnWifi(applicationContext) }
            throw e
        } finally {
            tray.cancel()
            AppLogger.i(TAG, "Worker END id=$id after ${(System.currentTimeMillis() - startMs) / 1000}s")
        }
    }

    private suspend fun doWorkInner(): Result {

        // Honour the master auto-download toggle
        if (!settings.autoDownloadEnabled) {
            AppLogger.d(TAG, "Auto-download disabled — skipping")
            return Result.success()
        }

        if (settings.autoDeleteEnabled) {
            try {
                downloadManager.cleanupOldDownloads(settings.autoDeleteDays, settings.autoDeleteVideoDays)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to cleanup old downloads", e)
            }
        }

        // Load tombstone of previously auto-deleted episode URLs.
        // No episode in this set will ever be automatically re-downloaded.
        val deletedUrls = try { downloadManager.loadDeletedUrls().map(DownloadManager::recordingKey).toSet() } catch (e: Exception) { emptySet() }
        AppLogger.d(TAG, "Tombstone: ${deletedUrls.size} previously auto-deleted URL(s) will be skipped")

        val enabledShows = SHOW_CHANNELS.flatMap { ch -> settings.enabledShows(ch).map { ch to it } }
        if (enabledShows.isEmpty() && settings.enabledYouTubeChannels().isEmpty()) {
            AppLogger.d(TAG, "No shows enabled — skipping")
            return Result.success()
        }

        StaleTempCleaner.run(applicationContext)
        DownloadStateTracker.autoRunStarted()

        val downloaded = mutableListOf<String>() // show display names of successful downloads

        val fetchFailed = java.util.concurrent.atomic.AtomicBoolean(false)
        var runDates: Set<String> = emptySet()

        kotlinx.coroutines.coroutineScope {
            val jobs = mutableListOf<Job>()
            // A run can queue dozens of downloads (every pending retry plus every show's new episodes): cap how
            // many actually run at once, or a single run spawns dozens of simultaneous FFmpeg downloads.
            val downloadGate = Semaphore(3)
            val taken = mutableSetOf<String>()
            fun fetch(episode: Episode, name: String, directUrl: String? = null, source: String? = "auto", video: Boolean = false) {
                if (DownloadStateTracker.isRunning(episode.url) || !taken.add(DownloadManager.recordingKey(episode.url))) return
                // known before it starts, so that it can be cancelled from its first moment
                val job = launch(start = CoroutineStart.LAZY) {
                    downloadGate.withPermit {
                        if (download(episode, directUrl, source, video)) {
                            synchronized(downloaded) { if (name !in downloaded) downloaded.add(name) }
                        }
                    }
                }
                DownloadStateTracker.setJob(episode.url, job)
                jobs.add(job)
                job.start()
            }

            // --- Retry pending downloads ---
            val today = todayString()
            // Episodes dated today, yesterday, or any day since the last complete run (phone off / no network).
            val dates = catchUpDates(today, settings.lastAutoDownloadDay)
            runDates = dates
            AppLogger.d(TAG, "Looking for episodes dated ${dates.minOrNull()}..$today (last complete run: ${settings.lastAutoDownloadDay.ifEmpty { "never" }})")
            val pending = downloadManager.loadPendingDownloads()
            val pendingUrls = pending.map { DownloadManager.recordingKey(it.episodeUrl) }.toSet()
            val videosSince = videosSince(today)
            for (p in pending) {
                if (!DownloadManager.shouldRetryPending(p, dates, videosSince)) {
                    // asked for by the user and out of attempts: its row stays, to be tried again or removed by hand
                    if (p.source == "manual" || p.source == SCROLL_SOURCE) continue
                    AppLogger.w(TAG, "Dropping pending download (${p.source ?: "unknown origin"}, ${p.date}, attempt ${p.attemptCount}): ${p.title}")
                    downloadManager.clearPending(p.episodeUrl)
                    DownloadStateTracker.removeDownload(p.episodeUrl)
                    continue
                }
                
                // started in the app and still on its way
                if (DownloadStateTracker.isRunning(p.episodeUrl)) continue
                // already on disk (e.g. the registry was lost in a reinstall): drop the pending retry, don't refetch
                if (downloadManager.isDownloaded(p.episode())) {
                    downloadManager.clearPending(p.episodeUrl)
                    DownloadStateTracker.removeDownload(p.episodeUrl)
                    continue
                }
                fetch(p.episode(), p.showName, p.directUrl, p.source, p.video)
            }

            for ((channel, show) in enabledShows) {
                try {
                    AppLogger.d(TAG, "Fetching episodes for ${channel.label}: ${show.displayName}")
                    val episodes = channel.fetch(show, quick = true)
                    AppLogger.d(TAG, "${show.displayName}: ${episodes.size} episodes fetched, ${episodes.count { it.date in dates }} in the date window")
                    // a list without pictures: they are looked up only for what is about to be downloaded, and for
                    // older downloads that still lack one
                    try {
                        backfillThumbnails(channel.withPictures(downloadManager.episodesNeedingThumbnails(episodes)))
                    } catch (e: Exception) { AppLogger.w(TAG, "${channel.label} picture backfill failed: ${e.message}") }

                    val minDurationSeconds = settings.getMinDurationMinutes(show.name) * 60
                    // Only recent episodes (today + catch-up window), long enough, that aren't downloaded, about to be
                    // retried or deleted by the app before
                    val wanted = episodes.filter { it.date in dates }.filter {
                        when {
                            it.durationSeconds in 1 until minDurationSeconds -> {
                                AppLogger.i(TAG, "Skipping short video (duration ${it.durationSeconds}s < ${minDurationSeconds}s): ${it.title}"); false
                            }
                            downloadManager.isDownloaded(it) || DownloadManager.recordingKey(it.url) in pendingUrls -> {
                                AppLogger.d(TAG, "Already downloaded or pending retry: ${it.title}"); false
                            }
                            DownloadManager.recordingKey(it.url) in deletedUrls -> {
                                AppLogger.w(TAG, "Skipping tombstoned episode (was auto-deleted): ${it.title}"); false
                            }
                            else -> true
                        }
                    }
                    val pictured = try { channel.withPictures(wanted) } catch (e: Exception) { wanted }
                    for (episode in pictured) fetch(episode, show.displayName)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Failed to fetch ${channel.label} ${show.displayName}: ${e.message}")
                    fetchFailed.set(true)
                }
            }

            // --- YouTube channels ---
            val enabledYtChannels = settings.enabledYouTubeChannels()
            for (channel in enabledYtChannels) {
                try {
                    AppLogger.d(TAG, "Fetching episodes for YouTube channel: ${channel.displayName}")
                    val episodes = YouTubeScraper.fetchEpisodes(channel)
                    backfillThumbnails(episodes)

                    val minDurationSeconds = settings.getMinDurationMinutes(channel.name) * 60
                    // Only download today's episodes that meet duration criteria
                    val recent = episodes.filter { it.date in dates }
                        .filter {
                            if (it.durationSeconds > 0 && it.durationSeconds < minDurationSeconds) {
                                AppLogger.i(TAG, "Skipping short YouTube video (duration ${it.durationSeconds}s < ${minDurationSeconds}s): ${it.title}")
                                false
                            } else {
                                true
                            }
                        }

                    for (episode in recent) {
                        if (downloadManager.isDownloaded(episode) || pendingUrls.contains(DownloadManager.recordingKey(episode.url))) {
                            AppLogger.d(TAG, "Already downloaded or pending retry: ${episode.title}")
                            continue
                        }
                        if (deletedUrls.contains(DownloadManager.recordingKey(episode.url))) {
                            AppLogger.w(TAG, "Skipping tombstoned YouTube episode (was auto-deleted): ${episode.title}")
                            continue
                        }

                        // website channels (joj24) carry a plain MP4
                        fetch(episode, channel.displayName, episode.directUrl)
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Failed to fetch YouTube ${channel.displayName}: ${e.message}")
                    fetchFailed.set(true)
                }
            }

            // Wait for all concurrent downloads to finish
            jobs.joinAll()
        }

        // If any of today's episodes are still pending (failed this run), schedule a
        // WiFi-triggered retry. WorkManager will fire it automatically when WiFi reconnects,
        // even if the app is not running.
        val left = downloadManager.loadPendingDownloads()
        val stillPending = left.any { it.date in runDates && DownloadManager.shouldRetryPending(it, runDates) }
        if (left.any { it.video }) scheduleVideosOnWifi(applicationContext)

        // Remember the day only when every source could be read: otherwise the next run looks back again.
        if (!inputData.getBoolean("is_retry_only", false) && !fetchFailed.get()) {
            settings.lastAutoDownloadDay = todayString()
        }
        if (stillPending) {
            AppLogger.d(TAG, "Some downloads still pending — scheduling WiFi retry")
            scheduleWifiRetry(applicationContext)
        }

        try {
            val tagged = downloadManager.updateMusicTags()
            if (tagged > 0) AppLogger.i(TAG, "Updated artist/album/cover of $tagged download(s)")
        } catch (e: Exception) { AppLogger.w(TAG, "Music tag update failed: ${e.message}") }

        if (downloaded.isNotEmpty()) {
            NotificationHelper.notifyDownloadsComplete(applicationContext, downloaded.size, downloaded)
        }

        try {
            val timed = downloadManager.fillMissingTimes()
            if (timed > 0) AppLogger.i(TAG, "Found the broadcast time of $timed download(s)")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { AppLogger.w(TAG, "Broadcast times failed: ${e.message}") }

        AppLogger.i(TAG, "AutoDownloadWorker done — downloaded ${downloaded.size} episodes")
        return Result.success()
    }

    /** Downloads one episode, of any source, showing how it goes; true when it is there. */
    private suspend fun download(episode: Episode, directUrl: String?, source: String?, video: Boolean): Boolean {
        val onProgress = { p: Float -> DownloadStateTracker.updateProgress(episode.url, p) }
        // decided now, not when the run began: the network may have changed since
        val take = Take.of(
            byHand = source == "manual", video = video, wanted = settings.autoDownloadVideo,
            wifi = OnWifi.isThere(applicationContext), roomy = downloadManager.hasRoomForVideo()
        )
        if (take == Take.WAIT) {
            AppLogger.i(TAG, "Waits for Wi-Fi: ${episode.title}")
            DownloadStateTracker.addDownload(episode, source, directUrl, true)
            DownloadStateTracker.waitForWifi(episode.url)
            return false
        }
        @Suppress("NAME_SHADOWING")
        val video = take == Take.VIDEO && PlayResolver.hasPicture(episode)
        try {
            AppLogger.d(TAG, "Downloading: ${episode.title} (${episode.showName}, ${source ?: "unknown origin"}, ${if (video) "video" else "sound"})")
            DownloadStateTracker.addDownload(episode, source, directUrl, video)
            downloadManager.markPending(episode, directUrl, source = source, video = video)
            downloadManager.fetch(episode, directUrl, source, video, onProgress)
            downloadManager.markComplete(episode.url)
            DownloadStateTracker.updateProgress(episode.url, 1f, DownloadStatus.DONE)
            AppLogger.d(TAG, "Done: ${episode.title}")
            kotlinx.coroutines.delay(1500)
            DownloadStateTracker.removeFinished(episode.url)
            return true
        } catch (e: kotlinx.coroutines.CancellationException) {
            // cancelled in the app: its row is gone already; stopped by the system: it waits for the next run
            if (video && !OnWifi.isThere(applicationContext)) waitForWifi(episode.url) else DownloadStateTracker.updateErrorIfRunning(episode.url)
            throw e
        } catch (e: NoWifiException) {
            AppLogger.i(TAG, "Wi-Fi is gone, waits for it: ${episode.title}")
            waitForWifi(episode.url)
        } catch (e: NoVideoException) {
            AppLogger.i(TAG, "No video on page yet, skipping (will recheck next run): ${episode.title} (${e.pageUrl})")
            downloadManager.clearPending(episode.url)
            if (source == "manual") DownloadStateTracker.updateError(episode.url, NO_VIDEO_YET) else DownloadStateTracker.removeDownload(episode.url)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to download ${episode.title}: ${e.message}")
            if (e.message?.contains("only available for members") == true) {
                // can never succeed: no more retries
                downloadManager.clearPending(episode.url); downloadManager.tombstone(episode.url)
                DownloadStateTracker.removeDownload(episode.url)
            } else {
                downloadManager.markFailed(episode.url)
                DownloadStateTracker.updateError(episode.url, null)
            }
        }
        return false
    }

    private suspend fun waitForWifi(episodeUrl: String) = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
        DownloadStateTracker.waitForWifi(episodeUrl)
        downloadManager.attemptDoesNotCount(episodeUrl)
    }

    /** Gives older downloads the picture of their episode when a fresh list shows it. Never fails the run. */
    private suspend fun backfillThumbnails(episodes: List<Episode>) {
        try { downloadManager.backfillThumbnails(episodes) } catch (e: Exception) { AppLogger.w(TAG, "Picture backfill failed: ${e.message}") }
    }

    companion object {
        private const val TAG = "AutoDownloadWorker"
        /** Only one check/download run at a time, so concurrent workers never fetch the same episode twice. */
        private val runLock = Mutex()
        /** A run is looking for episodes or downloading them. */
        val isRunning get() = runLock.isLocked
        const val WORK_NAME = "ta3_auto_download"
        const val WORK_NAME_IMMEDIATE = "ta3_auto_download_immediate"
        const val WORK_NAME_RETRY = "ta3_retry_pending"
        const val WORK_NAME_VIDEOS = "ta3_videos_on_wifi"

        /** Carries on with the videos that wait, as soon as there is Wi-Fi; also when the checks themselves may use mobile data. */
        fun scheduleVideosOnWifi(context: Context) {
            val request = OneTimeWorkRequestBuilder<AutoDownloadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
                .setInputData(workDataOf("is_retry_only" to true))
                // a failure with Wi-Fi on isn't tried again at once
                .setInitialDelay(if (OnWifi.isThere(context)) 5 * 60L else 5L, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME_VIDEOS, ExistingWorkPolicy.KEEP, request)
        }

        /**
         * Schedule a one-time retry that fires automatically when WiFi reconnects.
         * Uses KEEP policy — if a retry is already queued, leave it alone.
         * Has a 5-minute initial delay to avoid hammering a flaky connection.
         */
        fun scheduleWifiRetry(context: Context) {
            val wifiOnly = AppSettings(context).wifiOnlyDownload
            val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            val request = OneTimeWorkRequestBuilder<AutoDownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(networkType)
                        .build()
                )
                .setInputData(workDataOf("is_retry_only" to true))
                .setInitialDelay(5, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME_RETRY,
                ExistingWorkPolicy.KEEP, // Don't reset delay if one is already queued
                request
            )
            AppLogger.d(TAG, "WiFi retry scheduled (fires 5 min after WiFi reconnects), wifiOnly=$wifiOnly")
        }

        /**
         * Schedule (or reschedule) the periodic worker.
         * Calling this replaces any existing scheduled work so interval changes take effect immediately.
         */
        fun schedule(context: Context, intervalHours: Int = AppSettings.DEFAULT_INTERVAL_HOURS) {
            val wifiOnly = AppSettings(context).wifiOnlyDownload
            val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            val request = PeriodicWorkRequestBuilder<AutoDownloadWorker>(
                intervalHours.toLong(), TimeUnit.HOURS
            )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(networkType)
                        .build()
                )
                .build()

            // Re-scheduling with UPDATE on every app open resets the period and can cancel a run
            // in progress, so only update when interval / network constraint actually changed.
            val prefs = context.getSharedPreferences("ta3_settings", Context.MODE_PRIVATE)
            val config = "$intervalHours/$wifiOnly"
            val changed = prefs.getString("periodic_config", null) != config
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                if (changed) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
                request
            )
            if (changed) prefs.edit().putString("periodic_config", config).apply()
            AppLogger.d(TAG, "Periodic work every $intervalHours hour(s), wifiOnly=$wifiOnly (${if (changed) "updated" else "kept existing schedule"})")
        }

        /**
         * Run an immediate one-time check right now (called on every app open).
         * Uses KEEP policy so if it's already running from a previous open, it won't restart.
         */
        fun runNow(context: Context) {
            val wifiOnly = AppSettings(context).wifiOnlyDownload
            val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            val request = OneTimeWorkRequestBuilder<AutoDownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(networkType)
                        .build()
                )
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME_IMMEDIATE,
                ExistingWorkPolicy.KEEP, // don't cancel a check/download already in progress
                request
            )
            AppLogger.d(TAG, "Enqueued immediate download check, wifiOnly=$wifiOnly")
        }

        fun cancel(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(WORK_NAME)
            wm.cancelUniqueWork(WORK_NAME_IMMEDIATE)
            wm.cancelUniqueWork(WORK_NAME_RETRY)
            wm.cancelUniqueWork(WORK_NAME_VIDEOS)
            AppLogger.d(TAG, "Cancelled all auto-download work")
        }

        /** How far back a run looks for episodes it missed, at most. */
        const val MAX_CATCH_UP_DAYS = 7

        /**
         * Dates (yyyy-MM-dd) whose episodes a run may download: from [lastCompleteDay] (the last run that read every
         * source without errors; that day is included because the run may have been before the episode came out) or
         * yesterday, whichever is earlier, up to today and at most [MAX_CATCH_UP_DAYS] back. Without a known last run
         * (first start) it is just yesterday and today, so an old archive is never pulled in.
         */
        fun catchUpDates(today: String, lastCompleteDay: String): Set<String> {
            val t = java.time.LocalDate.parse(today)
            var start = t.minusDays(1)
            val last = runCatching { java.time.LocalDate.parse(lastCompleteDay) }.getOrNull()
            if (last != null && last.isBefore(start)) start = last
            val earliest = t.minusDays(MAX_CATCH_UP_DAYS.toLong())
            if (start.isBefore(earliest)) start = earliest
            return generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(t) }.map { it.toString() }.toSet()
        }

        /**
         * What a channel just set up starts with: nothing when some of its [episodes] (newest first) are in [dates], as a
         * check brings those anyway, else the latest one. Not a broadcast still on or a video without a known day.
         */
        internal fun firstOf(episodes: List<Episode>, dates: Set<String>): Episode? =
            if (episodes.any { it.date in dates }) null
            else episodes.firstOrNull { it.durationSeconds > 0 && it.date != "1970-01-01" }

        /** Automatic videos from this day on still wait for Wi-Fi. */
        internal fun videosSince(today: String): String = java.time.LocalDate.parse(today).minusDays(MAX_CATCH_UP_DAYS.toLong()).toString()

        /** The days a check run now would look at. */
        internal fun datesNow(settings: AppSettings): Set<String> = catchUpDates(todayString(), settings.lastAutoDownloadDay)

        private fun todayString(): String {
            val cal = java.util.Calendar.getInstance()
            return "%04d-%02d-%02d".format(
                cal.get(java.util.Calendar.YEAR),
                cal.get(java.util.Calendar.MONTH) + 1,
                cal.get(java.util.Calendar.DAY_OF_MONTH)
            )
        }
    }
}
