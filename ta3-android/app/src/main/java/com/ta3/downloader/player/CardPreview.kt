package com.ta3.downloader.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.ta3.downloader.AppLogger
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.Episode
import com.ta3.downloader.PlayResolver
import com.ta3.downloader.TYZDEN_SHOWS
import com.ta3.downloader.ui.LocalScreenShown
import com.ta3.downloader.ui.Motion
import com.ta3.downloader.ui.Picture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/*
 * An episode's card on its show's page: the first one plays silently in its place, and a tap on any of them makes its
 * picture grow into the player on top ([PlayerStage]), which carries on from the same moment, with sound.
 *
 * The silent video has a player of its own, so whatever the app plays is left alone and no place is remembered for an
 * episode nobody opened. After a tap its last frame flies up and stays until the app's player shows its own first one.
 */

/** A card's picture on its way to the top of the player's page, and lying there until the player has a picture. */
internal class Takeover(
    val ids: List<String>, val frame: ImageBitmap?, val picture: String?, val from: Rect,
    /** The card's player, let go when the movement is over (doing it costs a frame). */
    val spare: ExoPlayer?
) {
    val way = Animatable(0f)
    val alpha = Animatable(1f)
    /** It is drawn over the page, so the card's own is hidden. */
    var flying by mutableStateOf(false)
    var landed by mutableStateOf(false)
    /** The player's page is built under it. */
    var page by mutableStateOf(false)
    /** The player shows its video. */
    var playing by mutableStateOf(false)
    /** ... or a download's online picture. */
    var online by mutableStateOf(false)

    /** Where the picture is now, [to] being its place on the page. */
    fun now(to: Rect) = lerp(from, to, way.value)
    /** How far under its place the page's sheet is, which hangs on the picture all the way. */
    fun below(to: Rect) = if (landed) 0f else now(to).bottom - to.bottom
}

/** As the player's own way between the corner and its page (YouTube's, measured: [PlayerStage]). */
private const val TAKEOVER_MS = 350
/** The page is there, over the one left, well before the picture arrives. */
internal const val TAKEOVER_PAGE_MS = 160

internal object CardPreview {
    var takeover by mutableStateOf<Takeover?>(null)
        private set

    /** Starts the movement; before the player's page opens, which then comes with it. */
    fun begin(context: Context, t: Takeover) {
        takeover?.let(::end)
        takeover = t
        Playback.withController(context) { c ->
            c.addListener(object : Player.Listener {
                // its first picture may stand a moment before the sound is ready: taken over once both go
                private var drawn = false
                override fun onRenderedFirstFrame() { drawn = c.currentMediaItem?.mediaId in t.ids; check() }
                override fun onIsPlayingChanged(isPlaying: Boolean) = check()
                private fun check() {
                    if (drawn && c.isPlaying) t.playing = true
                    if (t.playing || takeover !== t) c.removeListener(this)
                }
            })
        }
    }

    fun end(t: Takeover) {
        t.spare?.release()
        VideoSwap.dropHanded()
        if (takeover === t) takeover = null
    }
}

private const val TAG = "CardPreview"
/** The page has come to rest before its card starts. */
private const val START_AFTER_MS = 450L
/** Addresses of streams stop working after hours; one this old is looked up again. */
private const val ADDRESS_GOOD_MS = 30 * 60_000L

/** What a card knows of its picture and of the video in it. */
internal class CardVideo {
    var player by mutableStateOf<ExoPlayer?>(null)
    var showing by mutableStateOf(false)
    var view: TextureView? = null
    var at: LayoutCoordinates? = null
    var seen by mutableStateOf(false)
    var address: String? = null
    var addressAt = 0L
    /** Where it was when the card was scrolled away or the app left. */
    var heldAt: Long? = null
    /** It can't be played here, or it has played to its end. */
    var over by mutableStateOf(false)

    /** The small player was closed over it: whoever did that wants quiet, until they scroll on. */
    var held by mutableStateOf(false)
        private set
    private var floated = false
    private var y = 0f
    private var heldY = 0f

    fun floats(now: Boolean) {
        if (floated && !now) { held = true; heldY = y }
        floated = now
    }

    fun movedTo(newY: Float, scrolled: Float) {
        y = newY
        if (held && kotlin.math.abs(y - heldY) > scrolled) held = false
    }

    fun letGo() { player?.release(); player = null; showing = false; view = null }
}

/** The file holds the picture too, not only the sound. */
private fun DownloadedFile.isVideo() = localPath.endsWith(".mp4", ignoreCase = true) && File(localPath).exists()

/**
 * The card's video. [plays]: it starts by itself, silently, once it can be seen, unless something floats in the corner
 * already (one moving picture is enough), a TV is on, or the network is paid for by the megabyte.
 */
@Composable
internal fun rememberCardVideo(episode: Episode, file: DownloadedFile?, plays: Boolean): CardVideo {
    val video = remember(episode.url) { CardVideo() }
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val now by Playback.nowPlaying.collectAsState()
    val ids = remember(episode, file) { Playback.idsOf(episode, file) }
    val floats = PlayerStage.floats
    video.floats(floats)   // before it is asked below, so that the card doesn't begin for a moment
    val on = plays && !video.held && LocalScreenShown.current && video.seen && !video.over && lifecycle.isAtLeast(Lifecycle.State.STARTED) &&
        !PlayerStage.pageShown && !PlayerPage.open && CardPreview.takeover == null && Tv.device == null &&
        !floats && now?.id !in ids && TYZDEN_SHOWS.none { it.name == episode.showName }
    DisposableEffect(video) { onDispose { video.letGo() } }
    LaunchedEffect(video, on) {
        if (!on) {
            val p = video.player ?: return@LaunchedEffect
            p.pause()
            video.heldAt = p.currentPosition
            delay(Motion.GROW + 150L)   // the last frame stays while the page moves away
            video.letGo()
            return@LaunchedEffect
        }
        video.player?.let { it.play(); return@LaunchedEffect }
        val local = file?.takeIf { it.isVideo() }
        if (local == null && context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) return@LaunchedEffect
        val began = System.currentTimeMillis()
        val address = local?.let { Uri.fromFile(File(it.localPath)).toString() }
            ?: video.address?.takeIf { began - video.addressAt < ADDRESS_GOOD_MS }
            ?: try {
                withContext(Dispatchers.IO) { PlayResolver.resolve(episode) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "No video for ${episode.url}: ${e.message}")
                video.over = true
                return@LaunchedEffect
            }
        if (address != video.address) { video.address = address; video.addressAt = began }
        delay((START_AFTER_MS - (System.currentTimeMillis() - began)).coerceAtLeast(0))
        val from = video.heldAt ?: ids.maxOf { PlaybackPositions.resumeAt(context, it) }
        val p = silentPlayer(context, address, from)
        p.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { if (video.player === p) video.showing = true }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                // a podcast: nothing to show, so nothing to load
                if (video.player === p && !tracks.isEmpty && !tracks.containsType(androidx.media3.common.C.TRACK_TYPE_VIDEO)) video.over = true
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && video.player === p) { video.heldAt = 0; video.showing = false; video.over = true }
            }
            override fun onPlayerError(error: PlaybackException) {
                AppLogger.e(TAG, "Card's video failed: ${error.message}")
                if (video.player === p) { video.showing = false; video.over = true }
            }
        })
        p.playWhenReady = true
        video.player = p
    }
    return video
}

/** Tells [video] where its card's picture is, and hides the picture while it flies. */
@Composable
internal fun Modifier.cardPicture(video: CardVideo, ids: List<String>): Modifier {
    val scrolled = with(LocalDensity.current) { 24.dp.toPx() }
    return onGloballyPositioned {
        video.at = it
        video.movedTo(it.positionInRoot().y, scrolled)
        video.seen = it.boundsInRoot().height >= it.size.height / 2f
    }.graphicsLayer { alpha = if (CardPreview.takeover?.let { it.flying && !it.landed && it.ids == ids } == true) 0f else 1f }
}

/** The video over the card's still picture. */
@Composable
internal fun CardVideoView(video: CardVideo) {
    OnlinePictureView(OnlinePicture(video.player, video.showing, loading = false, available = true), onView = { video.view = it })
}

/**
 * The card was tapped: its picture sets off, and [play] gets the moment its video had got to and the address it
 * plays from (nulls: it wasn't playing yet).
 */
internal fun openCard(context: Context, video: CardVideo, episode: Episode, file: DownloadedFile?, play: (at: Long?, address: String?) -> Unit) {
    val ids = Playback.idsOf(episode, file)
    val at = video.at?.takeIf { it.isAttached }
    if (PlayerStage.floats) {
        // it plays in the corner, or is there already and grows into its page by itself. A download has a picture there
        // too if what was there had one
        val sound = file != null && File(file.localPath).exists() && !file.isVideo()
        if (sound && (Playback.controllerOrNull()?.videoSize?.width ?: 0) > 0) VideoSwap.wanted = true
        play(null, null)
        return
    }
    if (Tv.device != null || at == null || Playback.nowPlaying.value?.id in ids) { play(null, null); return }
    val from = Rect(at.positionInRoot(), at.size.toSize())
    val p = video.player?.takeIf { video.showing }
    val frame = if (p != null) video.view?.takeIf { it.isAvailable }?.bitmap?.asImageBitmap() else null
    if (p == null || frame == null) {
        CardPreview.begin(context, Takeover(ids, null, episode.thumbnailUrl, from, null))
        play(null, null)
        return
    }
    p.pause()
    val position = p.currentPosition
    val address = video.address
    // a download's sound comes from its file, and the card's player goes on as its picture
    val sound = file != null && File(file.localPath).exists() && !file.isVideo()
    video.player = null
    video.showing = false
    video.heldAt = null
    CardPreview.begin(context, Takeover(ids, frame, null, from, spare = p.takeUnless { sound }))
    if (sound) VideoSwap.hand(episode.url, address!!, p)
    play(position, address)
    if (sound) Playback.withController(context) { VideoSwap.wanted = true }   // once the queue is in
}

/** Takes the picture up and lets go of it when the player shows its own. Goes over everything, the player's page too. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun TakeoverHost() {
    val t = CardPreview.takeover ?: return
    val statusTop = WindowInsets.statusBarsIgnoringVisibility.getTop(LocalDensity.current)
    key(t) { TakeoverFlight(t, statusTop, LocalContext.current.resources.displayMetrics.widthPixels) }
}

@Composable
private fun TakeoverFlight(t: Takeover, statusTop: Int, width: Int) {
    LaunchedEffect(t) {
        try {
            t.flying = true
            val flight = launch {
                // building the page takes some frames: it sets off when they are over, and then doesn't halt
                withTimeoutOrNull(600) { snapshotFlow { t.page }.first { it } }
                withFrameNanos { }
                withFrameNanos { }
                t.way.animateTo(1f, tween(TAKEOVER_MS, easing = FastOutSlowInEasing))
                t.landed = true
            }
            // a still picture is the one the player shows itself until it has a video
            if (t.frame != null) withTimeoutOrNull(12_000) {
                snapshotFlow { t.playing && !VideoSwap.wanted || t.online }.first { it }
                if (t.online) delay(300)   // it fades in
            }
            flight.join()
            t.alpha.animateTo(0f, tween(Motion.SHORT3))
        } finally { CardPreview.end(t) }
    }
    if (t.landed) return
    val density = LocalDensity.current
    val to = pagePlace(statusTop, width)
    val round = with(density) { 8.dp.toPx() }
    Box(
        Modifier.size(with(density) { to.width.toDp() }, with(density) { to.height.toDp() }).graphicsLayer {
            val at = t.now(to)
            val k = at.width / to.width
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = k; scaleY = k
            translationX = at.left; translationY = at.top
            shape = androidx.compose.foundation.shape.RoundedCornerShape(round * (1f - t.way.value) / k)
            clip = true
        }
    ) { TakeoverPicture(t) }
}

/** The picture's place on the player's page. */
internal fun pagePlace(statusTop: Int, width: Int) = Rect(Offset(0f, statusTop.toFloat()), Size(width.toFloat(), width * 9f / 16f))

@Composable
internal fun TakeoverPicture(t: Takeover) {
    val modifier = Modifier.fillMaxSize().graphicsLayer { alpha = t.alpha.value }
    if (t.frame != null) Image(t.frame, null, modifier, contentScale = ContentScale.Fit)
    else Picture(t.picture, modifier, loader = false)
}
