package com.ta3.downloader.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** Online episodes whose stream is being looked up, by media id. */
    private val resolving = mutableSetOf<String>()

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
                resolveAround(player)
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && mediaItem != null) {
                    val at = PlaybackPositions.resumeAt(this@PlaybackService, mediaItem.mediaId)
                    if (at > 0) player.seekTo(at)
                }
            }
            // A placeholder that got prepared before its stream was found fails; the lookup prepares it again
            override fun onPlayerError(error: PlaybackException) { resolveAround(player) }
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

    /** Looks up the streams of the playing episode and the next one, if they are online placeholders. */
    private fun resolveAround(player: ExoPlayer) {
        val i = player.currentMediaItemIndex
        if (i < 0 || i >= player.mediaItemCount) return
        resolve(player, i)
        if (i + 1 < player.mediaItemCount) resolve(player, i + 1)
    }

    private fun resolve(player: ExoPlayer, index: Int) {
        val item = player.getMediaItemAt(index)
        if (!Playback.isPending(item) || !resolving.add(item.mediaId)) return
        scope.launch {
            val url = try {
                com.ta3.downloader.PlayResolver.resolve(Playback.episodeOf(item))
            } catch (e: Exception) {
                com.ta3.downloader.AppLogger.e("Play", "Resolve failed for ${item.mediaMetadata.title}: ${e.message}")
                null
            }
            resolving.remove(item.mediaId)
            // the queue may have changed meanwhile: find the item again
            val at = (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == item.mediaId } ?: return@launch
            val isCurrent = at == player.currentMediaItemIndex
            if (url == null) {
                if (isCurrent) {
                    android.widget.Toast.makeText(this@PlaybackService, "Nepodarilo sa prehrať: ${item.mediaMetadata.title}", android.widget.Toast.LENGTH_SHORT).show()
                    if (player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare() }
                }
                return@launch
            }
            com.ta3.downloader.AppLogger.i("Play", "Play ${item.mediaMetadata.title}: ${url.take(80)}")
            player.replaceMediaItem(at, Playback.resolved(item, url))
            if (isCurrent) player.seekTo(at, PlaybackPositions.resumeAt(this@PlaybackService, item.mediaId))
            if (player.playerError != null || player.playbackState == Player.STATE_IDLE) player.prepare()
        }
    }

    private fun save(player: Player) {
        val item = player.currentMediaItem ?: return
        if (Playback.isPending(item)) return // nothing played yet: keep its watched/continue mark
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
        scope.cancel()
        session?.run {
            save(player)
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
