package com.ta3.downloader.player

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.ta3.downloader.ui.theme.TA3Theme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer

/**
 * The app's player screen (Prime Video style): the picture at the top with controls on tap and double-tap to skip
 * 10 s; below it the episodes of the queue (the show, newest first). Turning the phone or the full-screen button
 * shows only the picture. The player itself lives in [PlaybackService], so audio carries on when this is closed.
 */
class PlayerActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)

    /**
     * The full-screen button locks the screen to landscape or upright. Once the phone is actually held that way the
     * lock comes off again, so turning the phone keeps working (as in Prime) when auto-rotate is on.
     */
    private val unlocker by lazy {
        object : android.view.OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees == ORIENTATION_UNKNOWN) return
                val held = when (requestedOrientation) {
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT -> degrees < 30 || degrees > 330
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE -> degrees in 60..120 || degrees in 240..300
                    else -> return
                }
                if (held && autoRotate()) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    private fun autoRotate() =
        android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.ACCELEROMETER_ROTATION, 0) == 1

    override fun onResume() {
        super.onResume()
        if (unlocker.canDetectOrientation()) unlocker.enable()
    }

    override fun onPause() {
        unlocker.disable()
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = AndroidColor.BLACK
        Playback.withController(this) { controller = it }
        setContent {
            TA3Theme {
                controller?.let { c ->
                    PlayerScreen(
                        c,
                        onClose = { finish() },
                        onFullscreen = { on ->
                            requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        }
                    )
                } ?: Box(Modifier.fillMaxSize().background(Color.Black))
            }
        }
    }

    /** Leaving a video pauses it (nobody watches a video unseen); audio carries on in the background. */
    override fun onStop() {
        super.onStop()
        controller?.let { if (it.videoSize.width > 0 && !isChangingConfigurations) it.pause() }
    }
}

private val SPEEDS = listOf(1f, 1.25f, 1.5f, 2f)

private fun formatTime(ms: Long): String {
    val s = (ms.coerceAtLeast(0) / 1000).toInt()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PlayerScreen(c: MediaController, onClose: () -> Unit, onFullscreen: (Boolean) -> Unit) {
    val context = LocalContext.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // Snapshot of the player, refreshed on every player event and a few times a second for the position
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(c) {
        val l = object : Player.Listener { override fun onEvents(player: Player, events: Player.Events) { tick++ } }
        c.addListener(l)
        onDispose { c.removeListener(l) }
    }
    var position by remember { mutableLongStateOf(0L) }
    LaunchedEffect(c) { while (true) { position = c.currentPosition; delay(250) } }

    // Swipe down on the picture (upright): the title and episodes go away and the picture sits in the middle of a
    // black screen; swipe up brings them back. The picture follows the finger; let go early and it springs back.
    val focus = remember { androidx.compose.animation.core.Animatable(0f) }
    var focused by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var focusDistance by remember { mutableStateOf(1f) }
    val settle: (Boolean) -> Unit = { on ->
        focused = on
        scope.launch { focus.animateTo(if (on) 1f else 0f, androidx.compose.animation.core.spring(stiffness = 500f, dampingRatio = 0.9f)) }
    }
    val focusDrag = FocusDrag(
        move = { dy -> scope.launch { focus.snapTo((focus.value + dy / focusDistance).coerceIn(0f, 1f)) } },
        end = { velocity ->
            settle(when {
                velocity > 800f -> true
                velocity < -800f -> false
                else -> focus.value > 0.35f
            })
        }
    )
    BackHandler(enabled = focused && !landscape) { settle(false) }

    // Full screen = landscape without system bars; portrait shows them again (hidden too while the picture is alone)
    val activity = context as ComponentActivity
    LaunchedEffect(landscape, focused) {
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            if (landscape || focused) {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else show(WindowInsetsCompat.Type.systemBars())
        }
    }
    // Full screen: swipe up (or "Epizódy") brings up the episodes over the picture, as in Prime
    var panelOpen by remember { mutableStateOf(false) }
    LaunchedEffect(landscape) { if (!landscape) panelOpen = false }
    BackHandler(enabled = landscape) { if (panelOpen) panelOpen = false else onFullscreen(false) }

    @Suppress("UNUSED_EXPRESSION") tick // read so the values below refresh on player events
    val queue: List<MediaItem> = remember(tick) { (0 until c.mediaItemCount).map { c.getMediaItemAt(it) } }
    // The same picture on every episode (a show logo) tells them apart no better than the title: then leave it out.
    // Compared by the images themselves, since each episode often has its own link to an identical picture.
    val artworks = remember(queue) { queue.mapNotNull { it.mediaMetadata.artworkUri }.distinct().take(6) }
    val showPictures by androidx.compose.runtime.produceState(false, artworks) { value = Pictures.differ(context, artworks) }
    val current = c.currentMediaItemIndex

    if (landscape) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            VideoArea(
                c, tick, position, landscape, onClose, onFullscreen,
                onPanel = if (queue.size > 1) ({ panelOpen = true }) else null, panelOpen = panelOpen, drag = null
            )
            EpisodePanel(panelOpen, queue, current, position, c.duration, tick, showPictures,
                onPick = { i -> panelOpen = false; Playback.jumpTo(context, c, i) }, onClose = { panelOpen = false })
        }
        return
    }

    val density = androidx.compose.ui.platform.LocalDensity.current
    // the status bar's height even while it's hidden, so hiding it doesn't make the page jump
    val statusTop = androidx.compose.foundation.layout.WindowInsets.statusBarsIgnoringVisibility.getTop(density)
    val bg = MaterialTheme.colorScheme.background
    BoxWithConstraints(Modifier.fillMaxSize().drawBehind {
        drawRect(androidx.compose.ui.graphics.lerp(bg, Color.Black, focus.value))
    }) {
        val screenH = constraints.maxHeight
        val videoH = constraints.maxWidth * 9 / 16
        val centreTop = ((screenH - videoH) / 2).coerceAtLeast(statusTop)
        focusDistance = (centreTop - statusTop).toFloat().coerceAtLeast(1f)
        val listTop = with(density) { (statusTop + videoH).toDp() }

        // the title and episodes: fade and sink away as the picture moves down; gone (and untouchable) once alone
        if (focus.value < 1f) {
            val listState = rememberLazyListState()
            // Keep the title in view; scroll only when the playing episode would be off screen
            LaunchedEffect(current) { if (current >= 3) listState.animateScrollToItem(current + 1) }
            LazyColumn(
                state = listState,
                userScrollEnabled = !focused,
                modifier = Modifier.fillMaxSize().padding(top = listTop).navigationBarsPadding()
                    .graphicsLayer {
                        alpha = (1f - focus.value * 1.6f).coerceIn(0f, 1f)
                        translationY = focus.value * focusDistance
                    }
            ) {
                item {
                    val md = c.mediaMetadata
                    Column(Modifier.padding(16.dp)) {
                        Text(md.title?.toString() ?: "", fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                        md.subtitle?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(readable(it.toString()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (queue.size > 1) {
                    item {
                        Text(
                            "Epizódy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)
                        )
                    }
                    itemsIndexed(queue, key = { i, it -> "$i|${it.mediaId}" }) { i, item ->
                        EpisodeRow(item, playing = i == current, tick = tick, showPicture = showPictures) { Playback.jumpTo(context, c, i) }
                    }
                }
            }
        }
        // Picture alone: a swipe anywhere on the black screen moves it (up brings the page back)
        if (focused) {
            val drag by androidx.compose.runtime.rememberUpdatedState(focusDrag)
            Box(Modifier.fillMaxSize().pointerInput(Unit) { trackVerticalDrag { drag } })
        }
        Box(
            Modifier.fillMaxWidth().height(with(density) { videoH.toDp() })
                .offset { androidx.compose.ui.unit.IntOffset(0, (statusTop + focus.value * focusDistance).toInt()) }
        ) {
            VideoArea(c, tick, position, landscape, onClose, onFullscreen, onPanel = null, panelOpen = false, drag = focusDrag)
        }
    }
}

/** Where the cinema-mode swipe goes: each move in px, and the speed (px/s, down positive) on letting go. */
private class FocusDrag(val move: (Float) -> Unit, val end: (Float) -> Unit)

/**
 * Feeds vertical drags to the current [FocusDrag]. The speed is measured from the finger's total travel, not its
 * position on the element, because the element itself follows the finger.
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.trackVerticalDrag(current: () -> FocusDrag?) {
    val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
    var pulled = 0f
    detectVerticalDragGestures(
        onDragStart = { pulled = 0f; tracker.resetTracking() },
        onDragEnd = { current()?.end(tracker.calculateVelocity().y) },
        onDragCancel = { current()?.end(0f) }
    ) { change, dy ->
        pulled += dy
        tracker.addPosition(change.uptimeMillis, androidx.compose.ui.geometry.Offset(0f, pulled))
        current()?.move(dy)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoArea(
    c: MediaController, tick: Int, position: Long, landscape: Boolean,
    onClose: () -> Unit, onFullscreen: (Boolean) -> Unit, onPanel: (() -> Unit)?, panelOpen: Boolean, drag: FocusDrag?
) {
    @Suppress("UNUSED_EXPRESSION") tick
    var controlsVisible by remember { mutableStateOf(true) }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var skipFlash by remember { mutableIntStateOf(0) } // -1 back, +1 forward, 0 none
    var skipAt by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    val playing = c.isPlaying || (c.playWhenReady && c.playbackState == Player.STATE_BUFFERING)
    val duration = c.duration.takeIf { it > 0 } ?: 0L
    val hasVideo = c.videoSize.width > 0

    // Controls hide after a few seconds of playing untouched
    LaunchedEffect(controlsVisible, lastTouch, playing) {
        if (controlsVisible && playing) { delay(3500); controlsVisible = false }
    }
    LaunchedEffect(panelOpen) { if (panelOpen) controlsVisible = false }
    LaunchedEffect(skipAt) { if (skipAt > 0) { delay(650); skipFlash = 0 } }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val width = constraints.maxWidth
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
        // Audio (or a video still loading): the episode picture, edge to edge
        if (!hasVideo) {
            coil.compose.AsyncImage(
                model = c.mediaMetadata.artworkUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        // Tap shows/hides the controls; double tap on the right/left half skips 10 s forward/back; swipe up opens
        // the episodes (full screen); upright, a vertical swipe moves the picture in and out of cinema mode
        val swipeUp by androidx.compose.runtime.rememberUpdatedState(onPanel)
        val focusDrag by androidx.compose.runtime.rememberUpdatedState(drag)
        Box(
            Modifier.fillMaxSize().pointerInput(drag == null) {
                if (drag != null) { trackVerticalDrag { focusDrag }; return@pointerInput }
                var pulled = 0f
                detectVerticalDragGestures(
                    onDragStart = { pulled = 0f },
                    onDragEnd = { if (pulled < -48.dp.toPx()) swipeUp?.invoke() }
                ) { _, dy -> pulled += dy }
            }.pointerInput(width) {
                // No onDoubleTap: that would hold every single tap back ~300 ms waiting for a second one.
                // A tap toggles the controls at once; a second tap soon after undoes that toggle and skips instead.
                var lastTap = 0L
                detectTapGestures(onTap = { o ->
                    val now = System.currentTimeMillis()
                    controlsVisible = !controlsVisible
                    lastTouch = now
                    if (now - lastTap < 300) {
                        if (o.x > width / 2f) { c.seekForward(); skipFlash = 1 } else { c.seekBack(); skipFlash = -1 }
                        skipAt = now
                        lastTap = 0L
                    } else lastTap = now
                })
            }
        )
        if (skipFlash != 0) {
            Box(
                Modifier.align(if (skipFlash > 0) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 40.dp)
                    .clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)).padding(16.dp)
            ) {
                Icon(if (skipFlash > 0) Icons.Filled.Forward10 else Icons.Filled.Replay10, null, tint = Color.White, modifier = Modifier.size(36.dp))
            }
        }
        AnimatedVisibility(controlsVisible, enter = fadeIn(androidx.compose.animation.core.tween(90)), exit = fadeOut(androidx.compose.animation.core.tween(150)), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
                val touch = { lastTouch = System.currentTimeMillis() }
                // Top: close · speed
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Zavrieť", tint = Color.White) }
                    Spacer(Modifier.weight(1f))
                    val speed = c.playbackParameters.speed
                    TextButton(onClick = {
                        touch()
                        c.setPlaybackSpeed(SPEEDS[(SPEEDS.indexOfFirst { it >= speed - 0.01f }.coerceAtLeast(0) + 1) % SPEEDS.size])
                    }) {
                        Text(if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    }
                }
                // Middle: -10 s · play/pause · +10 s
                Row(
                    Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(36.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { touch(); c.seekBack() }, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Filled.Replay10, "Späť 10 s", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                    Box(
                        Modifier.size(68.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f))
                            .clickable { touch(); if (c.isPlaying) c.pause() else { if (c.playbackState == Player.STATE_ENDED) c.seekTo(0); c.play() } },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pauza" else "Prehrať", tint = Color.White, modifier = Modifier.size(40.dp))
                    }
                    IconButton(onClick = { touch(); c.seekForward() }, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Filled.Forward10, "Dopredu 10 s", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                }
                // Bottom: time · full screen, then the seek bar
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp)) {
                    // time on the left, full screen on the right, "Epizódy" in the middle of the screen
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val shown = dragging?.let { (it * duration).toLong() } ?: position
                        Text("${formatTime(shown)} / ${formatTime(duration)}", color = Color.White, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.align(Alignment.CenterStart))
                        if (onPanel != null) {
                            Row(
                                Modifier.clip(RoundedCornerShape(50)).clickable { onPanel() }.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.KeyboardArrowUp, null, tint = Color.White, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Epizódy", color = Color.White, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        IconButton(onClick = { touch(); onFullscreen(!landscape) }, modifier = Modifier.align(Alignment.CenterEnd)) {
                            Icon(if (landscape) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, "Celá obrazovka", tint = Color.White)
                        }
                    }
                    SeekBar(
                        fraction = dragging ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                        onDrag = { touch(); dragging = it },
                        onDragEnd = { dragging?.let { c.seekTo((it * duration).toLong()) }; dragging = null }
                    )
                }
            }
        }
    }
}

/** "2026-12-10 22:26" anywhere in a line becomes "Včera 22:26"; "•" becomes "·". */
private val DATE_IN_TEXT = Regex("""(\d{4}-\d{2}-\d{2})(?: (\d{1,2}:\d{2}))?""")

private fun readable(text: String): String =
    DATE_IN_TEXT.replace(text.replace(" • ", " · ")) {
        com.ta3.downloader.ui.formatWhen(it.groupValues[1], it.groupValues[2])
    }

/**
 * One episode under the player, laid out like the show page: with pictures, a small picture with the facts beside it
 * and the title at full width under both (long titles stay short); without, the title with one grey line.
 */
@Composable
private fun EpisodeRow(item: MediaItem, playing: Boolean, tick: Int, showPicture: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    @Suppress("UNUSED_EXPRESSION") tick
    val finished = PlaybackPositions.isFinished(context, item.mediaId)
    val resumeAt = PlaybackPositions.resumeAt(context, item.mediaId)
    val extras = item.mediaMetadata.extras
    val whenText = extras?.getString(Playback.EXTRA_WHEN)?.takeIf { it.isNotBlank() }?.let(::readable)
    val size = extras?.getLong(Playback.EXTRA_SIZE) ?: 0L
    val seconds by androidx.compose.runtime.produceState<Int?>(null, item.mediaId) {
        value = if (item.mediaId.startsWith("/")) com.ta3.downloader.ui.MediaDuration.of(item.mediaId, size)
        else extras?.getInt(Playback.EXTRA_SECONDS)?.takeIf { it > 0 }
    }
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val status = when {
        playing -> "Prehráva sa"
        finished -> "Pozreté"
        resumeAt > 0 -> "Pokračovať od ${formatTime(resumeAt)}"
        else -> null
    }
    val statusColor = if (playing) accent else if (finished) MaterialTheme.colorScheme.secondary else muted
    val title: @Composable () -> Unit = {
        Text(
            item.mediaMetadata.title?.toString() ?: "", fontSize = 15.sp, lineHeight = 20.sp, maxLines = 3,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontWeight = FontWeight.Bold,
            color = if (playing) accent else MaterialTheme.colorScheme.onBackground
        )
    }
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .background(if (playing) accent.copy(alpha = 0.10f) else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        if (showPicture) {
            Row {
                Box(Modifier.width(128.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surface)) {
                    coil.compose.AsyncImage(
                        model = item.mediaMetadata.artworkUri, contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                    )
                    if (playing) Icon(Icons.Filled.PlayArrow, null, tint = Color.White,
                        modifier = Modifier.align(Alignment.Center).size(34.dp).clip(CircleShape).background(accent).padding(4.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    whenText?.let { Text(it, fontSize = 12.sp, lineHeight = 16.sp, color = muted, maxLines = 2) }
                    seconds?.let { Text(com.ta3.downloader.ui.formatDuration(it), fontSize = 12.sp, lineHeight = 16.sp, color = muted, maxLines = 1) }
                    status?.let { Text(it, fontSize = 12.sp, lineHeight = 16.sp, color = statusColor, maxLines = 1) }
                }
            }
            Spacer(Modifier.height(8.dp))
            title()
        } else {
            title()
            val facts = listOfNotNull(whenText, seconds?.let { com.ta3.downloader.ui.formatDuration(it) }).joinToString(" · ")
            if (facts.isNotEmpty() || status != null) Spacer(Modifier.height(3.dp))
            if (facts.isNotEmpty()) Text(facts, fontSize = 12.sp, lineHeight = 16.sp, color = muted, maxLines = 1)
            status?.let { Text(it, fontSize = 12.sp, lineHeight = 16.sp, color = statusColor, maxLines = 1) }
        }
    }
}

/**
 * Full screen's episodes, Prime style: a row of cards that slides up over the dimmed picture. Tap one to play it;
 * swipe down, tap above or press back to close.
 */
@Composable
private fun EpisodePanel(
    open: Boolean, queue: List<MediaItem>, current: Int, position: Long, duration: Long, tick: Int, showPictures: Boolean,
    onPick: (Int) -> Unit, onClose: () -> Unit
) {
    AnimatedVisibility(
        open,
        enter = fadeIn(androidx.compose.animation.core.tween(160)) + androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(220)) { it / 3 },
        exit = fadeOut(androidx.compose.animation.core.tween(140)) + androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(160)) { it / 3 },
        modifier = Modifier.fillMaxSize()
    ) {
        val close by androidx.compose.runtime.rememberUpdatedState(onClose)
        Box(
            Modifier.fillMaxSize()
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.45f to Color.Black.copy(alpha = 0.8f), 1f to Color.Black.copy(alpha = 0.92f)))
                .pointerInput(Unit) { detectTapGestures { close() } }
                .pointerInput(Unit) {
                    var pulled = 0f
                    detectVerticalDragGestures(
                        onDragStart = { pulled = 0f },
                        onDragEnd = { if (pulled > 48.dp.toPx()) close() }
                    ) { _, dy -> pulled += dy }
                }
        ) {
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 20.dp)) {
                Row(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Epizódy", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    Text("${current + 1} z ${queue.size}", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Filled.KeyboardArrowDown, "Zavrieť", tint = Color.White,
                        modifier = Modifier.clip(CircleShape).clickable { close() }.padding(6.dp).size(24.dp))
                }
                val rowState = rememberLazyListState(initialFirstVisibleItemIndex = (current - 1).coerceAtLeast(0))
                androidx.compose.foundation.lazy.LazyRow(
                    state = rowState,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(queue, key = { i, it -> "$i|${it.mediaId}" }) { i, item ->
                        val live = if (i == current && duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else null
                        PanelCard(item, playing = i == current, live, tick, showPictures) { onPick(i) }
                    }
                }
            }
        }
    }
}

/** One episode card in [EpisodePanel]: picture (when episodes have their own) with progress, title, date · length. */
@Composable
private fun PanelCard(item: MediaItem, playing: Boolean, liveFraction: Float?, tick: Int, showPicture: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    @Suppress("UNUSED_EXPRESSION") tick
    val extras = item.mediaMetadata.extras
    val finished = PlaybackPositions.isFinished(context, item.mediaId)
    val fraction = liveFraction ?: run {
        val at = PlaybackPositions.resumeAt(context, item.mediaId)
        val total = PlaybackPositions.lengthOf(context, item.mediaId).takeIf { it > 0 }
            ?: extras?.getInt(Playback.EXTRA_SECONDS)?.takeIf { it > 0 }?.let { it * 1000L } ?: 0L
        if (at > 0 && total > 0) (at.toFloat() / total).coerceIn(0f, 1f) else null
    }
    val seconds by androidx.compose.runtime.produceState<Int?>(null, item.mediaId) {
        value = if (item.mediaId.startsWith("/")) com.ta3.downloader.ui.MediaDuration.of(item.mediaId, extras?.getLong(Playback.EXTRA_SIZE) ?: 0L)
        else extras?.getInt(Playback.EXTRA_SECONDS)?.takeIf { it > 0 }
    }
    val facts = listOfNotNull(
        extras?.getString(Playback.EXTRA_WHEN)?.takeIf { it.isNotBlank() }?.let(::readable),
        seconds?.let { com.ta3.downloader.ui.formatDuration(it) }
    ).joinToString(" · ")
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.width(232.dp).clip(shape).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().then(if (showPicture) Modifier.aspectRatio(16f / 9f) else Modifier.height(64.dp))
                .clip(shape).background(Color(0xFF33373D))
                .then(if (playing) Modifier.border(2.dp, accent, shape) else Modifier)
        ) {
            if (showPicture) coil.compose.AsyncImage(
                model = item.mediaMetadata.artworkUri, contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
            )
            Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                when {
                    playing -> {
                        Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp).clip(CircleShape).background(accent).padding(3.dp))
                        if (!showPicture) { Spacer(Modifier.width(8.dp)); Text("Prehráva sa", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    }
                    finished -> {
                        Icon(Icons.Filled.CheckCircle, null, tint = Color.White, modifier = Modifier.size(26.dp))
                        if (!showPicture) { Spacer(Modifier.width(8.dp)); Text("Pozreté", color = Color.White, fontSize = 13.sp) }
                    }
                }
            }
            if (fraction != null && !finished) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.3f))) {
                Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(accent))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            item.mediaMetadata.title?.toString() ?: "", color = if (playing) accent else Color.White,
            fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        if (facts.isNotEmpty()) Text(facts, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Thin Prime-style seek bar: a 3 dp line with a dot; tap or drag anywhere on it to seek. */
@Composable
private fun SeekBar(fraction: Float, onDrag: (Float) -> Unit, onDragEnd: () -> Unit) {
    // the gesture handlers live across recompositions: always call the latest callbacks (current duration)
    val drag by androidx.compose.runtime.rememberUpdatedState(onDrag)
    val end by androidx.compose.runtime.rememberUpdatedState(onDragEnd)
    val accent = MaterialTheme.colorScheme.primary
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures(onPress = { o ->
                    drag((o.x / size.width).coerceIn(0f, 1f))
                    tryAwaitRelease()
                    end()
                })
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = { end() },
                    onDragCancel = { end() }
                ) { change, _ -> drag((change.position.x / size.width).coerceIn(0f, 1f)) }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.3f)))
        Box(Modifier.fillMaxWidth(fraction).height(3.dp).clip(RoundedCornerShape(2.dp)).background(accent))
        Box(
            Modifier
                .padding(start = (maxWidth - 14.dp) * fraction)
                .size(14.dp)
                .clip(CircleShape)
                .background(accent)
        )
    }
}
