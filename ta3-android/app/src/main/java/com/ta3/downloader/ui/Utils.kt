package com.ta3.downloader.ui

import android.content.Context
import com.ta3.downloader.DownloadedFile

/** Plays a downloaded file in the app's own player, queued with the rest of its show (newest first). */
fun openFileWithPlayer(context: Context, file: DownloadedFile, all: List<DownloadedFile>) =
    com.ta3.downloader.player.Playback.play(context, file, all)

/** Streams a direct video/audio URL in the app's own player. */
fun playUrl(context: Context, url: String, title: String, referer: String? = "https://prehraj.to/", artworkUrl: String? = null) =
    com.ta3.downloader.player.Playback.playStream(
        context, id = url, title = title, url = url, artworkUrl = artworkUrl,
        headers = referer?.let { mapOf("Referer" to it) }
    )

/** "TA3 • Kráľ na ťahu": channel and show of a download, for cards and the player. */
fun channelLabel(showName: String): String = when {
    showName == "prehraj" -> "Prehraj.to"
    com.ta3.downloader.TA3_SHOWS.any { it.name == showName } -> "TA3 • ${com.ta3.downloader.TA3_SHOWS.find { it.name == showName }?.displayName}"
    com.ta3.downloader.STVR_SHOWS.any { it.name == showName } -> "STVR • ${com.ta3.downloader.STVR_SHOWS.find { it.name == showName }?.displayName}"
    showName.startsWith("joj24") -> "JOJ24 • ${com.ta3.downloader.YOUTUBE_CHANNELS.find { it.name == showName }?.displayName ?: showName}"
    com.ta3.downloader.YOUTUBE_CHANNELS.any { it.name == showName } -> "YouTube • ${com.ta3.downloader.YOUTUBE_CHANNELS.find { it.name == showName }?.displayName}"
    else -> showName
}

/**
 * The picture for a downloaded episode: the one stored with it, or (older YouTube downloads) the one YouTube serves
 * for that video, which needs no stored address.
 */
fun downloadedThumbnail(file: DownloadedFile): String? =
    file.thumbnailUrl ?: Regex("""(?:youtube\.com/watch\?v=|youtu\.be/)([\w-]{11})""").find(file.episodeUrl)
        ?.groupValues?.get(1)?.let { com.ta3.downloader.YouTubeScraper.thumbnailFor(it) }

/**
 * Downloaded list order: newest broadcast first, by date and then broadcast time where the source gives one.
 * Without a broadcast time (STVR, JOJ archív, .týždeň, YouTube give only a date) the download time stands in;
 * entries without a broadcast date (e.g. Prehraj.to) go by the day they were downloaded.
 */
fun sortByBroadcast(files: List<DownloadedFile>): List<DownloadedFile> {
    fun day(f: DownloadedFile): String =
        f.date.takeIf { Regex("""\d{4}-\d{2}-\d{2}""").matches(it) }
            ?: java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(f.downloadedAt))
    // Within a day: broadcast time ("HH:MM") where known, else the time of day it was downloaded, so entries
    // with and without a broadcast time still interleave sensibly
    fun clock(f: DownloadedFile): String =
        f.time ?: java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(f.downloadedAt))
    return files.sortedWith(
        compareByDescending<DownloadedFile> { day(it) }
            .thenByDescending { clock(it) }
            .thenByDescending { it.downloadedAt }
    )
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
