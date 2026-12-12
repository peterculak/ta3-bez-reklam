package com.ta3.downloader.player

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import com.ta3.downloader.AppLogger
import com.ta3.downloader.DownloadEpisodeWorker
import com.ta3.downloader.DownloadManager
import com.ta3.downloader.DownloadStateTracker
import com.ta3.downloader.DownloadStatus
import com.ta3.downloader.Episode
import com.ta3.downloader.PlayResolver
import com.ta3.downloader.ui.DownloadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The player's download button, beside the full screen button in both layouts: the show pages' [DownloadState]
 * (download → progress, tap to cancel → tick) for what is playing, through the same download path
 * ([DownloadEpisodeWorker.start]). Nothing for a file already on the phone or a stream that names no source
 * ([Playback.downloadOf]). [item] is what is playing, passed in so that the button follows it: [c] stays the same object
 * from one item to the next, and Compose would skip the button.
 */
@Composable
internal fun PlayerDownloadButton(c: MediaController, item: MediaItem?, touch: () -> Unit) {
    val context = LocalContext.current
    val target = remember(item?.mediaId, item?.localConfiguration?.uri?.scheme) { Playback.downloadOf(item) } ?: return
    if (Playback.failure.collectAsState().value?.let { it.final && it.id == item?.mediaId } == true) return // can't be had
    val active = DownloadStateTracker.activeDownloads.collectAsState().value[target.url]
    val finished = active?.status == DownloadStatus.DONE
    var downloaded by remember(target.url) { mutableStateOf(false) }
    LaunchedEffect(target.url, finished) {
        downloaded = DownloadManager(context).loadRegistry().any { it.episodeUrl == target.url }
    }
    DownloadState(
        downloaded = downloaded,
        active = active,
        onDownload = {
            touch()
            val now = c.currentMediaItem
            val episode = Playback.downloadOf(now)
            if (now != null && episode != null) {
                if (Playback.needsLookup(episode)) PrehrajLookup.start(context.applicationContext, now, episode)
                else DownloadEpisodeWorker.start(context, episode)
            }
        },
        onCancel = { touch(); PrehrajLookup.cancel(target.url); DownloadEpisodeWorker.stop(context, target.url) },
        onPicture = true
    )
}

/**
 * Finds the file of a Prehraj.to item the player has not looked up yet, then downloads it. It runs outside the
 * button, which is gone as soon as the controls hide; the ring shows meanwhile through [DownloadStateTracker].
 */
private object PrehrajLookup {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = mutableMapOf<String, Job>()

    fun start(app: Context, item: MediaItem, episode: Episode) {
        val url = episode.url
        if (DownloadStateTracker.activeDownloads.value.containsKey(url)) return
        DownloadStateTracker.addDownload(url, episode.title, episode.showName)
        jobs[url] = scope.launch {
            try {
                val stream = withContext(Dispatchers.IO) { PlayResolver.resolve(Playback.episodeOf(item)) }
                // not if it was cancelled meanwhile from another screen
                if (DownloadStateTracker.activeDownloads.value.containsKey(url)) DownloadEpisodeWorker.enqueue(app, episode, stream)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e("PlayerDownload", "No file to download for $url: ${e.message}")
                DownloadStateTracker.removeDownload(url)
                Toast.makeText(app, "Súbor sa nepodarilo nájsť", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun cancel(url: String) { jobs.remove(url)?.cancel() }
}
