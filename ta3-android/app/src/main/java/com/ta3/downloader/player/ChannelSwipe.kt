package com.ta3.downloader.player

import android.content.Context
import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.ta3.downloader.LIVE_CHANNELS
import com.ta3.downloader.LiveChannel
import com.ta3.downloader.LiveTv
import com.ta3.downloader.TvGuide
import com.ta3.downloader.ui.ChannelCircle
import com.ta3.downloader.ui.Motion
import com.ta3.downloader.ui.Picture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Let go this far across the picture, the next channel comes; nearer, the picture springs back. */
private const val SWITCH_FROM = 0.25f
/** ... or flung at least this fast (px/s) the way it was pulled. */
private const val SWITCH_SPEED = 1000f
/** How long the new channel's name shows after a switch. */
private const val NAME_MS = 1_600L
/** The picture carries on at the finger's speed and settles without bouncing. */
private val SLIDE = spring<Float>(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)

/** [step] channels on from [channel] in [LIVE_CHANNELS], round from the last to the first. */
internal fun liveNeighbour(channel: LiveChannel, step: Int): LiveChannel {
    val n = LIVE_CHANNELS.size
    val i = LIVE_CHANNELS.indexOf(channel).coerceAtLeast(0)
    return LIVE_CHANNELS[((i + step) % n + n) % n]
}

/**
 * Changing live TV channels by swiping across the picture (or with previous / next beside play): left is the next channel of
 * [LIVE_CHANNELS], right the one before. The picture follows the finger with the neighbour's face beside it ([SwipeFaces]); let
 * go far enough and the neighbour plays ([Playback.playLive], which replaces the old one, so its sound stops at once), else the
 * picture springs back. The new channel's face stays over the picture until its stream shows its first frame.
 */
internal class ChannelSwipe(private val context: Context, private val scope: CoroutineScope) {
    /** How far the picture has moved sideways, px. */
    val offset = Animatable(0f)
    /** The picture's width, px. */
    var width by mutableFloatStateOf(1f)
    /** The channel that was playing while a switch slides in; its neighbours stay either side until it ends. */
    private var from by mutableStateOf<LiveChannel?>(null)
    /** The new channel's face, over the picture until the stream's first frame. */
    var cover by mutableStateOf<LiveChannel?>(null)
        private set
    val coverAlpha = Animatable(1f)
    /** The channel whose name shows after a switch, and since when. */
    var named by mutableStateOf<LiveChannel?>(null)
        private set
    var namedAt by mutableLongStateOf(0L)
        private set
    private var sliding = false

    /** Whose neighbours lie either side: the switch under way, else what plays ([playing]). */
    fun base(playing: LiveChannel?): LiveChannel? = cover ?: from ?: playing

    fun drag(dx: Float) {
        if (sliding) return
        scope.launch { offset.snapTo((offset.value + dx).coerceIn(-width, width)) }
    }

    /** The finger let go at [velocity] px/s (right positive). */
    fun release(playing: LiveChannel?, velocity: Float) {
        if (sliding) return
        val at = offset.value
        val step = when {
            at < 0 && (at < -width * SWITCH_FROM || velocity < -SWITCH_SPEED) -> 1
            at > 0 && (at > width * SWITCH_FROM || velocity > SWITCH_SPEED) -> -1
            else -> 0
        }
        if (step == 0) scope.launch { offset.animateTo(0f, SLIDE, velocity) }
        else switch(playing, step, velocity)
    }

    /** Goes [step] channels on (1 = next, -1 = previous), sliding the picture out the way the finger would. */
    fun switch(playing: LiveChannel?, step: Int, velocity: Float = 0f) {
        val base = base(playing) ?: return
        if (sliding || LIVE_CHANNELS.size < 2) return
        sliding = true
        val target = liveNeighbour(base, step)
        from = base
        framed = null
        Playback.playLive(context, target, open = false)
        scope.launch {
            try {
                offset.animateTo(-step * width, SLIDE, velocity)
            } finally {
                // the face that slid in becomes the one over the picture, in the same place: nothing moves on the screen
                Snapshot.withMutableSnapshot {
                    cover = target
                    from = null
                    named = target
                    namedAt = System.currentTimeMillis()
                }
                coverAlpha.snapTo(1f)
                offset.snapTo(0f)
                sliding = false
            }
        }
    }

    /** The player id whose stream has drawn a picture since it began (it may come while the switch still slides). */
    var framed by mutableStateOf<String?>(null)

    /** The new channel's stream has drawn: its face blends into it. */
    internal suspend fun uncover(c: LiveChannel) {
        coverAlpha.animateTo(0f, Motion.change())
        if (cover === c) cover = null
        coverAlpha.snapTo(1f)
    }

    /** Something else than live TV plays now. */
    fun drop() {
        if (cover == null && from == null) return
        cover = null; from = null
        scope.launch { offset.snapTo(0f); coverAlpha.snapTo(1f) }
    }
}

/**
 * The swipe for [c]'s live TV, or null while it plays something else. Looks the neighbours' addresses up ahead, so that a
 * switch starts as fast as a tap on Naživo.
 */
@Composable
internal fun rememberChannelSwipe(c: MediaController, live: Boolean): ChannelSwipe? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val swipe = remember(c) { ChannelSwipe(context.applicationContext, scope) }
    val playing = LiveTv.channelOf(c.currentMediaItem?.mediaId)
    DisposableEffect(c, swipe) {
        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() { swipe.framed = c.currentMediaItem?.mediaId }
            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) { if (size.width > 0) swipe.framed = c.currentMediaItem?.mediaId }
            override fun onMediaItemTransition(item: androidx.media3.common.MediaItem?, reason: Int) {
                if (item?.mediaId != swipe.framed) swipe.framed = null
            }
        }
        c.addListener(l)
        onDispose { c.removeListener(l) }
    }
    val cover = swipe.cover
    LaunchedEffect(cover, swipe.framed) { if (cover != null && swipe.framed == LiveTv.idOf(cover)) swipe.uncover(cover) }
    LaunchedEffect(live) { if (!live) swipe.drop() }
    val base = swipe.base(playing)
    LaunchedEffect(base) {
        if (base == null || LIVE_CHANNELS.size < 2) return@LaunchedEffect
        launch { LiveTv.warm(liveNeighbour(base, 1)) }
        launch { LiveTv.warm(liveNeighbour(base, -1)) }
    }
    return if (live && LIVE_CHANNELS.size > 1) swipe else null
}

/** Feeds sideways drags to [swipe]; [playing] is the channel on now. Up and down are left to the gestures that have them. */
internal fun Modifier.channelSwipe(swipe: ChannelSwipe?, playing: () -> LiveChannel?): Modifier =
    if (swipe == null) this else pointerInput(swipe) {
        val tracker = VelocityTracker()
        var pulled = 0f
        detectHorizontalDragGestures(
            onDragStart = { pulled = 0f; tracker.resetTracking() },
            onDragEnd = { swipe.release(playing(), tracker.calculateVelocity().x) },
            onDragCancel = { swipe.release(playing(), 0f) }
        ) { change, dx ->
            change.consume()
            // measured from the finger's travel: the picture under it moves too
            pulled += dx
            tracker.addPosition(change.uptimeMillis, Offset(pulled, 0f))
            swipe.drag(dx)
        }
    }

/** The picture of what plays, moved sideways with the swipe. */
internal fun Modifier.swipeShift(swipe: ChannelSwipe?): Modifier =
    if (swipe == null) this else graphicsLayer { translationX = swipe.offset.value }

/**
 * Over the picture: the neighbours' faces either side of it while it is pulled, and the new channel's face over it until its
 * stream starts. [big]: full screen, a larger logo.
 */
@Composable
internal fun BoxScope.SwipeFaces(swipe: ChannelSwipe?, playing: LiveChannel?, big: Boolean = false) {
    swipe ?: return
    val base = swipe.base(playing) ?: return
    val cover = swipe.cover
    val faces = buildList {
        if (cover != null) add(cover to 0)
        add(liveNeighbour(base, -1) to -1)
        add(liveNeighbour(base, 1) to 1)
    }.distinctBy { it.first.key }
    val guide = remember(base, cover) { TvGuide.cached() }
    for ((channel, side) in faces) key(channel.key) {
        // a neighbour's video only while it is being pulled in, and only on Wi-Fi
        val pulledIn by remember(side) {
            derivedStateOf { side == 0 || side == 1 && swipe.offset.value < 0f || side == -1 && swipe.offset.value > 0f }
        }
        ChannelFace(
            channel, guide.find { it.channel === channel }?.let { it.now ?: it.next }?.let { it.title to it.picture }, big, pulledIn,
            Modifier.fillMaxSize().graphicsLayer {
                translationX = swipe.offset.value + side * swipe.width
                alpha = if (side == 0) swipe.coverAlpha.value else 1f
            }
        )
    }
    SwipeName(swipe, Modifier.align(Alignment.TopCenter).padding(top = if (big) 20.dp else 12.dp))
}

/**
 * A channel before its stream plays: its last live frame ([LiveStills]) or its programme's picture, darkened, with its logo and
 * the programme on it; never black. On Wi-Fi, while [moving], its live video fades in over that once it comes.
 */
@Composable
private fun ChannelFace(channel: LiveChannel, programme: Pair<String, String?>?, big: Boolean, moving: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val picture = remember(channel) { LiveStills.of(context, channel) } ?: programme?.second
    Box(modifier.background(Color.Black)) {
        if (picture != null) Picture(picture, Modifier.fillMaxSize(), loader = false)
        if (moving && !OnlineVideo.metered && OnlineVideo.connected && OnlineVideo.mayShow(null)) FaceVideo(channel)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (picture != null) 0.45f else 0f)))
        Column(
            Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
        ) {
            ChannelCircle(channel.logo, channel.label, null, if (big) 88.dp else 64.dp)
            Spacer(Modifier.height(10.dp))
            Text(
                programme?.first ?: channel.label, color = Color.White, fontSize = if (big) 18.sp else 15.sp, fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** [channel]'s live video, muted, from its looked-up address; shows from its first frame on. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun FaceVideo(channel: LiveChannel) {
    val context = LocalContext.current
    val address by produceState<String?>(null, channel) { value = runCatching { LiveTv.address(channel) }.getOrNull() }
    val url = address ?: return
    var shown by remember(url) { mutableStateOf(false) }
    val view = remember { TextureView(context) }
    val player = remember(url) {
        silentPlayer(context, url, at = C.TIME_UNSET, card = true).apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(854, 480).build()
            setVideoTextureView(view)
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener { override fun onRenderedFirstFrame() { shown = true } }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, Motion.change(), label = "face video")
    AndroidView({ view }, Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha })
}

/** The new channel's logo and name, for a moment after a switch. */
@Composable
private fun SwipeName(swipe: ChannelSwipe, modifier: Modifier) {
    val channel = swipe.named ?: return
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(swipe.namedAt) {
        on = true
        delay(NAME_MS)
        on = false
    }
    val alpha by animateFloatAsState(if (on) 1f else 0f, Motion.change(), label = "channel name")
    if (alpha > 0f) Row(
        modifier.graphicsLayer { this.alpha = alpha }.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.6f))
            .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ChannelCircle(channel.logo, channel.label, null, 28.dp)
        Spacer(Modifier.width(8.dp))
        Text(channel.label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** The previous / next disc beside play, for live TV: one channel on, as a swipe. */
internal fun liveStep(swipe: ChannelSwipe, c: MediaController, step: Int) = swipe.switch(LiveTv.channelOf(c.currentMediaItem?.mediaId), step)
