package com.ta3.downloader

import android.content.Context
import android.util.Log
import androidx.work.*
import java.util.UUID
import kotlinx.coroutines.launch

/** Why a download failed, in words for its row; other failures have none of their own. */
internal const val NO_VIDEO_YET = "Video ešte nie je k dispozícii"

/**
 * One-time WorkManager worker for a single episode download triggered from the UI.
 * Survives the app being backgrounded or the process being killed.
 * Reports progress via WorkManager's setProgress API so the UI can observe it.
 */
class DownloadEpisodeWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    private val downloadManager = DownloadManager(context)

    override suspend fun doWork(): Result {
        val episodeUrl = inputData.getString(KEY_URL) ?: return Result.failure()
        val title = inputData.getString(KEY_TITLE) ?: "Unknown"
        val date = inputData.getString(KEY_DATE) ?: ""
        val showName = inputData.getString(KEY_SHOW_NAME) ?: ""
        val thumbnailUrl = inputData.getString(KEY_THUMB)

        AppLogger.i(TAG, "UI download START: $title (id=$id, attempt=$runAttemptCount, network=${NetworkLogger.describe(applicationContext)})")
        
        val eta = LiveProgress.Eta()
        LiveProgress.owned += episodeUrl
        val tray = trayWatch("Sťahuje sa: $title", LiveProgress.idOf(episodeUrl)) {
            DownloadStateTracker.activeDownloads.value[episodeUrl]?.takeIf { it.running }?.let {
                val p = it.progress.takeIf { p -> p > 0f }
                LiveProgress.Bar(title, p, LiveProgress.text("V telefóne", p, p?.let { v -> eta.minutes(v, System.currentTimeMillis()) }))
            }
        }

        val source = inputData.getString(KEY_SOURCE) ?: "manual"
        val directUrl = inputData.getString(KEY_DIRECT_URL)
        val isVideo = inputData.getBoolean(KEY_IS_VIDEO, false)
        val wantsVideo = inputData.getBoolean(KEY_WANTS_VIDEO, false)
        val episode = Episode(title = title, date = date, time = inputData.getString(KEY_TIME) ?: "", url = episodeUrl, showName = showName, thumbnailUrl = thumbnailUrl)
        DownloadStateTracker.addDownload(episode, source, directUrl, isVideo)
        setProgress(workDataOf(KEY_PROGRESS to 0f, KEY_STATUS to "resolving"))

        return try {
            downloadManager.markPending(episode, directUrl, source = source, video = isVideo, wantsVideo = wantsVideo)

            val saved = downloadManager.fetch(episode, directUrl, source, isVideo) { progress ->
                DownloadStateTracker.updateProgress(episodeUrl, progress, DownloadStatus.DOWNLOADING)
                setProgressBlocking(workDataOf(KEY_PROGRESS to progress, KEY_STATUS to "downloading"))
            }
            // saved as sound for lack of Wi-Fi: its video comes by itself when there is one
            if (wantsVideo && !isVideo && DownloadManager.isSound(saved)) {
                downloadManager.markWantsVideo(episodeUrl)
                val settings = AppSettings(applicationContext)
                if (settings.autoDownloadVideo && episode.date >= DownloadManager.upgradeSince(java.time.LocalDate.now().toString(), settings.autoDeleteEnabled, settings.autoDeleteVideoDays)) {
                    AutoDownloadWorker.scheduleVideosOnWifi(applicationContext)
                }
            }

            downloadManager.markComplete(episodeUrl)
            DownloadStateTracker.updateProgress(episodeUrl, 1f, DownloadStatus.DONE)
            setProgress(workDataOf(KEY_PROGRESS to 1f, KEY_STATUS to "done"))
            AppLogger.i(TAG, "UI download complete: $title")
            
            // Give UI a moment to show "Done" before removing
            kotlinx.coroutines.delay(1500)
            DownloadStateTracker.removeFinished(episodeUrl)
            
            Result.success(workDataOf(KEY_PROGRESS to 1f, KEY_STATUS to "done", KEY_TITLE to title))
        } catch (e: kotlinx.coroutines.CancellationException) {
            AppLogger.w(TAG, "UI download STOPPED/cancelled: $title (id=$id)")
            // Killed (not cancelled by the user): it stays pending, so retry soon instead of waiting for the next hourly run.
            val cancelledByApp = android.os.Build.VERSION.SDK_INT >= 31 && stopReason == 1 // STOP_REASON_CANCELLED_BY_APP
            if (!cancelledByApp) {
                // a video without Wi-Fi: Android starts this again as soon as there is one
                if (isVideo && !OnWifi.isThere(applicationContext)) waitForWifi(episodeUrl)
                else { DownloadStateTracker.waitAgain(episodeUrl); AutoDownloadWorker.scheduleWifiRetry(applicationContext) }
            }
            throw e
        } catch (e: NoWifiException) {
            AppLogger.i(TAG, "Wi-Fi is gone, waits for it: $title")
            waitForWifi(episodeUrl)
            Result.retry()
        } catch (e: NoVideoException) {
            AppLogger.i(TAG, "No video on page yet: $title (${e.pageUrl})")
            downloadManager.clearPending(episodeUrl)
            DownloadStateTracker.updateError(episodeUrl, NO_VIDEO_YET)
            setProgress(workDataOf(KEY_STATUS to "failed", KEY_ERROR to (e.message ?: "No video yet"), KEY_TITLE to title))
            Result.failure(workDataOf(KEY_STATUS to "failed", KEY_ERROR to (e.message ?: "No video yet"), KEY_TITLE to title))
        } catch (e: Exception) {
            AppLogger.e(TAG, "Download failed: $title — ${e.message}")
            downloadManager.markFailed(episodeUrl)
            // Schedule a WiFi-triggered retry — WorkManager will fire it automatically
            // when the phone gets a good WiFi connection, even if the app is not running.
            AutoDownloadWorker.scheduleWifiRetry(applicationContext)
            DownloadStateTracker.updateError(episodeUrl, null)
            setProgress(workDataOf(KEY_STATUS to "failed", KEY_ERROR to (e.message ?: "Unknown error"), KEY_TITLE to title))
            Result.failure(workDataOf(KEY_STATUS to "failed", KEY_ERROR to (e.message ?: "Unknown error"), KEY_TITLE to title))
        } finally {
            tray.cancel()
            LiveProgress.owned -= episodeUrl
        }
    }

    private suspend fun waitForWifi(episodeUrl: String) = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
        DownloadStateTracker.waitForWifi(episodeUrl)
        downloadManager.attemptDoesNotCount(episodeUrl)
    }

    companion object {
        private const val TAG = "DownloadEpisodeWorker"
        const val KEY_URL = "url"
        const val KEY_TITLE = "title"
        const val KEY_DATE = "date"
        const val KEY_TIME = "time"
        const val KEY_SOURCE = "source"
        const val KEY_SHOW_NAME = "show_name"
        const val KEY_THUMB = "thumbnail_url"
        const val KEY_DIRECT_URL = "direct_url"  // optional — skip m3u8, use direct MP4
        const val KEY_IS_VIDEO = "is_video"
        const val KEY_WANTS_VIDEO = "wants_video"
        const val KEY_PROGRESS = "progress"
        const val KEY_STATUS = "status"
        const val KEY_ERROR = "error"

        /**
         * Enqueue a one-time download for an episode.
         * Returns the WorkRequest UUID so the ViewModel can observe it.
         */
        fun enqueue(
            context: Context, episode: Episode, directUrl: String? = null, isVideo: Boolean = false, source: String = "manual", wantsVideo: Boolean = false
        ): UUID {
            // its row and progress ring show at once, also while it waits for a connection
            DownloadStateTracker.addDownload(episode, source, directUrl, isVideo)
            if (isVideo && !OnWifi.isThere(context)) DownloadStateTracker.waitForWifi(episode.url)
            val dataBuilder = Data.Builder()
                .putString(KEY_URL, episode.url)
                .putString(KEY_TITLE, episode.title)
                .putString(KEY_DATE, episode.date)
                .putString(KEY_TIME, episode.time)
                .putString(KEY_SOURCE, source)
                .putString(KEY_SHOW_NAME, episode.showName)
                .putString(KEY_THUMB, episode.thumbnailUrl)
                .putBoolean(KEY_IS_VIDEO, isVideo)
                .putBoolean(KEY_WANTS_VIDEO, wantsVideo)
            if (directUrl != null) dataBuilder.putString(KEY_DIRECT_URL, directUrl)

            val request = OneTimeWorkRequestBuilder<DownloadEpisodeWorker>()
                .setInputData(dataBuilder.build())
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (isVideo) OnWifi.networkType(context) else NetworkType.CONNECTED)
                        .build()
                )
                .addTag(episode.url)
                .build()

            WorkManager.getInstance(context).enqueue(request)
            return request.id
        }

        /**
         * Downloads an episode of any source unless it is downloading already: the show pages' and the player's
         * download buttons. With its picture on Wi-Fi ([video]), only the sound on mobile data (its video then comes when there is Wi-Fi). Only JOJ24 episodes carry a direct link; a Prehraj.to file passes its stream as [directUrl].
         */
        fun start(context: Context, episode: Episode, directUrl: String? = episode.directUrl, video: Boolean = true, source: String = "manual") {
            if (DownloadStateTracker.isRunning(episode.url)) return
            val picture = video && PlayResolver.hasPicture(episode)
            val now = picture && OnWifi.isThere(context)
            // without Wi-Fi it is saved as sound, and remembered as wanting its video
            enqueue(context, episode, directUrl, isVideo = now, source = source, wantsVideo = picture && !now)
        }

        /** Tries a failed download again, as it was asked for the first time. */
        fun retry(context: Context, failed: ActiveDownload) {
            if (DownloadStateTracker.isRunning(failed.episode.url)) return
            val source = failed.source ?: "manual"
            val url = failed.episode.url
            if (failed.directUrl == null || !com.ta3.downloader.player.Playback.isFilmKey(url)) {
                enqueue(context, failed.episode, failed.directUrl, failed.video, source)
                return
            }
            // Prehraj.to's links stop working after a while: ask its page for a new one
            DownloadStateTracker.addDownload(failed.episode, source, failed.directUrl, failed.video)
            val app = context.applicationContext
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                val link = try { PrehrajScraper.resolveFirst(listOf(url)) } catch (e: Exception) { failed.directUrl }
                // not if it was cancelled meanwhile
                if (DownloadStateTracker.isRunning(url)) enqueue(app, failed.episode, link, failed.video, source)
            }
        }

        fun cancel(context: Context, episodeUrl: String) {
            WorkManager.getInstance(context).cancelAllWorkByTag(episodeUrl)
        }

        /**
         * Stops a download, or takes a failed one away, and forgets it (the progress ring's ✕, and a swipe in Stiahnuté).
         * An automatic one isn't fetched again by itself, as when it is deleted.
         */
        fun stop(context: Context, episodeUrl: String) {
            // a recording ends and is saved: what was on TV can't be had again
            if (Recordings.isRecording(episodeUrl)) { Recordings.stop(context, episodeUrl); return }
            val automatic = DownloadStateTracker.activeDownloads.value[episodeUrl]?.source.let(::isAutomatic)
            cancel(context, episodeUrl)
            DownloadStateTracker.cancelJob(episodeUrl)
            DownloadStateTracker.removeDownload(episodeUrl)
            val app = context.applicationContext
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                val downloads = DownloadManager(app)
                downloads.clearPending(episodeUrl)
                if (automatic) downloads.tombstone(episodeUrl)
            }
        }
    }
}

// WorkManager's setProgress is suspend but we need to call it from a progress callback.
// This helper bridges that gap synchronously without blocking the IO thread.
fun CoroutineWorker.setProgressBlocking(data: Data) {
    kotlinx.coroutines.runBlocking { setProgress(data) }
}
