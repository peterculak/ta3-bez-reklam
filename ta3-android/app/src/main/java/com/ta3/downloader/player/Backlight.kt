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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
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

    // how much is left of it on the way out, from the picture to the end of the reach
    private val DARK_AT = floatArrayOf(0f, 0.25f, 0.375f, 0.5f, 0.625f, 0.75f, 0.875f, 1f)
    private val DARK = floatArrayOf(1f, 1f, 0.88f, 0.66f, 0.42f, 0.22f, 0.08f, 0f)
    // on the sheet it falls evenly to nothing (14 recordings of YouTube, 2026-12-21 and 24: 31 26 22 18 15 11 7 4 2 0 of 255 at 3 23 37 50 64 78 92 106 120 162 dp)
    private val SHEET_AT = floatArrayOf(0f, 1f)
    private val SHEET = floatArrayOf(1f, 0f)
    private const val OVER = 0.34f
    private const val UNDER = 0.26f
    // fitted to YouTube's own recordings (three, all the same; the fit gives back our own numbers from ours, 2026-12-25)
    private const val SHEET_STRENGTH = 0.65f
    /** On the sheet colours come out a little weaker than greys. */
    private const val SHEET_COLOUR = 0.9f

    private fun curve(x: Float, at: FloatArray, v: FloatArray): Float {
        val i = at.indexOfLast { it <= x }.coerceIn(0, at.size - 2)
        return v[i] + (v[i + 1] - v[i]) * ((x - at[i]) / (at[i + 1] - at[i])).coerceIn(0f, 1f)
    }

    /**
     * [COLS] x [ROWS] colours (ARGB, solid) from a [W] x [H] picture; row 0 lies at the picture's edge. [up]: over the picture.
     * [sheet]: the stronger, shorter one on the page's sheet.
     */
    fun of(picture: IntArray, up: Boolean, sheet: Boolean = false): IntArray {
        val out = IntArray(COLS * ROWS)
        for (r in 0 until ROWS) {
            val far = r / (ROWS - 1f)
            val left = if (sheet) curve(far, SHEET_AT, SHEET) * SHEET_STRENGTH else curve(far, DARK_AT, DARK) * (if (up) OVER else UNDER)
            // further out it shows more of the picture's inside, and more out of focus
            val middle = far * 0.45f * H
            val ySpread = 0.16f * H
            val xSpread = ((if (up) 0.11f else 0.16f) + 0.12f * far) * W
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
                if (sheet) {
                    val grey = 0.3f * red + 0.59f * green + 0.11f * blue
                    red = (grey + (red - grey) * SHEET_COLOUR).coerceAtLeast(0f); green = (grey + (green - grey) * SHEET_COLOUR).coerceAtLeast(0f)
                    blue = (grey + (blue - grey) * SHEET_COLOUR).coerceAtLeast(0f)
                }
                // drawn from the top down: over the picture the far end comes first
                val row = if (up) ROWS - 1 - r else r
                out[row * COLS + c] = (255 shl 24) or ((red * k).roundToInt() shl 16) or ((green * k).roundToInt() shl 8) or (blue * k).roundToInt()
            }
        }
        return out
    }
}

/** The three pieces of one picture's light. */
internal class Light(private val px: Array<IntArray>) {
    val over = image(px[0])
    val under = image(px[1])
    val sheet = image(px[2])

    companion object {
        fun of(picture: IntArray) = Light(arrayOf(Glow.of(picture, up = true), Glow.of(picture, up = false), Glow.of(picture, up = false, sheet = true)))

        /** What shows when [a] has been blended [t] of the way into [b]. */
        fun mix(a: Light, b: Light, t: Float) = Light(Array(3) { k ->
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

    private fun DrawScope.stretch(image: ImageBitmap, top: Float, height: Float, alpha: Float) {
        if (alpha <= 0f || height <= 0f) return
        withTransform({ translate(0f, top); scale(size.width / image.width, height / image.height, androidx.compose.ui.geometry.Offset.Zero) }) {
            drawImage(image, alpha = alpha, filterQuality = FilterQuality.High)
        }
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
                val px = IntArray(Glow.W * Glow.H).also { b.getPixels(it, 0, Glow.W, 0, 0, Glow.W, Glow.H) }
                b.recycle()
                running?.cancel()
                running = launch { light.change(withContext(Dispatchers.Default) { Light.of(px) }) }
            }
            delay(FRAME_EVERY_MS)
        }
    }
    return light
}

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
