package com.ta3.downloader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Cover picture inside the audio files, so music apps (YouTube Music, VLC, ...) show something other than a blank
 * tile. The picture is the episode's own thumbnail, whole, over a blurred and darkened copy of itself with the
 * broadcast date in large type underneath: at the ~160 px a music app uses in its lists the date is what tells
 * two episodes of the same show apart. Shows without a thumbnail get a plain dark cover with the show name.
 */
object CoverArt {
    private const val TAG = "CoverArt"
    const val SIZE = 720
    private const val FRAME_TOP = 100
    private const val FRAME_MAX_HEIGHT = 420
    private const val DATE_COLOR = 0xFFFFC233.toInt()
    private const val BACKGROUND_COLOR = 0xFF0B1F4D.toInt()

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** Files whose picture could not be fetched in this process; not retried until the app restarts. */
    private val failed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** "2026-12-09" -> "9. 12. 2026". Anything else is returned unchanged. */
    fun dateLabel(date: String): String {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(date) ?: return date
        val (y, mo, d) = m.destructured
        return "${d.toInt()}. ${mo.toInt()}. $y"
    }

    /**
     * Addresses to try, best first. YouTube serves the same picture at several sizes; the 1280x720 one has no black
     * bars (the small "hqdefault" is a letterboxed 4:3). The original address is always the last resort.
     */
    fun candidateUrls(thumbnailUrl: String): List<String> {
        val yt = Regex("""^(https?://i\.ytimg\.com/vi(?:_webp)?/[^/]+/)[a-z0-9]+\.(jpg|webp)(\?.*)?$""").find(thumbnailUrl)
        val big = yt?.let { "${it.groupValues[1]}maxresdefault.jpg" }
        return listOfNotNull(big, thumbnailUrl).distinct()
    }

    fun isEmbeddable(file: File): Boolean = file.extension.lowercase() in setOf("m4a", "mp3")

    fun hasCover(file: File): Boolean = try {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.absolutePath)
            r.embeddedPicture != null
        } finally {
            r.release()
        }
    } catch (_: Exception) { false }

    /** Outcome of fetching a thumbnail: the picture, "gone for good" (every address answered 4xx), or "unreachable now". */
    private sealed interface Fetched {
        class Picture(val bitmap: Bitmap) : Fetched
        object Gone : Fetched
        object Unreachable : Fetched
    }

    private fun fetch(thumbnailUrl: String): Fetched {
        var gone = true
        for (url in candidateUrls(thumbnailUrl)) {
            try {
                http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).execute().use { r ->
                    if (r.code in 400..499) return@use // this size does not exist (any more); the next candidate may
                    gone = false
                    if (!r.isSuccessful) return@use
                    val bytes = r.body?.bytes() ?: return@use
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bmp != null && bmp.width >= 200) return Fetched.Picture(bmp)
                }
            } catch (e: Exception) {
                gone = false
                AppLogger.d(TAG, "Thumbnail fetch failed ($url): ${e.message}")
            }
        }
        return if (gone) Fetched.Gone else Fetched.Unreachable
    }

    /** The finished square cover. [frame] null = the plain fallback with [showName]. */
    fun render(frame: Bitmap?, dateLabel: String, showName: String): Bitmap {
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val dateY: Float
        if (frame != null) {
            // blurred, darkened copy of the picture as the background: shrink hard, then stretch back over the square
            val side = minOf(frame.width, frame.height)
            val square = Bitmap.createBitmap(frame, (frame.width - side) / 2, (frame.height - side) / 2, side, side)
            val tiny = Bitmap.createScaledBitmap(square, 24, 24, true)
            c.drawBitmap(tiny, null, Rect(0, 0, SIZE, SIZE), smooth)
            c.drawColor(Color.argb(150, 0, 0, 0))
            // the whole picture, full width unless that would be too tall
            var w = SIZE
            var h = (SIZE.toFloat() * frame.height / frame.width).toInt()
            if (h > FRAME_MAX_HEIGHT) { w = (w.toFloat() * FRAME_MAX_HEIGHT / h).toInt(); h = FRAME_MAX_HEIGHT }
            val left = (SIZE - w) / 2
            c.drawBitmap(frame, null, Rect(left, FRAME_TOP, left + w, FRAME_TOP + h), smooth)
            dateY = (FRAME_TOP + h + (SIZE - FRAME_TOP - h) / 2).toFloat() + 40f
        } else {
            c.drawColor(BACKGROUND_COLOR)
            val name = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
            fit(name, showName, SIZE - 80f, 96f)
            c.drawText(showName, SIZE / 2f, 270f, name)
            dateY = 520f
        }
        val date = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = DATE_COLOR; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
            setShadowLayer(8f, 0f, 3f, Color.BLACK)
        }
        fit(date, dateLabel, SIZE - 60f, 120f)
        c.drawText(dateLabel, SIZE / 2f, dateY, date)
        return out
    }

    /** Largest text size up to [maxSize] at which [text] fits in [width]. */
    private fun fit(p: Paint, text: String, width: Float, maxSize: Float) {
        p.textSize = maxSize
        val w = p.measureText(text)
        if (w > width) p.textSize = maxSize * width / w
    }

    /**
     * Puts the cover into [audio] (m4a or mp3) in place, keeping its tags and modification time. Never throws:
     * false means nothing changed (no picture reachable right now, unsupported file, ffmpeg failure).
     */
    suspend fun embed(context: Context, audio: File, thumbnailUrl: String?, date: String, showName: String): Boolean =
        withContext(Dispatchers.IO) {
            val key = audio.absolutePath
            if (!audio.isFile || !isEmbeddable(audio) || key in failed) return@withContext false
            val cover = File(context.cacheDir, "cover_${audio.name.hashCode()}.jpg")
            val tmp = File(audio.parentFile, "${audio.name}.cover.tmp")
            try {
                var frame: Bitmap? = null
                if (thumbnailUrl != null) {
                    when (val r = fetch(thumbnailUrl)) {
                        is Fetched.Picture -> frame = r.bitmap
                        // the address no longer exists: the plain cover with the show name beats a blank tile
                        Fetched.Gone -> AppLogger.i(TAG, "Thumbnail gone for ${audio.name}; using the plain cover")
                        Fetched.Unreachable -> { failed.add(key); return@withContext false } // offline: try again later
                    }
                }
                val bmp = render(frame, dateLabel(date), showName)
                cover.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }

                val ext = audio.extension.lowercase()
                val muxer = if (ext == "mp3") "-f mp3 -id3v2_version 3" else "-f ipod"
                val modified = audio.lastModified()
                if (tmp.exists()) tmp.delete()
                val session = com.arthenica.ffmpegkit.FFmpegKit.execute(
                    "-y -i \"${audio.absolutePath}\" -i \"${cover.absolutePath}\" -map 0:a -map 1:v -c copy -map_metadata 0 " +
                        "-disposition:v:0 attached_pic $muxer \"${tmp.absolutePath}\""
                )
                if (!com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode) || tmp.length() < audio.length()) {
                    AppLogger.w(TAG, "Embedding cover failed for ${audio.name}: ${session.returnCode}")
                    failed.add(key)
                    return@withContext false
                }
                if (!tmp.renameTo(audio)) {
                    audio.delete()
                    if (!tmp.renameTo(audio)) { failed.add(key); return@withContext false }
                }
                audio.setLastModified(modified)
                true
            } catch (e: Exception) {
                AppLogger.w(TAG, "Embedding cover failed for ${audio.name}: ${e.message}")
                failed.add(key)
                false
            } finally {
                cover.delete()
                if (tmp.exists()) tmp.delete()
            }
        }
}
