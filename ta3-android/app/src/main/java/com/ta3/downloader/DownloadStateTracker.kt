package com.ta3.downloader

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

/**
 * Singleton to track running downloads across WorkManager workers and the UI.
 * Since WorkManager in this app runs in the default app process, workers
 * can directly update this singleton and the UI will reflect the changes instantly.
 * A failed one stays until it is tried again or removed.
 */
object DownloadStateTracker {
    private val _activeDownloads = MutableStateFlow<Map<String, ActiveDownload>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, ActiveDownload>> = _activeDownloads.asStateFlow()

    /** Counts the automatic runs, so that one run's downloads are announced once. */
    private val _autoRun = MutableStateFlow(0)
    val autoRun: StateFlow<Int> = _autoRun.asStateFlow()
    fun autoRunStarted() = _autoRun.update { it + 1 }

    /** Automatic downloads share one worker, so each is stopped by its own job. */
    private val jobs = ConcurrentHashMap<String, Job>()
    fun setJob(episodeUrl: String, job: Job) {
        jobs[episodeUrl] = job
        job.invokeOnCompletion { jobs.remove(episodeUrl, job) }
    }
    fun cancelJob(episodeUrl: String) { jobs.remove(episodeUrl)?.cancel() }

    /** Whether it is downloading now (a failed one is not). */
    fun isRunning(episodeUrl: String): Boolean = _activeDownloads.value[episodeUrl]?.running == true

    fun addDownload(episode: Episode, source: String?, directUrl: String? = episode.directUrl, video: Boolean = false, upgrade: Boolean = false) {
        _activeDownloads.update { current ->
            val before = current[episode.url]
            if (before?.running == true) return@update current
            current + (episode.url to ActiveDownload(
                episode, source, directUrl, video, before?.takeIf { it.status == DownloadStatus.WAITING }?.progress ?: 0f, DownloadStatus.RESOLVING,
                // an automatic one shows once something downloads: many only find that there is no video yet
                listed = !upgrade && (source != "auto" || before?.listed == true), upgrade = upgrade
            ))
        }
    }

    /** The watching's download, kept by the user: from here on it shows as any download by hand, going on from where it is. */
    fun promote(episodeUrl: String) {
        _activeDownloads.update { current ->
            val was = current[episodeUrl] ?: return@update current
            current + (episodeUrl to was.copy(source = "manual", listed = true))
        }
    }

    fun updateProgress(episodeUrl: String, progress: Float, status: DownloadStatus = DownloadStatus.DOWNLOADING) {
        _activeDownloads.update { current ->
            val was = current[episodeUrl] ?: return@update current
            // 0 is reported before the video's page is even looked at
            if (status == DownloadStatus.DOWNLOADING && progress <= 0f) return@update current
            // pieces fetched side by side can report out of order
            current + (episodeUrl to was.copy(progress = maxOf(was.progress, progress), status = status, listed = !was.upgrade))
        }
    }

    /** A live channel being recorded ([Recordings]): a row in Stiahnuté that says [note]. */
    fun recording(episode: Episode, progress: Float, note: String) {
        _activeDownloads.update { current ->
            val was = current[episode.url] ?: ActiveDownload(episode, "manual", null, video = true, progress = 0f, status = DownloadStatus.DOWNLOADING)
            current + (episode.url to was.copy(episode = episode, progress = progress, status = DownloadStatus.DOWNLOADING, note = note))
        }
    }

    /** When it was broadcast, for one that started without (a video found in Hľadať, an episode whose page has the time). */
    fun whenFound(episode: Episode) {
        val episodeUrl = episode.url
        _activeDownloads.update { current ->
            val was = current[episodeUrl] ?: return@update current
            current + (episodeUrl to was.copy(episode = was.episode.copy(date = episode.date, time = episode.time)))
        }
    }

    fun updateError(episodeUrl: String, errorMessage: String?) {
        _activeDownloads.update { current ->
            val was = current[episodeUrl] ?: return@update current
            current + (episodeUrl to was.copy(status = DownloadStatus.FAILED, errorMessage = errorMessage, listed = !was.upgrade))
        }
    }

    fun updateErrorIfRunning(episodeUrl: String) { if (isRunning(episodeUrl)) updateError(episodeUrl, null) }

    /** The system stopped it; it starts over by itself. */
    fun waitAgain(episodeUrl: String) {
        _activeDownloads.update { current ->
            val was = current[episodeUrl] ?: return@update current
            current + (episodeUrl to was.copy(progress = 0f, status = DownloadStatus.RESOLVING))
        }
    }

    /** A video without Wi-Fi; it keeps how far it got. */
    fun waitForWifi(episodeUrl: String) {
        _activeDownloads.update { current ->
            val was = current[episodeUrl] ?: return@update current
            current + (episodeUrl to was.copy(status = DownloadStatus.WAITING, listed = !was.upgrade))
        }
    }

    fun removeDownload(episodeUrl: String) {
        _activeDownloads.update { it - episodeUrl }
    }

    /** Takes the finished one away, unless it was started again meanwhile. */
    fun removeFinished(episodeUrl: String) {
        _activeDownloads.update { if (it[episodeUrl]?.status == DownloadStatus.DONE) it - episodeUrl else it }
    }

    /** Downloads left unfinished when the app was last closed. */
    fun restoreFailed(pending: List<PendingDownload>, wifi: Boolean) {
        _activeDownloads.update { current ->
            current + pending.filter { it.episodeUrl !in current }.associate {
                it.episodeUrl to ActiveDownload(it.episode(), it.source, it.directUrl, it.video, 0f, if (it.video && !wifi) DownloadStatus.WAITING else DownloadStatus.FAILED, listed = true, failureSeen = true)
            }
        }
    }

    /** Stiahnuté was opened: its tab needs no dot for these any more. */
    fun failuresSeen() {
        _activeDownloads.update { current ->
            if (current.values.none { it.status == DownloadStatus.FAILED && !it.failureSeen }) current
            else current.mapValues { (_, d) -> if (d.status == DownloadStatus.FAILED) d.copy(failureSeen = true) else d }
        }
    }
}
