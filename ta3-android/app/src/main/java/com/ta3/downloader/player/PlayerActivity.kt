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
import androidx.compose.material.icons.filled.GraphicEq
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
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

/**
 * The app's player screen (Prime Video style): the picture at the top with controls on tap and double-tap to skip
 * 10 s; below it the episodes of the queue (the show, newest first). Turning the phone or the full-screen button
 * shows only the picture. The player itself lives in [PlaybackService], so audio carries on when this is closed.
 */
/** Full screen for the player of a page ([PagePlayer]), which is what shows again when it closes. */
class PlayerActivity : PipActivity() {
    override val overPage get() = true
    private var controller by mutableStateOf<MediaController?>(null)

    /**
     * Full screen starts locked to landscape. Once the phone is actually held that way the
     * lock comes off again, so turning the phone keeps working (as in Prime) when auto-rotate is on.
     */
    private val unlocker by lazy {
        val hold = SidewaysHold()
        object : android.view.OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                // settled sideways, not just passing through it: only then does the lock come off
                if (!hold.on(degrees)) return
                if (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE &&
                    autoRotates(this@PlayerActivity)) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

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
        if (savedInstanceState == null) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        setContent {
            TA3Theme {
                // upright again is the page it came from
                val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                var wasLandscape by remember { mutableStateOf(false) }
                LaunchedEffect(landscape, floating) {
                    // enlarged again, it is full screen again, however the phone is held by then
                    if (floating) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    else if (landscape) wasLandscape = true
                    else if (wasLandscape && requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) finish()
                }
                controller?.let { c ->
                    PlayerScreen(
                        c,
                        onClose = { finish() },
                        onFullscreen = { on ->
                            if (on) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else finish()
                        }
                    )
                } ?: Box(Modifier.fillMaxSize().background(Color.Black))
            }
        }
    }

    /**
     * A video left while it plays floats ([PipActivity]). Stopped all the same, it pauses (nobody watches a video unseen);
     * audio carries on, and a video's sound when the phone is locked.
     */
    override fun onStop() {
        super.onStop()
        // going back to the page it came from is not leaving
        if (isChangingConfigurations || isFinishing || screenLocked(this)) return
        if (floating) onWindowClosed() else controller?.let { if (it.videoSize.width > 0) it.pause() }
    }

    /** The app's page is what is left, with the video where it was. */
    override fun onWindowClosed() { super.onWindowClosed(); finish() }
}

/** The screen went off or the phone was locked, as opposed to another app coming up. */
internal fun screenLocked(context: android.content.Context) =
    !context.getSystemService(android.os.PowerManager::class.java).isInteractive ||
        context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked

/** The phone's auto-rotate setting. */
internal fun autoRotates(context: android.content.Context) =
    android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.ACCELEROMETER_ROTATION, 0) == 1

internal fun heldSideways(degrees: Int) = degrees in 70..110 || degrees in 250..290
internal fun heldUpright(degrees: Int) = degrees < 30 || degrees > 330

/** How long the phone must stay held sideways before a turn counts as deliberate. */
internal const val SIDEWAYS_HOLD_MS = 400L

/**
 * A deliberate turn settles sideways and stays there; a passing tilt (adjusting your grip, the phone
 * slipping in a reclined hand) only crosses the sideways band for a moment. [on] therefore answers true
 * only once the phone has been [heldSideways] continuously for [SIDEWAYS_HOLD_MS], and any sample outside
 * the band — upright, diagonal, or unknown (phone flat) — starts the wait over. It keeps answering true
 * while the phone stays sideways; callers latch on that and re-arm from upright themselves.
 */
internal class SidewaysHold {
    private var sinceMs = -1L

    fun on(degrees: Int, nowMs: Long = android.os.SystemClock.uptimeMillis()): Boolean {
        if (!heldSideways(degrees)) {
            sinceMs = -1L
            return false
        }
        if (sinceMs < 0L) sinceMs = nowMs
        return nowMs - sinceMs >= SIDEWAYS_HOLD_MS
    }
}

internal val SPEEDS = listOf(1f, 1.25f, 1.5f, 2f)

internal fun formatTime(ms: Long): String {
    val s = (ms.coerceAtLeast(0) / 1000).toInt()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * Whether the episodes under the player show their pictures: always, as YouTube's do. (Once a list whose episodes all had one
 * picture, a show's template, was left with words only; null was "not known yet".)
 */
@Composable
internal fun rememberShowPictures(queue: List<MediaItem>): Boolean? = true

/** An item's length: at once when the source gave it or it was read before, else from its file. */
@Composable
private fun rememberSeconds(item: MediaItem): Int? {
    val extras = item.mediaMetadata.extras
    val size = extras?.getLong(Playback.EXTRA_SIZE) ?: 0L
    val onPhone = item.mediaId.startsWith("/")
    val known = if (onPhone) com.ta3.downloader.ui.MediaDuration.cached(item.mediaId, size) else extras?.getInt(Playback.EXTRA_SECONDS)?.takeIf { it > 0 }
    return known ?: androidx.compose.runtime.produceState<Int?>(null, item.mediaId) {
        if (onPhone) value = com.ta3.downloader.ui.MediaDuration.of(item.mediaId, size)
    }.value
}

@Composable
private fun PlayerScreen(c: MediaController, onClose: () -> Unit, onFullscreen: (Boolean) -> Unit) {
    val context = LocalContext.current
    val pip = context as PipActivity
    // (the floating window is as wide as its video, which may be an upright one)
    val landscape = pip.floating || LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // Snapshot of the player, refreshed on every player event and a few times a second for the position
    val snapshot = rememberPlayerSnapshot(c)
    TvDiscovery()
    val tick = snapshot.tick
    val position = snapshot.position

    // No status or navigation bar in the player, upright too (as in Prime); a swipe from the edge shows them
    val activity = context as ComponentActivity
    LaunchedEffect(Unit) {
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
    // Full screen: swipe up (or "Epizódy") brings up the episodes over the picture, as in Prime
    var panelOpen by remember { mutableStateOf(false) }
    LaunchedEffect(landscape, pip.floating) { if (!landscape || pip.floating) panelOpen = false }
    BackHandler(enabled = landscape) { if (panelOpen) panelOpen = false else onFullscreen(false) }

    val queue = snapshot.queue
    val showPictures = rememberShowPictures(queue) ?: false
    val current = snapshot.current
    val picture = snapshot.picture

    if (landscape) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            VideoArea(
                c, tick, position, landscape, picture, onClose, onFullscreen,
                onPanel = if (queue.size > 1) ({ panelOpen = true }) else null, panelOpen = panelOpen
            )
            EpisodePanel(panelOpen, queue, current, position, c.duration, tick, showPictures,
                onPick = { i -> panelOpen = false; Playback.jumpTo(context, c, i) }, onClose = { panelOpen = false })
        }
        return
    }

    PortraitPlayer(c, snapshot, onClose, onFullscreen, acts = true) { EpisodesSheet(this, c, snapshot, showPictures) }
}

/** Where the cinema-mode swipe goes: each move in px, and the speed (px/s, down positive) on letting go. */
internal class FocusDrag(val move: (Float) -> Unit, val end: (Float) -> Unit)

/**
 * Feeds vertical drags to the current [FocusDrag]. The speed is measured from the finger's total travel, not its
 * position on the element, because the element itself follows the finger.
 */
internal suspend fun androidx.compose.ui.input.pointer.PointerInputScope.trackVerticalDrag(current: () -> FocusDrag?) {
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
    c: MediaController, tick: Int, position: Long, landscape: Boolean, picture: OnlinePicture,
    onClose: () -> Unit, onFullscreen: (Boolean) -> Unit, onPanel: (() -> Unit)?, panelOpen: Boolean
) {
    @Suppress("UNUSED_EXPRESSION") tick
    var controlsVisible by remember { mutableStateOf(true) }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // double tap: Prime's pill and the seek bar with its times on their own, on Prime's measured timeline
    val skip = rememberSkipFeedback()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val playing = c.isPlaying || (c.playWhenReady && c.playbackState == Player.STATE_BUFFERING)
    val duration = c.duration.takeIf { it > 0 } ?: 0L

    // Controls hide after a few seconds of playing untouched
    LaunchedEffect(controlsVisible, lastTouch, playing) {
        if (controlsVisible && playing) { delay(3500); controlsVisible = false }
    }
    LaunchedEffect(panelOpen) { if (panelOpen) controlsVisible = false }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val width = constraints.maxWidth
        val pip = LocalContext.current as PipActivity
        val floats = canFloat(c, picture)
        val ratio = pictureRatio(c, picture)
        LaunchedEffect(floats, ratio, constraints, pip.floating) {
            pip.float(floats, if (pip.floating) null else fitted(0f, 0f, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), ratio), ratio)
            if (pip.floating) controlsVisible = false
        }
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
        // Audio, a video still loading, or a film not started yet: the episode picture, edge to edge
        if (Playback.showsPoster(c)) {
            com.ta3.downloader.ui.Picture(c.mediaMetadata.artworkUri, Modifier.fillMaxSize(), loader = false)
        }
        OnlinePictureView(picture)
        TvLabel(Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
        // Tap shows/hides the controls; double tap on the right/left half skips 10 s forward/back; swipe up opens
        // the episodes (full screen)
        val swipeUp by androidx.compose.runtime.rememberUpdatedState(onPanel)
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                var pulled = 0f
                detectVerticalDragGestures(
                    onDragStart = { pulled = 0f },
                    onDragEnd = { if (pulled < -48.dp.toPx()) swipeUp?.invoke() }
                ) { _, dy -> pulled += dy }
            }.pointerInput(width) {
                // Prime: a double tap never flashes the controls (a single tap waits for a possible second one)
                // and hides them if they were up
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible; lastTouch = System.currentTimeMillis() },
                    onDoubleTap = { o ->
                        if (o.x > width / 2f) { c.seekForward(); skip.trigger(1) } else { c.seekBack(); skip.trigger(-1) }
                        controlsVisible = false
                    }
                )
            }
        )
        // Prime, sideways: the pill on the screen's middle line, centred at 20% / 79.5% of its width
        SkipPillAt(skip, left = 0.2f, right = 0.795f)
        // the seek bar and the time on their own while a double tap's feedback shows (the controls are hidden)
        if (!controlsVisible && skip.bar.value > 0f) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp)
                    .graphicsLayer { alpha = skip.bar.value }
            ) {
                Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.CenterStart) {
                    Text("${formatTime(position)} / ${formatTime(duration)}", color = Color.White, style = MaterialTheme.typography.bodySmall)
                }
                SeekBar(fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f, active = false, onDrag = {}, onDragEnd = {})
            }
        }
        if (!pip.floating) AnimatedVisibility(controlsVisible, enter = fadeIn(androidx.compose.animation.core.tween(90)), exit = fadeOut(androidx.compose.animation.core.tween(150)), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
                val touch = { lastTouch = System.currentTimeMillis() }
                // Top: close · speed
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Zavrieť", tint = Color.White) }
                    Spacer(Modifier.weight(1f))
                    VideoAudioButton(picture, touch)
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
                        // download · full screen
                        Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                            TvButton(c.currentMediaItem, touch)
                            PlayerDownloadButton(c, c.currentMediaItem, touch)
                            IconButton(onClick = { touch(); onFullscreen(!landscape) }) {
                                Icon(if (landscape) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, "Celá obrazovka", tint = Color.White)
                            }
                        }
                    }
                    SeekBar(
                        fraction = dragging ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                        active = dragging != null,
                        onDrag = { touch(); dragging = it },
                        onDragEnd = { dragging?.let { c.seekTo((it * duration).toLong()) }; dragging = null },
                        buffered = rememberBuffered(c, c.currentMediaItem, duration)
                    )
                }
            }
        }
    }
}

/** "2026-12-10 22:26" anywhere in a line becomes "Včera 22:26"; "•" becomes "·". */
private val DATE_IN_TEXT = Regex("""(\d{4}-\d{2}-\d{2})(?: (\d{1,2}:\d{2}))?""")

internal fun readable(text: String): String =
    DATE_IN_TEXT.replace(text.replace(" • ", " · ")) {
        com.ta3.downloader.ui.formatWhen(it.groupValues[1], it.groupValues[2])
    }

/**
 * One episode under the player, YouTube's small card: the picture (176 dp, its length and how far it was watched on it)
 * with the title and one grey line beside it; where all episodes have the same picture, only the words.
 */
@Composable
internal fun EpisodeRow(item: MediaItem, playing: Boolean, tick: Int, showPicture: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    @Suppress("UNUSED_EXPRESSION") tick
    val finished = PlaybackPositions.isFinished(context, item.mediaId)
    val resumeAt = PlaybackPositions.resumeAt(context, item.mediaId)
    val extras = item.mediaMetadata.extras
    val whenText = extras?.getString(Playback.EXTRA_ABOUT)?.takeIf { it.isNotBlank() }
        ?: extras?.getString(Playback.EXTRA_WHEN)?.takeIf { it.isNotBlank() }?.let(::readable)
    val seconds = rememberSeconds(item)
    val status = if (playing) "Prehráva sa" else if (finished) "Pozreté" else null
    val watched = if (finished) 1f else if (resumeAt > 0 && (seconds ?: 0) > 0) (resumeAt / 1000f / seconds!!).coerceIn(0f, 1f) else 0f
    // the one that plays takes the colour of its video, as in YouTube's playlist
    val tones = com.ta3.downloader.ui.playingTones(if (playing) com.ta3.downloader.ui.rememberTint(item.mediaMetadata.artworkUri?.toString()) else null)
    val light = if (playing) tones.title else com.ta3.downloader.ui.Yt.Light
    val grey = if (playing) tones.grey else com.ta3.downloader.ui.Yt.Grey
    val ground = if (playing) Modifier.background(tones.ground) else Modifier
    val words: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            Text(item.mediaMetadata.title?.toString() ?: "", fontSize = 14.sp, lineHeight = 18.sp, maxLines = 3,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, color = light)
            val facts = listOfNotNull(status, whenText, seconds?.takeIf { !showPicture }?.let { com.ta3.downloader.ui.formatDuration(it) }).joinToString(" · ")
            if (facts.isNotEmpty()) Text(facts, Modifier.padding(top = 3.dp), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = grey)
        }
    }
    if (!showPicture) { words(Modifier.fillMaxWidth().then(ground).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp)); return }
    Row(Modifier.fillMaxWidth().then(ground).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Box(Modifier.width(168.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surface)) {
            com.ta3.downloader.ui.Picture(item.mediaMetadata.artworkUri, Modifier.fillMaxSize())
            if (playing) Icon(
                Icons.Filled.GraphicEq, null, tint = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 1.dp).size(width = 20.dp, height = 16.dp)
            ) else seconds?.let { com.ta3.downloader.ui.LengthBadge(formatTime(it * 1000L), Modifier.align(Alignment.BottomEnd)) }
            if (watched > 0f) com.ta3.downloader.ui.ProgressLine(watched, Modifier.align(Alignment.BottomStart).fillMaxWidth(), onPicture = true)
        }
        Spacer(Modifier.width(14.dp))
        words(Modifier.weight(1f))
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
    val seconds = rememberSeconds(item)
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
            if (showPicture) com.ta3.downloader.ui.Picture(item.mediaMetadata.artworkUri, Modifier.fillMaxSize())
            Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                when {
                    playing -> {
                        Icon(Icons.Filled.GraphicEq, null, tint = Color.White, modifier = Modifier.size(30.dp).clip(CircleShape).background(accent).padding(3.dp))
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

/**
 * How much of the playing item is already on the phone, 0..1, as the card line of the feed shows it: what the player has
 * buffered, what watching has saved so far, or all of it once the file is local.
 */
@Composable
internal fun rememberBuffered(c: androidx.media3.common.Player, item: MediaItem?, duration: Long): Float {
    val saving = com.ta3.downloader.DownloadStateTracker.activeDownloads.collectAsState().value
    val url = remember(item?.mediaId) { Playback.downloadOf(item)?.url }
    val prefetch = url?.let { saving[it] }?.takeIf { it.source == com.ta3.downloader.SCROLL_SOURCE }?.progress ?: 0f
    val local = item?.localConfiguration?.uri?.scheme == "file"
    val (of, to) = PlaybackService.buffered.collectAsState().value
    val ahead = if (duration > 0 && of == item?.mediaId) (to.toFloat() / duration).coerceIn(0f, 1f) else 0f
    return maxOf(ahead, prefetch, if (local) 1f else 0f)
}

/** Thin Prime-style seek bar: white played part on a lighter stretch of what is on the phone, a dot while dragging; tap or drag to seek. */
@Composable
internal fun SeekBar(fraction: Float, active: Boolean, onDrag: (Float) -> Unit, onDragEnd: () -> Unit, buffered: Float = 0f) {
    // the gesture handlers live across recompositions: always call the latest callbacks (current duration)
    val drag by androidx.compose.runtime.rememberUpdatedState(onDrag)
    val end by androidx.compose.runtime.rememberUpdatedState(onDragEnd)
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
        Box(Modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.3f)))
        if (buffered > 0f) Box(Modifier.fillMaxWidth(buffered.coerceIn(0f, 1f)).height(3.dp).background(Color.White.copy(alpha = 0.45f)))
        Box(Modifier.fillMaxWidth(fraction).height(3.dp).background(com.ta3.downloader.ui.Yt.Red))
        val dot = if (active) 18.dp else 12.dp
        Box(Modifier.padding(start = (maxWidth - dot) * fraction).size(dot).clip(CircleShape).background(com.ta3.downloader.ui.Yt.Red))
    }
}
