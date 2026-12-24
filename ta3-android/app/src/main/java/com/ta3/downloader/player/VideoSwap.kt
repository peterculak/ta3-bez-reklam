package com.ta3.downloader.player

import com.ta3.downloader.ui.YtIcons
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.session.MediaController
import com.ta3.downloader.AppLogger
import com.ta3.downloader.PlayResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Video for a downloaded sound-only episode, without ever interrupting the sound.
 *
 * The sound keeps coming from the downloaded file in [PlaybackService] (queue, lock screen, resume all as before).
 * Switching to video loads the episode's online stream in a second, silent player in the screen and shows its
 * picture once it is ready and in step with the sound. Switching back just drops the picture. Downloads are the
 * whole broadcast with the picture left out (nothing cut), so a moment in the file is the same moment online.
 */
object VideoSwap {
    /** Video is to go with the sound; carries on to the next downloaded episode until switched back. */
    var wanted by mutableStateOf(true)
    /** ... with the Video / Audio button; else it is the setting that did ([OnlineVideo]), which minds the network. */
    var byHand by mutableStateOf(false)
    /** Off while the phone is on a network the setting does not allow, and on again after. */
    val on get() = wanted && (byHand || OnlineVideo.allowed)

    /** Something else begins to play: with video, but what the button chose holds on for the next one in Stiahnuté. */
    fun begin(fromDownloads: Boolean) {
        if (!fromDownloads || !byHand) { wanted = true; byHand = false }
    }

    /** A silent player that shows [episode] already, from [address]: a card's on the show's page ([CardPreview]). */
    internal class Handed(val episode: String, val address: String, val player: ExoPlayer)
    private var handed: Handed? = null
    internal fun hand(episode: String, address: String, player: ExoPlayer) { dropHanded(); handed = Handed(episode, address, player) }
    internal fun handedFor(episode: String?) = handed?.takeIf { it.episode == episode }
    internal fun takeHanded(address: String): ExoPlayer? = handed?.takeIf { it.address == address }?.player?.also { handed = null }
    /** Nobody took it. */
    internal fun dropHanded() { handed?.player?.release(); handed = null }
}

/** The online picture's state for the screen. [comes]: it will, once what is laid ready is played. */
class OnlinePicture(val player: ExoPlayer?, val showing: Boolean, val loading: Boolean, val available: Boolean, val comes: Boolean = false)

private const val TAG = "VideoSwap"

internal val CARD_SOUND = androidx.media3.common.AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()

/** A player for the picture alone, paused at [at]: the sound isn't even decoded. [card]: only some seconds
 * are loaded ahead, and the sound is there but off, so that it can be turned on without a halt. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun silentPlayer(context: android.content.Context, address: String, at: Long = 0, card: Boolean = false): ExoPlayer = ExoPlayer.Builder(context)
    .setMediaSourceFactory(Playback.mediaSourceFactory(context))
    .apply { if (card) setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(5_000, 10_000, 250, 1_000).build()) }
    .build().apply {
        volume = 0f
        if (card) setAudioAttributes(CARD_SOUND, false)
        else trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        setSeekParameters(SeekParameters.EXACT)
        playWhenReady = false
        setMediaItem(MediaItem.fromUri(address), at)
        prepare()
    }

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun rememberOnlinePicture(c: MediaController, tick: Int): OnlinePicture {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val item = c.currentMediaItem
    val episode = remember(item?.mediaId, Tv.device) {
        if (Tv.device != null) null else Playback.onlineEpisodeOf(item) // a TV shows the video itself
    }
    // tried again once the internet is back
    var failed by remember(item?.mediaId, OnlineVideo.connected) { mutableStateOf(false) }
    /** What is online is sound alone: its empty picture would lie black over the still one. */
    var soundOnly by remember(item?.mediaId) { mutableStateOf(false) }
    // laid ready by a page and not played yet: the still picture will do, nothing is fetched
    // without internet the download's sound and still picture play on their own, nothing is tried
    val want = VideoSwap.on && OnlineVideo.connected && Playback.started && episode != null && !failed && !soundOnly

    // asked for with the button while offline: say why nothing comes
    LaunchedEffect(VideoSwap.wanted && VideoSwap.byHand && !OnlineVideo.connected && episode != null) {
        if (VideoSwap.wanted && VideoSwap.byHand && !OnlineVideo.connected && episode != null)
            android.widget.Toast.makeText(context, "Bez internetu sa video nedá načítať", android.widget.Toast.LENGTH_SHORT).show()
    }

    var url by remember(item?.mediaId) { mutableStateOf(VideoSwap.handedFor(episode?.url)?.address) }
    LaunchedEffect(item?.mediaId, want) {
        if (!want || url != null || failed) return@LaunchedEffect
        url = try {
            withContext(Dispatchers.IO) { PlayResolver.resolve(episode!!) }
        } catch (e: Exception) {
            AppLogger.e(TAG, "No online video for ${episode?.url}: ${e.message}")
            failed = true
            // no internet after all (the phone hadn't noticed yet): quiet, the sound plays from the download
            if (e !is java.io.IOException || VideoSwap.byHand) android.widget.Toast.makeText(
                context, if (e is java.io.IOException) "Bez internetu sa video nedá načítať" else "Video sa nepodarilo načítať",
                android.widget.Toast.LENGTH_SHORT
            ).show()
            if (VideoSwap.byHand) VideoSwap.wanted = false   // else the next episode tries again
            null
        }
    }

    val inStep = remember(item?.mediaId) { booleanArrayOf(false) }
    val player = remember(url, want) {
        val u = url
        if (!want || u == null) null
        else VideoSwap.takeHanded(u)?.also { inStep[0] = true } ?: silentPlayer(context, u)
    }
    var running by remember(player) { mutableStateOf(false) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                AppLogger.e(TAG, "Online video failed: ${error.message}")
            }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                if (!tracks.isEmpty && !tracks.containsType(C.TRACK_TYPE_VIDEO)) soundOnly = true
            }
        }
        player?.addListener(l)
        onDispose { player?.removeListener(l); player?.release() }
    }

    // Keep the picture in step with the sound. The picture waits, paused, a little ahead of the sound and starts
    // the moment the sound gets there; after that small speed changes hold it in step.
    LaunchedEffect(player) {
        val p = player ?: return@LaunchedEffect
        var lead = 2000L        // how far ahead to wait, learnt from how long getting there took
        var seekAt = 0L
        // a card's player stands where the sound begins: it goes as soon as the sound does
        var mode = if (inStep[0]) Mode.WAIT else Mode.SEEK
        inStep[0] = false
        while (isActive) {
            delay(if (mode == Mode.WAIT) 10 else 50)
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                // nobody is looking: stop fetching video, the sound carries on
                p.playWhenReady = false; mode = Mode.SEEK; continue
            }
            val speed = c.playbackParameters.speed
            val sound = c.currentPosition
            if (!c.isPlaying) {
                if (mode == Mode.WAIT && c.playWhenReady && abs(p.currentPosition - sound) <= 100) continue   // about to begin
                // paused: show the frame where the sound stands
                p.playWhenReady = false
                if (mode != Mode.PAUSED || abs(p.currentPosition - sound) > 100) { p.seekTo(sound); mode = Mode.PAUSED }
                continue
            }
            when (mode) {
                Mode.PAUSED, Mode.SEEK -> {
                    p.playWhenReady = false
                    p.seekTo(sound + lead)
                    seekAt = System.currentTimeMillis(); mode = Mode.WAIT
                }
                Mode.WAIT -> {
                    if (p.playbackState != Player.STATE_READY) continue
                    if (seekAt > 0) {
                        // landed: next time aim as far ahead as this took, and a bit
                        lead = ((System.currentTimeMillis() - seekAt) * speed).toLong().coerceIn(300L, 8000L) + 300
                        seekAt = 0
                    }
                    val ahead = p.currentPosition - sound
                    if (ahead < -100) { mode = Mode.SEEK; continue }     // the sound got past: aim further
                    if (ahead <= 10) {
                        p.playbackParameters = PlaybackParameters(speed)
                        p.playWhenReady = true
                        mode = Mode.RUN; running = true
                    }
                }
                Mode.RUN -> {
                    val diff = p.currentPosition - sound
                    when {
                        p.playbackState == Player.STATE_BUFFERING -> {}
                        abs(diff) > 500 -> mode = Mode.SEEK
                        abs(diff) > 30 -> p.playbackParameters =
                            PlaybackParameters(speed * (1f - diff / 2000f).coerceIn(0.9f, 1.1f))
                        p.playbackParameters.speed != speed -> p.playbackParameters = PlaybackParameters(speed)
                    }
                }
            }
        }
    }

    @Suppress("UNUSED_EXPRESSION") tick
    val showing = player != null && running
    return OnlinePicture(player, showing, loading = want && !showing, available = episode != null && !soundOnly,
        comes = episode != null && !soundOnly && !failed && VideoSwap.on && !Playback.started)
}

private enum class Mode { SEEK, WAIT, RUN, PAUSED }

/**
 * The online picture, on top of the still picture. It is on screen (invisible) from the start, so the stream has
 * a surface to decode into while it gets in step, and fades in once it is. [fillUpTo]: a picture as narrow as this (width to
 * height) fills the height and loses something at its sides; others lie in the middle, whole.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun OnlinePictureView(picture: OnlinePicture, mini: MiniPicture? = null, playing: Boolean = false, fillUpTo: Float = 0f, onView: (android.view.TextureView) -> Unit = {}) {
    val player = picture.player ?: return
    var ratio by remember(player) { mutableStateOf(16f / 9f) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                if (size.width > 0 && size.height > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    var view by remember(player) { mutableStateOf<android.view.TextureView?>(null) }
    view?.let { if (mini != null) KeepDrawing(it, mini, playing && picture.showing) else KeepDrawing(it, picture.showing) }
    val alpha by androidx.compose.animation.core.animateFloatAsState(if (picture.showing) 1f else 0f, label = "picture")
    androidx.compose.foundation.layout.Box(
        androidx.compose.ui.Modifier.fillMaxSize()
            .graphicsLayer { this.alpha = alpha }
            .background(androidx.compose.ui.graphics.Color.Black),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx -> android.view.TextureView(ctx).also { player.setVideoTextureView(it); view = it; onView(it) } },
            onRelease = { player.clearVideoTextureView(it) },
            modifier = if (ratio <= fillUpTo) androidx.compose.ui.Modifier.fillingHeight(ratio) else androidx.compose.ui.Modifier.aspectRatio(ratio)
        )
    }
}

/** As high as its place, or as wide where that is more; what is too much hangs over evenly at both sides. */
private fun androidx.compose.ui.Modifier.fillingHeight(ratio: Float) = layout { m, c ->
    val (w, h) = c.maxWidth to c.maxHeight
    val wide = maxOf(w, kotlin.math.round(h * ratio).toInt())
    val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(wide, maxOf(h, kotlin.math.round(wide / ratio).toInt())))
    layout(w, h) { p.place((w - p.width) / 2, (h - p.height) / 2) }
}

/**
 * Video / Audio switch for a downloaded episode that also exists online: shows what a tap switches to, and spins
 * while the online picture is on its way (the sound never stops either way).
 */
@Composable
internal fun VideoAudioButton(picture: OnlinePicture, touch: () -> Unit, small: Boolean = false) {
    if (!picture.available) return
    if (small && !picture.loading) {
        com.ta3.downloader.ui.GlassIcon(
            if (VideoSwap.on) YtIcons.Sound else YtIcons.Video,
            if (VideoSwap.on) "Iba zvuk" else "S videom"
        ) { touch(); VideoSwap.wanted = !VideoSwap.on; VideoSwap.byHand = true }
        return
    }
    // as large as the icon it becomes, so nothing under it moves
    if (small) {
        com.ta3.downloader.ui.TapTarget({ touch(); VideoSwap.wanted = !VideoSwap.on; VideoSwap.byHand = true }, size = androidx.compose.ui.unit.Dp(40f)) {
            androidx.compose.material3.CircularProgressIndicator(
                color = com.ta3.downloader.ui.Yt.Light, strokeWidth = androidx.compose.ui.unit.Dp(2f),
                modifier = androidx.compose.ui.Modifier.size(androidx.compose.ui.unit.Dp(20f))
            )
        }
        return
    }
    androidx.compose.material3.TextButton(onClick = { touch(); VideoSwap.wanted = !VideoSwap.on; VideoSwap.byHand = true }) {
        if (picture.loading) androidx.compose.material3.CircularProgressIndicator(
            color = androidx.compose.ui.graphics.Color.White, strokeWidth = androidx.compose.ui.unit.Dp(2f),
            modifier = androidx.compose.ui.Modifier.size(androidx.compose.ui.unit.Dp(18f))
        ) else androidx.compose.material3.Icon(
            if (VideoSwap.on) YtIcons.Sound
            else YtIcons.Video,
            null, tint = androidx.compose.ui.graphics.Color.White,
            modifier = androidx.compose.ui.Modifier.size(androidx.compose.ui.unit.Dp(20f))
        )
        androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.size(androidx.compose.ui.unit.Dp(6f)))
        androidx.compose.material3.Text(
            if (VideoSwap.on) "Audio" else "Video",
            color = androidx.compose.ui.graphics.Color.White, fontSize = androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp)
        )
    }
}
