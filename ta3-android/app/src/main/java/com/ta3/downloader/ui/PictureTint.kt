package com.ta3.downloader.ui

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * The colour lying under a card whose turn it is, taken from its picture as YouTube's website does: the hue there is
 * most of, made dark and quiet so that the text on it reads as well as on the page.
 */
object PictureTint {
    /** For a picture without a colour, or not loaded yet. */
    val plain = Color(0xFF2A3039)
    private val known = ConcurrentHashMap<String, Color>()

    fun known(address: String?): Color? = address?.let { known[it] }

    suspend fun of(context: Context, address: String): Color = known[address] ?: withContext(Dispatchers.Default) {
        val request = coil.request.ImageRequest.Builder(context).data(address).size(32, 18).scale(coil.size.Scale.FILL)
            .allowHardware(false).memoryCacheKey("tint:$address").build()
        val b = (coil.Coil.imageLoader(context).execute(request).drawable as? BitmapDrawable)?.bitmap ?: return@withContext plain
        val pixels = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        tint(pixels).also { known[address] = it }
    }

    /** [pixels]: ARGB. */
    internal fun tint(pixels: IntArray): Color {
        val weight = FloatArray(HUES)
        for (p in pixels) {
            val (r, g, b) = listOf(p shr 16 and 255, p shr 8 and 255, p and 255)
            val max = maxOf(r, g, b); val chroma = max - minOf(r, g, b)
            if (chroma < 20) continue   // grey, black and white have no hue
            val h = when (max) {
                r -> ((g - b).toFloat() / chroma + 6f) % 6f
                g -> (b - r).toFloat() / chroma + 2f
                else -> (r - g).toFloat() / chroma + 4f
            }
            weight[(h / 6f * HUES).toInt() % HUES] += chroma / 255f
        }
        // neighbours count too: one colour often lies across two parts of the circle
        val best = weight.indices.maxBy { weight[it] + (weight[(it + 1) % HUES] + weight[(it + HUES - 1) % HUES]) / 2 }
        // the share of the picture that has this colour: a grey picture with one red sign stays nearly grey
        val share = (weight[best] + weight[(best + 1) % HUES] + weight[(best + HUES - 1) % HUES]) / pixels.size.coerceAtLeast(1)
        if (share < 0.01f) return plain
        return Color.hsl((best + 0.5f) * 360f / HUES, (0.15f + share * 2f).coerceAtMost(0.45f), 0.21f)
    }

    private const val HUES = 24
}

/**
 * What the row of the video that is playing looks like in YouTube's playlist: its ground nearly black, its title nearly white
 * and its grey lighter, all three of the hue of the video's picture (sampled on the phone: teal picture, `#070C0C`, `#E5FEFF`,
 * `#A3CACC`). A picture without a hue gives YouTube's plain `#080808`, `#F1F1F1` and `#AAAAAA`.
 */
class PlayingTones(val ground: Color, val title: Color, val grey: Color)

fun playingTones(tint: Color?): PlayingTones {
    if (tint == null || tint == PictureTint.plain) return PlayingTones(Color(0xFF080808), Yt.Light, Yt.Grey)
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(tint.toArgb(), hsv)
    val h = hsv[0]
    return PlayingTones(Color.hsl(h, 0.26f, 0.037f), Color.hsl(h, 1f, 0.95f), Color.hsl(h, 0.28f, 0.72f))
}

/** [PictureTint] of the picture at [address]; null until it is known. */
@androidx.compose.runtime.Composable
fun rememberTint(address: String?): Color? {
    val context = androidx.compose.ui.platform.LocalContext.current
    val tint = androidx.compose.runtime.remember(address) { androidx.compose.runtime.mutableStateOf(PictureTint.known(address)) }
    androidx.compose.runtime.LaunchedEffect(address) { if (address != null && tint.value == null) tint.value = PictureTint.of(context, address) }
    return tint.value
}
