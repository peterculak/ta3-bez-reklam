package com.ta3.downloader.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.SeekParameters
import com.ta3.downloader.AppLogger
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.Episode
import com.ta3.downloader.PlayResolver
import com.ta3.downloader.ui.LocalScreenShown
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/*
 * A picture from inside an episode's video, for a card whose own picture only repeats its show's: the one on top of the
 * page or on other cards. Saved, so from the next visit on the card has it from the start.
 */

private const val TAG = "EpisodeFrame"
/** Where in the episode it is looked for, one after the other until a good one is found: past the opening titles. */
private val PLACES = listOf(0.2f, 0.45f, 0.7f)
private const val PATIENCE_MS = 12_000L
private const val KEPT = 300

/** What a card shows while no video plays in it. [before]: what it showed until now, which this one blends in over. */
internal class CardPicture(val address: String?, val before: String?, val fromVideo: Boolean)

/** [again]: other cards of the page have the same picture. [cards] knows the one on top. */
@Composable
internal fun rememberCardPicture(cards: PageCards, episode: Episode, file: DownloadedFile?, again: Boolean): CardPicture {
    val context = LocalContext.current
    val saved = remember(episode.url) { EpisodeFrame.saved(context, episode.url) }
    var frame by remember(episode.url) { mutableStateOf(saved) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val may = frame == null && !isPodcast(episode) && OnlineVideo.mayShow(file) && LocalScreenShown.current &&
        lifecycle.isAtLeast(Lifecycle.State.STARTED) && !PlayerStage.pageShown && !PlayerPage.covers
    val top = cards.topPicture
    LaunchedEffect(episode.url, may, top) {
        if (!may) return@LaunchedEffect
        rest(cards)
        cards.settled()
        val own = episode.thumbnailUrl
        if (own == null || again || own == top || top != null && Pictures.alike(context, own, top)) frame = EpisodeFrame.make(context, episode, file)
    }
    return remember(episode.thumbnailUrl, frame) {
        CardPicture(frame ?: episode.thumbnailUrl, episode.thumbnailUrl.takeIf { frame != null && saved == null }, frame != null)
    }
}

internal object EpisodeFrame {
    /** One at a time: they are for later, the videos playing meanwhile come first. */
    private val one = Mutex()

    private fun folder(context: Context) = File(context.cacheDir, "frames")
    private fun fileFor(context: Context, url: String) = File(folder(context),
        java.security.MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) } + ".jpg")

    fun saved(context: Context, url: String): String? = fileFor(context, url).takeIf { it.exists() }?.let { Uri.fromFile(it).toString() }

    /** Null when there is none to be had now. */
    suspend fun make(context: Context, episode: Episode, file: DownloadedFile?): String? = one.withLock {
        saved(context, episode.url)?.let { return@withLock it }
        try {
            val address = file?.takeIf { it.isVideo() }?.let { Uri.fromFile(File(it.localPath)).toString() }
                ?: withContext(Dispatchers.IO) { PlayResolver.resolveShared(episode) }
            val own = episode.thumbnailUrl?.let { Pictures.printOf(context, it) }
            val b = grab(context, address, episode.durationSeconds * 1000L, own) ?: return@withLock null
            withContext(Dispatchers.IO) {
                val to = fileFor(context, episode.url)
                folder(context).mkdirs()
                val part = File(to.path + ".part")
                part.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                part.renameTo(to)
                folder(context).listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEPT)?.forEach { it.delete() }
            }
            saved(context, episode.url)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "No frame of ${episode.url}: ${e.message}")
            null
        }
    }

    /** The first good picture among [PLACES]: neither (nearly) empty nor the same as the episode's [own] one. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private suspend fun grab(context: Context, address: String, knownMs: Long, own: IntArray?): Bitmap? {
        val reader = ImageReader.newInstance(1280, 720, ImageFormat.YUV_420_888, 2)
        val p = silentPlayer(context, address, if (knownMs > 0) (knownMs * PLACES[0]).toLong() else 0)
        try {
            var failed = false
            p.addListener(object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) { failed = true }
            })
            p.setSeekParameters(SeekParameters.CLOSEST_SYNC)
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setMaxVideoSize(1280, 720).setForceHighestSupportedBitrate(true).build()
            withTimeoutOrNull(PATIENCE_MS) { while (p.playbackState != Player.STATE_READY && !failed) delay(30) } ?: return null
            if (failed || !p.currentTracks.containsType(C.TRACK_TYPE_VIDEO)) return null
            val length = p.duration.takeIf { it != C.TIME_UNSET } ?: knownMs
            var best: Bitmap? = null
            var bestScore = -1
            for ((i, place) in PLACES.withIndex()) {
                if (i > 0 || knownMs <= 0) p.seekTo((length * place).toLong())
                val came = CompletableDeferred<Bitmap?>()
                reader.setOnImageAvailableListener({ r ->
                    val image = r.acquireLatestImage()
                    if (image != null) {
                        val b = runCatching { image.use(::toBitmap) }.onFailure { AppLogger.e(TAG, "Picture not read: ${it.message}") }.getOrNull()
                        came.complete(b)
                    }
                }, worker)
                if (i == 0) p.setVideoSurface(reader.surface)
                val b = withTimeoutOrNull(PATIENCE_MS) { came.await() } ?: return best
                val print = withContext(Dispatchers.Default) { Pictures.printOf(b) }
                val full = Pictures.contrast(print)
                val other = own?.let { Pictures.distance(it, print) } ?: Int.MAX_VALUE
                if (full >= 12 && other > Pictures.THRESHOLD) return b
                val score = minOf(full, other)
                if (score > bestScore) { best = b; bestScore = score }
            }
            return best.takeIf { bestScore >= 6 }
        } finally {
            p.release()
            reader.setOnImageAvailableListener(null, null)
            reader.close()
        }
    }

    private val worker by lazy { Handler(android.os.HandlerThread("frames").apply { start() }.looper) }

    /** In the colours the player shows it in: high definition has another mix of them than the rest. */
    private fun toBitmap(image: Image): Bitmap {
        val crop = image.cropRect
        val (w, h) = crop.width() to crop.height()
        val (yp, up, vp) = image.planes
        val (yb, ub, vb) = Triple(yp.buffer, up.buffer, vp.buffer)
        val hd = h >= 720
        val rv = if (hd) 1.793f else 1.596f
        val gu = if (hd) 0.213f else 0.392f
        val gv = if (hd) 0.533f else 0.813f
        val bu = if (hd) 2.112f else 2.017f
        val out = IntArray(w * h)
        for (row in 0 until h) {
            val y0 = row + crop.top
            for (col in 0 until w) {
                val x0 = col + crop.left
                val y = 1.164f * ((yb.get(y0 * yp.rowStride + x0 * yp.pixelStride).toInt() and 255) - 16)
                val u = (ub.get(y0 / 2 * up.rowStride + x0 / 2 * up.pixelStride).toInt() and 255) - 128
                val v = (vb.get(y0 / 2 * vp.rowStride + x0 / 2 * vp.pixelStride).toInt() and 255) - 128
                val r = (y + rv * v).toInt().coerceIn(0, 255)
                val g = (y - gu * u - gv * v).toInt().coerceIn(0, 255)
                val b = (y + bu * u).toInt().coerceIn(0, 255)
                out[row * w + col] = -0x1000000 or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
