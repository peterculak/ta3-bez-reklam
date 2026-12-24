package com.ta3.downloader.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.animation.core.CubicBezierEasing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.stream.Frameset

/** The storyboard to take pictures from: one that has a time for each picture, and the smallest that isn't tiny. */
internal fun pickFrameset(frames: List<Frameset>): Frameset? =
    frames.filter { it.durationPerFrame > 0 && it.frameWidth >= 80 }.minByOrNull { it.frameWidth }

/** Where picture [index] of [set] lies: its page, then left, top, right and bottom in it. An index past the end gives the last. */
internal fun frameBounds(set: Frameset, index: Int): IntArray =
    set.getFrameBoundsAt(index.coerceIn(0, set.totalCount - 1).toLong() * set.durationPerFrame)

/** How cinema mode's light goes from one picture to the next (YouTube's, measured 2026-12-25): the picture [index] is the first, [share] how far it is blended into the one after. */
internal class Blend(val index: Int, val share: Float)

private val BLEND_CURVE = CubicBezierEasing(0.25f, 0.1f, 0.6f, 1f)

/** The blend of the pictures [interval] ms apart at [position]; it takes the whole interval. */
internal fun blendAt(position: Long, interval: Int): Blend {
    val at = position.coerceAtLeast(0)
    return Blend((at / interval).toInt(), blendShare((at % interval) / interval.toFloat()))
}

/** How much of the next picture shows [x] (0..1) of the way through a blend. */
internal fun blendShare(x: Float): Float = BLEND_CURVE.transform(x.coerceIn(0f, 1f))

/**
 * The storyboards of the last few YouTube videos looked up, by video id: small pictures of the video, one for every few
 * seconds of it, which cinema mode's light is made from. They come with the look-up; nothing is asked for here but the pages.
 */
internal object Previews {
    private val sets = LruCache<String, Frameset>(8)
    // a page is many pictures; two decoded are kept, the rest let go
    private val pages = object : LruCache<String, Bitmap>(2) {
        override fun entryRemoved(evicted: Boolean, key: String, old: Bitmap, new: Bitmap?) { if (old !== new) old.recycle() }
    }
    // pages are taken from, and let go of, one at a time
    private val lock = Mutex()

    fun note(id: String, frames: List<Frameset>) { pickFrameset(frames)?.let { sets.put(id, it) } }

    /** Milliseconds from one picture to the next, if the video has any. */
    fun intervalOf(id: String): Int? = sets.get(id)?.durationPerFrame

    /** Picture [index] of the video as [Glow.W] x [Glow.H] pixels; null where there are none or they don't come. */
    suspend fun at(context: Context, id: String, index: Int): IntArray? {
        val set = sets.get(id) ?: return null
        val bounds = frameBounds(set, index)
        val address = set.urls.getOrNull(bounds[0]) ?: return null
        return lock.withLock {
            val page = pages.get(address) ?: load(context, address)?.also { pages.put(address, it) } ?: return@withLock null
            withContext(Dispatchers.Default) {
                val left = bounds[1].coerceIn(0, page.width - 1); val top = bounds[2].coerceIn(0, page.height - 1)
                val one = Bitmap.createBitmap(page, left, top, (bounds[3] - bounds[1]).coerceIn(1, page.width - left), (bounds[4] - bounds[2]).coerceIn(1, page.height - top))
                val small = Bitmap.createScaledBitmap(one, Glow.W, Glow.H, true)
                IntArray(Glow.W * Glow.H).also {
                    small.getPixels(it, 0, Glow.W, 0, 0, Glow.W, Glow.H)
                    if (small !== one) small.recycle()
                    if (one !== page) one.recycle()
                }
            }
        }
    }

    // with the memory cache off the bitmap is ours alone, and can be let go of when it leaves [pages]
    private suspend fun load(context: Context, address: String): Bitmap? = try {
        val request = coil.request.ImageRequest.Builder(context).data(address).size(coil.size.Size.ORIGINAL).allowHardware(false)
            .memoryCachePolicy(coil.request.CachePolicy.DISABLED).build()
        (coil.Coil.imageLoader(context).execute(request).drawable as? BitmapDrawable)?.bitmap
    } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
}
