package com.ta3.downloader.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.ta3.downloader.AppLogger
import com.ta3.downloader.LiveTv
import com.ta3.downloader.TvGuide
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the screens and the notification see of the phone's player: live TV ([Playback.isLiveTv]) can't be seeked, so the seek
 * commands are gone while it plays and a seek is ignored. Also tells [LiveKeeper] whether there is a screen to draw on.
 * Everything else passes through untouched.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class LiveFace(private val exo: ExoPlayer) : ForwardingPlayer(exo) {
    /** A surface is set: the video is drawn somewhere, so a first picture is to be expected. */
    @Volatile var drawn = false
        private set

    private fun live() = Playback.isLiveTv(exo.currentMediaItem)

    override fun getAvailableCommands(): Player.Commands =
        if (!live()) super.getAvailableCommands() else super.getAvailableCommands().buildUpon().removeAll(*SEEKS).build()
    override fun isCommandAvailable(command: Int): Boolean = if (live() && command in SEEKS) false else super.isCommandAvailable(command)

    override fun seekTo(positionMs: Long) { if (!live()) super.seekTo(positionMs) }
    override fun seekTo(mediaItemIndex: Int, positionMs: Long) { if (!live()) super.seekTo(mediaItemIndex, positionMs) }
    override fun seekBack() { if (!live()) super.seekBack() }
    override fun seekForward() { if (!live()) super.seekForward() }
    override fun seekToDefaultPosition() { if (!live()) super.seekToDefaultPosition() }

    override fun setVideoSurface(surface: Surface?) { drawn = surface != null; super.setVideoSurface(surface) }
    override fun setVideoSurfaceHolder(holder: SurfaceHolder?) { drawn = holder != null; super.setVideoSurfaceHolder(holder) }
    override fun setVideoSurfaceView(view: SurfaceView?) { drawn = view != null; super.setVideoSurfaceView(view) }
    override fun setVideoTextureView(view: TextureView?) { drawn = view != null; super.setVideoTextureView(view) }
    override fun clearVideoSurface() { drawn = false; super.clearVideoSurface() }
    override fun clearVideoSurface(surface: Surface?) { drawn = false; super.clearVideoSurface(surface) }
    override fun clearVideoSurfaceHolder(holder: SurfaceHolder?) { drawn = false; super.clearVideoSurfaceHolder(holder) }
    override fun clearVideoSurfaceView(view: SurfaceView?) { drawn = false; super.clearVideoSurfaceView(view) }
    override fun clearVideoTextureView(view: TextureView?) { drawn = false; super.clearVideoTextureView(view) }

    private companion object {
        val SEEKS = intArrayOf(
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION
        )
    }
}

/**
 * Keeps live TV going on the phone's player. A stream that fails (any playback error, an HTTP 401/403/404 of an expired address
 * among them), shows no picture within a few seconds of starting, or waits for data too long is started again: its address is
 * looked up afresh and it plays at the live edge. Without a network it tries again, less and less often, and at once when the
 * network is back. Coming back from a pause it goes to what is on air now. The programme it shows follows [TvGuide].
 * [lookUp] has the service look the current item's stream up ([PlaybackService]).
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class LiveKeeper(
    context: Context,
    private val exo: ExoPlayer,
    private val face: LiveFace,
    private val scope: CoroutineScope,
    private val lookUp: () -> Unit
) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val net = context.getSystemService(ConnectivityManager::class.java)

    /** When the stream was last started from a looked-up address; 0 = not playing one now. */
    private var startedAt = 0L
    private var shown = false
    private var waitingSince = 0L
    /** Tries in a row that brought no picture. */
    private var attempt = 0
    /** A try is due later ([retry] is posted): the service doesn't look the stream up before. */
    var waiting = false
        private set
    private var pausedAt = 0L

    private fun current() = exo.currentMediaItem?.takeIf { Playback.isLiveTv(it) }
    private fun now() = android.os.SystemClock.elapsedRealtime()

    private val retry = Runnable {
        waiting = false
        if (current() != null && exo.playWhenReady) lookUp()
    }

    private val tick = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 1_000)
            val item = current() ?: return
            if (!exo.playWhenReady || waiting || startedAt == 0L || Playback.isPending(item)) return
            val waitingFor = if (waitingSince > 0) now() - waitingSince else 0L
            if (LiveTv.needsRestart(now() - startedAt, shown, waitingFor, attempt)) {
                restart(if (shown) "no data for ${waitingFor / 1000} s" else "no picture in ${(now() - startedAt) / 1000} s")
            }
            followGuide()
        }
    }

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: Network) {
            handler.post {
                if (waiting) { handler.removeCallbacks(retry); retry.run() }
            }
        }
    }

    init {
        exo.addListener(this)
        handler.post(tick)
        runCatching { net?.registerDefaultNetworkCallback(network) }
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        runCatching { net?.unregisterNetworkCallback(network) }
        exo.removeListener(this)
    }

    /** The service has put a looked-up address in and prepared it. */
    fun started() {
        startedAt = now()
        shown = false
        waitingSince = if (exo.playbackState == Player.STATE_BUFFERING) now() else 0L
    }

    /** Looking the address up failed: try again later. */
    fun lookUpFailed() {
        if (current() == null) return
        schedule()
    }

    override fun onRenderedFirstFrame() { if (current() != null) picture() }

    override fun onPlaybackStateChanged(state: Int) {
        if (current() == null) return
        when (state) {
            Player.STATE_BUFFERING -> if (waitingSince == 0L) waitingSince = now()
            Player.STATE_READY -> { waitingSince = 0L; if (!face.drawn) picture() } // nothing to draw on: the sound is all there is
            else -> waitingSince = 0L
        }
    }

    private fun picture() {
        if (!shown) AppLogger.i(TAG, "${exo.currentMediaItem?.mediaId}: on air ${now() - startedAt} ms after the address, ${now() - Playback.liveAskedAt} ms after asked")
        shown = true
        attempt = 0
    }

    override fun onPlayerError(error: PlaybackException) {
        val item = current() ?: return
        if (Playback.isPending(item)) return // a placeholder prepared before its address: the lookup prepares it again
        restart("${error.errorCodeName}: ${error.cause?.message ?: error.message}")
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        val item = current() ?: return
        if (!playWhenReady) {
            pausedAt = now()
            handler.removeCallbacks(retry)
            waiting = false
            return
        }
        when {
            // stopped by a failure, or paused while it was being brought back
            Playback.isPending(item) -> { handler.removeCallbacks(retry); waiting = false; lookUp() }
            exo.playerError != null -> restart("played again after an error")
            // back from a pause: what is on air now, not what was
            pausedAt > 0 && now() - pausedAt > RESUME_EDGE_MS -> { exo.seekToDefaultPosition(); started() }
        }
        pausedAt = 0L
    }

    override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED && mediaItem?.mediaId == lastId) return // the same, replaced
        lastId = mediaItem?.mediaId
        handler.removeCallbacks(retry)
        waiting = false
        attempt = 0
        startedAt = 0L
        shown = false
        waitingSince = 0L
        pausedAt = 0L
    }
    private var lastId: String? = null

    /** Stops the stream and looks its address up afresh, after a wait that grows with each try that brings no picture. */
    private fun restart(why: String) {
        val item = current() ?: return
        val channel = LiveTv.channelOf(item.mediaId) ?: return
        AppLogger.w(TAG, "${channel.key}: start again (try ${attempt + 1}), $why")
        LiveTv.forget(channel)
        startedAt = 0L
        shown = false
        waitingSince = 0L
        schedule() // first: the service hears of the placeholder at once and must leave it to the try
        exo.stop()
        exo.replaceMediaItem(exo.currentMediaItemIndex, Playback.pending(item))
    }

    private fun schedule() {
        handler.removeCallbacks(retry)
        val wait = LiveTv.retryDelay(attempt++)
        waiting = true
        handler.postDelayed(retry, wait)
    }

    private var guideAsked = 0L

    /** Puts the programme on air now in the item's title, from the kept guide; asks for a fresh one when it has run out. */
    private fun followGuide() {
        val item = current() ?: return
        val channel = LiveTv.channelOf(item.mediaId) ?: return
        val wall = System.currentTimeMillis()
        val onAir = TvGuide.cached(wall).find { it.channel === channel } ?: return
        val md = Playback.liveMetadata(channel, onAir.now)
        val extras = item.mediaMetadata.extras
        if (md.title != item.mediaMetadata.title || md.extras?.getString(Playback.EXTRA_ABOUT) != extras?.getString(Playback.EXTRA_ABOUT)) {
            // same address: the player takes the new words without starting again
            val keep = md.buildUpon().setExtras(android.os.Bundle(extras ?: android.os.Bundle()).apply {
                putString(Playback.EXTRA_ABOUT, md.extras?.getString(Playback.EXTRA_ABOUT))
            }).build()
            exo.replaceMediaItem(exo.currentMediaItemIndex, item.buildUpon().setMediaMetadata(keep).build())
        }
        if ((onAir.now == null || onAir.next == null) && wall - guideAsked > 60_000) {
            guideAsked = wall
            scope.launch { TvGuide.onAir() }
        }
    }

    private companion object {
        const val TAG = "LiveKeeper"
        /** Paused longer than this, it goes back to the live edge when played again. */
        const val RESUME_EDGE_MS = 10_000L
    }
}
