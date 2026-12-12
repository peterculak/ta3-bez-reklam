package com.ta3.downloader

import android.content.Context
import android.util.Log
import androidx.work.*
import java.util.UUID
import kotlinx.coroutines.launch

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
        
        try {
            NotificationHelper.createChannel(applicationContext)
            setForeground(NotificationHelper.createForegroundInfo(applicationContext, "Downloading: $title"))
        } catch (e: Exception) {
            // Ignore if foreground service fails
        }

        DownloadStateTracker.addDownload(episodeUrl, title, showName)
        setProgress(workDataOf(KEY_PROGRESS to 0f, KEY_STATUS to "resolving"))

        return try {
            val episode = Episode(title = title, date = date, url = episodeUrl, showName = showName, thumbnailUrl = thumbnailUrl)
            val directUrl = inputData.getString(KEY_DIRECT_URL)

            downloadManager.markPending(episode, directUrl, source = "manual", video = inputData.getBoolean(KEY_IS_VIDEO, false))

            if (directUrl != null) {
                // Prehraj.to direct MP4 download — skip m3u8 resolution
                downloadManager.downloadDirectMp4(episode, directUrl, source = "manual") { progress ->
                    DownloadStateTracker.updateProgress(episodeUrl, progress, DownloadStatus.DOWNLOADING)
                    setProgressBlocking(workDataOf(KEY_PROGRESS to progress, KEY_STATUS to "downloading"))
                }
            } else if (episode.url.contains("youtube.com") || episode.url.contains("youtu.be") || CustomChannelManager.getAllYouTubeChannels().any { it.name == episode.showName }) {
                val isVideo = inputData.getBoolean(KEY_IS_VIDEO, false)
                if (isVideo) {
                    downloadManager.downloadYouTubeVideo(episode, source = "manual") { progress ->
                        DownloadStateTracker.updateProgress(episodeUrl, progress, DownloadStatus.DOWNLOADING)
                        setProgressBlocking(workDataOf(KEY_PROGRESS to progress, KEY_STATUS to "downloading"))
                    }
                } else {
                    // YouTube audio download via NewPipeExtractor + FFmpeg
                    downloadManager.downloadYouTubeAudio(episode, source = "manual") { progress ->
                        DownloadStateTracker.updateProgress(episodeUrl, progress, DownloadStatus.DOWNLOADING)
                        setProgressBlocking(workDataOf(KEY_PROGRESS to progress, KEY_STATUS to "downloading"))
                    }
                }
            } else {
                // TA3/STVR HLS download
                downloadManager.download(episode, source = "manual") { progress ->
                    DownloadStateTracker.updateProgress(episodeUrl, progress, DownloadStatus.DOWNLOADING)
                    setProgressBlocking(workDataOf(KEY_PROGRESS to progress, KEY_STATUS to "downloading"))
                }
            }

            downloadManager.markComplete(episodeUrl)
            DownloadStateTracker.updateProgress(episodeUrl, 1f, DownloadStatus.DONE)
            setProgress(workDataOf(KEY_PROGRESS to 1f, KEY_STATUS to "done"))
            AppLogger.i(TAG, "UI download complete: $title")
            
            // Give UI a moment to show "Done" before removing
            kotlinx.coroutines.delay(1500)
            DownloadStateTracker.removeDownload(episodeUrl)
            
            Result.success(workDataOf(KEY_PROGRESS to 1f, KEY_STATUS to "done", KEY_TITLE to title))
        } catch (e: kotlinx.coroutines.CancellationException) {
            AppLogger.w(TAG, "UI download STOPPED/cancelled: $title (id=$id)")
            // Killed (not cancelled by the user): it stays pending, so retry soon instead of waiting for the next hourly run.
            val cancelledByApp = android.os.Build.VERSION.SDK_INT >= 31 && stopReason == 1 // STOP_REASON_CANCELLED_BY_APP
            if (!cancelledByApp) AutoDownloadWorker.scheduleWifiRetry(applicationContext)
            throw e
        } catch (e: NoVideoException) {
            AppLogger.i(TAG, "No video on page yet: $title (${e.pageUrl})")
            downloadManager.clearPending(episodeUrl)
            DownloadStateTracker.updateError(episodeUrl, e.message)
            setProgress(workDataOf(KEY_STATUS to "failed", KEY_ERROR to (e.message ?: "No video yet"), KEY_TITLE to title))
            kotlinx.coroutines.delay(4000)
            DownloadStateTracker.removeDownload(episodeUrl)
            Result.failure(workDataOf(KEY_STATUS to "failed", KEY_ERROR to (e.message ?: "No video yet"), KEY_TITLE to title))
        } catch (e: Exception) {
            AppLogger.e(TAG, "Download failed: $title — ${e.message}")
            downloadManager.markFailed(episodeUrl)
            // Schedule a WiFi-triggered retry — WorkManager will fire it automatically
            // when the phone gets a good WiFi connection, even if the app is not running.
            AutoDownloadWorker.scheduleWifiRetry(applicationContext)
            DownloadStateTracker.updateError(episodeUrl, e.message)
            setProgress(workDataOf(KEY_STATUS to "failed", KEY_ERROR to (e.message ?: "Unknown error"), KEY_TITLE to title))
            
            kotlinx.coroutines.delay(4000)
            DownloadStateTracker.removeDownload(episodeUrl)
            
            Result.failure(workDataOf(KEY_STATUS to "failed", KEY_ERROR to (e.message ?: "Unknown error"), KEY_TITLE to title))
        }
    }

    companion object {
        private const val TAG = "DownloadEpisodeWorker"
        const val KEY_URL = "url"
        const val KEY_TITLE = "title"
        const val KEY_DATE = "date"
        const val KEY_SHOW_NAME = "show_name"
        const val KEY_THUMB = "thumbnail_url"
        const val KEY_DIRECT_URL = "direct_url"  // optional — skip m3u8, use direct MP4
        const val KEY_IS_VIDEO = "is_video"
        const val KEY_PROGRESS = "progress"
        const val KEY_STATUS = "status"
        const val KEY_ERROR = "error"

        /**
         * Enqueue a one-time download for an episode.
         * Returns the WorkRequest UUID so the ViewModel can observe it.
         */
        fun enqueue(context: Context, episode: Episode, directUrl: String? = null, isVideo: Boolean = false): UUID {
            val dataBuilder = Data.Builder()
                .putString(KEY_URL, episode.url)
                .putString(KEY_TITLE, episode.title)
                .putString(KEY_DATE, episode.date)
                .putString(KEY_SHOW_NAME, episode.showName)
                .putString(KEY_THUMB, episode.thumbnailUrl)
                .putBoolean(KEY_IS_VIDEO, isVideo)
            if (directUrl != null) dataBuilder.putString(KEY_DIRECT_URL, directUrl)

            val request = OneTimeWorkRequestBuilder<DownloadEpisodeWorker>()
                .setInputData(dataBuilder.build())
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .addTag(episode.url)
                .build()

            WorkManager.getInstance(context).enqueue(request)
            return request.id
        }

        /**
         * Downloads an episode of any source unless it is downloading already: the show pages' and the player's
         * download buttons. Only JOJ24 episodes carry a direct link; a Prehraj.to file passes its stream as [directUrl].
         */
        fun start(context: Context, episode: Episode, directUrl: String? = episode.directUrl) {
            if (DownloadStateTracker.activeDownloads.value.containsKey(episode.url)) return
            enqueue(context, episode, directUrl)
        }

        fun cancel(context: Context, episodeUrl: String) {
            WorkManager.getInstance(context).cancelAllWorkByTag(episodeUrl)
        }

        /** Stops a download the user started and forgets it (the progress ring's ✕ on the show pages and in the player). */
        fun stop(context: Context, episodeUrl: String) {
            cancel(context, episodeUrl)
            DownloadStateTracker.removeDownload(episodeUrl)
            val app = context.applicationContext
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { DownloadManager(app).clearPending(episodeUrl) }
        }
    }
}

// WorkManager's setProgress is suspend but we need to call it from a progress callback.
// This helper bridges that gap synchronously without blocking the IO thread.
fun CoroutineWorker.setProgressBlocking(data: Data) {
    kotlinx.coroutines.runBlocking { setProgress(data) }
}
