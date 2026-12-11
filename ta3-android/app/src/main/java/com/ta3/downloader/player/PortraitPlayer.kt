package com.ta3.downloader.player

import android.graphics.Color as AndroidColor
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
private const val SHEET_SPEED = 0.55f    // the sheet sinks this much faster than the picture

/**
 * The player held upright, laid out and animated like Prime Video's:
 * - the picture at the top, the sheet (title and episodes) under it;
 * - swipe down: the picture follows the finger to the middle of the screen (cinema mode), the sheet sinks faster
 *   and fades away; the title fades in at the top, the play row moves out of the picture to below it, and the
 *   seek bar from the picture's bottom edge to just under it; a strip at the bottom (^, next episode, pill) brings
 *   the sheet back;
 * - swipe up (or back) undoes it. Let go early and it goes back to where it was.
 */
@OptIn(ExperimentalLayoutApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun PortraitPlayer(
    c: MediaController, tick: Int, position: Long, queue: List<MediaItem>, current: Int, showPictures: Boolean,
    onClose: () -> Unit, onFullscreen: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_EXPRESSION") tick

    // controls: shown on tap, hidden after a few seconds of playing untouched
    var controlsVisible by remember { mutableStateOf(true) }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var skipFlash by remember { mutableIntStateOf(0) }
    var skipAt by remember { mutableLongStateOf(0L) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    val playing = c.isPlaying || (c.playWhenReady && c.playbackState == Player.STATE_BUFFERING)
    val duration = c.duration.takeIf { it > 0 } ?: 0L
    LaunchedEffect(controlsVisible, lastTouch, playing) { if (controlsVisible && playing) { delay(3500); controlsVisible = false } }
    LaunchedEffect(skipAt) { if (skipAt > 0) { delay(650); skipFlash = 0 } }
    val touch = { lastTouch = System.currentTimeMillis() }
    // 0 = normal, 1 = cinema; a little past either end while the finger pulls further
    val p = remember { Animatable(0f) }
    var focused by remember { mutableStateOf(false) }
    var travel by remember { mutableStateOf(1f) }
    // velocity: the finger's speed on letting go, in px/s (down positive)
    val settle: (Boolean, Float) -> Unit = { on, velocity ->
        focused = on
        scope.launch {
            p.animateTo(
                if (on) 1f else 0f,
                androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = if (on) SETTLE_DOWN_STIFFNESS else SETTLE_UP_STIFFNESS, visibilityThreshold = 0.0005f),
                initialVelocity = velocity / travel
            )
        }
    }
    val drag = FocusDrag(
        // a finger on the screen keeps the controls up (or hidden) as they are: restart their hide timer
        move = { dy -> lastTouch = System.currentTimeMillis(); scope.launch { p.snapTo((p.value + dy / travel).coerceIn(-0.035f, 1.05f)) } },
        end = { v -> settle(when { v > 800f -> true; v < -800f -> false; focused -> p.value > 0.65f; else -> p.value > 0.35f }, v) }
    )
    BackHandler(enabled = focused) { settle(false, 0f) }

    val controls by animateFloatAsState(if (controlsVisible) 1f else 0f, tween(if (controlsVisible) 90 else 150), label = "controls")
    val sheetAlpha by animateFloatAsState(if (focused) 0f else 1f, tween(FADE_MS), label = "sheet")
    val stripAlpha by animateFloatAsState(if (focused) 1f else 0f, tween(FADE_MS), label = "strip")

    val statusTop = WindowInsets.statusBarsIgnoringVisibility.getTop(density)
    val navBottom = WindowInsets.navigationBarsIgnoringVisibility.getBottom(density)
    val dp = { px: Float -> with(density) { px.toDp() } }

    val dragNow by rememberUpdatedState(drag)
    // cinema mode: a swipe anywhere moves the picture, even one starting on a button (buttons only take taps)
    BoxWithConstraints(
        Modifier.fillMaxSize().background(PLAYER_BG)
            .then(if (focused) Modifier.pointerInput(Unit) { trackVerticalDrag { dragNow } } else Modifier)
    ) {
        val screenH = constraints.maxHeight.toFloat()
        val videoH = constraints.maxWidth * 9f / 16f
        // cinema: the picture in the middle between the status bar and the navigation bar
        val centreTop = statusTop + (screenH - navBottom - statusTop - videoH) / 2f
        travel = (centreTop - statusTop).coerceAtLeast(1f)
        val videoTop = { statusTop + p.value * travel }
        val ramp = { from: Float, width: Float -> ((p.value - from) / width).coerceIn(0f, 1f) }
        // Prime dims the play row and seek bar to ~15% while they cross the picture's bottom edge (p 0.2–0.45)
        val crossing = {
            val q = p.value
            when {
                q <= 0f || q >= 0.65f -> 1f
                q < 0.2f -> 1f - 0.85f * q / 0.2f
                q < 0.45f -> 0.15f
                else -> 0.15f + 0.85f * (q - 0.45f) / 0.2f
            }
        }

        // The sheet: title and episodes, sinking faster than the picture; fades away in cinema mode
        if (sheetAlpha > 0f) {
            val listState = rememberLazyListState()
            LaunchedEffect(current) { if (current >= 3) listState.animateScrollToItem(current + 1) }
            Column(
                Modifier.fillMaxWidth().height(dp(screenH - statusTop - videoH))
                    .offset { IntOffset(0, (videoTop() + videoH + (videoTop() - statusTop) * SHEET_SPEED).toInt()) }
                    .graphicsLayer { alpha = sheetAlpha }
                    .background(SHEET_BG)
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(35.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(HANDLE))
                }
                LazyColumn(state = listState, userScrollEnabled = !focused, contentPadding = PaddingValues(bottom = dp(navBottom.toFloat()) + 8.dp)) {
                    if (queue.size > 1) item {
                        Box(Modifier.fillMaxWidth().padding(bottom = 6.dp), contentAlignment = Alignment.Center) {
                            Text("Epizódy", color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 14.dp, vertical = 5.dp))
                        }
                    }
                    // like Prime's sheet: straight into the list, no title block (a lone item is the list's one row)
                    itemsIndexed(queue, key = { i, it -> "$i|${it.mediaId}" }) { i, item ->
                        EpisodeRow(item, playing = i == current, tick = tick, showPicture = showPictures) { Playback.jumpTo(context, c, i) }
                    }
                }
            }
        }

        // Cinema mode: a tap on the dark screen around the picture shows or hides the controls
        if (focused) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { controlsVisible = !controlsVisible; touch() } })

        // The picture
        Box(
            Modifier.fillMaxWidth().height(dp(videoH))
                .offset { IntOffset(0, videoTop().toInt()) }
                .background(Color.Black)
                // a swipe on the picture, wherever it starts (on a button too); the root takes it in cinema mode
                .then(if (!focused) Modifier.pointerInput(Unit) { trackVerticalDrag { dragNow } } else Modifier)
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        setShutterBackgroundColor(AndroidColor.BLACK)
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        player = c
                    }
                },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize()
            )
            if (c.videoSize.width <= 0) coil.compose.AsyncImage(
                model = c.mediaMetadata.artworkUri, contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
            )
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val half = constraints.maxWidth / 2f
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(half) {
                            // no onDoubleTap: it would hold every single tap back ~300 ms
                            var lastTap = 0L
                            detectTapGestures(onTap = { o ->
                                val now = System.currentTimeMillis()
                                controlsVisible = !controlsVisible
                                lastTouch = now
                                if (now - lastTap < 300) {
                                    if (o.x > half) { c.seekForward(); skipFlash = 1 } else { c.seekBack(); skipFlash = -1 }
                                    skipAt = now
                                    lastTap = 0L
                                } else lastTap = now
                            })
                        }
                )
            }
            // dimmed while the controls show
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = controls }.background(Color.Black.copy(alpha = 0.45f)))
            if (skipFlash != 0) {
                Box(
                    Modifier.align(if (skipFlash > 0) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 40.dp)
                        .clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)).padding(16.dp)
                ) {
                    Icon(if (skipFlash > 0) Icons.Filled.Forward10 else Icons.Filled.Replay10, null, tint = Color.White, modifier = Modifier.size(36.dp))
                }
            }
            if (controls > 0f) IconButton(
                onClick = { touch(); onFullscreen(true) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 22.dp).graphicsLayer { alpha = controls }
            ) { Icon(Icons.Filled.Fullscreen, "Celá obrazovka", tint = Color.White, modifier = Modifier.size(28.dp)) }
        }

        if (controls > 0f) {
            // top row: fixed at the top of the screen in both modes
            Row(
                Modifier.fillMaxWidth().offset { IntOffset(0, statusTop) }.padding(horizontal = 4.dp, vertical = 4.dp)
                    .graphicsLayer { alpha = controls },
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Zavrieť", tint = Color.White) }
                Spacer(Modifier.weight(1f))
                val speed = c.playbackParameters.speed
                TextButton(onClick = {
                    touch()
                    c.setPlaybackSpeed(SPEEDS[(SPEEDS.indexOfFirst { it >= speed - 0.01f }.coerceAtLeast(0) + 1) % SPEEDS.size])
                }) {
                    Text(if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x", color = Color.White, fontSize = 16.sp)
                }
            }

            // title: fades in over the second half of the move
            val titleAlpha = controls * ramp(0.5f, 0.4f)   // only once the picture is halfway down: our titles are long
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

            // seek bar: on the picture's bottom edge, moving to just under it
            val barShift = with(density) { 44.dp.toPx() }
            val barHalf = with(density) { 14.dp.toPx() }
            Column(
                Modifier.fillMaxWidth()
                    .offset { IntOffset(0, (videoTop() + videoH - barHalf + p.value.coerceIn(0f, 1f) * barShift).toInt()) }
                    .padding(horizontal = 12.dp)
                    .graphicsLayer { alpha = controls * crossing() }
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
                    modifier = Modifier.offset { IntOffset(0, (videoTop() + videoH - barHalf * 2.6f + p.value.coerceIn(0f, 1f) * barShift).toInt()) }.padding(start = 12.dp))
            }

            // play row: one row travelling with the move, from the middle of the picture to 95 dp under it, dimmed
            // while it crosses the picture's bottom edge (measured from Prime)
            val rowHalf = with(density) { 30.dp.toPx() }
            val rowBelow = videoH + with(density) { 95.dp.toPx() }
            Box(
                Modifier.fillMaxWidth()
                    .offset {
                        val q = p.value.coerceIn(0f, 1f)
                        IntOffset(0, (videoTop() + videoH / 2f + (rowBelow - videoH / 2f) * q - rowHalf).toInt())
                    }
                    .graphicsLayer { alpha = controls * crossing() },
                contentAlignment = Alignment.TopCenter
            ) { PlayRow(c, playing, touch) }

            // bottom strip (cinema): ^, the next episode, the pill; tap or swipe up brings the sheet back
            val strip = controls * stripAlpha * ramp(0.5f, 0.5f)
            if (strip > 0f) {
                val next = queue.getOrNull(current + 1)
                Column(
                    Modifier.align(Alignment.BottomCenter)
                        .offset { IntOffset(0, (videoTop() - centreTop).toInt().coerceAtMost(0)) }
                        .padding(bottom = dp(navBottom.toFloat()) + 14.dp)
                        .graphicsLayer { alpha = strip }
                        .pointerInput(Unit) { detectTapGestures { settle(false, 0f) } },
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
    }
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
