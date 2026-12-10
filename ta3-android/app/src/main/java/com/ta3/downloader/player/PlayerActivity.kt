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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
class PlayerActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)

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

    // Full screen = landscape without system bars; portrait shows them again
    val activity = context as ComponentActivity
    LaunchedEffect(landscape) {
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            if (landscape) {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else show(WindowInsetsCompat.Type.systemBars())
        }
    }
    BackHandler(enabled = landscape) { onFullscreen(false) }

    @Suppress("UNUSED_EXPRESSION") tick // read so the values below refresh on player events
    val queue: List<MediaItem> = remember(tick) { (0 until c.mediaItemCount).map { c.getMediaItemAt(it) } }
    // The same picture on every episode (a show logo) tells them apart no better than the title: then leave it out.
    // Compared by the images themselves, since each episode often has its own link to an identical picture.
    val artworks = remember(queue) { queue.mapNotNull { it.mediaMetadata.artworkUri }.distinct().take(6) }
    val showPictures by androidx.compose.runtime.produceState(false, artworks) { value = picturesDiffer(context, artworks) }
    val current = c.currentMediaItemIndex

    Column(Modifier.fillMaxSize().background(if (landscape) Color.Black else MaterialTheme.colorScheme.background)) {
        Box(
            Modifier
                .then(if (landscape) Modifier.fillMaxSize() else Modifier.background(Color.Black).statusBarsPadding().fillMaxWidth().aspectRatio(16f / 9f))
        ) {
            VideoArea(c, tick, position, landscape, onClose, onFullscreen)
        }
        if (!landscape) {
            val listState = rememberLazyListState()
            // Keep the title in view; scroll only when the playing episode would be off screen
            LaunchedEffect(current) { if (current >= 3) listState.animateScrollToItem(current + 1) }
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
                item {
                    val md = c.mediaMetadata
                    Column(Modifier.padding(16.dp)) {
                        Text(md.title?.toString() ?: "", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                        md.subtitle?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(it.toString(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoArea(
    c: MediaController, tick: Int, position: Long, landscape: Boolean,
    onClose: () -> Unit, onFullscreen: (Boolean) -> Unit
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
        // Tap shows/hides the controls; double tap on the right/left half skips 10 s forward/back
        Box(
            Modifier.fillMaxSize().pointerInput(width) {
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val shown = dragging?.let { (it * duration).toLong() } ?: position
                        Text("${formatTime(shown)} / ${formatTime(duration)}", color = Color.White, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { touch(); onFullscreen(!landscape) }) {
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

@Composable
private fun EpisodeRow(item: MediaItem, playing: Boolean, tick: Int, showPicture: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    @Suppress("UNUSED_EXPRESSION") tick
    val finished = PlaybackPositions.isFinished(context, item.mediaId)
    val resumeAt = PlaybackPositions.resumeAt(context, item.mediaId)
    val extras = item.mediaMetadata.extras
    val whenText = extras?.getString(Playback.EXTRA_WHEN)?.takeIf { it.isNotBlank() }
    val size = extras?.getLong(Playback.EXTRA_SIZE) ?: 0L
    val seconds by androidx.compose.runtime.produceState<Int?>(null, item.mediaId) {
        value = if (item.mediaId.startsWith("/")) com.ta3.downloader.ui.MediaDuration.of(item.mediaId, size) else null
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(if (playing) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showPicture) {
            Box(Modifier.width(120.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                coil.compose.AsyncImage(
                    model = item.mediaMetadata.artworkUri, contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.width(12.dp))
        } else {
            // no picture: a play mark on the playing one, a tick on watched ones, so the column still reads at a glance
            Box(Modifier.width(28.dp), contentAlignment = Alignment.CenterStart) {
                when {
                    playing -> Icon(Icons.Filled.PlayArrow, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    finished -> Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                item.mediaMetadata.title?.toString() ?: "", style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (playing) FontWeight.Bold else FontWeight.Normal,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
            )
            val status = when {
                playing -> "Prehráva sa"
                finished -> "Pozreté"
                resumeAt > 0 -> "Pokračovať od ${formatTime(resumeAt)}"
                else -> null
            }
            Text(
                listOfNotNull(whenText, seconds?.let { com.ta3.downloader.ui.formatDuration(it) }, status).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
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

/** Whether the pictures behind [uris] look different from each other (tiny grey thumbnails compared). */
private suspend fun picturesDiffer(context: android.content.Context, uris: List<android.net.Uri>): Boolean {
    if (uris.size < 2) return false
    val loader = coil.Coil.imageLoader(context)
    val prints = uris.mapNotNull { uri ->
        val result = loader.execute(
            coil.request.ImageRequest.Builder(context).data(uri).size(16, 9)
                .scale(coil.size.Scale.FILL).allowHardware(false).build()
        )
        val bmp = (result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return@mapNotNull null
        val small = android.graphics.Bitmap.createScaledBitmap(bmp, 16, 9, true)
        IntArray(16 * 9) { i ->
            val p = small.getPixel(i % 16, i / 16)
            (android.graphics.Color.red(p) + android.graphics.Color.green(p) + android.graphics.Color.blue(p)) / 3
        }
    }
    if (prints.size < 2) return false
    val first = prints.first()
    // average brightness difference per point; identical pictures stay near 0 even when re-encoded
    // measured: one show template with other text/crops 0-25, real episode pictures 30-90
    val diffs = prints.drop(1).map { p -> p.indices.sumOf { kotlin.math.abs(p[it] - first[it]) } / p.size }
    com.ta3.downloader.AppLogger.d("Player", "picture diffs ${uris.size} uris, ${prints.size} loaded: $diffs")
    return diffs.any { it > 28 }
}
