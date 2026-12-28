package com.ta3.downloader.player

import android.content.Context
import android.media.AudioManager
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import com.ta3.downloader.AppLogger
import com.ta3.downloader.AppSettings
import com.ta3.downloader.Subtitles
import com.ta3.downloader.ui.Motion
import com.ta3.downloader.ui.YtIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * When subtitles ([Subtitles]) show: when they were turned on, which is remembered, and by themselves while the sound is off. Turned
 * off then, they stay away until the sound has been back.
 */
internal class CaptionSwitch(wanted: Boolean, private val remember: (Boolean) -> Unit) {
    var wanted by mutableStateOf(wanted)
        private set
    var muted by mutableStateOf(false)
        private set
    private var unwelcome by mutableStateOf(false)

    val on get() = wanted || (muted && !unwelcome)

    fun hear(silence: Boolean) { muted = silence; if (!silence) unwelcome = false }

    fun toggle() {
        if (on) { unwelcome = muted; want(false) }
        else if (muted) unwelcome = false
        else want(true)
    }

    private fun want(it: Boolean) { if (wanted != it) { wanted = it; remember(it) } }

    companion object {
        @Volatile private var one: CaptionSwitch? = null
        /** One for the whole app: the page's player and full screen show the same. */
        fun of(context: Context): CaptionSwitch = one ?: AppSettings(context.applicationContext).let { s -> CaptionSwitch(s.subtitles) { s.subtitles = it } }.also { one = it }
    }
}

/** The subtitles of what plays: whether it [has] any, whether they were made from the speech ([auto]), and the [text] to show now. */
internal class Captions(val switch: CaptionSwitch) {
    var has by mutableStateOf(false)
    var auto by mutableStateOf(false)
    var text by mutableStateOf<String?>(null)
}

@Composable
internal fun rememberCaptions(c: Player): Captions {
    val context = LocalContext.current
    val captions = remember { Captions(CaptionSwitch.of(context)) }
    val item = c.currentMediaItem
    // laid ready by a page and not played yet, nothing is looked up; nor until its stream is, which brings YouTube's along
    val url = if (item == null || Playback.isLive(item) || Playback.isPending(item) || !Playback.started || Tv.device != null) null
        else (Playback.onlineEpisodeOf(item)?.url ?: Playback.addressOf(item)).takeIf { Subtitles.keyOf(it) != null }
    var track by remember(url) { mutableStateOf<Subtitles.Track?>(null) }
    LaunchedEffect(url, OnlineVideo.connected) {
        if (url == null || track != null) return@LaunchedEffect
        try { track = Subtitles.of(context, url) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { AppLogger.w("Subtitles", "Can't read them for $url: ${e.message}") }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(track) {
        val all = track?.cues
        captions.has = all != null
        captions.text = null
        captions.auto = track?.auto == true
        if (all == null) return@LaunchedEffect
        val audio = context.getSystemService(AudioManager::class.java)
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                captions.switch.hear(Playback.silent || audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0)
                captions.text = if (captions.switch.on) Subtitles.at(all, c.currentPosition)?.text else null
                delay(100)
            }
        }
    }
    return captions
}

/**
 * The words over the lower edge of the picture, as the YouTube app sets them (measured on the phone 2026-12-28): Roboto, 14 sp upright
 * and 15 in full screen, each line on its own black box, all of them one shape with only its outer corners round. Speech stands a
 * little lower than what people wrote and its lines begin at the same edge; the others are centred. [up]: how much higher than usual,
 * out of the way of the controls.
 */
@Composable
internal fun CaptionText(captions: Captions, large: Boolean, up: Dp, modifier: Modifier = Modifier) {
    val rise by animateDpAsState(up, Motion.change(), label = "captions")
    val text = captions.text ?: return
    val speech = captions.auto
    val measurer = rememberTextMeasurer()
    val style = TextStyle(
        color = Color.White, fontSize = if (large) 15.sp else 13.9.sp, lineHeight = 1.355.em, fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        letterSpacing = 0.0105.em, textAlign = if (speech) TextAlign.Left else TextAlign.Center,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    )
    val above = when { large -> if (speech) 31.3f else 47.3f; speech -> 19.5f; else -> 28.5f }.dp
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        val density = LocalDensity.current
        val side = with(density) { 5.dp.toPx() }
        val room = Constraints(maxWidth = (constraints.maxWidth - 4 * side).toInt().coerceAtLeast(1))
        val set = remember(text, style, room, density) {
            val asCome = measurer.measure(text, style, constraints = room)
            // lines of speech break anywhere: too long for the picture they are broken anew, not each into one and a bit
            if (speech && asCome.lineCount > text.lines().size) measurer.measure(text.replace('\n', ' '), style, constraints = room) else asCome
        }
        val left = (0 until set.lineCount).minOf { set.getLineLeft(it) }
        val right = (0 until set.lineCount).maxOf { set.getLineRight(it) }
        Canvas(
            Modifier.graphicsLayer { translationY = -(above + rise).toPx() }.semantics { contentDescription = text }
                .size(with(density) { (right - left + 2 * side).toDp() }, with(density) { set.size.height.toDp() })
        ) {
            translate(side - left) {
                val lines = (0 until set.lineCount).map { Rect(set.getLineLeft(it) - side, set.getLineTop(it), set.getLineRight(it) + side, set.getLineBottom(it)) }
                drawPath(boxesOf(lines, 4.dp.toPx()), Color.Black)
                drawText(set, topLeft = Offset(0f, 1.dp.toPx()))   // a little low in its box, as there
            }
        }
    }
}

/** One shape of [lines] on top of each other: a corner is round unless the line next to it covers it. */
private fun boxesOf(lines: List<Rect>, radius: Float) = Path().apply {
    lines.forEachIndexed { i, r ->
        fun corner(x: Float, by: Rect?) = if (by != null && x > by.left - 0.5f && x < by.right + 0.5f) CornerRadius.Zero else CornerRadius(radius)
        val over = lines.getOrNull(i - 1); val under = lines.getOrNull(i + 1)
        // a hair into the next, so that no line shows between them
        addRoundRect(RoundRect(r.copy(bottom = r.bottom + if (under != null) 0.5f else 0f), corner(r.left, over), corner(r.right, over), corner(r.right, under), corner(r.left, under)))
    }
}

/** CC, for a video that has subtitles; full while they show, as YouTube's. */
@Composable
internal fun CaptionButton(captions: Captions, touch: () -> Unit) {
    val there by animateFloatAsState(if (captions.has) 1f else 0f, Motion.change(), label = "cc")
    if (there == 0f) return
    val on by animateFloatAsState(if (captions.switch.on) 1f else 0f, Motion.change(), label = "cc on")
    IconButton(onClick = { touch(); captions.switch.toggle() }, enabled = captions.has, modifier = Modifier.graphicsLayer { alpha = there }) {
        Icon(YtIcons.Captions, if (captions.switch.on) "Vypnúť titulky" else "Zapnúť titulky", tint = Color.White, modifier = Modifier.size(24.dp).graphicsLayer { alpha = 1f - on })
        Icon(YtIcons.CaptionsOn, null, tint = Color.White, modifier = Modifier.size(24.dp).graphicsLayer { alpha = on })
    }
}
