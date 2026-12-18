package com.ta3.downloader.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.ta3.downloader.AppLogger
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.Episode
import com.ta3.downloader.PlayResolver
import com.ta3.downloader.ui.LocalScreenShown
import com.ta3.downloader.ui.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "HeroVideo"
/** The page has come to rest, and whoever only passes through it needs no video. */
private const val HERO_AFTER_MS = 900L
/** Where in the episode the pieces are taken from: not its opening titles, nor its end. */
private val PIECES = listOf(0.12f, 0.34f, 0.56f, 0.78f)
private const val PIECE_MS = 7_000L
/** A shorter video is played from its start instead. */
private const val SHORT_MS = 90_000L
/** A piece that hasn't got going in this time isn't waited for. */
private const val PATIENCE_MS = 12_000L
private const val HERO_FADE_MS = 400L

private class Clip(val player: ExoPlayer) {
    var showing by mutableStateOf(false)
    var failed = false
}

/**
 * The highlights of [episode] over the top picture of a channel or a show: some short pieces of it, silent, once; then the
 * picture is back. Under the same conditions as the cards' videos ([rememberCardVideo]), and only while most of it is seen.
 * [cards]: the page's, which stay still meanwhile. [file]: the episode's download.
 */
@Composable
internal fun HeroVideo(of: Any, cards: PageCards? = null, file: DownloadedFile? = null, episode: suspend () -> Episode?) {
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val now by Playback.nowPlaying.collectAsState()
    var seen by remember { mutableStateOf(false) }
    var done by remember(of) { mutableStateOf(false) }
    var clip by remember { mutableStateOf<Clip?>(null) }
    val on = seen && !done && LocalScreenShown.current && lifecycle.isAtLeast(Lifecycle.State.STARTED) && now == null &&
        !PlayerStage.pageShown && !PlayerPage.covers && !PlayerStage.floats && CardPreview.takeover == null && Tv.device == null && OnlineVideo.mayShow(file)
    if (cards != null) {
        androidx.compose.runtime.SideEffect {
            cards.topSeen = seen && OnlineVideo.mayShow(file)
            cards.topGoes = done || clip?.showing == true
        }
        androidx.compose.runtime.DisposableEffect(cards) { onDispose { cards.topSeen = false } }
    }
    // closed in the corner on this page: whoever did it wants quiet here
    LaunchedEffect(of, now != null) { if (now != null) done = true }
    LaunchedEffect(of, on) {
        if (!on) return@LaunchedEffect
        delay(HERO_AFTER_MS)
        var played: Episode? = null
        val address = try {
            val e = episode()?.takeUnless(::isPodcast)
            if (e == null) { done = true; return@LaunchedEffect }
            played = e
            file?.takeIf { it.isVideo() }?.let { android.net.Uri.fromFile(java.io.File(it.localPath)).toString() }
                ?: withContext(Dispatchers.IO) { PlayResolver.resolveShared(e) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "No highlights for $of: ${e.message}")
            done = true
            return@LaunchedEffect
        }
        val mine = Clip(silentPlayer(context, address, card = true))
        mine.player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { AppLogger.e(TAG, "Highlights failed: ${error.message}"); played?.let(PlayResolver::forget); mine.failed = true }
        })
        clip = mine
        try {
            mine.play()
            done = true
        } finally {
            withContext(NonCancellable) {
                mine.player.pause()
                if (!done) delay(Motion.GROW + 150L)   // the last frame stays while the page moves away
                mine.showing = false
                delay(HERO_FADE_MS)
                if (clip === mine) clip = null
                mine.player.release()
            }
        }
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned {
        val h = it.size.height
        seen = h > 0 && it.boundsInRoot().height > h * 0.6f
    }) {
        clip?.let { OnlinePictureView(OnlinePicture(it.player, it.showing, loading = false, available = true)) }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private suspend fun Clip.play() {
    val p = player
    p.setSeekParameters(SeekParameters.CLOSEST_SYNC)   // where a piece begins exactly doesn't matter, that it begins soon does
    withTimeoutOrNull(PATIENCE_MS) { while (p.playbackState != Player.STATE_READY && !failed) delay(50) } ?: return
    val length = p.duration
    val starts = if (length == C.TIME_UNSET || length < SHORT_MS) listOf(0L) else PIECES.map { (length * it).toLong() }
    for (at in starts) {
        if (failed) return
        if (at > 0) p.seekTo(at)
        p.play()
        // the last frame of the piece before stays until this one goes
        withTimeoutOrNull(PATIENCE_MS) { while (!p.isPlaying && !failed) delay(30) } ?: return
        delay(120)
        if (failed) return
        showing = true
        val from = p.currentPosition
        withTimeoutOrNull(PIECE_MS + PATIENCE_MS) {
            while (p.currentPosition - from < PIECE_MS && p.playbackState != Player.STATE_ENDED && !failed) delay(50)
        }
    }
}
