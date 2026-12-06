package com.ta3.downloader.ui

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.ta3.downloader.DownloadedFile
import java.io.File

/**
 * Open a downloaded .ts file with the user's preferred media player (VLC, MX Player, etc.)
 * The file is served via FileProvider so any app can read it regardless of where it's stored.
 */
fun openFileWithPlayer(context: Context, file: DownloadedFile) {
    val f = File(file.localPath)
    if (!f.exists()) return

    val uri = try {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
    } catch (e: Exception) {
        android.widget.Toast.makeText(context, "Súbor sa nepodarilo otvoriť: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
        return
    }

    val intent = Intent(Intent.ACTION_VIEW).apply {
        // audio/mp4 is the correct MIME type for .m4a files
        setDataAndType(uri, "audio/mp4")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    try {
        context.startActivity(Intent.createChooser(intent, "Otvoriť v prehrávači").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        android.widget.Toast.makeText(context, "Nenašiel sa žiadny prehrávač", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/** Stream a direct video URL in the phone's default video player (chooser if several). */
fun playUrlInExternalPlayer(context: Context, url: String, title: String, referer: String? = "https://prehraj.to/") {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(android.net.Uri.parse(url), "video/*")
        putExtra("title", title)
        // MX Player-style request headers; prehraj.to's CDN is fetched with this Referer by the downloader too
        if (referer != null) putExtra("headers", arrayOf("Referer", referer, "User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36"))
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(Intent.createChooser(intent, "Prehrať vo videoprehrávači").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        android.widget.Toast.makeText(context, "Nenašiel sa žiadny prehrávač", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/**
 * The picture for a downloaded episode: the one stored with it, or (older YouTube downloads) the one YouTube serves
 * for that video, which needs no stored address.
 */
fun downloadedThumbnail(file: DownloadedFile): String? =
    file.thumbnailUrl ?: Regex("""(?:youtube\.com/watch\?v=|youtu\.be/)([\w-]{11})""").find(file.episodeUrl)
        ?.groupValues?.get(1)?.let { com.ta3.downloader.YouTubeScraper.thumbnailFor(it) }

/**
 * Downloaded list order: newest broadcast first. Ties (several episodes on one day) and entries without a
 * broadcast date (e.g. Prehraj.to) go by when they were downloaded.
 */
fun sortByBroadcast(files: List<DownloadedFile>): List<DownloadedFile> {
    fun day(f: DownloadedFile): String =
        f.date.takeIf { Regex("""\d{4}-\d{2}-\d{2}""").matches(it) }
            ?: java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(f.downloadedAt))
    return files.sortedWith(compareByDescending<DownloadedFile> { day(it) }.thenByDescending { it.downloadedAt })
}

fun formatFileSize(bytes: Long): String = when {
    bytes >= 1_073_741_824 -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576     -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1_024         -> "%.1f KB".format(bytes / 1_024.0)
    else                   -> "$bytes B"
}


/** "45 s", "36 min", "1 h 05 min" — compact length for the Downloaded list. */
fun formatDuration(totalSeconds: Int): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    return when {
        h > 0 -> "%d h %02d min".format(h, m)
        m > 0 -> "$m min"
        else -> "$totalSeconds s"
    }
}

/** Reads a downloaded file's length from the file itself; cached per path+size so scrolling stays cheap. */
object MediaDuration {
    private val cache = android.util.LruCache<String, Int>(512)

    suspend fun of(path: String, sizeBytes: Long): Int? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val key = "$path|$sizeBytes"
        cache.get(key)?.let { return@withContext it.takeIf { d -> d > 0 } }
        val seconds = try {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(path)
                ((r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000).toInt()
            } finally {
                r.release()
            }
        } catch (e: Exception) {
            0
        }
        cache.put(key, seconds)
        seconds.takeIf { it > 0 }
    }
}
