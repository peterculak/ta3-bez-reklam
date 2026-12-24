package com.ta3.downloader.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.android.gms.cast.framework.CastSession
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
    /** The phone's own player, and the TV's while casting. */
    private var phone: ExoPlayer? = null
    private var tv: TvPlayer? = null
    /** What the session sees of [phone]: live TV without seeking ([LiveFace]). */
    private var face: LiveFace? = null
    private var keeper: LiveKeeper? = null
    private val handler = Handler(Looper.getMainLooper())
    private var currentId: String? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** Online episodes whose stream is being looked up, by media id. */
    private val resolving = mutableSetOf<String>()

    /** Keeps [playing] true to the player of the session (the phone's or the TV's). */
    private fun notePlaying() {
        val p = session?.player
        val now = p != null && p.playWhenReady && p.mediaItemCount > 0 &&
            (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING || resolving.isNotEmpty())
        if (_playing.value && !now) stoppedMs = System.currentTimeMillis()
        _playing.value = now
    }

    companion object {
        private val _playing = kotlinx.coroutines.flow.MutableStateFlow(false)
        /** Something plays (or is about to), here or on the TV. Can be read from any thread. */
        val playing: kotlinx.coroutines.flow.StateFlow<Boolean> = _playing
        private val _buffered = kotlinx.coroutines.flow.MutableStateFlow<Pair<String?, Long>>(null to 0L)
        /** How far the player has buffered, and of which item: a controller only hears of it now and then, the seek bars want it often. */
        val buffered: kotlinx.coroutines.flow.StateFlow<Pair<String?, Long>> = _buffered
        /** When it last stopped or was paused. */
        @Volatile var stoppedMs = 0L
            private set
    }

    private val bufferTick = object : Runnable {
        override fun run() {
            session?.player?.let { _buffered.value = it.currentMediaItem?.mediaId to it.bufferedPosition }
            handler.postDelayed(this, 500)
        }
    }

    private val saver = object : Runnable {
        override fun run() {
            session?.player?.let { if (it.isPlaying) save(it) }
            handler.postDelayed(this, 5_000)
        }
    }

    private var watch: com.ta3.downloader.YouTubeWatch.Watch? = null

    /** Once a second: tells the YouTube account what the phone's player plays, if it is a YouTube video and somebody is signed in. */
    private val watcher = object : Runnable {
        override fun run() {
            try {
                val p = phone
                val item = p?.currentMediaItem
                val episode = if (p != null && item != null && com.ta3.downloader.YouTubeAccount.isSignedIn.value && !Playback.isPending(item))
                    Playback.tvEpisodeOf(item)?.takeIf { com.ta3.downloader.PlayResolver.isYoutube(it) } else null
                val id = episode?.let { com.ta3.downloader.youTubeVideoId(it.url) }
                if (watch?.videoId != id) { watch?.stop(); watch = id?.let { com.ta3.downloader.YouTubeWatch.Watch(it, Playback.isLive(item)) } }
                if (p != null) watch?.tick(p.isPlaying, p.currentPosition)
            } catch (e: Exception) { com.ta3.downloader.AppLogger.d("YouTubeWatch", "tick: ${e.javaClass.simpleName}") }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Some servers (e.g. Prehraj.to's) want a Referer: Playback keeps those per host
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(Playback.mediaSourceFactory(this))
            .setAudioAttributes(
                Playback.SPEECH,
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        player.addListener(listenerFor(player))
        val face = LiveFace(player).also { this.face = it }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, com.ta3.downloader.MainActivity::class.java).setAction(com.ta3.downloader.MainActivity.ACTION_OPEN_PLAYER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaSession.Builder(this, face).setSessionActivity(open).build()
        handler.post(saver)
        handler.post(bufferTick)
        handler.post(watcher)
        phone = player
        keeper = LiveKeeper(this, player, face, scope) { resolve(player, player.currentMediaItemIndex) }
        Tv.connect(this, tvSessions)
    }

    /** Keeps positions and looks up streams; the phone's player and the TV ([TvPlayer]) both report here. */
    private fun listenerFor(player: Player) = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying) save(player) }
        override fun onEvents(player: Player, events: Player.Events) {
            notePlaying()
            com.ta3.downloader.widget.Widgets.notePlayer(this@PlaybackService, player.currentMediaItem?.mediaId, player.isPlaying)
        }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // The previous episode played to its end: next time it starts from the beginning
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && !Playback.unasked) currentId?.let { PlaybackPositions.markFinished(this@PlaybackService, it) }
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
            if (state == Player.STATE_ENDED && !Playback.unasked) player.currentMediaItem?.let { PlaybackPositions.markFinished(this@PlaybackService, it.mediaId) }
        }
    }

    /** Casting began or ended: the session, and with it every screen and the notification, moves to the other player. */
    private val tvSessions = object : Tv.Sessions {
        override fun onTv(cast: CastSession) {
            tv?.let { it.attach(cast); return } // the same TV, back after a dropped connection
            val from = phone ?: return
            val to = TvPlayer(this@PlaybackService, cast)
            to.addListener(listenerFor(to))
            tv = to
            Playback.setSound(from, true) // on the TV it is heard
            hand(from, to, play = from.mediaItemCount > 0) // picking a TV means play, paused here or not
            from.stop()
            from.clearMediaItems()
        }

        override fun onPhone(play: Boolean) {
            val from = tv ?: return
            val to = phone ?: return
            tv = null
            hand(from, to, play)
            from.release()
        }
    }

    /** Moves the queue, the place in it and the speed from one player to the other, and the session with them. */
    private fun hand(from: Player, to: Player, play: Boolean) {
        save(from)
        val items = (0 until from.mediaItemCount).map { from.getMediaItemAt(it) }
        val index = from.currentMediaItemIndex
        val position = from.currentPosition
        val speed = from.playbackParameters
        from.pause()
        to.playWhenReady = play
        to.playbackParameters = speed
        if (items.isNotEmpty()) {
            to.setMediaItems(items, index, position)
            to.prepare()
        }
        session?.player = if (to === phone) face ?: to else to
        notePlaying()
    }

    /** Looks up the streams of the playing episode and the next one, if they are online placeholders. */
    private fun resolveAround(player: Player) {
        if (player is TvPlayer) return // looks up its own
        val i = player.currentMediaItemIndex
        if (i < 0 || i >= player.mediaItemCount) return
        resolve(player, i)
        if (i + 1 < player.mediaItemCount) resolve(player, i + 1)
    }

    private fun resolve(player: Player, index: Int) {
        if (index < 0 || index >= player.mediaItemCount) return
        val item = player.getMediaItemAt(index)
        val live = Playback.isLiveTv(item) && player === phone
        if (live && keeper?.waiting == true) return // it tries again by itself, when it is time
        if (!Playback.isPending(item) || !resolving.add(item.mediaId)) return
        if (Playback.failure.value?.id == item.mediaId) Playback.failure.value = null
        scope.launch {
            var failure: Exception? = null
            val url = try {
                com.ta3.downloader.PlayResolver.resolve(Playback.episodeOf(item))
            } catch (e: Exception) {
                com.ta3.downloader.AppLogger.e("Play", "Resolve failed for ${item.mediaMetadata.title}: ${e.message}")
                failure = e
                null
            }
            resolving.remove(item.mediaId)
            handler.post(::notePlaying) // after what follows has been done with it
            // the queue may have changed meanwhile: find the item again
            val at = (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == item.mediaId } ?: return@launch
            val isCurrent = at == player.currentMediaItemIndex
            if (url == null) {
                if (live) { if (isCurrent) keeper?.lookUpFailed(); return@launch }
                if (isCurrent) {
                    val reason = failure?.let { if (Playback.isFilmKey(item.mediaId)) com.ta3.downloader.PrehrajScraper.reasonOf(it) else com.ta3.downloader.YouTubeScraper.reasonOf(it) }
                    if (Playback.isFound(item)) {
                        player.pause()
                        // said under the player, where it stays; a toast when that isn't on show
                        Playback.failure.value = Playback.Failure(item.mediaId, reason, final = failure is org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException)
                        if (PlayerPage.open) return@launch
                    }
                    android.widget.Toast.makeText(this@PlaybackService, listOfNotNull("Nepodarilo sa prehrať: ${item.mediaMetadata.title}", reason).joinToString("\n"), android.widget.Toast.LENGTH_SHORT).show()
                    if (player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare() }
                }
                return@launch
            }
            com.ta3.downloader.AppLogger.i("Play", "Play ${item.mediaMetadata.title}: ${url.take(80)}")
            player.replaceMediaItem(at, Playback.resolved(item, url))
            if (isCurrent) {
                if (Playback.isLive(item)) player.seekToDefaultPosition(at) // what is on air now
                else player.seekTo(at, PlaybackPositions.resumeAt(this@PlaybackService, item.mediaId))
            }
            if (player.playerError != null || player.playbackState == Player.STATE_IDLE) player.prepare()
            if (live && isCurrent) keeper?.started()
        }
    }

    private fun save(player: Player) {
        val item = player.currentMediaItem ?: return
        if (Playback.isLive(item) || Playback.unasked) return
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
        com.ta3.downloader.widget.Widgets.notePlayer(this, null, false)
        handler.removeCallbacks(saver)
        handler.removeCallbacks(watcher)
        watch?.stop()
        keeper?.release()
        keeper = null
        scope.cancel()
        Tv.disconnect(this)
        session?.run {
            save(player)
            release()
        }
        tv?.release()
        phone?.release()
        tv = null
        phone = null
        session = null
        notePlaying()
        super.onDestroy()
    }
}
