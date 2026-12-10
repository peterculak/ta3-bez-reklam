package com.ta3.downloader.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Plays downloaded episodes and online streams inside the app, in the background, with the usual lock screen /
 * notification / headphone controls (Media3 provides those). Remembers where each item was left
 * (see [PlaybackPositions]); a queue carries on to the next episode from where that one was left.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val handler = Handler(Looper.getMainLooper())
    private var currentId: String? = null

    private val saver = object : Runnable {
        override fun run() {
            session?.player?.let { if (it.isPlaying) save(it) }
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36")
            .setAllowCrossProtocolRedirects(true)
        // Some servers (e.g. Prehraj.to's) want a Referer: Playback keeps those per host
        val data = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, http)) { spec ->
            Playback.headersFor(spec.uri)?.let { spec.withAdditionalHeaders(it) } ?: spec
        }
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(data))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying) save(player) }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // The previous episode played to its end: next time it starts from the beginning
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) currentId?.let { PlaybackPositions.markFinished(this@PlaybackService, it) }
                currentId = mediaItem?.mediaId
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && mediaItem != null) {
                    val at = PlaybackPositions.resumeAt(this@PlaybackService, mediaItem.mediaId)
                    if (at > 0) player.seekTo(at)
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) player.currentMediaItem?.let { PlaybackPositions.markFinished(this@PlaybackService, it.mediaId) }
            }
        })
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
        handler.post(saver)
    }

    private fun save(player: Player) {
        val item = player.currentMediaItem ?: return
        if (player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE) return
        PlaybackPositions.save(this, item.mediaId, player.currentPosition, player.duration)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Swiped away from recents while paused: nothing to keep running for. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(saver)
        session?.run {
            save(player)
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
