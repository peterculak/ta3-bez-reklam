package com.ta3.downloader.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import com.ta3.downloader.DownloadManager
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.isCached
import com.ta3.downloader.ui.channelLabel
import com.ta3.downloader.ui.downloadedThumbnail
import com.ta3.downloader.ui.formatWhen
import com.ta3.downloader.ui.newestByDownload
import kotlinx.coroutines.runBlocking

/** What the home screen widgets list and show. */
object WidgetData {
    /** The 20 most recently downloaded files, newest first; files saved by watching are left out. */
    suspend fun items(context: Context): List<DownloadedFile> =
        newestByDownload(DownloadManager(context).loadRegistry().filter { !it.isCached() }, limit = 20)

    /** Second line of a video: channel and when it was broadcast. */
    fun line2(file: DownloadedFile): String {
        val whenText = formatWhen(file.date, file.time.orEmpty())
        return channelLabel(file) + if (whenText.isBlank()) "" else " · $whenText"
    }

    /** The picture of [file], at most [w]×[h]; null when there is none. Blocking: call it only off the main thread. */
    fun picture(context: Context, file: DownloadedFile, w: Int, h: Int): Bitmap? {
        val key = "${file.localPath}|${file.thumbnailUrl}|$w|$h"
        synchronized(pictures) { pictures.get(key) }?.let { return it }
        return load(context, file, w, h)?.also { synchronized(pictures) { pictures.put(key, it) } }
    }

    /**
     * Pictures already made: the widgets are redrawn whenever play/pause changes, which must not load them again.
     * RGB_565 halves them, so that 20 large cards stay under the launcher's limit on a widget's pictures.
     */
    private val pictures = object : android.util.LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private fun load(context: Context, file: DownloadedFile, w: Int, h: Int): Bitmap? {
        val fromAddress = downloadedThumbnail(file)?.let { url ->
            runCatching {
                val loader = coil.Coil.imageLoader(context)
                val request = coil.request.ImageRequest.Builder(context).data(url).allowHardware(false).size(w, h).build()
                val drawable = runBlocking { loader.execute(request) }.drawable
                (drawable as? BitmapDrawable)?.bitmap ?: drawable?.let { it.toBitmapSafe() }
            }.getOrNull()
        }
        val bitmap = fromAddress ?: runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.localPath)
                retriever.getFrameAtTime(10_000_000)
            } finally {
                retriever.release()
            }
        }.getOrNull()
        return bitmap?.let { scaleDown(it, w, h) }?.let { if (it.config == Bitmap.Config.RGB_565) it else it.copy(Bitmap.Config.RGB_565, false) ?: it }
    }

    private fun android.graphics.drawable.Drawable.toBitmapSafe(): Bitmap? {
        val w = intrinsicWidth.takeIf { it > 0 } ?: return null
        val h = intrinsicHeight.takeIf { it > 0 } ?: return null
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        draw(android.graphics.Canvas(bitmap).also { setBounds(0, 0, w, h) })
        return bitmap
    }

    private fun scaleDown(bitmap: Bitmap, w: Int, h: Int): Bitmap {
        val scale = minOf(w.toFloat() / bitmap.width, h.toFloat() / bitmap.height)
        if (scale >= 1f) return bitmap
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
    }
}
