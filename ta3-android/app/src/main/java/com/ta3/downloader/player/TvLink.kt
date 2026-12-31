package com.ta3.downloader.player

import androidx.media3.common.MediaItem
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
import com.ta3.downloader.AppLogger
import kotlin.math.roundToInt

/** A connected TV as [TvPlayer] drives it: over Google Cast ([CastLink]) or DLNA ([DlnaLink]). Used on the main thread. */
interface TvLink {
    enum class State { PLAYING, PAUSED, BUFFERING, FINISHED, FAILED, STOPPED }

    /** One thing for the TV to play. [id] tells the TV's reports on it from those on the one before. */
    class Load(
        val id: String, val item: MediaItem, val url: String, val mime: String, val fragmented: Boolean,
        val start: Long, val play: Boolean, val speed: Float
    ) {
        val live get() = Playback.isLive(item)
        val title get() = item.mediaMetadata.title?.toString().orEmpty()
        val picture get() = item.mediaMetadata.artworkUri?.takeIf { it.scheme == "http" || it.scheme == "https" }
    }

    interface Listener {
        fun onStatus()
        fun onProgress(at: Long, total: Long)
        fun onOther()
    }

    /** It can play faster and slower. */
    val speeds: Boolean
    /** It plays HLS of fragmented MP4 with the sound apart; else that is packed anew ([Repack]). */
    val fragments: Boolean
    /** It skips only in files whose server says it may, so they go through the phone ([TvFiles.relay]). */
    val needsLeave: Boolean
    /** 0..[TvPlayer.VOLUME_STEPS]. */
    var volume: Int
    val position: Long?
    val duration: Long?

    fun listen(to: Listener)
    fun unlisten()
    /** What it does with [id]; null when it doesn't say, or is at something else. */
    fun state(id: String): State?
    /** [done] with what went wrong, null when it plays. */
    fun load(what: Load, done: (error: String?) -> Unit)
    fun play()
    fun pause()
    fun stop()
    fun seek(to: Long, done: () -> Unit)
    fun speed(times: Float)
}

/** A TV with Google Cast. */
internal class CastLink(private val cast: CastSession) : TvLink {
    private val client: RemoteMediaClient? get() = cast.remoteMediaClient
    private var listener: TvLink.Listener? = null

    private val status = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() { listener?.onStatus() }
        override fun onMetadataUpdated() { listener?.onOther() }
    }
    private val progress = RemoteMediaClient.ProgressListener { at, total -> listener?.onProgress(at, total) }
    private val volumes = object : Cast.Listener() {
        override fun onVolumeChanged() { listener?.onOther() }
    }

    override fun listen(to: TvLink.Listener) {
        listener = to
        client?.registerCallback(status)
        client?.addProgressListener(progress, 1_000)
        cast.addCastListener(volumes)
    }

    override fun unlisten() {
        listener = null
        client?.unregisterCallback(status)
        client?.removeProgressListener(progress)
        cast.removeCastListener(volumes)
    }

    override val speeds = true
    override val fragments = true
    override val needsLeave = false
    override var volume: Int
        get() = try { (cast.volume * TvPlayer.VOLUME_STEPS).roundToInt().coerceIn(0, TvPlayer.VOLUME_STEPS) } catch (e: Exception) { 0 }
        set(v) { try { cast.volume = v / TvPlayer.VOLUME_STEPS.toDouble() } catch (e: Exception) { AppLogger.w("CastLink", "Volume: ${e.message}") } }
    override val position get() = client?.takeIf { it.hasMediaSession() }?.approximateStreamPosition
    override val duration get() = client?.streamDuration

    override fun state(id: String): TvLink.State? {
        val s = client?.mediaStatus ?: return null
        if (s.mediaInfo != null && s.mediaInfo?.contentId != id) return null
        return when (s.playerState) {
            MediaStatus.PLAYER_STATE_IDLE -> when (s.idleReason) {
                MediaStatus.IDLE_REASON_FINISHED -> TvLink.State.FINISHED
                MediaStatus.IDLE_REASON_ERROR -> TvLink.State.FAILED
                MediaStatus.IDLE_REASON_CANCELED -> TvLink.State.STOPPED
                else -> null
            }
            MediaStatus.PLAYER_STATE_BUFFERING, MediaStatus.PLAYER_STATE_LOADING -> TvLink.State.BUFFERING
            MediaStatus.PLAYER_STATE_PLAYING -> TvLink.State.PLAYING
            MediaStatus.PLAYER_STATE_PAUSED -> TvLink.State.PAUSED
            else -> null
        }
    }

    override fun load(what: TvLink.Load, done: (String?) -> Unit) {
        val c = client ?: return
        c.load(
            MediaLoadRequestData.Builder().setMediaInfo(infoFor(what)).setAutoplay(what.play)
                .apply { if (!what.live) setCurrentTime(what.start) } // live: at what is on now
                .setPlaybackRate(what.speed.toDouble()).build()
        ).setResultCallback { r ->
            done(if (r.status.isSuccess) null else "${r.status.statusCode} ${r.mediaError?.reason} ${r.mediaError?.detailedErrorCode}")
        }
    }

    private fun infoFor(what: TvLink.Load): MediaInfo {
        val md = what.item.mediaMetadata
        val sound = what.mime.startsWith("audio/")
        val about = MediaMetadata(if (sound) MediaMetadata.MEDIA_TYPE_MUSIC_TRACK else MediaMetadata.MEDIA_TYPE_MOVIE)
        md.title?.let { about.putString(MediaMetadata.KEY_TITLE, it.toString()) }
        md.subtitle?.let { about.putString(if (sound) MediaMetadata.KEY_ARTIST else MediaMetadata.KEY_SUBTITLE, readable(it.toString())) }
        what.picture?.let { about.addImage(WebImage(it)) }
        return MediaInfo.Builder(what.id)
            .setContentUrl(what.url).setContentType(what.mime)
            .setStreamType(if (what.live) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED).setMetadata(about)
            .apply {
                if (what.fragmented) {
                    setHlsSegmentFormat(HlsSegmentFormat.FMP4)
                    setHlsVideoSegmentFormat(HlsVideoSegmentFormat.FMP4)
                }
            }
            .build()
    }

    override fun play() { client?.play() }
    override fun pause() { client?.pause() }
    override fun stop() { client?.stop() }
    override fun seek(to: Long, done: () -> Unit) {
        client?.seek(MediaSeekOptions.Builder().setPosition(to).build())?.setResultCallback { done() }
    }
    override fun speed(times: Float) { client?.setPlaybackRate(times.toDouble()) }
}
