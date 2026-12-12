package com.ta3.downloader.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.Episode
import com.ta3.downloader.ui.channelLabel
import com.ta3.downloader.ui.downloadedThumbnail
import com.ta3.downloader.ui.sortByBroadcast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The app's handle on [PlaybackService]: starts downloaded files and online streams in the app's own player
 * ([PlayerActivity]) and reports what is playing for the player bar.
 */
object Playback {
    data class NowPlaying(val id: String, val title: String, val artworkUri: Uri?)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying

    /**
     * How the app's players fetch streams: a browser-like user agent, and the extra headers (e.g. Referer) some
     * servers want, kept per host. Shared by [PlaybackService] and the online picture of a download ([VideoSwap]).
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun mediaSourceFactory(context: Context): androidx.media3.exoplayer.source.DefaultMediaSourceFactory {
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36")
            .setAllowCrossProtocolRedirects(true)
        val data = androidx.media3.datasource.ResolvingDataSource.Factory(
            androidx.media3.datasource.DefaultDataSource.Factory(context, http)
        ) { spec -> headersFor(spec.uri)?.let { spec.withAdditionalHeaders(it) } ?: spec }
        return androidx.media3.exoplayer.source.DefaultMediaSourceFactory(data)
    }

    /** Extra request headers (e.g. Referer) a stream's server wants, by host; read by [PlaybackService]. */
    private val headersByHost = ConcurrentHashMap<String, Map<String, String>>()
    fun headersFor(uri: Uri): Map<String, String>? = uri.host?.let { headersByHost[it] }

    /** Connects to the playback service (once) and hands the controller to [block] on the main thread. */
    fun withController(context: Context, block: (MediaController) -> Unit) {
        val app = context.applicationContext
        val future = controllerFuture ?: MediaController.Builder(
            app, SessionToken(app, ComponentName(app, PlaybackService::class.java))
        ).buildAsync().also { f ->
            controllerFuture = f
            f.addListener({
                try {
                    f.get().addListener(object : Player.Listener {
                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { publish(f.get()) }
                        override fun onPlaybackStateChanged(state: Int) { publish(f.get()) }
                    })
                    publish(f.get())
                } catch (_: Exception) { controllerFuture = null }
            }, ContextCompat.getMainExecutor(app))
        }
        future.addListener({
            try { block(future.get()) } catch (_: Exception) { controllerFuture = null }
        }, ContextCompat.getMainExecutor(app))
    }

    /** The controller if already connected (for reading position/state in the UI), else null. */
    fun controllerOrNull(): MediaController? =
        controllerFuture?.takeIf { it.isDone }?.let { try { it.get() } catch (_: Exception) { null } }

    private fun publish(c: MediaController) {
        val item = c.currentMediaItem
        _nowPlaying.value = if (item == null || c.playbackState == Player.STATE_IDLE) null
        else NowPlaying(item.mediaId, item.mediaMetadata.title?.toString() ?: "", item.mediaMetadata.artworkUri)
    }

    /**
     * Plays a downloaded file from where it was left, queued with the other downloaded episodes of its show
     * (newest broadcast first), so playback carries on with the next older episode.
     */
    fun play(context: Context, file: DownloadedFile, all: List<DownloadedFile>) {
        if (!File(file.localPath).exists()) {
            android.widget.Toast.makeText(context, "Súbor sa nenašiel", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val queue = filesQueue(file, all)
        start(context, queue.map(::itemFor), queue.indexOfFirst { it.localPath == file.localPath })
    }

    /**
     * Plays [files] one after another in the order given, from [from] (else the first). Stiahnuté plays them in its
     * own player on the page ([open] false) instead of opening the player screen.
     */
    fun playFiles(context: Context, files: List<DownloadedFile>, from: DownloadedFile? = null, open: Boolean = true) {
        val queue = files.filter { File(it.localPath).exists() }
        if (queue.isEmpty()) {
            android.widget.Toast.makeText(context, "Súbory sa nenašli", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        start(context, queue.map(::itemFor), queue.indexOfFirst { it.localPath == from?.localPath }.coerceAtLeast(0), open)
    }

    /**
     * Loads [files] into the player, paused, on [at] (a file's path) or else the first, where it was left: Stiahnuté's
     * player opening on its list. Nothing changes when that list is loaded already.
     */
    fun loadFiles(context: Context, files: List<DownloadedFile>, at: String? = null) {
        val queue = files.filter { File(it.localPath).exists() }
        if (queue.isEmpty()) return
        val items = queue.map(::itemFor)
        start(context, items, items.indexOfFirst { it.mediaId == at }.coerceAtLeast(0), open = false, play = false)
    }

    /**
     * The downloads [file] plays with: the rest of its show, newest first. Prehraj.to downloads are films and series
     * from many sources under one name: a series episode plays with the same series' episodes in order, a film alone.
     */
    private fun filesQueue(file: DownloadedFile, all: List<DownloadedFile>): List<DownloadedFile> {
        val queue = if (file.showName == PREHRAJ) {
            val series = seriesOf(file.title) ?: return listOf(file)
            all.filter { it.showName == PREHRAJ && seriesOf(it.title)?.first == series.first && File(it.localPath).exists() }
                .sortedBy { seriesOf(it.title)?.second }
        } else sortByBroadcast(all.filter { it.showName == file.showName && File(it.localPath).exists() })
        return queue.takeIf { q -> q.any { it.localPath == file.localPath } } ?: listOf(file)
    }

    /** "Simpsonovi S05E03 CZ" → ("simpsonovi", "S05E03"); null for a film. */
    private fun seriesOf(title: String): Pair<String, String>? {
        val m = SERIES_CODE.find(title) ?: return null
        val name = title.substring(0, m.range.first).lowercase().filter { it.isLetterOrDigit() }
        return name to "S%02dE%03d".format(m.groupValues[1].toInt(), m.groupValues[2].toInt())
    }
    private val SERIES_CODE = Regex("""(?i)\bS(\d{1,2})\s*E(\d{1,3})""")

    /**
     * Grows the queue of a show's downloads (see [play]) with its online episodes, each slotted in by broadcast date
     * before the first older one, so it plays like the show page. Does nothing once another show is playing.
     */
    fun addOnline(context: Context, showName: String, episodes: List<Episode>, downloads: List<DownloadedFile>) {
        val downloadedUrls = downloads.filter { File(it.localPath).exists() }.map { it.episodeUrl }.toSet()
        val missing = episodes.filter { it.url !in downloadedUrls }
        if (missing.isEmpty()) return
        withController(context) { c ->
            val queue = (0 until c.mediaItemCount).map { c.getMediaItemAt(it) }
            if (queue.isEmpty() || queue.any { it.mediaMetadata.extras?.getString(EXTRA_SHOW) != showName }) return@withController
            val have = queue.map { it.mediaId }.toMutableSet()
            val whens = queue.map { whenOf(it) }.toMutableList()
            for (e in missing.sortedWith(compareByDescending<Episode> { it.date }.thenByDescending { it.time })) {
                if (!have.add(e.url)) continue
                val item = pendingItemFor(e)
                val w = whenOf(item)
                val at = whens.indexOfFirst { it < w }.takeIf { it >= 0 } ?: whens.size
                c.addMediaItem(at, item)
                whens.add(at, w)
            }
        }
    }

    private fun whenOf(item: MediaItem) = item.mediaMetadata.extras?.getString(EXTRA_WHEN).orEmpty()

    /**
     * One episode of a Prehraj.to series in the queue; [queries] find its file when the player gets to it, [minutes]
     * (TMDB's length, 0 = unknown) helps pick the file.
     */
    data class SeriesEpisode(val season: Int, val episode: Int, val name: String, val queries: List<String>, val minutes: Int = 0)

    /**
     * Plays a Prehraj.to series episode ([index] of [episodes], the season in order), then carries on through the
     * season. [url] is the file already looked up for it; without one every episode, this one too, is looked up
     * when the player gets to it (the best file found, see [com.ta3.downloader.PrehrajPick]). A series page loads it
     * paused ([play] false) in its own player ([open] false).
     */
    fun playSeries(
        context: Context, seriesId: Int, series: String, artworkUrl: String?, episodes: List<SeriesEpisode>, index: Int,
        url: String? = null, play: Boolean = true, open: Boolean = true
    ) {
        if (episodes.isEmpty()) return
        url?.let(::rememberPrehrajHost)
        val items = episodes.mapIndexed { i, e ->
            val key = seriesKey(seriesId, e)
            val title = "S${e.season} E${e.episode}" + (e.name.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
            MediaItem.Builder()
                .setMediaId(key)
                .apply {
                    if (i == index && url != null) setUri(url).setMimeType(mimeOf(url))
                    else setUri(Uri.Builder().scheme(PENDING_SCHEME).opaquePart(key).build())
                }
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(title)
                        .setArtist(series)
                        .setSubtitle(series)
                        .setArtworkUri(artworkUrl?.let(Uri::parse))
                        .setExtras(android.os.Bundle().apply {
                            putString(EXTRA_SHOW, PREHRAJ)
                            putString(EXTRA_DIRECT, e.queries.joinToString("\n"))
                            putInt(EXTRA_SECONDS, e.minutes * 60)
                            if (i != index || url == null) putBoolean(EXTRA_PENDING, true)
                        })
                        .build()
                )
                .build()
        }
        start(context, items, index, open, play)
    }

    /**
     * A Prehraj.to film from its files, best first ([pageUrls]): the first that gives a stream plays, looked up when
     * the player gets to it. Its player id is the first file's page, so each file keeps its own place. A film page
     * loads it paused ([play] false) in its own player ([open] false).
     */
    fun playFilm(
        context: Context, title: String, artworkUrl: String?, pageUrls: List<String>, minutes: Int,
        play: Boolean = true, open: Boolean = true
    ) {
        val id = pageUrls.firstOrNull() ?: return
        val item = MediaItem.Builder()
            .setMediaId(id)
            .setUri(Uri.Builder().scheme(PENDING_SCHEME).opaquePart(id).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtworkUri(artworkUrl?.let(Uri::parse))
                    .setExtras(android.os.Bundle().apply {
                        putString(EXTRA_SHOW, PREHRAJ)
                        putString(EXTRA_DIRECT, pageUrls.joinToString("\n"))
                        putInt(EXTRA_SECONDS, minutes * 60)
                        putBoolean(EXTRA_PENDING, true)
                        putBoolean(EXTRA_POSTER, true)
                    })
                    .build()
            )
            .build()
        start(context, listOf(item), 0, open, play)
    }

    /**
     * Whether the player shows the item's picture instead of its video: none yet (sound only, or still loading), or a
     * film paused at its start, whose first frames are black (a studio logo fading in).
     */
    fun showsPoster(c: Player): Boolean = c.videoSize.width <= 0 ||
        (c.mediaMetadata.extras?.getBoolean(EXTRA_POSTER) == true && !c.playWhenReady && c.currentPosition < 1_000)

    /** Whether [id] is a Prehraj.to film's (its file's page). */
    fun isFilmKey(id: String) = id.startsWith("https://prehraj.to/")

    private const val PREHRAJ = "prehraj"
    private const val SERIES_PREFIX = "prehraj-series:"
    fun isSeriesKey(id: String) = id.startsWith(SERIES_PREFIX)
    /** The player id of a series episode, which its position is saved under. */
    fun seriesKey(seriesId: Int, e: SeriesEpisode) = seriesKey(seriesId, e.season, e.episode)
    fun seriesKey(seriesId: Int, season: Int, episode: Int) = "$SERIES_PREFIX$seriesId:" + "S%02dE%02d".format(season, episode)
    /** "S01E03" of a series key. */
    fun codeOf(id: String) = id.substringAfterLast(':')

    /** Prehraj.to's file servers want its Referer. */
    private fun rememberPrehrajHost(url: String) {
        Uri.parse(url).host?.let { headersByHost[it] = mapOf("Referer" to "https://prehraj.to/") }
    }

    /** Streams an online video/audio [url] in the app's player. [id] identifies it for resuming. */
    fun playStream(
        context: Context, id: String, title: String, url: String,
        subtitle: String? = null, artworkUrl: String? = null, headers: Map<String, String>? = null
    ) {
        val uri = Uri.parse(url)
        if (headers != null) uri.host?.let { headersByHost[it] = headers }
        val mime = mimeOf(url)
        val item = MediaItem.Builder()
            .setMediaId(id)
            .setUri(uri)
            .apply { if (mime != null) setMimeType(mime) }
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setArtworkUri(artworkUrl?.let(Uri::parse))
                    .build()
            )
            .build()
        start(context, listOf(item), 0)
    }

    /**
     * Plays [episodes] (a show, newest first) starting at [index]: downloaded ones from their file, the others online.
     * Online episodes go in as placeholders that [PlaybackService] turns into a stream just before they play, so
     * the queue carries on into older episodes whether or not they were downloaded.
     */
    fun playShow(context: Context, episodes: List<Episode>, downloads: List<DownloadedFile>, index: Int) {
        if (episodes.isEmpty()) return
        val byUrl = downloads.associateBy { it.episodeUrl }
        val items = episodes.map { e ->
            byUrl[e.url]?.takeIf { File(it.localPath).exists() }?.let(::itemFor) ?: pendingItemFor(e)
        }
        start(context, items, index)
    }

    /** Ids an episode can be remembered under (online address, downloaded file), for watched/continue marks. */
    fun idsOf(episode: Episode, file: DownloadedFile?): List<String> =
        listOfNotNull(episode.url, file?.localPath?.let { File(it).absolutePath })

    private const val PENDING_SCHEME = "ta3-pending"

    private fun pendingItemFor(e: Episode): MediaItem = MediaItem.Builder()
        .setMediaId(e.url)
        .setUri(Uri.Builder().scheme(PENDING_SCHEME).opaquePart(e.url).build())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(e.title)
                .setArtist(channelLabel(e.showName))
                .setSubtitle(listOf(channelLabel(e.showName), e.date).filter { it.isNotBlank() }.joinToString(" · "))
                .setArtworkUri(e.thumbnailUrl?.let(Uri::parse))
                .setExtras(android.os.Bundle().apply {
                    putString(EXTRA_WHEN, listOf(e.date, e.time).filter { it.isNotBlank() }.joinToString(" "))
                    putInt(EXTRA_SECONDS, e.durationSeconds)
                    putBoolean(EXTRA_PENDING, true)
                    putString(EXTRA_SHOW, e.showName)
                    e.directUrl?.let { putString(EXTRA_DIRECT, it) }
                })
                .build()
        )
        .build()

    /**
     * The online episode behind a downloaded sound-only file, or null when there is none to show: not a file, no
     * address saved, or a source that is sound only anyway (Týždeň's podcasts, MP3s).
     */
    fun onlineEpisodeOf(item: MediaItem?): Episode? {
        item ?: return null
        if (item.localConfiguration?.uri?.scheme != "file") return null
        val ex = item.mediaMetadata.extras ?: return null
        val url = ex.getString(EXTRA_EPISODE)?.takeIf { it.startsWith("http") } ?: return null
        val show = ex.getString(EXTRA_SHOW).orEmpty()
        if (com.ta3.downloader.TYZDEN_SHOWS.any { it.name == show }) return null
        if (item.mediaId.endsWith(".mp3", ignoreCase = true)) return null
        return Episode(title = item.mediaMetadata.title?.toString() ?: "", date = "", url = url, showName = show)
    }

    /**
     * What the player's download button downloads for [item], or null when it has none: a file on the phone, or a
     * stream that names no source (a loose Prehraj.to search result). Saved under the item's id, so the button and
     * the show pages find it again. A Prehraj.to item's [Episode.directUrl] is its file's stream (null until looked up).
     */
    fun downloadOf(item: MediaItem?): Episode? {
        item ?: return null
        if (item.localConfiguration?.uri?.scheme == "file") return null
        val ex = item.mediaMetadata.extras ?: return null
        val show = ex.getString(EXTRA_SHOW)?.takeIf { it.isNotBlank() } ?: return null
        val md = item.mediaMetadata
        val thumb = md.artworkUri?.toString()
        if (show == PREHRAJ) {
            val stream = item.localConfiguration?.uri?.toString()?.takeUnless { isPending(item) }
            val title = if (isSeriesKey(item.mediaId)) {
                // "Simpsonovi S05E03 · Name": Stiahnuté groups a series by its name and SxxEyy
                val name = md.title?.toString()?.substringAfter(" · ", "").orEmpty()
                listOf("${md.subtitle ?: ""} ${codeOf(item.mediaId)}".trim(), name).filter { it.isNotBlank() }.joinToString(" · ")
            } else md.title?.toString().orEmpty()
            return Episode(title = title, date = "", url = item.mediaId, showName = PREHRAJ, thumbnailUrl = thumb, directUrl = stream)
        }
        val (date, time) = whenOf(item).split(" ").let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
        return Episode(
            title = md.title?.toString().orEmpty(), date = date, time = time, url = item.mediaId, showName = show,
            thumbnailUrl = thumb, directUrl = ex.getString(EXTRA_DIRECT), durationSeconds = ex.getInt(EXTRA_SECONDS)
        )
    }

    /** Whether [episode] (from [downloadOf]) is a Prehraj.to one whose file has to be found before it can be downloaded. */
    fun needsLookup(episode: Episode) = episode.showName == PREHRAJ && episode.directUrl == null

    /** Whether [item] is an online episode whose stream has not been looked up yet. */
    fun isPending(item: MediaItem): Boolean = item.localConfiguration?.uri?.scheme == PENDING_SCHEME

    /** The episode behind a placeholder, for [com.ta3.downloader.PlayResolver]. */
    fun episodeOf(item: MediaItem): Episode {
        val ex = item.mediaMetadata.extras
        return Episode(
            title = item.mediaMetadata.title?.toString() ?: "",
            date = "",
            url = item.mediaId,
            showName = ex?.getString(EXTRA_SHOW) ?: "",
            directUrl = ex?.getString(EXTRA_DIRECT),
            durationSeconds = ex?.getInt(EXTRA_SECONDS) ?: 0
        )
    }

    /** [item] with the stream it resolved to. */
    fun resolved(item: MediaItem, url: String): MediaItem = item.also {
        if (it.mediaMetadata.extras?.getString(EXTRA_SHOW) == PREHRAJ) rememberPrehrajHost(url)
    }.buildUpon()
        .setUri(url)
        .setMimeType(mimeOf(url))
        .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(
            android.os.Bundle(item.mediaMetadata.extras ?: android.os.Bundle()).apply { remove(EXTRA_PENDING) }
        ).build())
        .build()

    private fun mimeOf(url: String): String? = when {
        url.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
        url.contains(".mpd") -> MimeTypes.APPLICATION_MPD
        else -> null
    }

    private fun itemFor(file: DownloadedFile): MediaItem = MediaItem.Builder()
        .setMediaId(File(file.localPath).absolutePath)
        .setUri(Uri.fromFile(File(file.localPath)))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(file.title)
                .setArtist(channelLabel(file.showName))
                .setSubtitle(listOf(channelLabel(file.showName), file.date).filter { it.isNotBlank() }.joinToString(" · "))
                .setArtworkUri(downloadedThumbnail(file)?.let(Uri::parse))
                .setExtras(android.os.Bundle().apply {
                    putString(EXTRA_WHEN, listOfNotNull(file.date.takeIf { it.isNotBlank() }, file.time).joinToString(" "))
                    putLong(EXTRA_SIZE, file.fileSizeBytes)
                    putString(EXTRA_SHOW, file.showName)
                    putString(EXTRA_EPISODE, file.episodeUrl)
                })
                .build()
        )
        .build()

    /** Broadcast date and time of a queue item ("2026-12-10 18:03"), for the player's episode list. */
    const val EXTRA_WHEN = "when"
    /** File size, the key for [com.ta3.downloader.ui.MediaDuration]'s cache. */
    const val EXTRA_SIZE = "size"
    /** Length in seconds the source gives for an online episode (0 = unknown). */
    const val EXTRA_SECONDS = "seconds"
    private const val EXTRA_PENDING = "pending"
    /** The online episode a downloaded file came from (its page address), to fetch its picture ([VideoSwap]). */
    private const val EXTRA_EPISODE = "episode"
    private const val EXTRA_SHOW = "show"
    private const val EXTRA_DIRECT = "direct"
    /** A film: its picture stands in for the video until it is played ([showsPoster]). */
    private const val EXTRA_POSTER = "poster"

    private fun start(context: Context, items: List<MediaItem>, index: Int, open: Boolean = true, play: Boolean = true) {
        val i = index.coerceIn(0, items.lastIndex)
        withController(context) { c ->
            val sameQueue = c.mediaItemCount == items.size &&
                items.indices.all { c.getMediaItemAt(it).mediaId == items[it].mediaId }
            if (sameQueue && c.currentMediaItemIndex == i) {
                // already loaded: just carry on
                if (c.playbackState == Player.STATE_IDLE) c.prepare()
            } else if (sameQueue) {
                if (play) jumpTo(context, c, i) else seekWithin(context, c, i)
            } else {
                c.currentMediaItem?.let { PlaybackPositions.save(context, it.mediaId, c.currentPosition, c.duration) }
                if (!play) c.pause()
                c.setMediaItems(items, i, PlaybackPositions.resumeAt(context, items[i].mediaId))
                c.prepare()
            }
            if (play) c.play()
        }
        if (open) openPlayer(context)
    }

    /** [fromPage]: full screen for a page's player (Stiahnuté), which closes again when full screen ends. */
    fun openPlayer(context: Context, fromPage: Boolean = false) {
        context.startActivity(Intent(context, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(PlayerActivity.EXTRA_FROM_PAGE, fromPage))
    }

    /** Jumps to another item of the queue (episode list in the player), remembering where the current one was left. */
    fun jumpTo(context: Context, c: MediaController, index: Int) {
        seekWithin(context, c, index)
        c.play()
    }

    private fun seekWithin(context: Context, c: MediaController, index: Int) {
        if (index != c.currentMediaItemIndex) {
            c.currentMediaItem?.let { PlaybackPositions.save(context, it.mediaId, c.currentPosition, c.duration) }
            c.seekTo(index, PlaybackPositions.resumeAt(context, c.getMediaItemAt(index).mediaId))
        }
    }

    /** Stops and clears the player (the bar's close button). */
    fun stop(context: Context) = withController(context) { c ->
        c.currentMediaItem?.let { PlaybackPositions.save(context, it.mediaId, c.currentPosition, c.duration) }
        c.pause()
        c.clearMediaItems()
        c.stop()
    }
}
