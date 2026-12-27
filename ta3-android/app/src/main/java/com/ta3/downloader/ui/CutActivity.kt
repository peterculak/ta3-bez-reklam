package com.ta3.downloader.ui

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.view.TextureView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.ta3.downloader.*
import com.ta3.downloader.R
import com.ta3.downloader.ui.theme.TA3Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/** Cuts a recording to its programme: the suggested start and end are set already, and can be moved. */
class CutActivity : ComponentActivity() {
    private var id by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Cuts.init(applicationContext)
        id = intent.getStringExtra(ID).orEmpty()
        setContent { TA3Theme { key(id) { CutPage(id) { finish() } } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        id = intent.getStringExtra(ID).orEmpty()
        shown = id
        AppLogger.i("CutActivity", "Now $id")
    }

    override fun onStart() { super.onStart(); shown = id }
    override fun onStop() { super.onStop(); if (shown == id) shown = null }

    companion object {
        private const val ID = "id"
        /** The recording whose page is open: nothing is announced about it. */
        @Volatile internal var shown: String? = null
        private fun intent(context: Context, id: String) = Intent(context, CutActivity::class.java).putExtra(ID, id)
        fun open(context: Context, id: String) = context.startActivity(intent(context, id))
        fun pending(context: Context, id: String): PendingIntent = PendingIntent.getActivity(
            context, id.hashCode() + 1, intent(context, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}

/** 4:31, or 1:04:31. */
internal fun cutTime(seconds: Double): String = seconds.coerceAtLeast(0.0).roundToInt().let { s ->
    if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Shorter than this nothing is cut to. */
private const val LEAST = 5.0

private class Whole(val file: File, val length: Double)

@Composable
private fun CutPage(id: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var whole by remember { mutableStateOf<Whole?>(null) }
    var missing by remember { mutableStateOf(false) }
    val all by Cuts.all.collectAsState()
    val cut = all.find { it.id == id }
    // the whole recording is shown also once it is cut: the cut can be moved again
    LaunchedEffect(id) {
        withContext(Dispatchers.IO) {
            val entry = DownloadManager(context).loadRegistry().find { it.episodeUrl == id }
            val file = (Cuts.of(id)?.original?.let(::File)?.takeIf { it.exists() } ?: entry?.localPath?.let(::File))?.takeIf { it.exists() }
            val length = file?.let { f -> runCatching { MediaMetadataRetriever().run { try { setDataSource(f.path); extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() } finally { release() } } }.getOrNull() }?.div(1000.0)
            if (file == null || entry == null || length == null) missing = true
            else { Cuts.ask(context, entry, length); whole = Whole(file, length) }
        }
    }
    Column(Modifier.fillMaxSize().background(Yt.Page).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(YtIcons.Close, "Zavrieť", tint = Yt.Light, modifier = Modifier.size(24.dp)) }
            Text(cut?.title.orEmpty(), color = Yt.Light, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 16.dp))
        }
        val w = whole
        when {
            missing -> Text("Nahrávka už nie je v telefóne", color = Yt.Grey, fontSize = 15.sp, modifier = Modifier.padding(16.dp))
            w == null || cut == null -> Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black))
            else -> Cutter(cut, w, onClose)
        }
    }
}

@Composable
private fun ColumnScope.Cutter(cut: Cut, whole: Whole, onClose: () -> Unit) {
    val context = LocalContext.current
    val length = whole.length
    var start by remember { mutableDoubleStateOf(cut.start) }
    var end by remember { mutableDoubleStateOf(minOf(cut.end, length)) }
    /** The edge being set. */
    var atStart by remember { mutableStateOf(true) }
    /** Moved by hand: a suggestion that comes later doesn't take it away. */
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(cut.start, cut.end) { if (!touched) { start = cut.start; end = minOf(cut.end, length) } }
    val busy = cut.id in Cuts.busy.collectAsState().value
    val looking by CutAi.looking.collectAsState()
    val aiState by CutAi.state.collectAsState()

    val player = remember {
        ExoPlayer.Builder(context).build().apply { setSeekParameters(SeekParameters.EXACT); setMediaItem(MediaItem.fromUri(Uri.fromFile(whole.file))); prepare() }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }
    var playing by remember { mutableStateOf(false) }
    var at by remember { mutableDoubleStateOf(cut.start) }
    var ratio by remember { mutableFloatStateOf(16f / 9f) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(on: Boolean) { playing = on }
            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) { if (size.height > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height }
        }
        player.addListener(l); onDispose { player.removeListener(l) }
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) player.pause() }
        lifecycle.lifecycle.addObserver(o); onDispose { lifecycle.lifecycle.removeObserver(o) }
    }
    val edge = if (atStart) start else end
    // the picture follows the edge, a few times a second at most
    LaunchedEffect(player) {
        snapshotFlow { if (atStart) start else end }.collect { e -> if (!player.isPlaying) { at = e; player.seekTo((minOf(e, length - 0.1) * 1000).toLong().coerceAtLeast(0)); delay(90) } }
    }
    // played to the end that is set, it stops there: that is what is left
    LaunchedEffect(playing) { while (isActive && playing) { at = player.currentPosition / 1000.0; if (!atStart && at >= end) player.pause(); delay(40) } }

    fun move(to: Double) {
        touched = true
        player.pause()
        if (atStart) start = to.coerceIn(0.0, end - LEAST) else end = to.coerceIn(start + LEAST, length)
    }

    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black).clickable { if (playing) player.pause() else player.play() }, contentAlignment = Alignment.Center) {
        AndroidView({ TextureView(it).also(player::setVideoTextureView) }, Modifier.fillMaxHeight().aspectRatio(ratio, matchHeightConstraintsFirst = true))
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(16.dp))
        Overview(length, start, end, at, atStart, onPick = { player.pause(); atStart = it }, onMove = ::move)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EdgeButton("Začiatok", start, atStart, Modifier.weight(1f)) { player.pause(); atStart = true }
            EdgeButton("Koniec", end, !atStart, Modifier.weight(1f)) { player.pause(); atStart = false }
        }
        Spacer(Modifier.height(12.dp))
        FilmStrip(whole.file, length, if (playing) at else edge, start, end, onMove = { move(edge + it) })
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Step("−1 s") { move(edge - 1) }
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(Yt.Glass).clickable {
                    if (playing) player.pause() else {
                        // an end is judged by what comes just before it
                        player.seekTo(((if (atStart) start else maxOf(start, end - 5)) * 1000).toLong()); player.play()
                    }
                }, contentAlignment = Alignment.Center
            ) { Icon(if (playing) YtIcons.Pause else YtIcons.Play, if (playing) "Pozastaviť" else "Prehrať strih", tint = Yt.Light, modifier = Modifier.size(28.dp)) }
            Step("+1 s") { move(edge + 1) }
        }
        Spacer(Modifier.height(16.dp))
        val mine = looking?.takeIf { it.first == cut.id }?.second
        Text(
            when {
                mine != null -> "AI hľadá strih…"
                cut.doneAt != null && cut.original != null -> "Orezané. Celú nahrávku môžete vrátiť do ${dayMonth(cut.doneAt + Cuts.KEEP_MS)}"
                cut.doneAt != null -> "Orezané."
                touched -> "Strih upravený ručne."
                !cut.looked -> "Hľadá sa strih…"
                cut.blank -> "Stanica túto reláciu cez internet nevysiela, nahral sa len oznam."
                cut.by == CutBy.LEARNED -> "Návrh podľa vášho strihu tejto relácie."
                cut.by == CutBy.AI -> if (cut.sure) "Návrh od AI." else "Návrh od AI, nie je si istá. Skontrolujte ho."
                cut.by == CutBy.GUESS -> "Skontrolujte navrhnutý strih."
                else -> "Strih sa nenašiel. Nastavte ho posúvaním."
            }, color = Yt.Grey, fontSize = 14.sp, lineHeight = 20.sp
        )
        if (mine != null || !cut.looked) {
            Spacer(Modifier.height(8.dp))
            if (mine != null) LinearProgressIndicator({ mine }, Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary, trackColor = Yt.Glass)
            else LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary, trackColor = Yt.Glass)
        } else if (aiState == CutAi.State.Ready && looking == null && !cut.blank && cut.doneAt == null && cut.by == CutBy.GUESS) {
            Text(
                "Nájsť pomocou AI", color = MaterialTheme.colorScheme.primary, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { touched = false; CutAi.now(context, cut.id) { said -> said?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } } }.padding(vertical = 12.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
    }
    fun ended(said: String?, good: String) { Toast.makeText(context, said ?: good, Toast.LENGTH_LONG).show(); if (said == null) onClose() }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val back = cut.doneAt != null && cut.original != null
        // cut long ago: the whole one is gone, and the file can only be cut further by a new look at it
        Pill(if (back) "Vrátiť celú" else "Nechať celú", false, !busy, Modifier.weight(1f)) {
            if (back) Cuts.undo(context, cut.id) { ended(it, "Celá nahrávka je späť") } else { Cuts.keep(context, cut.id); onClose() }
        }
        Pill(if (busy) "Orezáva sa…" else "Orezať na ${cutTime(end - start)}", true, !busy && (cut.doneAt == null || back && (start != cut.start || end != cut.end)), Modifier.weight(1.4f)) {
            player.pause()
            Cuts.cut(context, cut.id, start, end) { ended(it, "Orezané") }
        }
    }
}

private fun dayMonth(at: Long) = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).let { "${it.dayOfMonth}. ${it.monthValue}." }

@Composable
private fun Pill(text: String, main: Boolean, on: Boolean, modifier: Modifier, onClick: () -> Unit) = Box(
    modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(if (main) (if (on) Yt.Light else Yt.Divider) else Yt.Glass).clickable(enabled = on, onClick = onClick),
    contentAlignment = Alignment.Center
) { Text(text, color = if (!on) Yt.Grey else if (main) Color.Black else Yt.Light, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1) }

@Composable
private fun Step(text: String, onClick: () -> Unit) = Box(
    Modifier.size(72.dp, 48.dp).clip(RoundedCornerShape(24.dp)).background(Yt.Glass).clickable(onClick = onClick), contentAlignment = Alignment.Center
) { Text(text, color = Yt.Light, fontSize = 15.sp, fontWeight = FontWeight.Medium) }

@Composable
private fun EdgeButton(name: String, at: Double, on: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.clip(RoundedCornerShape(12.dp)).background(if (on) Yt.Light else Yt.Glass).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)
) {
    Text(name, color = if (on) Color.DarkGray else Yt.Grey, fontSize = 13.sp)
    Text(cutTime(at), color = if (on) Color.Black else Yt.Light, fontSize = 20.sp, fontWeight = FontWeight.Medium)
}

/** The whole recording as a bar with what is kept lit, and a handle at either end of it. */
@Composable
private fun Overview(length: Double, start: Double, end: Double, at: Double, atStart: Boolean, onPick: (Boolean) -> Unit, onMove: (Double) -> Unit) {
    val lit = MaterialTheme.colorScheme.primary
    val s by rememberUpdatedState(start); val e by rememberUpdatedState(end); val move by rememberUpdatedState(onMove); val pick by rememberUpdatedState(onPick)
    Canvas(
        Modifier.fillMaxWidth().height(44.dp).semantics { contentDescription = "Celá nahrávka" }.pointerInput(length) {
            var to = 0.0
            detectHorizontalDragGestures(onDragStart = { p ->
                val t = p.x / size.width * length
                val first = abs(t - s) < abs(t - e)
                pick(first); to = if (first) s else e
            }) { c, dx -> c.consume(); to = (to + dx / size.width * length).coerceIn(0.0, length); move(to) }
        }
    ) {
        fun x(t: Double) = (t / length * size.width).toFloat()
        val bar = 8.dp.toPx(); val top = (size.height - bar) / 2
        drawRoundRect(Yt.Divider, Offset(0f, top), Size(size.width, bar), CornerRadius(bar / 2))
        drawRoundRect(lit, Offset(x(start), top), Size((x(end) - x(start)).coerceAtLeast(2f), bar), CornerRadius(bar / 2))
        for ((t, on) in listOf(start to atStart, end to !atStart)) {
            val w = (if (on) 8 else 5).dp.toPx(); val h = (if (on) 32 else 24).dp.toPx()
            drawRoundRect(if (on) Color.White else Yt.Grey, Offset((x(t) - w / 2).coerceIn(0f, size.width - w), (size.height - h) / 2), Size(w, h), CornerRadius(w / 2))
        }
        if (at > start && at < end) drawCircle(Yt.Red, 5.dp.toPx(), Offset(x(at), size.height / 2))
    }
}

/** Seconds from one picture of the strip to the next. */
private const val STRIP_STEP = 4

/** The film around [at], which is under the line in the middle: what is cut away is dim. Dragged, it moves the edge second by second. */
@Composable
private fun FilmStrip(file: File, length: Double, at: Double, start: Double, end: Double, onMove: (Double) -> Unit) {
    val pictures = remember(file) { mutableStateMapOf<Int, ImageBitmap>() }
    val around = (at / STRIP_STEP).toInt()
    val centre by rememberUpdatedState(around)
    LaunchedEffect(file) {
        withContext(Dispatchers.IO) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(file.path)
                val last = (length / STRIP_STEP).toInt()
                val tried = HashSet<Int>()
                while (isActive) {
                    // the nearest one that isn't there yet
                    val next = (0..6).flatMap { listOf(centre + it, centre - it) }.firstOrNull { it in 0..last && it !in tried }
                    if (next == null) { delay(60); continue }
                    tried += next
                    val b: Bitmap? = r.getScaledFrameAtTime(next * STRIP_STEP * 1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 192, 108)
                    if (b != null) withContext(Dispatchers.Main) {
                        pictures[next] = b.asImageBitmap()
                        if (pictures.size > 90) pictures.keys.filter { abs(it - centre) > 30 }.forEach { pictures.remove(it); tried -= it }
                    }
                }
            } catch (_: IllegalArgumentException) {} finally { r.release() }
        }
    }
    val move by rememberUpdatedState(onMove)
    Canvas(
        Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(8.dp)).background(Yt.Panel).clipToBounds()
            .semantics { contentDescription = "Pás obrázkov" }
            .pointerInput(file) { val each = 64.dp.toPx() * 16 / 9; detectHorizontalDragGestures { c, dx -> c.consume(); move(-dx / each * STRIP_STEP.toDouble()) } }
    ) {
        val w = size.height * 16 / 9
        fun x(t: Double) = size.width / 2 + ((t - at) / STRIP_STEP * w).toFloat()
        for (i in around - 3..around + 4) pictures[i]?.let {
            drawImage(it, dstOffset = IntOffset(x(i * STRIP_STEP.toDouble()).roundToInt(), 0), dstSize = IntSize(w.roundToInt() + 1, size.height.roundToInt()))
        }
        val dim = Color.Black.copy(alpha = 0.65f)
        x(start).let { if (it > 0) drawRect(dim, Offset.Zero, Size(it.coerceAtMost(size.width), size.height)) }
        x(end).let { if (it < size.width) drawRect(dim, Offset(it.coerceAtLeast(0f), 0f), Size(size.width - it.coerceAtLeast(0f), size.height)) }
        drawRoundRect(Color.White, Offset(size.width / 2 - 1.5.dp.toPx(), 0f), Size(3.dp.toPx(), size.height), CornerRadius(2.dp.toPx()))
    }
}
