package com.ta3.downloader.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import com.ta3.downloader.AppLogger
import com.ta3.downloader.YouTubeScraper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "Trailer"
/** Making a player takes the screen's thread a moment: not while the page opens. */
private const val OPENING_MS = 250L
/** Addresses of streams stop working after hours. */
private const val GOOD_MS = 30 * 60_000L

private class Kept(val tracks: YouTubeScraper.TvTracks, val at: Long)
/** Looked up before: opened again, the trailer plays at once. */
private val kept = java.util.concurrent.ConcurrentHashMap<String, Kept>()

private suspend fun tracksOf(id: String): YouTubeScraper.TvTracks? =
    kept[id]?.takeIf { System.currentTimeMillis() - it.at < GOOD_MS }?.tracks
        ?: try { YouTubeScraper.resolveTvTracks("https://www.youtube.com/watch?v=$id").also { kept[id] = Kept(it, System.currentTimeMillis()) } }
        catch (e: CancellationException) { throw e } catch (e: Exception) { null }
private const val PATIENCE_MS = 15_000L

/** Looks a trailer up ahead of its page being opened, where it would play by itself and data costs nothing. */
internal suspend fun warmTrailer(ids: List<String>) { if (OnlineVideo.previews && !OnlineVideo.metered) ids.firstOrNull()?.let { tracksOf(it) } }

/** The trailer on top of a film's page; the page draws its speaker. */
internal class Trailer {
    var player by mutableStateOf<ExoPlayer?>(null)
    var showing by mutableStateOf(false)
    var sound by mutableStateOf(false)
    /** Its place is in view; the page's list lets go of what is scrolled away. */
    var seen by mutableStateOf(false)
    /** None of the videos can be had. */
    var none by mutableStateOf(false)
    /** Asked for with a tap, where videos don't play by themselves. */
    var asked by mutableStateOf(false)
}

/**
 * Plays the first of the YouTube videos [ids] that can be had, over and over, silent until it or the page's
 * speaker is tapped, and stands still while it is scrolled away. [TrailerPicture] shows it. By itself only where the user lets videos do so (Nastavenia), else after a tap.
 */
@Composable
internal fun TrailerPlays(ids: List<String>, trailer: Trailer) {
    if (ids.isEmpty()) return
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val may = OnlineVideo.previews || trailer.asked
    LaunchedEffect(ids, may) {
        if (!may) return@LaunchedEffect
        val began = System.currentTimeMillis()
        for (id in ids.take(3)) {
            var at = 0L
            // YouTube refuses an address now and then (403): a fresh one goes on from there, at last the whole file's
            for (attempt in 1..3) {
                var p: ExoPlayer? = null
                try {
                    val tracks = if (attempt == 3) null else tracksOf(id)
                    delay(began + OPENING_MS - System.currentTimeMillis())
                    val made = trailerPlayer(context, id, tracks, at).also { p = it }
                    var failed = false
                    made.addListener(object : Player.Listener {
                        override fun onPlayerError(error: PlaybackException) { AppLogger.w(TAG, "$id failed at ${made.currentPosition}: ${error.cause?.message ?: error.message}"); failed = true }
                        override fun onRenderedFirstFrame() {
                            if (!trailer.showing) AppLogger.d(TAG, "$id shows ${System.currentTimeMillis() - began} ms after it was asked for")
                            trailer.showing = true
                        }
                        override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_BUFFERING && trailer.showing) AppLogger.w(TAG, "$id halts at ${made.currentPosition}") }
                        override fun onPlayWhenReadyChanged(play: Boolean, reason: Int) {
                            // a call, another app's sound, or the headphones pulled out: it goes on in silence
                            if (!play && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)) {
                                trailer.sound = false; made.silence(); made.play()
                            }
                        }
                    })
                    made.repeatMode = Player.REPEAT_MODE_ONE
                    trailer.player = made
                    withTimeoutOrNull(PATIENCE_MS) { while (!failed && made.playbackState != Player.STATE_READY) delay(50) }
                    if (made.playbackState == Player.STATE_READY) while (!failed) delay(200)   // plays, until the page is left
                    at = made.currentPosition
                    kept.remove(id)
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    AppLogger.w(TAG, "No stream for $id: ${e.message}")
                } finally {
                    trailer.player = null; trailer.showing = false; p?.release()
                }
            }
        }
        trailer.none = true
    }
    val player = trailer.player
    val runs = trailer.seen && lifecycle.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(player, runs) { if (runs) player?.play() else player?.pause() }
    LaunchedEffect(player, trailer.sound) {
        player ?: return@LaunchedEffect
        if (trailer.sound) { player.setAudioAttributes(CARD_SOUND, true); player.setHandleAudioBecomingNoisy(true); player.volume = 1f } else player.silence()
    }
}

/** The picture of [trailer], for the top of the page. */
@Composable
internal fun TrailerPicture(ids: List<String>, trailer: Trailer) {
    if (ids.isEmpty() || trailer.none) return
    val player = trailer.player
    val may = OnlineVideo.previews || trailer.asked
    DisposableEffect(trailer) { onDispose { trailer.seen = false } }
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { trailer.seen = it.size.height > 0 && it.boundsInRoot().height > 0f }
            .clickable(interactionSource = null, indication = null) {
                if (!may) trailer.asked = true else if (trailer.showing) trailer.sound = !trailer.sound
            }
    ) {
        // as high as the page's picture, its sides cut: a wide film would be a thin strip
        if (player != null) OnlinePictureView(OnlinePicture(player, trailer.showing, loading = false, available = true), fillUpTo = 2.5f)
        if (!may) Icon(
            Icons.Filled.PlayArrow, "Prehrať upútavku", tint = Color.White,
            modifier = Modifier.align(Alignment.Center).size(56.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)).padding(12.dp)
        )
    }
}

/** YouTube's whole files stop at 360p: its picture and sound come apart in [tracks], put together here, as for the TV. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private suspend fun trailerPlayer(context: android.content.Context, id: String, tracks: YouTubeScraper.TvTracks?, at: Long): ExoPlayer {
    val most = if (OnlineVideo.metered) 480 else 720
    val picture = tracks?.pictures?.let { all -> all.firstOrNull { it.height <= most } ?: all.lastOrNull() }
    if (tracks == null || picture == null) return silentPlayer(context, YouTubeScraper.resolvePlayableUrl("https://www.youtube.com/watch?v=$id"), at, card = true)
    AppLogger.d(TAG, "$id in ${picture.height}p")
    val from = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(PiecesSource.factory)
    // begins with half a second in hand: a trailer that halts once is better than one that is waited for
    val soon = androidx.media3.exoplayer.DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 30_000, 500, 1_500).build()
    return ExoPlayer.Builder(context).setLoadControl(soon).build().apply {
        silence()
        setMediaSource(MergingMediaSource(from.createMediaSource(MediaItem.fromUri(picture.url)), from.createMediaSource(MediaItem.fromUri(tracks.sound.url))), at)
        prepare()
    }
}
