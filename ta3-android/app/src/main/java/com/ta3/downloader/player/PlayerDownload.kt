package com.ta3.downloader.player

import com.ta3.downloader.isCached
import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import com.ta3.downloader.ScrollDownload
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
import com.ta3.downloader.PrehrajScraper
import com.ta3.downloader.ui.PiChoice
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
    // the file saved by watching is playing: the button keeps it
    item?.localConfiguration?.uri?.takeIf { it.scheme == "file" }?.path?.let { CachedKeep(it, touch); return }
    val target = remember(item?.mediaId, item?.localConfiguration?.uri?.scheme) { Playback.downloadOf(item) } ?: return
    if (Playback.failure.collectAsState().value?.let { it.final && it.id == item?.mediaId } == true) return // can't be had
    // what watching is saving is not shown: it is kept ready, not downloaded
    val active = DownloadStateTracker.activeDownloads.collectAsState().value[target.url]?.takeIf { it.source != com.ta3.downloader.SCROLL_SOURCE }
    val finished = active?.status == DownloadStatus.DONE
    var downloaded by remember(target.url) { mutableStateOf(false) }
    var kept by remember(target.url) { mutableIntStateOf(0) }
    LaunchedEffect(target.url, finished, kept) {
        val entry = DownloadManager(context).loadRegistry().firstOrNull { it.episodeUrl == target.url }
        downloaded = entry != null && !entry.isCached()
    }
    val scope = rememberCoroutineScope()
    DownloadState(
        downloaded = downloaded,
        active = active,
        onDownload = {
            touch()
            val now = c.currentMediaItem
            val episode = Playback.downloadOf(now)
            val toPhone = { if (now != null && episode != null) {
                if (Playback.needsLookup(episode)) PrehrajLookup.start(context.applicationContext, now, episode)
                else scope.launch {
                    // an episode watching has saved is only kept
                    if (ScrollDownload.keep(context.applicationContext, episode)) kept++ else DownloadEpisodeWorker.start(context, episode)
                }
            } }
            if (now == null || episode == null || !askWhere(context, now, episode, toPhone)) toPhone()
        },
        onCancel = { touch(); PrehrajLookup.cancel(target.url); DownloadEpisodeWorker.stop(context, target.url) },
        onPicture = true
    )
}

/** With a Raspberry Pi paired, a Prehraj.to film can be saved there too: asks. False for anything else. */
private fun askWhere(context: Context, now: MediaItem, episode: Episode, toPhone: () -> Unit): Boolean {
    val id = now.mediaId
    val film = Playback.isFilmKey(id)
    if (!film && !Playback.isSeriesKey(id)) return false
    if (!PiChoice.paired(context)) return false
    val entry = PrehrajHistory.all(context).firstOrNull { id in it.ids }
    val code = if (film) null else Regex("""S(\d+)E(\d+)""").matchEntire(Playback.codeOf(id))?.groupValues
    return PiChoice.ask(context, episode.title, entry?.item, code?.get(1)?.toInt(), code?.get(2)?.toInt(), pages = {
        if (film) id else {
            val e = Playback.episodeOf(now)
            val part = entry?.episodes?.firstOrNull { Playback.seriesKey(entry.seriesId ?: 0, it) == id }
            val queries = part?.queries ?: e.directUrl.orEmpty().lines().filter { it.isNotBlank() && !it.startsWith("http") }
            PrehrajScraper.episodePages(queries, Playback.codeOf(id), part?.minutes ?: (e.durationSeconds / 60)).first()
        }
    }, onPhone = toPhone)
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
        if (DownloadStateTracker.isRunning(url)) return
        DownloadStateTracker.addDownload(episode, "manual")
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

/** The download button for a file that watching saved: tapping it keeps it, at once. Nothing for any other file. */
@Composable
private fun CachedKeep(path: String, touch: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entry by remember(path) { mutableStateOf<com.ta3.downloader.DownloadedFile?>(null) }
    var changed by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { ScrollDownload.changed.collect { changed++ } }
    LaunchedEffect(path, changed) {
        entry = DownloadManager(context).loadRegistry().firstOrNull { it.localPath == path }?.takeIf { it.isCached() }
    }
    val e = entry ?: return
    DownloadState(
        downloaded = false, active = null, onPicture = true, onCancel = {},
        onDownload = { touch(); scope.launch { ScrollDownload.keepSaved(DownloadManager(context.applicationContext), e.episodeUrl) } }
    )
}
