package com.ta3.downloader.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The app's handle on [PlaybackService]: starts downloaded files and online streams in the app's own player
 * ([PlayerPage], or the player of the page they are on) and reports what is playing for the player bar.
 */
object Playback {
    /** What is loaded has been played, not just laid ready by a page: only then does its picture float ([PlayerStage]). */
    var started by androidx.compose.runtime.mutableStateOf(false)
        private set

    /** It plays without sound: a preview that rose off its card ([CardPreview.lift]), or the large card's speaker did it. */
    var silent by androidx.compose.runtime.mutableStateOf(false)
        private set
    /** It began by itself and nobody has taken it up yet (its page, its sound): its place isn't remembered, and it stays in the app. */
    var unasked by androidx.compose.runtime.mutableStateOf(false)
        private set

    /** Turns the sound of [c] on or off. Off, other apps may have theirs. */
    fun setSound(c: Player, on: Boolean) {
        if (on) unasked = false
        val volume = if (on) 1f else 0f
        if (silent == !on && c.volume == volume) return
        silent = !on
        c.volume = volume
        c.setAudioAttributes(SPEECH, on)
    }

    internal val SPEECH = androidx.media3.common.AudioAttributes.Builder()
        .setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_SPEECH).build()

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
                        override fun onPlayWhenReadyChanged(play: Boolean, reason: Int) { if (play) started = true }
                    })
                    if (f.get().playWhenReady) started = true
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
     * Plays [files] one after another in the order given, from [from] (else the first). Stiahnuté plays them in its
     * own player on the page.
     */
    fun playFiles(context: Context, files: List<DownloadedFile>, from: DownloadedFile? = null, open: Boolean = false, at: Long? = null) {
        val queue = files.filter { File(it.localPath).exists() }
        if (queue.isEmpty()) {
            android.widget.Toast.makeText(context, "Súbory sa nenašli", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        start(context, queue.map(::itemFor), queue.indexOfFirst { it.localPath == from?.localPath }.coerceAtLeast(0), open = open, at = at, downloads = true)
    }

    /**
     * Loads [files] into the player on [at] (a file's path) or else the first, where it was left: Stiahnuté's player
     * opening on its list. Paused, unless it is to [play]. Nothing changes when that list is loaded already.
     */
    fun loadFiles(context: Context, files: List<DownloadedFile>, at: String? = null, play: Boolean = false) {
        val queue = files.filter { File(it.localPath).exists() }
        if (queue.isEmpty()) return
        val items = queue.map(::itemFor)
        start(context, items, items.indexOfFirst { it.mediaId == at }.coerceAtLeast(0), open = false, play = play, downloads = true)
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
        subtitle: String? = null, artworkUrl: String? = null, headers: Map<String, String>? = null, at: Long? = null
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
        start(context, listOf(item), 0, at = at)
    }

    /**
     * Plays [channel]'s live TV ([com.ta3.downloader.LIVE_CHANNELS]) at what is on air now: no seeking, no download, no place kept.
     * Its address is looked up as it starts ([com.ta3.downloader.LiveTv]) and again whenever the stream fails or stalls
     * ([LiveKeeper]). The player shows the programme on now from [com.ta3.downloader.TvGuide]'s kept copy. [open]: its page opens.
     */
    fun playLive(context: Context, channel: com.ta3.downloader.LiveChannel, open: Boolean = true) {
        liveAskedAt = android.os.SystemClock.elapsedRealtime()
        com.ta3.downloader.ui.LastLive.channel = channel
        val onAir = com.ta3.downloader.TvGuide.cached().find { it.channel === channel }
        start(context, listOf(liveItem(channel, onAir?.now)), 0, open = open)
    }

    /** The player's item for [channel] with [now] (the programme on air) as what it says; a stream not looked up yet. */
    internal fun liveItem(channel: com.ta3.downloader.LiveChannel, now: com.ta3.downloader.Programme?): MediaItem {
        val id = com.ta3.downloader.LiveTv.idOf(channel)
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(Uri.Builder().scheme(PENDING_SCHEME).opaquePart(id).build())
            .setMediaMetadata(liveMetadata(channel, now))
            .build()
    }

    /** What the player says about [channel]'s live stream while [now] is on: its title, times, and STVR's no-internet notice. */
    internal fun liveMetadata(channel: com.ta3.downloader.LiveChannel, now: com.ta3.downloader.Programme?): MediaMetadata {
        val hm = java.time.format.DateTimeFormatter.ofPattern("H:mm")
        fun at(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).format(hm)
        val times = now?.let { if (it.end > it.start) "${at(it.start)} – ${at(it.end)}" else at(it.start) }
        val about = listOfNotNull("Naživo", times, if (now?.internetOff == true) "Tento program sa na internete nevysiela" else null)
        return MediaMetadata.Builder()
            .setTitle(now?.title ?: channel.label)
            .setArtist(channel.label)
            .setSubtitle(channel.label)
            .setArtworkUri(now?.picture?.let(Uri::parse))
            .setExtras(android.os.Bundle().apply {
                putString(EXTRA_ABOUT, about.joinToString("\n"))
                putBoolean(EXTRA_LIVE, true)
                putBoolean(EXTRA_PENDING, true)
                putString(EXTRA_SHOW, "")
            })
            .build()
    }

    /** When [playLive] was last called, for the log of how long the first picture took. */
    @Volatile internal var liveAskedAt = 0L

    /** A TV channel's live stream ([playLive]): never seeked, never downloaded, its place never kept. */
    fun isLiveTv(item: MediaItem?) = com.ta3.downloader.LiveTv.channelOf(item?.mediaId) != null

    /** [item] back to a placeholder, so its stream is looked up again ([LiveKeeper]). */
    internal fun pending(item: MediaItem): MediaItem = item.buildUpon()
        .setUri(Uri.Builder().scheme(PENDING_SCHEME).opaquePart(item.mediaId).build())
        .setMimeType(null)
        .build()

    /**
     * Plays [episodes] (a show, newest first) starting at [index]: downloaded ones from their file, the others online.
     * Online episodes go in as placeholders that [PlaybackService] turns into a stream just before they play, so
     * the queue carries on into older episodes whether or not they were downloaded. [at]: where to start it, and
     * [address] its stream, when it has been playing in its card ([CardPreview]). [open]: its page opens; otherwise it
     * plays on in the corner. [unasked]: it goes on by itself from its card, without [sound] unless that was on.
     */
    fun playShow(context: Context, episodes: List<Episode>, downloads: List<DownloadedFile>, index: Int, at: Long? = null, address: String? = null, open: Boolean = true, unasked: Boolean = false, sound: Boolean = true) {
        if (episodes.isEmpty()) return
        val byUrl = downloads.associateBy { it.episodeUrl }
        val items = episodes.mapIndexed { i, e ->
            byUrl[e.url]?.takeIf { File(it.localPath).exists() }?.let(::itemFor)
                ?: pendingItemFor(e).let { if (i == index && address != null) resolved(it, address) else it }
        }
        start(context, items, index, open = open, at = at, unasked = unasked, sound = sound)
    }

    /** The results [playFound] was started from, listed under the player while one of them plays. */
    var found by androidx.compose.runtime.mutableStateOf<List<com.ta3.downloader.FoundVideo>>(emptyList())
        private set
    private var foundFiles: List<DownloadedFile> = emptyList()

    /**
     * Plays a video found in Hľadať (from its file when downloaded). It is alone in the queue: the other results
     * [listed] with it are no series, so it stops at its end, and one that can't be played doesn't turn into another.
     */
    fun playFound(
        context: Context, video: com.ta3.downloader.FoundVideo,
        listed: List<com.ta3.downloader.FoundVideo> = listOf(video), downloads: List<DownloadedFile> = foundFiles,
        // as in [playShow]
        at: Long? = null, address: String? = null, open: Boolean = true, unasked: Boolean = false, sound: Boolean = true
    ) {
        found = listed
        foundFiles = downloads
        if (!video.live && !video.short) FoundHistory.record(context, video)
        val file = com.ta3.downloader.SameRecording.find(video, downloads)?.takeIf { File(it.localPath).exists() }
        start(context, listOf(file?.let { f -> itemFor(f, online = video.episode.takeIf { keepsOnline(f.localPath, video) }) } ?: foundItemFor(video).let { if (address != null) resolved(it, address) else it }), 0, open = open, at = at, unasked = unasked, sound = sound)
    }

    /**
     * A YouTube video played from its sound-only download (the same recording's mp3, say) keeps the video as its online
     * episode, so that its picture is shown over the sound ([VideoSwap]). A podcast opened from its own channel isn't one.
     */
    internal fun keepsOnline(localPath: String, video: com.ta3.downloader.FoundVideo): Boolean =
        !video.live && com.ta3.downloader.PlayResolver.isYoutube(video.episode) &&
            localPath.substringAfterLast('.').lowercase() in setOf("mp3", "m4a", "aac", "ogg", "opus")

    internal fun foundItemFor(v: com.ta3.downloader.FoundVideo): MediaItem {
        val item = pendingItemFor(v.episode)
        val md = item.mediaMetadata
        val about = listOfNotNull(v.channel.ifBlank { null }, if (v.live) "Naživo" else v.facts ?: com.ta3.downloader.ui.agoInSlovak(v.published))
        return item.buildUpon().setMediaMetadata(md.buildUpon().setExtras(android.os.Bundle(md.extras!!).apply {
            putString(EXTRA_ABOUT, about.joinToString("\n"))
            putBoolean(EXTRA_FOUND, true)
            putBoolean(EXTRA_LIVE, v.live)
            avatarOf(v)?.let { putString(EXTRA_AVATAR, it) }
            v.from?.id?.let { putString(EXTRA_CHANNEL_ID, it) }
        }).build()).build()
    }

    /** The channel's picture a found video knows: its channel's, else its own. */
    internal fun avatarOf(v: com.ta3.downloader.FoundVideo): String? = v.from?.avatar ?: v.avatar

    /** The address of the video [item] plays, online or from its file. */
    fun addressOf(item: MediaItem): String = item.mediaMetadata.extras?.getString(EXTRA_EPISODE) ?: item.mediaId

    fun isFound(item: MediaItem) = item.mediaMetadata.extras?.getBoolean(EXTRA_FOUND) == true
    /** On air now: it has no place to come back to, and no end to download to. */
    fun isLive(item: MediaItem?) = item?.mediaMetadata?.extras?.getBoolean(EXTRA_LIVE) == true

    /** Why the found video with this id didn't play; said under the player. [final]: trying again won't help. */
    data class Failure(val id: String, val reason: String?, val final: Boolean)
    val failure = MutableStateFlow<Failure?>(null)

    /** Remembers where [p] is in what it plays. */
    private fun savePlace(context: Context, p: Player) {
        val item = p.currentMediaItem ?: return
        if (!isLive(item) && !unasked) PlaybackPositions.save(context, item.mediaId, p.currentPosition, p.duration)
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
        ex.getString(EXTRA_ONLINE)?.let { return Episode(title = item.mediaMetadata.title?.toString() ?: "", date = "", url = it, showName = ex.getString(EXTRA_ONLINE_SHOW).orEmpty()) }
        if (com.ta3.downloader.channelOf(show)?.soundOnly == true) return null
        if (item.mediaId.endsWith(".mp3", ignoreCase = true)) return null
        return Episode(title = item.mediaMetadata.title?.toString() ?: "", date = "", url = url, showName = show)
    }

    /**
     * The online episode a TV plays for [item], or null when there is none: a file on the phone that names no source.
     * A downloaded episode plays its online original.
     */
    fun tvEpisodeOf(item: MediaItem?): Episode? {
        item ?: return null
        val uri = item.localConfiguration?.uri ?: return null
        val ex = item.mediaMetadata.extras
        val title = item.mediaMetadata.title?.toString().orEmpty()
        return if (uri.scheme == "file") {
            val url = ex?.getString(EXTRA_EPISODE)?.takeIf { it.startsWith("http") || isSeriesKey(it) } ?: return null
            Episode(
                title = title, date = "", url = url, showName = ex.getString(EXTRA_SHOW).orEmpty(),
                // a series episode is found by name: "Simpsonovi S05E03 · Name"
                directUrl = if (isSeriesKey(url)) title.substringBefore(" · ") else null
            )
        } else episodeOf(item)
    }

    /** The file [item] plays on the phone, if it is a download that is still there. */
    fun fileOf(item: MediaItem): File? =
        item.localConfiguration?.uri?.takeIf { it.scheme == "file" }?.path?.let(::File)?.takeIf { it.exists() }

    /**
     * The address of the YouTube video the phone has to fetch before a TV can play [item] ([TvVideos]); null for
     * anything else, and for a video downloaded with its picture.
     */
    fun tvFetchOf(item: MediaItem?): String? = item?.takeIf { fileOf(it)?.extension != "mp4" && !isLive(it) }
        ?.let(::tvEpisodeOf)?.takeIf { com.ta3.downloader.PlayResolver.isYoutube(it) }?.url

    /** The stream [item] already has, if it is an online one that has been looked up. */
    fun streamOf(item: MediaItem): String? =
        item.localConfiguration?.uri?.takeIf { it.scheme == "http" || it.scheme == "https" }?.toString()

    /**
     * What the player's download button downloads for [item], or null when it has none: a file on the phone, a live
     * broadcast, or a stream that names no source (a loose Prehraj.to search result). Saved under the item's id, so the button and
     * the show pages find it again. A Prehraj.to item's [Episode.directUrl] is its file's stream (null until looked up).
     */
    fun downloadOf(item: MediaItem?): Episode? {
        item ?: return null
        if (item.localConfiguration?.uri?.scheme == "file" || isLive(item)) return null
        val ex = item.mediaMetadata.extras ?: return null
        val show = ex.getString(EXTRA_SHOW)?.takeIf { it.isNotBlank() } ?: return null
        val md = item.mediaMetadata
        val thumb = md.artworkUri?.toString()
        if (show == PREHRAJ) {
            val stream = item.localConfiguration?.uri?.toString()?.takeUnless { isPending(item) }
            val title = if (isSeriesKey(item.mediaId)) {
                // "Simpsonovi S05E03 · Name"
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

    /** [item] as a card shows it, online or from its file. */
    fun shownEpisode(item: MediaItem): Episode {
        val (date, time) = whenOf(item).split(" ").let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
        return episodeOf(item).copy(url = addressOf(item), date = date, time = time, thumbnailUrl = item.mediaMetadata.artworkUri?.toString())
    }

    /** [item] with the stream it resolved to, and its time if that is known by now. */
    fun resolved(item: MediaItem, url: String): MediaItem = item.also {
        if (it.mediaMetadata.extras?.getString(EXTRA_SHOW) == PREHRAJ) rememberPrehrajHost(url)
    }.buildUpon()
        .setUri(url)
        .setMimeType(mimeOf(url))
        .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(
            android.os.Bundle(item.mediaMetadata.extras ?: android.os.Bundle()).apply {
                remove(EXTRA_PENDING)
                // looking a YouTube video up has told its time
                val day = getString(EXTRA_WHEN).orEmpty()
                if (day.isNotEmpty() && ' ' !in day) com.ta3.downloader.BroadcastTimes.knownTime(item.mediaId, day)
                    .takeIf { it.isNotEmpty() }?.let { putString(EXTRA_WHEN, "$day $it") }
            }
        ).build())
        .build()

    private fun mimeOf(url: String): String? = when {
        url.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
        url.contains(".mpd") -> MimeTypes.APPLICATION_MPD
        else -> null
    }

    private fun itemFor(file: DownloadedFile, online: Episode? = null): MediaItem = MediaItem.Builder()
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
                    online?.let { putString(EXTRA_ONLINE, it.url); putString(EXTRA_ONLINE_SHOW, it.showName) }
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
    /** What a found video's row says in place of its date: channel and "pred 3 mesiacmi" (a Prehraj.to file: its dubbing, quality and size). */
    const val EXTRA_ABOUT = "about"
    const val EXTRA_AVATAR = "avatar"
    const val EXTRA_CHANNEL_ID = "channelId"
    private const val EXTRA_FOUND = "found"
    private const val EXTRA_LIVE = "live"
    private const val EXTRA_PENDING = "pending"
    /** The online episode a downloaded file came from (its page address), to fetch its picture ([VideoSwap]). */
    private const val EXTRA_EPISODE = "episode"
    /** The YouTube video a sound-only file is played for, and its channel: its picture is shown over the sound. */
    private const val EXTRA_ONLINE = "online"
    private const val EXTRA_ONLINE_SHOW = "onlineShow"
    const val EXTRA_SHOW = "show"
    private const val EXTRA_DIRECT = "direct"
    /** A film: its picture stands in for the video until it is played ([showsPoster]). */
    private const val EXTRA_POSTER = "poster"

    /** Where [item] was left; a download never played yet carries on from where its online episode was. */
    private fun resumeAt(context: Context, item: MediaItem): Long {
        val own = PlaybackPositions.resumeAt(context, item.mediaId)
        if (own > 0 || PlaybackPositions.isFinished(context, item.mediaId)) return own
        return item.mediaMetadata.extras?.getString(EXTRA_EPISODE)?.let { PlaybackPositions.resumeAt(context, it) } ?: 0L
    }

    /** What [forTv] starts goes to the TV: it isn't heard on the phone first, and its page stays closed. */
    private var toTv = false
    private var tvGot = false

    /** Runs [begin], which plays something as a tap on its card does, for a TV instead. False: it started nothing. */
    internal fun forTv(begin: () -> Unit): Boolean {
        toTv = true
        tvGot = false
        try { begin() } finally { toTv = false }
        return tvGot
    }

    private fun start(context: Context, items: List<MediaItem>, index: Int, open: Boolean = true, play: Boolean = true, downloads: Boolean = false, at: Long? = null, unasked: Boolean = false, sound: Boolean = true) {
        val forTv = toTv
        if (forTv) tvGot = true
        if (!unasked) CardPreview.lifted = null
        val i = index.coerceIn(0, items.lastIndex)
        withController(context) { c ->
            // no TV yet: it is laid ready, and plays once the TV has taken it over
            val play = play && (!forTv || Tv.device != null)
            val sameQueue = at == null && c.mediaItemCount == items.size &&
                items.indices.all { c.getMediaItemAt(it).mediaId == items[it].mediaId }
            val loaded = sameQueue && c.currentMediaItemIndex == i
            if (forTv && !play && !loaded) c.pause()
            if ((play || forTv) && !loaded) VideoSwap.begin(fromDownloads = downloads)
            if (loaded) {
                // already loaded: just carry on
                if (c.playbackState == Player.STATE_IDLE) c.prepare()
            } else if (sameQueue) {
                if (play) jumpTo(context, c, i) else seekWithin(context, c, i)
            } else {
                savePlace(context, c)
                if (!play) { c.pause(); started = false }
                c.setMediaItems(items, i, at ?: resumeAt(context, items[i]))
                c.prepare()
            }
            setSound(c, sound)
            Playback.unasked = unasked && !sound
            if (play) c.play()
        }
        if (open && !forTv) PlayerPage.open = true
    }

    /** Full screen for a page's player; it closes again, back to the page, when full screen ends. */
    fun openFullScreen(context: Context) {
        context.startActivity(Intent(context, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Jumps to another item of the queue (episode list in the player), remembering where the current one was left. */
    fun jumpTo(context: Context, c: MediaController, index: Int) {
        seekWithin(context, c, index)
        c.play()
    }

    private fun seekWithin(context: Context, c: MediaController, index: Int) {
        if (index != c.currentMediaItemIndex) {
            savePlace(context, c)
            c.seekTo(index, resumeAt(context, c.getMediaItemAt(index)))
        }
    }

    /** Stops and clears the player (the bar's close button). */
    fun stop(context: Context) = withController(context) { c ->
        savePlace(context, c)
        CardPreview.close()
        c.pause()
        c.clearMediaItems()
        c.stop()
        started = false
    }
}
