package com.ta3.downloader.player

import com.ta3.downloader.ui.YtIcons
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// YouTube's mini player, measured on the same phone (docs/spec-mini-player-pip.md, Measurements A)
private val WIDTH = 191.65.dp
private val SIDE_GAP = 8.35.dp
private val BOTTOM_GAP = 33.dp
private val TOP_GAP = 8.dp
private val ROUND = 7.5.dp
private val TAB = 23.3.dp
/** px/s a throw needs to hide the picture at the side (YouTube's hid at about 3000; its lower limit isn't measured). */
private const val HIDE_SPEED = 2000f
private val PANEL = Color(0xFF1F1F1F)
private val TAB_EDGE = Color(0xFF767676)
/** The card is as wide as the screen but for the gaps; on a wide screen (the phone on its side) it stops here. */
private val CARD_MAX = 420.dp
/** A pinch past the smallest or the largest size moves it only this much of the way. */
private const val PINCH_PAST = 0.25f
/** Let go, it starts at once, at this many times what is left of the way per second. */
private const val PINCH_START = 7f
// double tap, and letting go of a pinch: 3 % too far after 0.41 s
private const val GROW_DAMPING = 0.75f
private const val GROW_STIFFNESS = 133f
/** A preview's way from the list to the top (YouTube's: 350-400 ms). */
private const val LIFT_MS = 380
private const val THROW_DAMPING = 0.71f
private const val THROW_STIFFNESS = 75f
/** How far a throw carries when the corner is picked, in seconds at the speed it was let go with (not measured). */
private const val THROW_S = 0.2f
/** After letting go, what is left of the way shrinks as (time left / total)²: an even slowing down, no bounce. */
private val EVEN_STOP = Easing { 1f - (1f - it) * (1f - it) }
/** Milliseconds a px of the way takes after letting go: 0.715 -> 1 of 1663 px in 117 ms ... 0.25 -> 1 in 255 ms. */
private const val LAND_MS_PER_PX = 0.21f

// the page and the app behind, by how far the picture is on its way
private const val PAGE_GONE_AT = 0.19f
private const val APP_THERE_AT = 0.75f

/** The small picture: how far on its way the picture is ([m]), which corner it is in and how far off it. */
internal class MiniPicture(val m: Animatable<Float, *>) {
    /** A page shows the picture; else it is in the corner, or on its way. */
    var open by mutableStateOf(true)
    /** The picture may be made small (something started, not on a TV). */
    var allowed = false
    var alpha: () -> Float = { 1f }
    /** 1 = closed. */
    var ending: () -> Float = { 0f }
    var bottomBar by mutableStateOf(0.dp)
    var onSmall: () -> Unit = {}
    var onOpen: () -> Unit = {}
    var onClose: () -> Unit = {}

    var atRight by mutableStateOf(true)
    var atBottom by mutableStateOf(true)
    /** Off its corner, in px: under the finger, or flying back. */
    val off = Animatable(Offset.Zero, Offset.VectorConverter)

    /** 0 = small, 1 = the large card; a little past either end while it springs. */
    val big = Animatable(0f)
    /** The panel under the picture, 0 = none, 1 = whole. Apart from [big]: a pinch changes only the picture until it is let go. */
    val panelOpen = Animatable(0f)
    /** The panel says nothing while it is pinched, nor on its way back in after that. */
    var blank by mutableStateOf(false)
        private set
    /** What takes the touches, over picture and panel. */
    var layer: androidx.compose.ui.layout.LayoutCoordinates? = null
    /** The card's panel under the picture, px: as tall as its contents. */
    var panel by mutableStateOf(0f)
    /** Off the side of the screen, only its tab showing, at [hiddenY]. */
    var hidden by mutableStateOf(false)
    private var hiddenY by mutableStateOf(0f)

    private fun small(d: Density) = with(d) { WIDTH.toPx() }
    fun cardWidth(d: Density, screen: Size) = with(d) { (screen.width - 2 * SIDE_GAP.toPx()).coerceAtMost(CARD_MAX.toPx()) }
    private fun width(d: Density, screen: Size) = small(d).let { it + (cardWidth(d, screen) - it) * big.value }
    /** The picture. */
    fun size(d: Density, screen: Size) = width(d, screen).let { Size(it, it * 9f / 16f) }
    /** The picture and, on the card, the panel under it. */
    fun block(d: Density, screen: Size) = size(d, screen).let { Size(it.width, it.height + panel * panelOpen.value.coerceAtLeast(0f)) }

    fun corner(d: Density, screen: Size, statusTop: Int): Offset = with(d) {
        val s = block(d, screen)
        Offset(
            if (hidden) { if (atRight) screen.width else -s.width }
            else if (atRight) screen.width - SIDE_GAP.toPx() - s.width else SIDE_GAP.toPx(),
            if (hidden) hiddenY
            else if (atBottom) screen.height - bottomBar.toPx() + com.ta3.downloader.ui.BottomTabs.run { HEIGHT.toPx() * down.value } - PlayerStage.raised.value.toPx() - BOTTOM_GAP.toPx() - s.height else statusTop + TOP_GAP.toPx()
        )
    }

    /** As it starts out: small, at the bottom right. */
    suspend fun reset() { big.snapTo(0f); panelOpen.snapTo(0f); blank = false; off.snapTo(Offset.Zero); hidden = false; atRight = true; atBottom = true }

    /** Hidden at the side, it comes out for the window over other apps. */
    suspend fun showWhole() { if (hidden) { hidden = false; off.snapTo(Offset.Zero) } }

    /** Double tap, or letting go of a pinch: to the card or back. */
    suspend fun grow(on: Boolean, start: Float = 0f) = kotlinx.coroutines.coroutineScope {
        if (on) blank = false
        val spring = spring<Float>(GROW_DAMPING, GROW_STIFFNESS, 0.001f)
        val to = if (on) 1f else 0f
        launch { panelOpen.animateTo(to, spring, (to - panelOpen.value) * start) }
        big.animateTo(to, spring, (to - big.value) * start)
        Unit
    }

    /**
     * A preview rises off its card in the list, whose picture is at [from], into the large card at the top: straight up, getting as
     * narrow as the card, and the panel comes out under it on the way. [placed]: it lies over the one in the list and may show.
     */
    suspend fun lift(from: androidx.compose.ui.geometry.Rect, d: Density, screen: Size, statusTop: Int, placed: () -> Unit) = kotlinx.coroutines.coroutineScope {
        hidden = false; atRight = true; atBottom = false; blank = false
        panelOpen.snapTo(0f)
        big.snapTo((from.width - small(d)) / (cardWidth(d, screen) - small(d)).coerceAtLeast(1f))
        off.snapTo(from.topLeft - corner(d, screen, statusTop))
        placed()
        // it shows, and the panel is built, before it sets off
        repeat(3) { androidx.compose.runtime.withFrameNanos { } }
        launch { off.animateTo(Offset.Zero, tween(LIFT_MS, easing = FastOutSlowInEasing)) }
        launch { big.animateTo(1f, tween(LIFT_MS, easing = FastOutSlowInEasing)) }
        panelOpen.animateTo(1f, tween(LIFT_MS - 100, delayMillis = 100, easing = FastOutSlowInEasing))
        Unit
    }

    /**
     * Two fingers, as YouTube's: the picture is as many times wider as they are further apart, and what was between them
     * stays between them. The panel keeps its height until they let go.
     */
    inner class Pinch(private val d: Density, private val screen: Size, private val statusTop: Int, private val apart: Float, private val middle: Offset) {
        private val width0 = width(d, screen)
        private val at0 = corner(d, screen, statusTop) + off.value

        suspend fun to(apartNow: Float, middleNow: Offset) {
            blank = true
            panelOpen.stop()
            val card = cardWidth(d, screen)
            val asked = width0 * apartNow / apart
            val w = when {
                asked > card -> card + (asked - card) * PINCH_PAST
                asked < small(d) -> small(d) + (asked - small(d)) * PINCH_PAST
                else -> asked
            }
            big.snapTo((w - small(d)) / (card - small(d)).coerceAtLeast(1f))
            off.snapTo(middleNow - (middle - at0) * (w / width0) - corner(d, screen, statusTop))
        }

        /** Let go: to the nearer size and the nearest corner, all on one spring. */
        suspend fun end() = kotlinx.coroutines.coroutineScope {
            val s = block(d, screen)
            val at = corner(d, screen, statusTop) + off.value
            val on = big.value > 0.5f
            if (!on) atRight = at.x + s.width / 2 > screen.width / 2
            atBottom = at.y + s.height / 2 > (statusTop + screen.height - with(d) { bottomBar.toPx() }) / 2
            off.snapTo(at - corner(d, screen, statusTop))
            launch { off.animateTo(Offset.Zero, spring(GROW_DAMPING, GROW_STIFFNESS, Offset(0.5f, 0.5f)), off.value * -PINCH_START) }
            grow(on, PINCH_START)
        }
    }

    /** The tab was tapped: back out to the corner nearest to it. */
    fun unhide(scope: CoroutineScope, d: Density, screen: Size, statusTop: Int) = scope.launch {
        val at = corner(d, screen, statusTop) + off.value
        hidden = false
        atBottom = at.y + size(d, screen).height / 2 > (statusTop + screen.height - with(d) { bottomBar.toPx() }) / 2
        off.snapTo(at - corner(d, screen, statusTop))
        off.animateTo(Offset.Zero, spring(THROW_DAMPING, THROW_STIFFNESS, Offset(0.5f, 0.5f)))
    }

    /**
     * The page's sheet on the way. It blends straight into the app, so the screen is never empty in between (the user's
     * rule; YouTube has the page gone at 0.19 and plain dark before the app comes). [cinema]: from the dark screen of
     * cinema mode there is no page to blend, and it goes as YouTube's does.
     */
    fun pageAlpha(cinema: Boolean) = 1f - (m.value / if (cinema) PAGE_GONE_AT else APP_THERE_AT).coerceIn(0f, 1f)
    /** The dark behind it, which gives way to the app; under a blending page it goes faster than the page does. */
    fun darkAlpha(cinema: Boolean) =
        if (cinema) 1f - ((m.value - PAGE_GONE_AT) / (APP_THERE_AT - PAGE_GONE_AT)).coerceIn(0f, 1f)
        else pageAlpha(false).let { it * it }
    fun round(d: Density) = with(d) { ROUND.toPx() } * m.value
    /** The picture's bottom corners: square on the card, where the panel goes on from them. */
    fun roundBelow(d: Density) = round(d) * (1f - panelOpen.value * 8f).coerceIn(0f, 1f)

    /** Let go on the way: on into the corner, over [px] still to go. */
    suspend fun land(px: Float) {
        m.animateTo(1f, tween((px * LAND_MS_PER_PX).toInt().coerceIn(100, 260), easing = EVEN_STOP))
    }

    /** Let go too early: back to where it was pulled from. */
    suspend fun back(px: Float) {
        m.animateTo(0f, tween((px * LAND_MS_PER_PX * 1.4f).toInt().coerceIn(100, 260), easing = EVEN_STOP))
    }

    /** Let go after dragging it around at [v] px/s: to the corner the throw leads to, off the side, or away past the bottom. */
    fun release(scope: CoroutineScope, d: Density, screen: Size, statusTop: Int, v: Offset) {
        val s = block(d, screen)
        val at = corner(d, screen, statusTop) + off.value
        val to = at + v * THROW_S
        val middle = Offset(to.x + s.width / 2, to.y + s.height / 2)
        val tabsTop = screen.height - with(d) { bottomBar.toPx() }
        // hidden: the throw leads off the side it is already on (YouTube's: let go past the middle at about 3000 px/s)
        val onRight = at.x + s.width / 2 > screen.width / 2
        // or dragged more than half off it. A slower throw only goes to the corner on that side.
        val outward = if (onRight) v.x else -v.x
        val half = at.x + s.width / 2
        val hides = big.value < 0.5f && (if (onRight) half > screen.width else half < 0f) ||
            big.value < 0.5f && outward > HIDE_SPEED && (if (onRight) middle.x > screen.width else middle.x < 0f)
        scope.launch {
            // (from a top corner a throw down only leads to the bottom one)
            if (!hides && !hidden && atBottom && middle.y > tabsTop && v.y >= 0f) {
                onClose()
                off.animateTo(off.value + v * 0.1f, tween(200, easing = EVEN_STOP))
                return@launch
            }
            if (hides) {
                atRight = onRight
                hiddenY = at.y.coerceIn(statusTop + with(d) { TOP_GAP.toPx() }, tabsTop - with(d) { SIDE_GAP.toPx() } - s.height)
            } else {
                if (big.value < 0.5f) atRight = middle.x > screen.width / 2   // the card is as wide as the screen: it keeps its side
                atBottom = middle.y > (statusTop + tabsTop) / 2
            }
            hidden = hides
            off.snapTo(at - corner(d, screen, statusTop))
            off.animateTo(Offset.Zero, spring(THROW_DAMPING, THROW_STIFFNESS, Offset(0.5f, 0.5f)), v)
        }
    }
}

/** One finger drags the small picture (or its tab) about, two pinch it between small and card. */
private fun Modifier.movesMini(mini: MiniPicture, scope: CoroutineScope, density: Density, screen: Size, statusTop: Int) =
    pointerInput(mini, screen, statusTop) {
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            val tracker = VelocityTracker()
            var moved = Offset.Zero
            var dragging = false
            var apartAtFirst = 0f
            var pinch: MiniPicture.Pinch? = null
            while (true) {
                val event = awaitPointerEvent()
                val down = event.changes.filter { it.pressed }
                val p = pinch
                if (p != null && down.size < 2) {
                    scope.launch { p.end() }
                    // the other finger may stay a moment longer: it does nothing any more
                    event.changes.forEach { it.consume() }
                    while (true) { val rest = awaitPointerEvent(); rest.changes.forEach { it.consume() }; if (rest.changes.none { it.pressed }) break }
                    return@awaitEachGesture
                }
                if (down.isEmpty()) { if (dragging) event.changes.forEach { it.consume() }; break }
                if (!dragging && p == null && event.changes.any { it.isConsumed && it.previousPressed }) return@awaitEachGesture   // the seek bar's
                val layer = mini.layer
                if (down.size > 1 && !mini.hidden && layer != null) {
                    // on the screen, not on the picture, which moves under the fingers
                    val stage = layer.parentLayoutCoordinates ?: continue
                    val a = stage.localPositionOf(layer, down[0].position)
                    val b = stage.localPositionOf(layer, down[1].position)
                    val apart = (a - b).getDistance()
                    val middle = (a + b) / 2f
                    if (p == null) {
                        if (apartAtFirst == 0f) apartAtFirst = apart
                        if (kotlin.math.abs(apart - apartAtFirst) > slop) pinch = mini.Pinch(density, screen, statusTop, apart.coerceAtLeast(1f), middle)
                    } else scope.launch { p.to(apart, middle) }
                    event.changes.forEach { it.consume() }
                } else {
                    val change = down.first()
                    var by = change.positionChange()
                    moved += by
                    if (!dragging) {
                        val far = moved.getDistance()
                        if (far <= slop) continue
                        dragging = true
                        by = moved * ((far - slop) / far)
                    }
                    change.consume()
                    tracker.addPosition(change.uptimeMillis, moved)
                    scope.launch { mini.off.snapTo(mini.off.value + by) }
                }
            }
            if (dragging) mini.release(scope, density, screen, statusTop, tracker.calculateVelocity().let { Offset(it.x, it.y) })
        }
    }

/** Under the picture: the large card's plate and shadow; and the tab left on the screen when the picture is hidden at the side. */
@Composable
internal fun MiniPictureUnder(mini: MiniPicture, density: Density, screen: Size, statusTop: Int) {
    val scope = rememberCoroutineScope()
    val place = { mini.corner(density, screen, statusTop) + mini.off.value }
    Box(
        Modifier.layout { m, _ ->
            val s = mini.block(density, screen)
            val p = m.measure(Constraints.fixed(s.width.toInt(), s.height.toInt()))
            layout(p.width, p.height) {
                // (tapped, the card's panel is gone at once and only its picture grows into the page: YouTube's)
                if (!mini.open && mini.panelOpen.value > 0f && mini.m.value > 0.8f) place().let { at ->
                    p.placeWithLayer(at.x.toInt(), at.y.toInt()) {
                        alpha = (1f - mini.ending()) * ((mini.m.value - 0.8f) / 0.2f).coerceIn(0f, 1f)
                        shape = RoundedCornerShape(ROUND)
                        clip = true
                        shadowElevation = 8.dp.toPx()
                    }
                }
            }
        }.background(PANEL)
    )
    if (mini.hidden) {
        val tab = with(density) { TAB.toPx() }
        val height = mini.size(density, screen).height
        val shape = if (mini.atRight) RoundedCornerShape(topStart = ROUND, bottomStart = ROUND) else RoundedCornerShape(topEnd = ROUND, bottomEnd = ROUND)
        Box(
            Modifier.offset {
                val at = place()
                // beside the picture, which is just off the screen; never further in than that (the spring swings past)
                val x = if (mini.atRight) (at.x - tab).coerceAtMost(screen.width - tab) else (at.x + mini.size(density, screen).width).coerceAtLeast(0f)
                IntOffset(x.toInt(), at.y.toInt())
            }
                .size(TAB, with(density) { height.toDp() })
                .background(PANEL, shape).border(1.dp, TAB_EDGE, shape)
                .movesMini(mini, scope, density, screen, statusTop)
                .pointerInput(Unit) { detectTapGestures { mini.unhide(scope, density, screen, statusTop) } },
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.foundation.Canvas(Modifier.size(7.dp, 23.dp)) {
                val w = 2.dp.toPx()
                val tip = if (mini.atRight) w / 2 else size.width - w / 2
                val back = size.width - tip
                drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(back, w / 2); lineTo(tip, size.height / 2); lineTo(back, size.height - w / 2) },
                    Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
        }
    }
}

/** What the large card says under the picture: what plays, how far, and buttons. */
@Composable
private fun CardPanel(c: MediaController, position: Long, duration: Long, onFullscreen: () -> Unit) {
    var seeking by remember { mutableStateOf<Float?>(null) }
    // YouTube's: 16 dp from the sides, line and time left, title, source; then our buttons, which need a row of their own
    Column(Modifier.padding(top = 10.dp, bottom = 4.dp)) {
        val sides = Modifier.padding(horizontal = 16.dp)
        val at = seeking ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
        val live = Playback.isLiveTv(c.currentMediaItem)
        if (live) Text("Naživo", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = sides.padding(bottom = 4.dp))
        else Row(sides, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SeekBar(at, seeking != null, onDrag = { seeking = it }, onDragEnd = { seeking?.let { c.seekTo((it * duration).toLong()) }; seeking = null },
                    buffered = rememberBuffered(c, c.currentMediaItem, duration))
            }
            if (duration > 0) Text(formatTime(((1f - at) * duration).toLong()), color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp))
        }
        val md = c.mediaMetadata
        Text(md.title?.toString().orEmpty(), color = Color.White, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = sides)
        Text(readable((md.subtitle ?: md.artist)?.toString().orEmpty()), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, lineHeight = 17.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = sides.padding(top = 2.dp))
        // the signs, not their touch areas, line up with the text
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!live) {
                IconButton(onClick = { c.seekBack() }) { Icon(Icons.Filled.Replay10, "Späť 10 s", tint = Color.White) }
                IconButton(onClick = { c.seekForward() }) { Icon(Icons.Filled.Forward10, "Dopredu 10 s", tint = Color.White) }
            }
            Spacer(Modifier.weight(1f))
            TvButton(c.currentMediaItem, {})
            PlayerDownloadButton(c, c.currentMediaItem) {}
            IconButton(onClick = onFullscreen) { Icon(Icons.Filled.Fullscreen, "Celá obrazovka", tint = Color.White) }
        }
    }
}

/**
 * What lies on the small picture once it has landed: pause, X, the line of what has been played, and the card's panel, which
 * comes out from under the picture as it opens. One layer over all of it takes the gestures: fingers on two layers would
 * each be a finger dragging, not a pinch.
 */
@Composable
internal fun MiniPictureControls(mini: MiniPicture, c: MediaController, playing: Boolean, position: Long, duration: Long, density: Density, screen: Size, statusTop: Int, onFullscreen: () -> Unit) {
    val played = if (duration > 0) position.toFloat() / duration else 0f
    val scope = rememberCoroutineScope()
    val signs = remember { Animatable(0f) }
    val circles = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { signs.animateTo(1f, tween(150, easing = LinearEasing)) }
        circles.animateTo(1f, tween(800, easing = LinearEasing))
    }
    Box(
        Modifier.layout { m, _ ->
            val s = mini.block(density, screen)
            val p = m.measure(Constraints.fixed(s.width.toInt(), s.height.toInt()))
            layout(p.width, p.height) {
                val at = mini.corner(density, screen, statusTop) + mini.off.value
                p.place(at.x.toInt(), at.y.toInt())
            }
        }
            .graphicsLayer { alpha = 1f - mini.ending() }
            .onPlaced { mini.layer = it }
            .movesMini(mini, scope, density, screen, statusTop)
            .pointerInput(Unit) {
                // a tap waits for a possible second one, as YouTube's does
                detectTapGestures(onDoubleTap = { scope.launch { mini.grow(mini.big.targetValue < 0.5f) } }) { mini.onOpen() }
            }
            .clip(RoundedCornerShape(ROUND))
    ) {
        Box(Modifier.drawWithContent { clipRect(top = mini.size(density, screen).height) { this@drawWithContent.drawContent() } }.layout { m, _ ->
            // below the picture, as much of the panel as is open; its bottom edge at the card's
            val s = mini.size(density, screen)
            val open = (mini.block(density, screen).height - s.height).toInt()
            val card = mini.cardWidth(density, screen)
            val p = m.measure(Constraints.fixedWidth(card.toInt()))
            layout(s.width.toInt(), s.height.toInt() + open) {
                if (open > 0) p.placeWithLayer(0, s.height.toInt() + open - p.height) {
                    val k = s.width / card
                    transformOrigin = TransformOrigin(0f, 1f)
                    scaleX = k; scaleY = k
                    alpha = if (mini.blank) 0f else 1f
                }
            }
        }.onSizeChanged { mini.panel = it.height.toFloat() }) { CardPanel(c, position, duration, onFullscreen) }
        // the picture's place: nothing of the panel shows or takes a touch here
        Box(Modifier.layout { m, _ ->
            val s = mini.size(density, screen)
            val p = m.measure(Constraints.fixed(s.width.toInt(), s.height.toInt()))
            layout(p.width, p.height) { p.place(0, 0) }
        }) {
            MiniButton(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pauza" else "Prehrať",
                Modifier.align(Alignment.TopStart), { signs.value }, { circles.value }) {
                if (playing) c.pause() else { if (c.playbackState == Player.STATE_ENDED) c.seekTo(0); c.play() }
            }
            MiniButton(YtIcons.Close, "Zavrieť", Modifier.align(Alignment.TopEnd), { signs.value }, { circles.value }) { mini.onClose() }
            // the card has a speaker, and so has anything that is silent
            val speaks by androidx.compose.animation.core.animateFloatAsState(if (mini.big.targetValue > 0.5f || Playback.silent) 1f else 0f, tween(150), label = "speaker")
            if (speaks > 0f) MiniButton(if (Playback.silent) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, if (Playback.silent) "Zapnúť zvuk" else "Vypnúť zvuk",
                Modifier.align(Alignment.BottomEnd), { signs.value * speaks }, { circles.value * speaks }) { Playback.setSound(c, Playback.silent) }
            // the card has its own line, in the panel
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).graphicsLayer { alpha = signs.value * (1f - mini.panelOpen.value * 4f).coerceIn(0f, 1f) }
                    .background(Color.White.copy(alpha = 0.3f))
            ) { Box(Modifier.fillMaxWidth(played.coerceIn(0f, 1f)).height(2.dp).background(MaterialTheme.colorScheme.primary)) }
        }
    }
}

/** 36 dp dark see-through circle, 6 dp from the edges; a touch area of 48 dp around it. */
@Composable
internal fun MiniButton(icon: ImageVector, label: String, modifier: Modifier, sign: () -> Float, circle: () -> Float, onClick: () -> Unit) {
    Box(
        modifier.size(48.dp).clickable(interactionSource = null, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(36.dp).graphicsLayer { alpha = circle() }.clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)))
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(24.dp).graphicsLayer { alpha = sign() })
    }
}
