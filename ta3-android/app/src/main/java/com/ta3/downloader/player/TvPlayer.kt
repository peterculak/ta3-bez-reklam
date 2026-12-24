package com.ta3.downloader.player

import android.content.Context
import android.os.Looper
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.cast.Cast
import com.google.android.gms.cast.HlsSegmentFormat
import com.google.android.gms.cast.HlsVideoSegmentFormat
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.ta3.downloader.AppLogger
import com.ta3.downloader.PlayResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The TV as the app's player: [PlaybackService] puts it in place of the phone's while casting, so every screen, the
 * player bar and the notification control the TV as they do the phone.
 *
 * The queue stays here and the TV only ever gets the one item it plays, because most of the queue means nothing to
 * a TV: online episodes not looked up yet, and files on the phone, which play from their online original instead.
 * What a TV can't get online comes from the phone ([TvFiles]): YouTube videos, passed on as they play ([TvVideos]),
 * and downloads whose original is gone.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class TvPlayer(private val context: Context, private var cast: CastSession) : SimpleBasePlayer(Looper.getMainLooper()) {
    private class Entry(val item: MediaItem, val uid: Any = Any())

    /** IDLE: nothing asked for. LOADING: looking up the stream, or the TV opening it. HALTED: failed or stopped on the TV. */
    private enum class Phase { IDLE, LOADING, ON_TV, HALTED, ENDED }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var queue = listOf<Entry>()
    private var index = 0
    private var phase = Phase.IDLE
    private var prepared = false
    private var wanted = false
    private var speed = 1f
    /** Where the item starts, or is being moved to; the TV's own place counts once it got there (null). */
    private var target: Long? = 0L
    /** The TV's last known place, for when the connection is gone. */
    private var lastPosition = 0L
    private var loading: Job? = null
    /** Names each thing sent to the TV, to tell its reports from those on the one before. */
    private var sent = 0
    private var advanced = false
    private var failures = 0

    private val files = TvFiles(context)
    /** The processor and the Wi-Fi stay on while the TV plays, also with the phone locked: the next episode has to be
     *  sent, and the phone may be where the video comes from. */
    private val awake = context.getSystemService(android.os.PowerManager::class.java)
        .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "ta3:tv").apply { setReferenceCounted(false) }
    @Suppress("DEPRECATION")
    private val wifi = context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
        .createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "ta3:tv").apply { setReferenceCounted(false) }

    private val client: RemoteMediaClient? get() = cast.remoteMediaClient

    private val status = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() = onTvStatus()
        override fun onMetadataUpdated() = invalidateState()
    }
    private val progress = RemoteMediaClient.ProgressListener { at, total ->
        if (phase == Phase.ON_TV && at > 0) {
            lastPosition = at
            if (total > 0 && total - at < FETCH_AHEAD_MS) fetchNext()
        }
    }
    private val volume = object : Cast.Listener() {
        override fun onVolumeChanged() = invalidateState()
    }

    init {
        listen()
        addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                val busy = player.playWhenReady && (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
                if (busy) { awake.acquire(); wifi.acquire() } else letSleep()
            }
        })
    }

    private fun letSleep() {
        if (awake.isHeld) awake.release()
        if (wifi.isHeld) wifi.release()
    }

    private fun listen() {
        client?.registerCallback(status)
        client?.addProgressListener(progress, 1_000)
        cast.addCastListener(volume)
    }

    private fun unlisten() {
        client?.unregisterCallback(status)
        client?.removeProgressListener(progress)
        cast.removeCastListener(volume)
    }

    /** The connection is back after a drop, perhaps as a new session. */
    fun attach(session: CastSession) {
        unlisten()
        cast = session
        listen()
        invalidateState()
    }

    // ─── What the app sees ────────────────────────────────────────────────────

    private fun position(): Long = target ?: client?.takeIf { phase == Phase.ON_TV && it.hasMediaSession() }
        ?.approximateStreamPosition?.takeIf { it > 0 } ?: lastPosition

    private fun durationMs(item: MediaItem): Long =
        client?.takeIf { phase == Phase.ON_TV }?.streamDuration?.takeIf { it > 0 } ?: PlaybackPositions.lengthOf(context, item.mediaId)

    override fun getState(): State {
        val b = State.Builder()
            .setAvailableCommands(COMMANDS)
            .setPlayWhenReady(wanted, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackParameters(PlaybackParameters(speed))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setDeviceInfo(DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMaxVolume(VOLUME_STEPS).build())
            .setDeviceVolume(volumeStep())
            .setPlaylist(queue.mapIndexed { i, e ->
                val ms = if (i == index) durationMs(e.item) else 0L
                MediaItemData.Builder(e.uid).setMediaItem(e.item).setIsSeekable(true)
                    .setDurationUs(if (ms > 0) ms * 1000 else C.TIME_UNSET).build()
            })
        if (queue.isEmpty()) return b.setPlaybackState(Player.STATE_IDLE).build()
        b.setCurrentMediaItemIndex(index).setContentPositionMs(PositionSupplier { position() })
        b.setPlaybackState(when (phase) {
            Phase.IDLE -> Player.STATE_IDLE
            Phase.LOADING -> Player.STATE_BUFFERING
            Phase.HALTED -> Player.STATE_READY
            Phase.ENDED -> Player.STATE_ENDED
            Phase.ON_TV -> when (client?.playerState) {
                MediaStatus.PLAYER_STATE_BUFFERING, MediaStatus.PLAYER_STATE_LOADING -> Player.STATE_BUFFERING
                else -> Player.STATE_READY
            }
        })
        if (advanced) {
            advanced = false
            b.setPositionDiscontinuity(Player.DISCONTINUITY_REASON_AUTO_TRANSITION, 0)
        }
        return b.build()
    }

    // ─── Playing ──────────────────────────────────────────────────────────────

    /** [passed]: a YouTube video passed on piece by piece, which not every TV may take. */
    private class Stream(val url: String, val mime: String, val fragmented: Boolean, val passed: Boolean = false)
    private var passing = false

    /** Looks up the current item's stream and has the TV play it from [target]. */
    private fun load(start: Long, onItsOwn: Boolean = false) {
        loading?.cancel()
        Tv.fetched = null
        TvVideos.only(setOfNotNull(queue.getOrNull(index)?.let { Playback.tvFetchOf(it.item) }))
        target = start.coerceAtLeast(0)
        lastPosition = target!!
        phase = Phase.LOADING
        val entry = queue.getOrNull(index) ?: return
        val id = "${++sent}"
        loading = scope.launch {
            val stream = try { streamOf(entry) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                AppLogger.e(TAG, "No stream for ${entry.item.mediaMetadata.title}: ${e.message}")
                failed(onItsOwn, "Nepodarilo sa prehrať na TV: ${entry.item.mediaMetadata.title}")
                return@launch
            }
            val c = client ?: return@launch
            passing = stream.passed
            AppLogger.i(TAG, "To the TV: ${entry.item.mediaMetadata.title} from ${target ?: 0} ms, ${stream.mime}: ${stream.url.take(80)}")
            val from = target ?: 0L
            c.load(
                MediaLoadRequestData.Builder().setMediaInfo(infoFor(id, queue.getOrNull(index)?.item ?: entry.item, stream))
                    .setAutoplay(wanted).setCurrentTime(from).setPlaybackRate(speed.toDouble()).build()
            ).setResultCallback { r ->
                if (id != "$sent" || phase != Phase.LOADING) return@setResultCallback
                if (!r.status.isSuccess) {
                    AppLogger.e(TAG, "The TV refused it: ${r.status.statusCode} ${r.mediaError?.reason} ${r.mediaError?.detailedErrorCode}")
                    if (passing) { fetchInstead(onItsOwn); return@setResultCallback }
                    failed(onItsOwn, "TV toto video neprehrá: ${entry.item.mediaMetadata.title}")
                    return@setResultCallback
                }
                failures = 0
                phase = Phase.ON_TV
                // what was asked for while the TV was opening it
                val at = target
                target = null
                if (at != null && at != from) seekOnTv(at)
                val playing = client?.isPaused == false
                if (wanted && !playing) client?.play() else if (!wanted && playing) client?.pause()
                onTvStatus()
            }
        }
        invalidateState()
    }

    /** The TV won't have the video piece by piece: fetch it whole and carry on from the same place. */
    private fun fetchInstead(onItsOwn: Boolean) {
        AppLogger.w(TAG, "Piece by piece doesn't work on this TV, fetching the whole video")
        TvVideos.refused = true
        load(position(), onItsOwn)
    }

    private fun fromPhone(file: java.io.File) = Stream(files.share(file), LanHttp.mimeOf(file), fragmented = false)

    /** Has the next video on the phone by the time this one ends. */
    private fun fetchNext() {
        val next = queue.getOrNull(index + 1)?.item ?: return
        val url = Playback.tvFetchOf(next)
        if (url != null && url != ahead) { ahead = url; TvVideos.prepare(context, url) }
    }
    private var ahead: String? = null

    private suspend fun streamOf(entry: Entry): Stream {
        val file = Playback.fileOf(entry.item)
        return try {
            val video = Playback.tvFetchOf(entry.item)
            when {
                video != null -> TvVideos.fetched(context, video)?.let(::fromPhone) ?: passedOn(video) ?: fromPhone(fetched(video))
                // a YouTube video downloaded with its picture
                file != null && Playback.tvEpisodeOf(entry.item)?.let(PlayResolver::isYoutube) == true -> fromPhone(file)
                else -> onlineOf(entry)
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // no longer online: the file on the phone, if only its sound
            AppLogger.w(TAG, "Not online for the TV (${e.message})${if (file != null) ", sending the file" else ""}")
            fromPhone(file ?: throw e)
        }
    }

    /** The YouTube video at [url] as a stream through the phone, starting at once; null when it can't be had that way. */
    private suspend fun passedOn(url: String): Stream? {
        if (TvVideos.refused) return null
        return try {
            Stream(files.share(url, TvVideos.tracks(url).await()), "application/dash+xml", fragmented = false, passed = true)
        } catch (e: Exception) {
            kotlin.coroutines.coroutineContext.ensureActive()
            AppLogger.w(TAG, "Can't pass the video on (${e.message}), fetching it")
            null
        }
    }

    /** The YouTube video at [url], fetched to the phone; [Tv.fetched] tells how far it is. */
    private suspend fun fetched(url: String): java.io.File = kotlinx.coroutines.coroutineScope {
        val job = TvVideos.fetch(context, url)
        val shown = launch {
            while (true) { TvVideos.progressOf(url)?.let { Tv.fetched = it }; kotlinx.coroutines.delay(200) }
        }
        try { job.await() } finally { shown.cancel(); Tv.fetched = null }
    }

    private suspend fun onlineOf(entry: Entry): Stream {
        val item = entry.item
        val episode = Playback.tvEpisodeOf(item) ?: throw Exception("no source")
        val minutes = (PlaybackPositions.lengthOf(context, item.mediaId) / 60_000).toInt()
        val url = Playback.streamOf(item)
            ?: PlayResolver.resolve(if (episode.durationSeconds > 0) episode else episode.copy(durationSeconds = minutes * 60))
        if (Playback.isPending(item)) {
            queue = queue.map { if (it === entry) Entry(Playback.resolved(item, url), entry.uid) else it }
            invalidateState()
        }
        val path = url.substringBefore('?').lowercase()
        val hls = url.contains(".m3u8")
        return Stream(
            url,
            when {
                hls -> "application/x-mpegURL"
                url.contains(".mpd") -> "application/dash+xml"
                path.endsWith(".mp3") -> "audio/mpeg"
                path.endsWith(".m4a") -> "audio/mp4"
                path.endsWith(".mkv") -> "video/x-matroska"
                else -> "video/mp4"
            },
            fragmented = hls && withContext(Dispatchers.IO) { isFragmented(url) }
        )
    }

    /** Whether a playlist's pieces are MP4 (play.joj.sk) rather than the usual MPEG-TS: the TV has to be told. */
    private fun isFragmented(master: String): Boolean = try {
        fun lines(u: String) = (java.net.URL(u).openConnection() as java.net.HttpURLConnection).run {
            connectTimeout = 4_000; readTimeout = 4_000
            try { url.toString() to inputStream.bufferedReader().readLines() } finally { disconnect() }
        }
        val (base, top) = lines(master)
        val variant = if (top.any { it.startsWith("#EXT-X-STREAM-INF") }) top.firstOrNull { it.isNotBlank() && !it.startsWith("#") } else null
        val list = if (variant != null) lines(java.net.URL(java.net.URL(base), variant.trim()).toString()).second else top
        list.any { it.startsWith("#EXT-X-MAP") }
    } catch (e: Exception) { false }

    private fun infoFor(id: String, item: MediaItem, stream: Stream): MediaInfo {
        val md = item.mediaMetadata
        val about = MediaMetadata(if (stream.mime.startsWith("audio/")) MediaMetadata.MEDIA_TYPE_MUSIC_TRACK else MediaMetadata.MEDIA_TYPE_MOVIE)
        md.title?.let { about.putString(MediaMetadata.KEY_TITLE, it.toString()) }
        md.subtitle?.let {
            about.putString(if (stream.mime.startsWith("audio/")) MediaMetadata.KEY_ARTIST else MediaMetadata.KEY_SUBTITLE, readable(it.toString()))
        }
        md.artworkUri?.takeIf { it.scheme == "http" || it.scheme == "https" }?.let { about.addImage(WebImage(it)) }
        return MediaInfo.Builder(id)
            .setContentUrl(stream.url).setContentType(stream.mime).setStreamType(MediaInfo.STREAM_TYPE_BUFFERED).setMetadata(about)
            .apply {
                if (stream.fragmented) {
                    setHlsSegmentFormat(HlsSegmentFormat.FMP4)
                    setHlsVideoSegmentFormat(HlsVideoSegmentFormat.FMP4)
                }
            }
            .build()
    }

    /** Nothing to play here: carry on with the next one when the queue got here by itself, else wait for the listener. */
    private fun failed(onItsOwn: Boolean, message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        if (onItsOwn && ++failures < 3 && index + 1 < queue.size) { index++; load(0, onItsOwn = true); return }
        failures = 0
        halt()
    }

    private fun halt() {
        target = position()
        wanted = false
        phase = Phase.HALTED
        invalidateState()
    }

    private fun onTvStatus() {
        val c = client
        val s = c?.mediaStatus
        if (phase == Phase.ON_TV && s != null && (s.mediaInfo == null || s.mediaInfo?.contentId == "$sent")) {
            when (s.playerState) {
                MediaStatus.PLAYER_STATE_IDLE -> when (s.idleReason) {
                    MediaStatus.IDLE_REASON_FINISHED -> { finished(); return }
                    MediaStatus.IDLE_REASON_ERROR -> {
                        AppLogger.e(TAG, "The TV gave up on ${queue.getOrNull(index)?.item?.mediaMetadata?.title}")
                        if (passing) { fetchInstead(false); return }
                        failed(false, "TV toto video neprehrá: ${queue.getOrNull(index)?.item?.mediaMetadata?.title}")
                        return
                    }
                    MediaStatus.IDLE_REASON_CANCELED -> { halt(); return }
                }
                // the TV's own remote plays and pauses too
                MediaStatus.PLAYER_STATE_PLAYING -> wanted = true
                MediaStatus.PLAYER_STATE_PAUSED -> wanted = false
            }
        }
        invalidateState()
    }

    private fun finished() {
        if (index + 1 < queue.size) {
            index++
            advanced = true
            load(0, onItsOwn = true)
        } else {
            target = durationMs(queue[index].item)
            phase = Phase.ENDED
            invalidateState()
        }
    }

    private fun seekOnTv(to: Long) {
        target = to
        client?.seek(MediaSeekOptions.Builder().setPosition(to).build())?.setResultCallback {
            if (target == to) { target = null; lastPosition = to }
            invalidateState()
        }
    }

    // ─── What the app asks for ────────────────────────────────────────────────

    private fun done(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        queue = mediaItems.map { Entry(it) }
        index = if (startIndex == C.INDEX_UNSET) 0 else startIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        failures = 0
        val start = if (startPositionMs == C.TIME_UNSET) 0L else startPositionMs
        if (queue.isEmpty()) clear() else if (prepared) load(start) else { target = start; lastPosition = start }
        return done()
    }

    override fun handleAddMediaItems(index: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> {
        val wasEmpty = queue.isEmpty()
        val at = index.coerceIn(0, queue.size)
        queue = queue.take(at) + mediaItems.map { Entry(it) } + queue.drop(at)
        if (wasEmpty) { this.index = 0; if (prepared) load(0) } else if (at <= this.index) this.index += mediaItems.size
        return done()
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        val current = queue.getOrNull(index)
        queue = queue.filterIndexed { i, _ -> i !in fromIndex until toIndex }
        val kept = queue.indexOfFirst { it === current }
        when {
            queue.isEmpty() -> { index = 0; clear() }
            kept >= 0 -> index = kept
            else -> { index = fromIndex.coerceAtMost(queue.size - 1); if (prepared) load(0) else target = 0 }
        }
        return done()
    }

    /** Items swapped for a fuller version of themselves keep playing; a different one in the current place starts. */
    override fun handleReplaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> {
        val current = queue.getOrNull(index)
        val old = queue.subList(fromIndex, toIndex.coerceAtMost(queue.size)).toList()
        val fresh = mediaItems.map { m -> Entry(m, old.firstOrNull { it.item.mediaId == m.mediaId }?.uid ?: Any()) }
        queue = queue.take(fromIndex) + fresh + queue.drop(toIndex)
        val kept = queue.indexOfFirst { it.uid === current?.uid }
        if (kept >= 0) index = kept
        else { index = index.coerceIn(0, (queue.size - 1).coerceAtLeast(0)); if (prepared && queue.isNotEmpty()) load(0) }
        return done()
    }

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> {
        val current = queue.getOrNull(index)
        val moved = queue.subList(fromIndex, toIndex).toList()
        val rest = queue.filterIndexed { i, _ -> i !in fromIndex until toIndex }
        queue = rest.take(newIndex) + moved + rest.drop(newIndex)
        index = queue.indexOfFirst { it === current }.coerceAtLeast(0)
        return done()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        if (!prepared) {
            prepared = true
            if (queue.isNotEmpty()) load(target ?: 0)
        }
        return done()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        wanted = playWhenReady
        when {
            phase == Phase.ON_TV -> if (playWhenReady) client?.play() else client?.pause()
            phase == Phase.HALTED && playWhenReady -> load(target ?: 0)
        }
        return done()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (mediaItemIndex !in queue.indices) return done()
        val to = if (positionMs == C.TIME_UNSET) 0L else positionMs.coerceAtLeast(0)
        val same = mediaItemIndex == index
        index = mediaItemIndex
        failures = 0
        when {
            !prepared || (same && phase == Phase.LOADING) -> { target = to; lastPosition = to }
            same && phase == Phase.ON_TV -> seekOnTv(to)
            else -> load(to)
        }
        return done()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        speed = playbackParameters.speed.coerceIn(0.5f, 2f)
        if (phase == Phase.ON_TV) client?.setPlaybackRate(speed.toDouble())
        return done()
    }

    override fun handleStop(): ListenableFuture<*> { clear(); return done() }

    private fun clear() {
        target = position()
        loading?.cancel()
        sent++
        if (phase == Phase.ON_TV || phase == Phase.LOADING) client?.stop()
        prepared = false
        phase = Phase.IDLE
    }

    override fun handleRelease(): ListenableFuture<*> {
        scope.cancel()
        unlisten()
        files.close()
        TvVideos.only(emptySet())
        Tv.fetched = null
        letSleep()
        return done()
    }

    // The phone's volume buttons turn the TV's volume
    private fun volumeStep(): Int = try { (cast.volume * VOLUME_STEPS).roundToInt().coerceIn(0, VOLUME_STEPS) } catch (e: Exception) { 0 }

    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int): ListenableFuture<*> {
        try { cast.volume = deviceVolume.coerceIn(0, VOLUME_STEPS) / VOLUME_STEPS.toDouble() } catch (e: Exception) { AppLogger.w(TAG, "Volume: ${e.message}") }
        return done()
    }

    override fun handleIncreaseDeviceVolume(flags: Int) = handleSetDeviceVolume(volumeStep() + 1, flags)
    override fun handleDecreaseDeviceVolume(flags: Int) = handleSetDeviceVolume(volumeStep() - 1, flags)

    private companion object {
        const val TAG = "TvPlayer"
        /** As TVs count it, so one press of a volume button is one step on the TV. */
        const val VOLUME_STEPS = 100
        /** How long before the end the next YouTube video is fetched. */
        const val FETCH_AHEAD_MS = 180_000L
        val COMMANDS: Player.Commands = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP, Player.COMMAND_RELEASE,
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SET_SPEED_AND_PITCH,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA,
            Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS,
            Player.COMMAND_GET_DEVICE_VOLUME, Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS, Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS
        ).build()
    }
}
