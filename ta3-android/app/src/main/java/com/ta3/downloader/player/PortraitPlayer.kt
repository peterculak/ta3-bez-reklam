package com.ta3.downloader.player

import android.graphics.Color as AndroidColor
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.coroutineScope
import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Colours and timings measured from a screen recording of Prime Video's player (2026-12-11)
private val PLAYER_BG = Color(0xFF00030B)
private val SHEET_BG = Color(0xFF141719)
private val HANDLE = Color(0xFF656565)
private val TRACK = Color(0xFF30363B)
private val PILL_GREY = Color(0xFF33373D)
// The picture carries on at the finger's speed when let go and eases to a stop, never pausing first: a
// critically damped spring. Stiffness picked so it settles in Prime's measured 430 ms (down) and 480 ms (up).
private const val SETTLE_DOWN_STIFFNESS = 260f
private const val SETTLE_UP_STIFFNESS = 200f
private const val FADE_MS = 200          // the sheet and the bottom strip fading in or out
// The sheet, measured on Prime: while a swipe down is under way its top edge sits 24 px plus 0.523 x the picture's
// travel below the picture (the handle turns into a ^ and the contents drop 7 px, within one frame of the swipe
// starting); otherwise it hangs right on the picture. It stays fully visible while the finger moves, fades out over
// 160 ms after letting go into cinema mode, and fades back in over 210 ms, 30 ms after letting go on the way up.
private const val SHEET_SPEED = 0.523f
private const val SHEET_DRAG_DROP = 24f       // px on Prime's screen (see PRIME_VIDEO_H)
private const val SHEET_CONTENT_DROP = 7f
// the picture may be pulled up to 60 px under the dark band behind the status bar (Prime)
private const val OVERSHOOT_UP = 60f
private const val TAP_GLIDE_MS = 600
// Double tap, measured on Prime (ms from the first frame that changes): the pill fades in, the seek bar fades in
// alone, the pill vanishes in one frame at 680 ms and the bar then fades out.
private val SKIP_PILL_IN_AT = intArrayOf(0, 23, 33, 44, 56, 67, 78, 88, 100, 110, 123, 133, 145, 155, 168, 181, 190, 201, 211, 222, 234, 244, 256, 268)
private val SKIP_PILL_IN = floatArrayOf(0f, .012f, .035f, .051f, .094f, .137f, .204f, .271f, .357f, .455f, .514f, .584f, .69f, .73f, .765f, .808f, .878f, .906f, .925f, .945f, .969f, .984f, .996f, 1f)
private val SKIP_BAR_IN_AT = intArrayOf(0, 10, 23, 33, 44, 56, 67, 78, 88, 100, 110, 123, 133, 145, 155, 168, 181, 190, 201, 211, 222, 244, 268, 289, 321)
private val SKIP_BAR_IN = floatArrayOf(0f, .047f, .079f, .157f, .25f, .35f, .42f, .49f, .55f, .62f, .69f, .72f, .76f, .78f, .81f, .85f, .86f, .88f, .89f, .9f, .94f, .95f, .965f, .99f, 1f)
private val SKIP_BAR_OUT_AT = intArrayOf(0, 24, 35, 46, 56, 68, 80, 90, 101, 113, 123, 134, 147, 156, 167, 181, 189, 200, 213, 246, 257)
private val SKIP_BAR_OUT = floatArrayOf(1f, .97f, .9f, .85f, .77f, .71f, .6f, .51f, .44f, .41f, .31f, .25f, .2f, .17f, .14f, .11f, .1f, .1f, .05f, .02f, 0f)
private const val SKIP_HOLD_MS = 680L
private val SKIP_PILL_BG = Color(0xFF171717)

/** A tween through measured (time, value) points; values are absolute, so the animation should start at the first. */
private fun measuredTween(at: IntArray, v: FloatArray) = androidx.compose.animation.core.keyframes<Float> {
    durationMillis = at.last()
    for (i in at.indices) v[i] at at[i] using LinearEasing
}

/** The double-tap feedback: which way, the pill's and the seek bar's opacity, run on Prime's measured timeline. */
internal class SkipFeedback(val pill: Animatable<Float, *>, val bar: Animatable<Float, *>) {
    var dir by mutableIntStateOf(0)
    var key by mutableLongStateOf(0L)
    fun trigger(direction: Int) { dir = direction; key = System.nanoTime() }
}

@Composable
internal fun rememberSkipFeedback(): SkipFeedback {
    val fb = remember { SkipFeedback(Animatable(0f), Animatable(0f)) }
    LaunchedEffect(fb.key) {
        if (fb.key == 0L) return@LaunchedEffect
        coroutineScope {
            launch { fb.pill.snapTo(0f); fb.pill.animateTo(1f, measuredTween(SKIP_PILL_IN_AT, SKIP_PILL_IN)) }
            launch { fb.bar.animateTo(1f, measuredTween(SKIP_BAR_IN_AT, SKIP_BAR_IN)) }
            delay(SKIP_HOLD_MS)
        }
        fb.pill.snapTo(0f)        // the pill goes in one frame
        fb.dir = 0
        fb.bar.animateTo(0f, measuredTween(SKIP_BAR_OUT_AT, SKIP_BAR_OUT))
    }
    return fb
}

/** The pill, centred vertically in the parent, its centre at [left] or [right] of the parent's width. */
@Composable
internal fun SkipPillAt(fb: SkipFeedback, left: Float, right: Float) {
    val dir = fb.dir
    if (dir == 0) return
    SkipPill(dir, Modifier.graphicsLayer { alpha = fb.pill.value }.layout { m, k ->
        val pl = m.measure(k.copy(minWidth = 0, minHeight = 0))
        val cx = k.maxWidth * (if (dir > 0) right else left)
        layout(k.maxWidth, k.maxHeight) { pl.place((cx - pl.width / 2f).toInt(), (k.maxHeight - pl.height) / 2) }
    })
}

/** Prime's skip pill: 104 px tall on its 1080 px screen, 14 dp either side, 44 px digits, a 34x30 px double triangle. */
@Composable
private fun SkipPill(dir: Int, modifier: Modifier) {
    val density = LocalDensity.current
    // sized in px of Prime's screen, whatever the font scale (digits 44 px tall = 62 px type)
    val px = { v: Float -> with(density) { (v / PRIME_PX_PER_DP).dp } }
    val type = with(density) { (62f / PRIME_PX_PER_DP).dp.toSp() }
    val icon = @Composable {
        androidx.compose.foundation.Canvas(Modifier.size(px(34f), px(30f))) {
            val w = size.width; val h = size.height
            for (x0 in floatArrayOf(0f, w / 2)) drawPath(androidx.compose.ui.graphics.Path().apply {
                if (dir > 0) { moveTo(x0, 0f); lineTo(x0 + w / 2, h / 2); lineTo(x0, h) }
                else { moveTo(x0 + w / 2, 0f); lineTo(x0, h / 2); lineTo(x0 + w / 2, h) }
                close()
            }, Color.White)
        }
    }
    Row(
        modifier.height(px(104f)).clip(RoundedCornerShape(50)).background(SKIP_PILL_BG).padding(horizontal = px(40f)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dir < 0) { icon(); Spacer(Modifier.width(px(19f))) }
        Text(if (dir > 0) "+10" else "-10", color = Color.White, fontSize = type, lineHeight = type, maxLines = 1,
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "pnum"))
        if (dir > 0) { Spacer(Modifier.width(px(16f))); icon() }
    }
}
private const val PRIME_PX_PER_DP = 2.875f
private const val TAP_FADE_MS = 200
/** Let go this far past cinema mode's place, the picture carries on into the corner; before it, back to cinema mode. */
private const val SMALL_FROM = 0.3f

/*
 * Prime's play row and seek bar during the swipe, measured frame by frame from a screen recording of Prime on this
 * phone (1080 px wide, picture 606 px tall). p is the picture's progress: 0 at the top, 1 in the middle.
 * Offsets are px on that screen, scaled to the picture's height here.
 */
private const val PRIME_VIDEO_H = 606f
// play row: its centre moves in a straight line from the picture's middle to 272 px under its bottom
private const val PLAY_CENTRE_START = 304f
private const val PLAY_CENTRE_END = 878f
private val PLAY_AT = floatArrayOf(0f, .02f, .044f, .061f, .088f, .113f, .135f, .157f, .178f, .199f, .221f, .232f, .264f, .413f, .45f, .467f, .501f, .526f, .553f, .574f, .598f, .62f, .644f, .655f)
private val PLAY_ALPHA = floatArrayOf(1f, 1f, .90f, .75f, .62f, .53f, .45f, .33f, .26f, .21f, .15f, .13f, 0f, 0f, .15f, .23f, .33f, .41f, .52f, .60f, .69f, .79f, .93f, 1f)
// seek bar: rises into the picture as it fades out, hidden, fades back in on the edge, then moves 127 px under it
private val SEEK_AT = floatArrayOf(0f, .024f, .044f, .061f, .088f, .113f, .135f, .157f, .178f, .199f, .208f, .225f, .43f, .45f, .467f, .484f, .509f, .535f, .56f, .59f, .605f, .62f, .637f, .65f, .664f, .693f, .732f, .769f, .807f, .841f, .876f, .902f, .932f, .98f, 1f, 1.05f)
private val SEEK_OFFSET = floatArrayOf(-7f, -7f, -13f, -20f, -26f, -30f, -33f, -38f, -41f, -43f, -44f, -44f, -38f, -34f, -31f, -27f, -26f, -19f, -13f, -11f, -8f, 1f, 8f, 9f, 10f, 18f, 28f, 44f, 61f, 79f, 94f, 109f, 117f, 122f, 125f, 126f)
private val SEEK_ALPHA = floatArrayOf(1f, 1f, .89f, .74f, .61f, .52f, .43f, .33f, .24f, .20f, .13f, 0f, 0f, .13f, .28f, .30f, .53f, .66f, .68f, .70f, .74f, .80f, .87f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f)

/** The value of a measured curve at [x]: straight lines between the measured points, flat past either end. */
private fun curve(x: Float, at: FloatArray, value: FloatArray): Float {
    if (x <= at.first()) return value.first()
    if (x >= at.last()) return value.last()
    val i = at.indexOfFirst { it > x }
    val f = (x - at[i - 1]) / (at[i] - at[i - 1])
    return value[i - 1] + (value[i] - value[i - 1]) * f
}

/**
 * The player held upright, laid out and animated like Prime Video's:
 * - the picture at the top, the sheet (title and episodes) under it;
 * - swipe down: the picture follows the finger to the middle of the screen (cinema mode), the sheet sinks faster
 *   and fades away; the title fades in at the top, the play row moves out of the picture to below it, and the
 *   seek bar from the picture's bottom edge to just under it; a strip at the bottom (^, next episode, pill) brings
 *   the sheet back;
 * - swipe up (or back) undoes it. Let go early and it goes back to where it was.
 */
/** What the sheet's contents get from the player: whether it is in cinema mode, the room to leave under the last row. */
internal class PortraitSheetScope(val focused: Boolean, val bottomPadding: androidx.compose.ui.unit.Dp, val glideToCinema: () -> Unit, val kino: Boolean = true)

/**
 * The player's state, refreshed on every player event (tick) and four times a second (position); shared by every
 * screen that shows the player.
 */
internal class PlayerSnapshot(val tick: Int, val position: Long, val queue: List<MediaItem>, val current: Int, val picture: OnlinePicture)

@Composable
internal fun rememberPlayerSnapshot(c: MediaController): PlayerSnapshot {
    var tick by remember { mutableIntStateOf(0) }
    androidx.compose.runtime.DisposableEffect(c) {
        val l = object : Player.Listener { override fun onEvents(player: Player, events: Player.Events) { tick++ } }
        c.addListener(l)
        onDispose { c.removeListener(l) }
    }
    var position by remember { mutableLongStateOf(0L) }
    LaunchedEffect(c) { while (true) { position = c.currentPosition; delay(250) } }
    val queue: List<MediaItem> = remember(tick) { (0 until c.mediaItemCount).map { c.getMediaItemAt(it) } }
    // a downloaded episode's online picture (Video / Audio button), shared by both layouts so turning the phone
    // doesn't load it again
    val picture = rememberOnlinePicture(c, tick)
    // a video is watched without touching the phone, which must not lock meanwhile; sound alone lets it
    val watched = c.playWhenReady && (c.playbackState == Player.STATE_READY || c.playbackState == Player.STATE_BUFFERING) &&
        Tv.device == null && (c.videoSize.width > 0 || picture.player != null)
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view, watched) {
        view.keepScreenOn = watched
        onDispose { view.keepScreenOn = false }
    }
    return PlayerSnapshot(tick, position, queue, c.currentMediaItemIndex, picture)
}

/**
 * The player screen's episodes sheet: the Epizódy pill (straight into cinema mode, Prime's X-Ray) and the queue. A
 * video found in Hľadať plays alone; the results it was picked from are listed instead.
 */
@Composable
internal fun EpisodesSheet(scope: PortraitSheetScope, c: MediaController, s: PlayerSnapshot, showPictures: Boolean) {
    val context = LocalContext.current
    val found = Playback.found
    val address = s.queue.singleOrNull()?.let(Playback::addressOf)
    val at = remember(found, address) { found.indexOfFirst { it.episode.url == address } }
    if (at >= 0) {
        val rows = remember(found) { found.map(Playback::foundItemFor) }
        val failure by Playback.failure.collectAsState()
        EpisodesSheet(
            scope, rows, at, s.tick, showPictures = true, pill = "Výsledky",
            note = failure?.takeIf { it.id == address }?.let { f ->
                { com.ta3.downloader.ui.Empty("Video sa nedá prehrať", f.reason ?: "Skúste to o chvíľu znova.", if (f.final) null else ({ Playback.playFound(context, found[at], found) })) }
            }
        ) { Playback.playFound(context, found[it], found) }
    } else EpisodesSheet(scope, s.queue, s.current, s.tick, showPictures, pill = "Epizódy") { Playback.jumpTo(context, c, it) }
}

/** [note]: said above the list. */
@Composable
private fun EpisodesSheet(
    scope: PortraitSheetScope, items: List<MediaItem>, current: Int, tick: Int, showPictures: Boolean, pill: String,
    note: (@Composable () -> Unit)? = null, onPick: (Int) -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(current) { if (current >= 3) listState.animateScrollToItem(current + 1) }
    LaunchedEffect(note != null) { if (note != null) listState.scrollToItem(0) }
    LazyColumn(Modifier.pullsPlayer(listState), state = listState, userScrollEnabled = !scope.focused, contentPadding = PaddingValues(bottom = scope.bottomPadding)) {
        // (the pill goes into cinema mode: without Kino režim it is not there)
        if (items.size > 1 && scope.kino) item {
            Box(Modifier.fillMaxWidth().padding(bottom = 6.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.height(38.dp).clip(RoundedCornerShape(50)).background(Color.White)
                    .clickable(enabled = !scope.focused) { scope.glideToCinema() }.padding(horizontal = 15.5.dp), contentAlignment = Alignment.Center) {
                    Text(pill, color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
        note?.let { item { it() } }
        // like Prime's sheet: straight into the list, no title block (a lone item is the list's one row)
        itemsIndexed(items, key = { i, it -> "$i|${it.mediaId}" }) { i, item ->
            EpisodeRow(item, playing = i == current && note == null, tick = tick, showPicture = showPictures) { onPick(i) }
        }
    }
}

/**
 * [embedded]: the player is part of a page of the app (Stiahnuté), not a screen of its own: Back and the close
 * button leave cinema mode instead of closing anything; [bound] false lets go of the picture while the page is
 * hidden; [bottomInset] is the app's bottom bar under the sheet, which fades with it ([onSheetAlpha]).
 * [coming]: see [PagePlayer]. [mini]: the picture can leave the page for the corner of the app: a swipe past cinema mode pulls it there.
 */
@OptIn(ExperimentalLayoutApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun PortraitPlayer(
    c: MediaController, s: PlayerSnapshot, onClose: (() -> Unit)?, onFullscreen: (Boolean) -> Unit,
    embedded: Boolean = false, bound: Boolean = true, bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
    onFocusedChange: (Boolean) -> Unit = {}, onSheetAlpha: (Float) -> Unit = {}, emptyPicture: String? = null, coming: String? = null,
    mini: MiniPicture? = null,
    sheet: @Composable PortraitSheetScope.() -> Unit
) {
    val tick = s.tick; val position = s.position; val queue = s.queue; val current = s.current; val picture = s.picture
    // nothing to play (a page whose film has no file): no play controls, the page's picture instead
    val loaded = queue.isNotEmpty()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_EXPRESSION") tick

    // controls: shown on tap, hidden after a few seconds of playing untouched
    // (a card's video that grew into the page just plays on)
    var controlsVisible by remember { mutableStateOf(CardPreview.takeover == null) }
    LaunchedEffect(CardPreview.takeover) { if (mini != null && CardPreview.takeover != null) controlsVisible = false }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // double tap: Prime's pill ("+10 ▶▶" / "◀◀ -10") and its seek bar, timed as measured (see SKIP_*)
    val skip = rememberSkipFeedback()
    var seeking by remember { mutableStateOf<Float?>(null) }
    val playing = c.isPlaying || (c.playWhenReady && c.playbackState == Player.STATE_BUFFERING)
    val duration = c.duration.takeIf { it > 0 } ?: 0L
    // floating over other apps: the page stays as it is, but nothing lies on the picture
    val pip = androidx.compose.ui.platform.LocalContext.current as? PipActivity
    val floating = mini != null && pip?.floating == true
    LaunchedEffect(floating) { if (floating) { controlsVisible = false; mini?.showWhole() } }
    LaunchedEffect(controlsVisible, lastTouch, playing) { if (controlsVisible && playing) { delay(3500); controlsVisible = false } }
    val touch = { lastTouch = System.currentTimeMillis() }
    // 0 = normal, 1 = cinema; a little past either end while the finger pulls further
    val p = remember { Animatable(0f) }
    var focused by remember { mutableStateOf(false) }
    var travel by remember { mutableStateOf(1f) }
    var overshootUp by remember { mutableStateOf(0.075f) }
    // a swipe or its glide is under way; the picture away from home
    var sheetDragging by remember { mutableStateOf(false) }
    // Prime: the sheet keeps the ^ and the gap while the picture is below its home, including the glide back
    // home after a flick up from cinema mode; it turns back into the bar the moment the picture arrives
    val dragLook by remember { derivedStateOf { sheetDragging && p.value > 0f } }
    // velocity: the finger's speed on letting go, in px/s (down positive)
    val settle: (Boolean, Float) -> Unit = { on, velocity ->
        focused = on
        scope.launch {
            p.animateTo(
                if (on) 1f else 0f,
                androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = if (on) SETTLE_DOWN_STIFFNESS else SETTLE_UP_STIFFNESS, visibilityThreshold = 0.0005f),
                initialVelocity = velocity / travel
            )
            sheetDragging = false
        }
    }
    // A tap (Prime's X-Ray pill, or the ^ strip in cinema mode) glides the picture on a fixed curve, measured on
    // Prime: cubic-bezier(0.4, 0, 0, 1) over 600 ms both ways; the sheet fades over 200 ms from the tap and keeps
    // the ^ and the gap until the picture is home.
    var byTap by remember { mutableStateOf(false) }
    val glide: (Boolean) -> Unit = { on ->
        focused = on
        byTap = true
        sheetDragging = true
        scope.launch {
            p.animateTo(if (on) 1f else 0f, tween(TAP_GLIDE_MS, easing = CubicBezierEasing(0.4f, 0f, 0f, 1f)))
            sheetDragging = false
        }
    }
    // the way from cinema mode's place to the corner, px (the picture's top); 1:1 with the finger
    var miniTravel by remember { mutableStateOf(1f) }
    // Kino režim off: the corner pull runs the whole way from the page, 1:1 with the finger, and cinema mode is never
    // entered; with no small picture to pull (mini null, or nothing playing) a swipe down does nothing
    val kino = PlayerStage.kinoMode
    var offTravel by remember { mutableStateOf(1f) }
    val drag = if (!kino) FocusDrag(
        move = { dy ->
            lastTouch = System.currentTimeMillis()
            if (mini != null && mini.allowed) scope.launch { mini.m.snapTo((mini.m.value + dy / offTravel).coerceIn(0f, 1f)) }
        },
        end = { v ->
            val m = mini?.m?.value ?: 0f
            if (mini != null && mini.allowed && m > 0f) {
                if (v > 800f || v > -800f && m > SMALL_FROM) {
                    controlsVisible = false
                    scope.launch { mini.land((1f - m) * offTravel) }
                    mini.onSmall()
                } else scope.launch { mini.back(m * offTravel) }
            }
        }
    ) else FocusDrag(
        // a finger on the screen keeps the controls up (or hidden) as they are: restart their hide timer
        move = { dy ->
            lastTouch = System.currentTimeMillis()
            sheetDragging = true
            byTap = false
            scope.launch {
                if (mini?.allowed == true && (p.value * travel + dy > travel || mini.m.value > 0f)) {
                    // past cinema mode's place: the picture shrinks towards the corner
                    val at = (if (mini.m.value > 0f) travel + mini.m.value * miniTravel else p.value * travel) + dy
                    p.snapTo((at / travel).coerceAtMost(1f))
                    mini.m.snapTo(((at - travel) / miniTravel).coerceIn(0f, 1f))
                } else p.snapTo((p.value + dy / travel).coerceIn(-overshootUp, 1.05f))
            }
        },
        end = { v ->
            val m = mini?.m?.value ?: 0f
            if (mini != null && mini.allowed && (m > 0f || focused && p.value > 0.95f) && (v > 800f || v > -800f && m > SMALL_FROM)) {
                controlsVisible = false
                scope.launch { mini.land((1f - m) * miniTravel) }
                mini.onSmall()
            } else if (mini != null && m > 0f) {
                focused = true
                scope.launch { mini.back(m * miniTravel); sheetDragging = false }
            } else settle(when { v > 800f -> true; v < -800f -> false; focused -> p.value > 0.65f; else -> p.value > 0.35f }, v)
        }
    )
    // Back in cinema mode closes the player, as on Prime (measured: no glide back first); the activity handles it.
    // In a page there is nothing to close: Back glides home, as the strip's tap does.
    // (Added when cinema mode starts, so it comes before the page's own Back.)
    if (embedded && bound && focused && mini?.open != false) androidx.activity.compose.BackHandler { glide(false) }
    if (mini != null) LaunchedEffect(mini.open) {
        if (!mini.open) {
            // in the corner: the next page it grows into starts from the top
            if (mini.allowed) controlsVisible = false
            androidx.compose.runtime.snapshotFlow { mini.m.value == 1f }.first { it }
            controlsVisible = false
            p.snapTo(0f); focused = false; sheetDragging = false
        } else {
            if (p.value != 0f) { focused = false; sheetDragging = false; p.animateTo(0f, tween(300)) }
            // grown into the page: next time it is small, at the bottom right
            androidx.compose.runtime.snapshotFlow { mini.m.value == 0f }.first { it }
            mini.reset()
        }
    }
    LaunchedEffect(focused) { onFocusedChange(focused) }

    val controls by animateFloatAsState(if (controlsVisible) 1f else 0f, tween(if (controlsVisible) 90 else 150), label = "controls")
    val sheetAlpha by animateFloatAsState(
        if (focused) 0f else 1f,
        when {
            byTap -> tween(TAP_FADE_MS, easing = LinearEasing)
            focused -> tween(160, easing = LinearEasing)
            else -> tween(210, delayMillis = 30, easing = LinearEasing)
        },
        label = "sheet"
    )
    val sheetAlphaNow by rememberUpdatedState(sheetAlpha)
    val onSheetAlphaNow by rememberUpdatedState(onSheetAlpha)
    LaunchedEffect(Unit) { androidx.compose.runtime.snapshotFlow { sheetAlphaNow }.collect { onSheetAlphaNow(it) } }
    val stripAlpha by animateFloatAsState(if (focused) 1f else 0f, tween(FADE_MS), label = "strip")

    val statusTop = WindowInsets.statusBarsIgnoringVisibility.getTop(density)
    val navBottom = WindowInsets.navigationBarsIgnoringVisibility.getBottom(density)
    val dp = { px: Float -> with(density) { px.toDp() } }

    val dragNow by rememberUpdatedState(drag)
    val onPage = mini?.open != false   // else nothing but the small picture takes touches
    // the page was left with nothing to float: it fades out whole, its controls with it
    val fadingOut by remember(mini) { derivedStateOf { mini != null && !mini.open && mini.m.value == 0f } }
    val controlsOnPage = onPage || fadingOut
    // the swipe for the rows of controls lying over the picture (top row, play row): a swipe starting on them, even
    // between their buttons, moves the picture as one starting on the picture does (buttons only take taps)
    val pictureDrag = if (!focused && onPage) Modifier.pointerInput(Unit) { trackVerticalDrag { dragNow } } else Modifier
    // the sheet: a swipe down on it pulls the player too (its list only from the top, see [pullsPlayer])
    val sheetPull: () -> FocusDrag = remember { { dragNow } }
    // cinema mode: a swipe anywhere moves the picture, even one starting on a button (buttons only take taps)
    BoxWithConstraints(
        Modifier.fillMaxSize().drawBehind { drawRect(PLAYER_BG, alpha = if (mini == null) 1f else mini.alpha() * mini.darkAlpha(focused)) }
            // an open page takes every touch, so none reaches the tab underneath
            .then(if (mini != null && onPage) Modifier.pointerInput(Unit) {} else Modifier)
            .then(if (focused && onPage) Modifier.pointerInput(Unit) { trackVerticalDrag { dragNow } } else Modifier)
    ) {
        val screenH = constraints.maxHeight.toFloat()
        // (on its side, for the moment it takes to turn upright, the small picture is laid out as upright)
        val videoW = minOf(constraints.maxWidth, constraints.maxHeight)
        val videoH = videoW * 9f / 16f
        // cinema: the picture in the middle between the status bar and the navigation bar
        val centreTop = statusTop + (screenH - navBottom - statusTop - videoH) / 2f
        travel = (centreTop - statusTop).coerceAtLeast(1f)
        val scale = videoH / PRIME_VIDEO_H
        overshootUp = OVERSHOOT_UP * scale / travel
        val videoTop = { statusTop + p.value * travel }
        // the small picture's place and how far there; everything below is laid out for the page and only moved and scaled
        val screen = androidx.compose.ui.geometry.Size(constraints.maxWidth.toFloat(), screenH)
        val small = { mini?.m?.value ?: 0f }
        val corner = { mini!!.corner(density, screen, statusTop) + mini.off.value }
        if (mini != null) {
            miniTravel = (mini.corner(density, screen, statusTop).y - centreTop).coerceAtLeast(1f)
            offTravel = (mini.corner(density, screen, statusTop).y - statusTop).coerceAtLeast(1f)
        }
        val pictureTop = { if (small() > 0f) videoTop() + (corner().y - videoTop()) * small() else videoTop() }
        if (mini != null && pip != null) {
            // what Android needs to float it: whether to, and the picture's place, once it rests
            val floats = mini.allowed && canFloat(c, picture)
            val ratio = pictureRatio(c, picture)
            LaunchedEffect(mini, pip, floats, ratio, constraints, statusTop) {
                pip.float(floats, null)
                androidx.compose.runtime.snapshotFlow {
                    val m = small()
                    val w = videoW + (mini.size(density, screen).width - videoW) * m
                    fitted(if (m > 0f) corner().x * m else 0f, pictureTop(), w, w * 9f / 16f, ratio)
                }.collectLatest { delay(50); pip.float(floats, it, ratio) }
            }
        }
        val pageAlpha = { if (mini == null) 1f else mini.alpha() * mini.pageAlpha(focused) }
        val landed by remember(mini) { derivedStateOf { mini != null && mini.m.value == 1f } }
        val ramp = { from: Float, width: Float -> ((p.value - from) / width).coerceIn(0f, 1f) }

        // The sheet: title and episodes, sinking faster than the picture; fades away in cinema mode
        // The sheet stays built while it is faded out (cinema mode) and is only taken off the screen, so it shows
        // again on the very next frame when it comes back (building a page's sheet then cost a 55 ms frame)
        // (growing out of a card, the picture has the sheet hanging on it all the way up)
        val card = if (mini != null) CardPreview.takeover else null
        run {
            val dragGap = { if (dragLook) SHEET_DRAG_DROP * scale + (videoTop() - statusTop) * SHEET_SPEED else 0f }
            Column(
                Modifier
                    .layout { m, k -> val pl = m.measure(k); layout(pl.width, pl.height) { if (sheetAlpha > 0f && pageAlpha() > 0f) pl.place(0, 0) } }
                    .fillMaxWidth().height(dp(screenH - statusTop - videoH))
                    .offset { IntOffset(0, (pictureTop() + videoH + dragGap() + (card?.below(pagePlace(statusTop, videoW)) ?: 0f)).toInt()) }
                    .graphicsLayer { alpha = sheetAlpha * pageAlpha() }
                    .background(SHEET_BG)
                    .then(if (!focused) Modifier.pointerInput(Unit) {
                        trackPullDown(androidx.compose.ui.input.pointer.PointerEventPass.Main, { true }, sheetPull)
                    } else Modifier)
                    // the contents drop only 7 px when the sheet's edge drops 24
                    .graphicsLayer { translationY = if (dragLook) (SHEET_CONTENT_DROP - SHEET_DRAG_DROP) * scale else 0f }
            ) {
                // Prime: handle 41-50 px under the sheet's edge, pill top at 74 px, pill 109 px tall (2.875 px per dp)
                Box(Modifier.fillMaxWidth().padding(top = 14.6.dp, bottom = 7.95.dp).height(3.5.dp), contentAlignment = Alignment.Center) {
                    if (dragLook) androidx.compose.foundation.Canvas(Modifier.requiredSize(30.dp, 8.dp).offset(y = (-2).dp)) {
                        val w = 3.dp.toPx()
                        val path = androidx.compose.ui.graphics.Path().apply {
                            moveTo(w / 2, size.height - w / 2); lineTo(size.width / 2, w / 2); lineTo(size.width - w / 2, size.height - w / 2)
                        }
                        drawPath(path, HANDLE, style = androidx.compose.ui.graphics.drawscope.Stroke(width = w, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                    } else Box(Modifier.width(35.dp).height(3.5.dp).clip(RoundedCornerShape(2.dp)).background(HANDLE))
                }
                // the contents: the host's (the player screen's episodes, Stiahnuté's channels and downloads)
                androidx.compose.runtime.CompositionLocalProvider(LocalSheetPull provides sheetPull) {
                    PortraitSheetScope(focused, dp(navBottom.toFloat()) + bottomInset + 8.dp, { glide(true) }, kino).sheet()
                }
            }
        }

        // Cinema mode: a tap on the dark screen around the picture shows or hides the controls
        if (focused && onPage) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { controlsVisible = !controlsVisible; touch() } })

        if (mini != null && (!onPage || mini.panelOpen.value > 0f)) MiniPictureUnder(mini, density, screen, statusTop)

        // The picture
        Box(
            Modifier.width(dp(videoW.toFloat())).height(dp(videoH))
                .offset { IntOffset(0, if (small() > 0f) 0 else videoTop().toInt()) }
                // a swipe on the picture, wherever it starts (on a button too); the root takes it in cinema mode
                .then(if (!focused && onPage) Modifier.pointerInput(Unit) { trackVerticalDrag { dragNow } } else Modifier)
                .then(if (mini == null) Modifier else Modifier.graphicsLayer {
                    val m = small()
                    alpha = mini.alpha() * (1f - mini.ending())
                    if (m > 0f) {
                        // YouTube's way: top, width and right edge each in a straight line from the page to the corner
                        val k = 1f + (mini.size(density, screen).width / size.width - 1f) * m
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                        scaleX = k; scaleY = k
                        translationX = corner().x * m
                        translationY = pictureTop()
                        val top = if (floating) 0f else mini.round(density) / k
                        val below = if (floating) 0f else mini.roundBelow(density) / k
                        shape = RoundedCornerShape(topStart = top, topEnd = top, bottomEnd = below, bottomStart = below)
                        clip = true
                        shadowElevation = if (mini.panelOpen.value > 0f) 0f else 8.dp.toPx() * m / k
                    }
                })
                .background(Color.Black)
        ) {
            // One player, possibly on two screens (a page and the full-screen player): whichever screen comes back
            // takes the picture back
            var started by remember { mutableIntStateOf(0) }
            val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
            androidx.compose.runtime.DisposableEffect(lifecycle) {
                val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_START) started++ }
                lifecycle.addObserver(o)
                onDispose { lifecycle.removeObserver(o) }
            }
            var moving by remember { mutableStateOf<android.view.TextureView?>(null) }
            val here = bound && pip?.aside != true
            if (mini != null) moving?.let { KeepDrawing(it, mini, playing && c.videoSize.width > 0) }
            AndroidView(
                factory = { ctx ->
                    (if (mini != null) android.view.LayoutInflater.from(ctx).inflate(com.ta3.downloader.R.layout.moving_picture, null) as PlayerView else PlayerView(ctx)).apply {
                        useController = false
                        setShutterBackgroundColor(AndroidColor.BLACK)
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        moving = videoSurfaceView as? android.view.TextureView
                    }
                },
                update = { view ->
                    val key = if (here) started else -1
                    if (view.tag != key) {
                        view.tag = key
                        view.player = null
                        if (here) view.player = c
                    }
                },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize()
            )
            if (coming != null || Playback.showsPoster(c)) com.ta3.downloader.ui.Picture(
                // the item's own, not the player's metadata, which follows a moment later
                coming ?: if (loaded) c.currentMediaItem?.mediaMetadata?.artworkUri else emptyPicture,
                Modifier.fillMaxSize(), loader = !loaded   // the play button is in the middle
            )
            OnlinePictureView(picture, mini, playing)
            if (mini != null) card?.let { if (it.landed) TakeoverPicture(it) else Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (small() > 0f) 0f else 1f }.background(Color.Black)) }   // still on its way
            TvLabel(Modifier.align(Alignment.BottomStart))
            // a still picture says why it is one; not in the corner, where it couldn't be read
            val tracks = c.currentTracks
            val still = if (Tv.device != null || picture.showing || !loaded || card?.frame != null || picture.comes) null
                else if (picture.loading) "Načítava sa video"
                else if (!tracks.isEmpty && !tracks.containsType(androidx.media3.common.C.TRACK_TYPE_VIDEO)) "Iba zvuk" else null
            var said by remember { mutableStateOf("") }
            if (still != null && said != still) said = still
            val saying by animateFloatAsState(if (still != null) 1f else 0f, com.ta3.downloader.ui.Motion.change(), label = "still")
            if (saying > 0f) PictureLabel(
                if (said == "Iba zvuk") Icons.Filled.Headphones else null, said,
                Modifier.align(Alignment.BottomStart).graphicsLayer { alpha = if (small() > 0f) 0f else saying }
            )
            if (onPage) BoxWithConstraints(Modifier.fillMaxSize()) {
                val half = constraints.maxWidth / 2f
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(half) {
                            // Prime: a double tap never flashes the controls (so a single tap waits for a possible
                            // second one) and hides them if they were up
                            detectTapGestures(
                                onTap = { controlsVisible = !controlsVisible; lastTouch = System.currentTimeMillis() },
                                onDoubleTap = { o ->
                                    if (o.x > half) { c.seekForward(); skip.trigger(1) } else { c.seekBack(); skip.trigger(-1) }
                                    controlsVisible = false
                                }
                            )
                        }
                )
            }
            // dimmed while the controls show
            if (loaded && !floating) Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (small() > 0f) 0f else controls }.background(Color.Black.copy(alpha = 0.45f)))
            // centred on the picture's middle line, at 22.3% / 76.7% of its width (Prime, upright)
            SkipPillAt(skip, left = 0.223f, right = 0.767f)
        }

        // the dark band behind the status bar stays on top: the picture slides under it when pulled up too far
        Box(Modifier.fillMaxWidth().height(dp(statusTop.toFloat())).drawBehind { if (small() == 0f) drawRect(PLAYER_BG, alpha = mini?.alpha?.invoke() ?: 1f) })

        // they go the moment the picture leaves for the corner
        val overlay = { if (small() > 0f) 0f else controls * (mini?.alpha?.invoke() ?: 1f) }
        if (controls > 0f && controlsOnPage && !floating) {
            // top row: fixed at the top of the screen in both modes
            Row(
                Modifier.fillMaxWidth().offset { IntOffset(0, statusTop) }.then(pictureDrag).padding(horizontal = 4.dp, vertical = 4.dp)
                    .graphicsLayer { alpha = overlay() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                // none where there is nothing to close: Stiahnuté is a tab, not a screen over the app
                if (onClose != null) IconButton(onClick = { onClose(); if (embedded && focused) glide(false) }) { Icon(if (mini != null && !focused) Icons.Filled.KeyboardArrowDown else Icons.Filled.Close, if (mini != null && !focused) "Zmenšiť" else "Zavrieť", tint = Color.White) }
                Spacer(Modifier.weight(1f))
                VideoAudioButton(picture, touch)
                val speed = c.playbackParameters.speed
                TextButton(onClick = {
                    touch()
                    c.setPlaybackSpeed(SPEEDS[(SPEEDS.indexOfFirst { it >= speed - 0.01f }.coerceAtLeast(0) + 1) % SPEEDS.size])
                }) {
                    Text(if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x", color = Color.White, fontSize = 16.sp)
                }
            }

            // title: fades in over the second half of the move
            val titleAlpha = overlay() * ramp(0.5f, 0.4f)   // only once the picture is halfway down: our titles are long
            if (titleAlpha > 0f) Column(
                Modifier.fillMaxWidth().offset { IntOffset(0, statusTop) }.padding(start = 20.dp, end = 20.dp, top = 58.dp)
                    .graphicsLayer { alpha = titleAlpha }
            ) {
                val md = c.mediaMetadata
                Text(md.title?.toString() ?: "", color = Color.White, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                md.subtitle?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(readable(it.toString()), color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

        }
        val barShown = maxOf(controls, skip.bar.value)
        if (barShown > 0f && loaded && controlsOnPage && !floating) {
            // seek bar: Prime's measured path and fade (see SEEK_*); a double tap shows it on its own
            val barHalf = with(density) { 14.dp.toPx() }
            val barY = { videoTop() + videoH + curve(p.value, SEEK_AT, SEEK_OFFSET) * scale - barHalf }
            Column(
                Modifier.fillMaxWidth()
                    .offset { IntOffset(0, barY().toInt()) }
                    .padding(horizontal = 12.dp)
                    .graphicsLayer { alpha = if (small() > 0f) 0f else maxOf(overlay(), skip.bar.value) * curve(p.value, SEEK_AT, SEEK_ALPHA) }
            ) {
                SeekBar(
                    fraction = seeking ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                    active = seeking != null,
                    onDrag = { touch(); seeking = it },
                    onDragEnd = { seeking?.let { c.seekTo((it * duration).toLong()) }; seeking = null }
                )
            }
            seeking?.let { s ->
                Text("${formatTime((s * duration).toLong())} / ${formatTime(duration)}", color = Color.White, fontSize = 13.sp,
                    modifier = Modifier.offset { IntOffset(0, (barY() - barHalf * 1.6f).toInt()) }.padding(start = 12.dp))
            }
        }
        if (controls > 0f && loaded && controlsOnPage && !floating) {
            // download · full screen: just above the right end of the seek bar, moving and fading with it (in cinema
            // mode between the picture and the bar)
            val buttonsUp = with(density) { (48.dp + 6.dp).toPx() }
            Row(
                Modifier.align(Alignment.TopEnd)
                    .offset { IntOffset(0, (videoTop() + videoH + curve(p.value, SEEK_AT, SEEK_OFFSET) * scale - buttonsUp).toInt()) }
                    .padding(end = 6.dp)
                    .graphicsLayer { alpha = overlay() * curve(p.value, SEEK_AT, SEEK_ALPHA) }
                    .then(pictureDrag),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvButton(c.currentMediaItem, touch)
                PlayerSubscribeButton(c.currentMediaItem, touch)
                PlayerDownloadButton(c, c.currentMediaItem, touch)
                IconButton(onClick = { touch(); onFullscreen(true) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Fullscreen, "Celá obrazovka", tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }

            // play row: one row travelling in step with the move, from the middle of the picture to 272 px (Prime's
            // 1080 px screen) under it; Prime's measured fade hides it completely while it crosses the bottom edge
            val rowHalf = with(density) { 30.dp.toPx() }
            Box(
                Modifier.fillMaxWidth()
                    .offset {
                        val q = p.value.coerceIn(0f, 1f)
                        IntOffset(0, (videoTop() + (PLAY_CENTRE_START + (PLAY_CENTRE_END - PLAY_CENTRE_START) * q) * scale - rowHalf).toInt())
                    }
                    .graphicsLayer { alpha = overlay() * curve(p.value, PLAY_AT, PLAY_ALPHA) }
                    .then(pictureDrag),
                contentAlignment = Alignment.TopCenter
            ) { PlayRow(c, playing, touch) }

            // bottom strip (cinema): ^, the next episode, the pill; tap or swipe up brings the sheet back
            val strip = overlay() * stripAlpha * ramp(0.5f, 0.5f)
            if (strip > 0f) {
                val next = queue.getOrNull(current + 1)
                Column(
                    Modifier.align(Alignment.BottomCenter)
                        .offset { IntOffset(0, (videoTop() - centreTop).toInt().coerceAtMost(0)) }
                        .padding(bottom = dp(navBottom.toFloat()) + 14.dp)
                        .graphicsLayer { alpha = strip }
                        .pointerInput(Unit) { detectTapGestures { glide(false) } },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Filled.KeyboardArrowUp, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(30.dp))
                    val line = next?.mediaMetadata?.title?.toString()?.let { "Ďalej: $it" } ?: (c.mediaMetadata.title?.toString() ?: "")
                    Text(line, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
                    if (queue.size > 1) Text(
                        "Epizódy", color = Color.White, fontSize = 16.sp,
                        modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(50)).background(PILL_GREY)
                            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                            .padding(horizontal = 16.dp, vertical = 7.dp)
                    )
                }
            }
        }
        if (mini != null && !onPage && landed && !floating) MiniPictureControls(
            mini, c, playing, position, duration, density, screen, statusTop, onFullscreen = { onFullscreen(true) }
        )
    }
}

/**
 * Keeps the moving picture alive. A TextureView asks to be drawn when a video frame arrives, and hears of no further
 * frame until that one is drawn: one request lost while the picture moves, and it stands still for good. So every
 * step of a move draws it too, and one that stands still while the video plays is drawn again.
 */
@Composable
internal fun KeepDrawing(view: android.view.TextureView, mini: MiniPicture, playing: Boolean) {
    LaunchedEffect(view) {
        androidx.compose.runtime.snapshotFlow { listOf(mini.m.value, mini.off.value, mini.alpha(), mini.big.value) }.collect { view.invalidate() }
    }
    KeepDrawing(view, playing)
}

/** The same for one that only scrolls with its page. */
@Composable
internal fun KeepDrawing(view: android.view.TextureView, playing: Boolean) {
    LaunchedEffect(view, playing) {
        while (playing) {
            val drawn = view.surfaceTexture?.timestamp
            delay(100)
            if (view.windowVisibility == android.view.View.VISIBLE && drawn == view.surfaceTexture?.timestamp) { view.invalidate() }
        }
    }
}

/**
 * The subscribe bell for the show of what is playing, beside the download button: its newest episodes then download
 * by themselves, as from the bell on its page. Only where a bell exists ([Subscriptions.of]) — TA3, STVR and Markíza
 * shows; [item] is what is playing, passed in so the bell follows it (as [PlayerDownloadButton] does).
 */
@Composable
internal fun PlayerSubscribeButton(item: MediaItem?, touch: () -> Unit) {
    val context = LocalContext.current
    val sub = remember(item?.mediaMetadata?.extras?.getString(Playback.EXTRA_SHOW)) {
        item?.mediaMetadata?.extras?.getString(Playback.EXTRA_SHOW)?.let { com.ta3.downloader.Subscriptions.of(it) }
    } ?: return
    val changed by com.ta3.downloader.Subscriptions.changes.collectAsState()
    val subscribed = remember(sub, changed) { com.ta3.downloader.Subscriptions.isSubscribed(context, sub) }
    com.ta3.downloader.ui.SubscribeIconButton(subscribed, onClick = { touch(); com.ta3.downloader.Subscriptions.set(context, sub, !subscribed) }, onPicture = true)
}

/** −10 s · play/pause · +10 s, Prime's sizes: 28 dp icons, a 60 dp grey circle behind play. */
@Composable
private fun PlayRow(c: MediaController, playing: Boolean, touch: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(34.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { touch(); c.seekBack() }, modifier = Modifier.size(52.dp)) {
            Icon(Icons.Filled.Replay10, "Späť 10 s", tint = Color.White, modifier = Modifier.size(30.dp))
        }
        Box(
            Modifier.size(60.dp).clip(CircleShape).background(Color(0xFF3A3D42).copy(alpha = 0.85f))
                .clickable { touch(); if (c.isPlaying) c.pause() else { if (c.playbackState == Player.STATE_ENDED) c.seekTo(0); c.play() } },
            contentAlignment = Alignment.Center
        ) {
            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pauza" else "Prehrať", tint = Color.White, modifier = Modifier.size(32.dp))
        }
        IconButton(onClick = { touch(); c.seekForward() }, modifier = Modifier.size(52.dp)) {
            Icon(Icons.Filled.Forward10, "Dopredu 10 s", tint = Color.White, modifier = Modifier.size(30.dp))
        }
    }
}
