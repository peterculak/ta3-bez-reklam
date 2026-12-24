package com.ta3.downloader.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * The light the picture throws around itself, as YouTube's (measured, docs/spec-youtube-ui.md): not one colour but the
 * picture's own, out of focus. What is at its upper edge shines over it and behind the clock, what is at its lower edge under it.
 */
internal object Glow {
    /** The picture is looked at this small. */
    const val W = 32
    const val H = 18
    const val COLS = 16
    const val ROWS = 24
    /** How far it shines over and under the picture on the dark screen, and on the page's sheet. */
    val REACH = 278.dp
    val SHEET_REACH = 128.dp

    /**
     * The four lights one picture gives. What each shines with, fitted to YouTube's own recordings: [strength] of the picture's colour at the
     * edge, [colour] kept against grey, how far it sees into the picture ([ySpread] of its height, [xSpread] and [xFar] of its width, more
     * out of focus further out), and how much is left of it on the way out from the picture to the end of the reach ([at] → [left]).
     */
    enum class Piece(
        val up: Boolean, val strength: Float, val colour: Float, val ySpread: Float, val xSpread: Float, val xFar: Float,
        val at: FloatArray, val left: FloatArray
    ) {
        /** In cinema mode over the picture, and under it: the same for both (fitted to the storyboard pictures themselves, which are lighter than the video on the screen, 2026-12-25). */
        CINEMA_OVER(true, 0.47f, 1f, 0.30f, 0.25f, 0f, CINEMA_AT, CINEMA_LEFT),
        CINEMA_UNDER(false, 0.47f, 1f, 0.30f, 0.25f, 0f, CINEMA_AT, CINEMA_LEFT),
        /** On the page, behind the clock. */
        CLOCK(true, 0.34f, 1f, 0.16f, 0.11f, 0.12f, DARK_AT, DARK),
        // on the sheet it falls evenly to nothing (14 recordings of YouTube, 2026-12-21 and 24: 31 26 22 18 15 11 7 4 2 0 of 255 at 3 23 37 50 64 78 92 106 120 162 dp)
        // and is stronger, with colours a little weaker than greys (three recordings, all the same; the fit gives back our own numbers from ours, 2026-12-25)
        SHEET(false, 0.65f, 0.9f, 0.16f, 0.16f, 0.12f, SHEET_AT, SHEET_LEFT)
    }

    private fun curve(x: Float, at: FloatArray, v: FloatArray): Float {
        val i = at.indexOfLast { it <= x }.coerceIn(0, at.size - 2)
        return v[i] + (v[i + 1] - v[i]) * ((x - at[i]) / (at[i + 1] - at[i])).coerceIn(0f, 1f)
    }

    /** [COLS] x [ROWS] colours (ARGB, solid) from a [W] x [H] picture; row 0 lies at the picture's edge. */
    fun of(picture: IntArray, piece: Piece): IntArray {
        val up = piece.up
        val out = IntArray(COLS * ROWS)
        for (r in 0 until ROWS) {
            val far = r / (ROWS - 1f)
            val left = curve(far, piece.at, piece.left) * piece.strength
            // further out it shows more of the picture's inside, and more out of focus
            val middle = far * 0.45f * H
            val ySpread = piece.ySpread * H
            val xSpread = (piece.xSpread + piece.xFar * far) * W
            val wy = FloatArray(H) { y -> val d = ((if (up) y + 0.5f else H - y - 0.5f) - middle) / ySpread; exp(-d * d / 2) }
            for (c in 0 until COLS) {
                val x0 = (c + 0.5f) / COLS * W
                var red = 0f; var green = 0f; var blue = 0f; var sum = 0f
                for (x in 0 until W) {
                    val d = (x + 0.5f - x0) / xSpread
                    val wx = exp(-d * d / 2)
                    for (y in 0 until H) {
                        val w = wx * wy[y]
                        val p = picture[y * W + x]
                        red += w * (p shr 16 and 255); green += w * (p shr 8 and 255); blue += w * (p and 255); sum += w
                    }
                }
                val k = left / sum
                if (piece.colour != 1f) {
                    val grey = 0.3f * red + 0.59f * green + 0.11f * blue
                    red = (grey + (red - grey) * piece.colour).coerceAtLeast(0f); green = (grey + (green - grey) * piece.colour).coerceAtLeast(0f)
                    blue = (grey + (blue - grey) * piece.colour).coerceAtLeast(0f)
                }
                // drawn from the top down: over the picture the far end comes first
                val row = if (up) ROWS - 1 - r else r
                out[row * COLS + c] = (255 shl 24) or ((red * k).roundToInt() shl 16) or ((green * k).roundToInt() shl 8) or (blue * k).roundToInt()
            }
        }
        return out
    }

    // how much is left of the page's light on the way out, from the picture to the end of the reach
    private val DARK_AT = floatArrayOf(0f, 0.25f, 0.375f, 0.5f, 0.625f, 0.75f, 0.875f, 1f)
    private val DARK = floatArrayOf(1f, 1f, 0.88f, 0.66f, 0.42f, 0.22f, 0.08f, 0f)
    private val SHEET_AT = floatArrayOf(0f, 1f)
    private val SHEET_LEFT = floatArrayOf(1f, 0f)
    // cinema mode's: measured at 8 36 64 92 120 147 175 203 231 259 278 dp of the 278
    private val CINEMA_AT = floatArrayOf(0f, 8f / 278, 36f / 278, 64f / 278, 92f / 278, 120f / 278, 147f / 278, 175f / 278, 203f / 278, 231f / 278, 259f / 278, 1f)
    private val CINEMA_LEFT = floatArrayOf(1f, 1f, 0.97f, 0.91f, 0.815f, 0.675f, 0.51f, 0.34f, 0.20f, 0.09f, 0.035f, 0f)
}

/**
 * The pieces of one picture's light. A page's has all four; a cinema light ([page] false: only what cinema mode draws, the
 * rest isn't made) has just [cinemaOver] and [cinemaUnder].
 */
internal class Light(private val px: Array<IntArray>) {
    val cinemaOver = image(px[0])
    val cinemaUnder = image(px[1])
    val clock by lazy { image(px[2]) }
    val sheet by lazy { image(px[3]) }

    companion object {
        fun of(picture: IntArray, page: Boolean = true) = Light(
            Array(if (page) 4 else 2) { Glow.of(picture, Glow.Piece.entries[it]) }
        )

        /** What shows when [a] has been blended [t] of the way into [b]. */
        fun mix(a: Light, b: Light, t: Float) = Light(Array(a.px.size) { k ->
            IntArray(a.px[k].size) { i ->
                val p = a.px[k][i]; val q = b.px[k][i]
                var o = 255 shl 24
                for (sh in intArrayOf(16, 8, 0)) { val x = p shr sh and 255; val y = q shr sh and 255; o = o or ((x + (y - x) * t).roundToInt() shl sh) }
                o
            }
        })

        private fun image(px: IntArray) = Bitmap.createBitmap(px, Glow.COLS, Glow.ROWS, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}

/** What shines now, and what it is changing from. */
@Stable
internal class Backlight {
    private var now by mutableStateOf<Light?>(null)
    private var before by mutableStateOf<Light?>(null)
    private val way = Animatable(1f)

    suspend fun change(to: Light?) {
        // a change that comes while one is running starts from where the glow is now
        val a = now; val b = before; val t = way.value
        before = if (a != null && b != null && t < 1f) Light.mix(b, a, t) else a
        way.snapTo(0f)
        now = to
        way.animateTo(1f, tween(CHANGE_MS, easing = LinearEasing))
        before = null
    }

    /** Draws [piece] over the whole width, from [top], [height] high. */
    fun draw(scope: DrawScope, top: Float, height: Float, alpha: Float = 1f, piece: (Light) -> ImageBitmap) = with(scope) {
        val t = way.value
        before?.let { stretch(piece(it), top, height, if (now == null) alpha * (1f - t) else alpha) }
        now?.let { stretch(piece(it), top, height, alpha * t) }
    }

}

private fun DrawScope.stretch(image: ImageBitmap, top: Float, height: Float, alpha: Float) {
    if (alpha <= 0f || height <= 0f) return
    withTransform({ translate(0f, top); scale(size.width / image.width, height / image.height, androidx.compose.ui.geometry.Offset.Zero) }) {
        drawImage(image, alpha = alpha, filterQuality = FilterQuality.High)
    }
}

/**
 * The light of what plays: of the video itself where its frames can be had ([frame], asked every now and then, as YouTube's
 * changes), before that and otherwise of its [picture].
 */
@Composable
internal fun rememberBacklight(picture: String?, live: Boolean, frame: () -> Bitmap?): Backlight {
    val light = remember { Backlight() }
    val context = LocalContext.current
    val grab by rememberUpdatedState(frame)
    LaunchedEffect(picture) {
        if (picture == null) return@LaunchedEffect
        val px = small(context, picture) ?: return@LaunchedEffect
        light.change(withContext(Dispatchers.Default) { Light.of(px) })
    }
    LaunchedEffect(live, picture) {
        if (!live) return@LaunchedEffect
        delay(FIRST_FRAME_MS)
        // a change is blended while the next frame is waited for: the rhythm is the frame's, not frame + blend
        var running: kotlinx.coroutines.Job? = null
        while (true) {
            val b = grab()
            if (b != null) {
                val px = pixelsOf(b)
                running?.cancel()
                running = launch { light.change(withContext(Dispatchers.Default) { Light.of(px) }) }
            }
            delay(FRAME_EVERY_MS)
        }
    }
    return light
}

/** The pixels of a frame got from the video, which is let go of. */
private fun pixelsOf(b: Bitmap): IntArray = IntArray(Glow.W * Glow.H).also { b.getPixels(it, 0, Glow.W, 0, 0, Glow.W, Glow.H); b.recycle() }

private suspend fun small(context: Context, address: String): IntArray? = try {
    val request = coil.request.ImageRequest.Builder(context).data(address).size(Glow.W, Glow.H).scale(coil.size.Scale.FILL)
        .precision(coil.size.Precision.EXACT).allowHardware(false).memoryCacheKey("glow:$address").build()
    (coil.Coil.imageLoader(context).execute(request).drawable as? BitmapDrawable)?.bitmap?.let { b ->
        withContext(Dispatchers.Default) {
            // a 4:3 still of YouTube's has black bars over and under the picture: left in, the light began almost black
            val high = b.width * Glow.H / Glow.W
            val wide = if (b.height > high) Bitmap.createBitmap(b, 0, (b.height - high) / 2, b.width, high) else b
            val s = if (wide.width == Glow.W && wide.height == Glow.H) wide else Bitmap.createScaledBitmap(wide, Glow.W, Glow.H, true)
            IntArray(Glow.W * Glow.H).also { s.getPixels(it, 0, Glow.W, 0, 0, Glow.W, Glow.H) }
        }
    }
} catch (e: CancellationException) { throw e } catch (_: Exception) { null }

// measured the same way in both, YouTube's change takes 283 ms where ours at 250 took 211
private const val CHANGE_MS = 330
private const val FIRST_FRAME_MS = 600L
private const val FRAME_EVERY_MS = 600L

/**
 * Cinema mode's light, YouTube's way (measured 2026-12-25): not the playing picture but the video's storyboard, blended from one
 * of its pictures to the next so that at the time of picture k the glow is picture k's. Runs only while cinema mode is on
 * ([rememberCinemaLight]); [draw] shows the page's light until its first one is ready.
 */
@Stable
internal class CinemaLight {
    // what shows is [from] giving way to [a] blended [t] of the way into [b], [s] of the way
    private var from by mutableStateOf<Light?>(null)
    private var a by mutableStateOf<Light?>(null)
    private var b by mutableStateOf<Light?>(null)
    private var t by mutableFloatStateOf(0f)
    private var s by mutableFloatStateOf(1f)
    private var lastNs = 0L

    /** Lets go of it all. */
    fun clear() { from = null; a = null; b = null; t = 0f; s = 1f }

    /** [fallback] shows while there is nothing of its own yet. */
    fun draw(scope: DrawScope, top: Float, height: Float, alpha: Float, fallback: Backlight, piece: (Light) -> ImageBitmap) {
        val x = a ?: run { fallback.draw(scope, top, height, alpha, piece); return }
        val y = b ?: x
        val f = from
        // each layer on the ones before it, with what is left of it among them: the same as mixing them
        var sum = 0f
        sum = layer(scope, f, if (f != null) 1f - s else 0f, sum, top, height, alpha, piece)
        sum = layer(scope, x, s * (1f - t), sum, top, height, alpha, piece)
        layer(scope, y, s * t, sum, top, height, alpha, piece)
    }

    private fun layer(scope: DrawScope, l: Light?, w: Float, before: Float, top: Float, height: Float, alpha: Float, piece: (Light) -> ImageBitmap): Float {
        if (l == null || w <= 0f) return before
        with(scope) { stretch(piece(l), top, height, alpha * (w / (before + w))) }
        return before + w
    }

    /** What shows now as one light, to go on from. */
    private fun shown(): Light? {
        val x = a ?: return null
        val y = b ?: x
        val ab = Light.mix(x, y, t)
        val f = from ?: return ab
        return Light.mix(f, ab, s)
    }

    private fun show(first: Light, second: Light, share: Float) { a = first; b = second; t = share }

    /** Goes on from what shows to what comes next in [GLIDE_MS], without a jump. */
    private fun glide() { from = shown(); s = 0f }

    /** Waits for the next frame (or a moment, when nothing moves); gives the time of it that was played, and goes on with a glide. */
    private suspend fun pace(playing: () -> Boolean): Long {
        if (playing() || s < 1f) withFrameNanos { } else delay(IDLE_MS)
        val now = System.nanoTime()
        val ms = (now - lastNs) / 1_000_000
        lastNs = now
        if (s < 1f) { s = (s + ms / GLIDE_MS.toFloat()).coerceAtMost(1f); if (s >= 1f) from = null }
        return if (playing()) ms else 0L
    }

    /**
     * From the video's storyboard: picture k and k + 1 mixed by the position's share of the interval; the next picture is
     * made ahead of time. After a [seeked] it goes on from what shows to the new place's.
     */
    suspend fun storyboards(context: Context, id: String, interval: Int, position: () -> Long, playing: () -> Boolean, seeked: () -> Boolean) = supervisorScope {
        val lights = HashMap<Int, Deferred<Light?>>()
        fun light(i: Int) = lights.getOrPut(i) {
            async { Previews.at(context, id, i)?.let { px -> withContext(Dispatchers.Default) { Light.of(px, page = false) } } }
        }
        // something shown from before is gone on from
        var glides = a != null
        lastNs = System.nanoTime()
        while (true) {
            val here = blendAt(position(), interval)
            if (seeked()) glides = a != null
            lights.entries.removeAll { (i, d) -> (i != here.index && i != here.index + 1).also { gone -> if (gone) d.cancel() } }
            val first = light(here.index); val second = light(here.index + 1)
            if (first.isCompleted && second.isCompleted) {
                val x = first.await()
                if (x != null) {
                    if (glides) { glide(); glides = false }
                    show(x, second.await() ?: x, here.share)
                }
            }
            pace(playing)
        }
    }

    /**
     * Without storyboards: the playing frame on entering, then one every [FRAME_BLEND_MS] played, each blended in on the same
     * curve over as long.
     */
    suspend fun frames(grab: suspend () -> Light?, playing: () -> Boolean) {
        val glides = a != null
        lastNs = System.nanoTime()
        var last = grab()
        while (last == null) { delay(RETRY_MS); last = grab() }
        var prev: Light = last
        if (glides) glide()
        show(prev, prev, 0f)
        var played = 0L
        while (true) {
            played += pace(playing)
            if (played < FRAME_BLEND_MS) continue
            val next = grab()
            if (next == null) { played = FRAME_BLEND_MS - RETRY_MS; continue }
            played = 0L
            while (played < FRAME_BLEND_MS) {
                show(prev, next, blendShare(played / FRAME_BLEND_MS.toFloat()))
                played += pace(playing)
            }
            prev = next
            show(next, next, 0f)
            // the next one follows at once: waiting here too left a new scene unnoticed for up to ten seconds
            played = FRAME_BLEND_MS
        }
    }
}

/**
 * Cinema mode's light: made and moved only while [active] (cinema mode is on); [video] is the YouTube id of what plays, [grab] the
 * playing frame for what has no storyboard. When it ends, [CinemaLight.clear] lets go of what it keeps.
 */
@Composable
internal fun rememberCinemaLight(active: Boolean, video: String?, c: Player, playing: Boolean, grab: () -> Bitmap?): CinemaLight {
    val light = remember { CinemaLight() }
    val context = LocalContext.current
    val isPlaying by rememberUpdatedState(playing)
    val frame by rememberUpdatedState(grab)
    LaunchedEffect(active, video) {
        if (!active) return@LaunchedEffect
        var seeked = false
        val listener = object : Player.Listener {
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) seeked = true
            }
        }
        c.addListener(listener)
        try {
            val interval = video?.let(Previews::intervalOf)
            if (interval != null) light.storyboards(context, video, interval, { c.currentPosition }, { isPlaying }, { seeked.also { seeked = false } })
            else light.frames({
                frame()?.let { b -> val px = pixelsOf(b); withContext(Dispatchers.Default) { Light.of(px, page = false) } }
            }, { isPlaying })
        } finally { c.removeListener(listener) }
    }
    return light
}

private const val GLIDE_MS = 330
private const val IDLE_MS = 100L
private const val RETRY_MS = 500L
private const val FRAME_BLEND_MS = 5000L
