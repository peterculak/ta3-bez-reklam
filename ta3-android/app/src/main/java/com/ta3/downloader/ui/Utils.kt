package com.ta3.downloader.ui

import android.content.Context
import com.ta3.downloader.DownloadedFile

/** Streams a direct video/audio URL in the app's own player. */
fun playUrl(context: Context, url: String, title: String, referer: String? = "https://prehraj.to/", artworkUrl: String? = null, id: String = url) =
    com.ta3.downloader.player.Playback.playStream(
        context, id = id, title = title, url = url, artworkUrl = artworkUrl,
        headers = referer?.let { mapOf("Referer" to it) }
    )

/** "TA3 • Kráľ na ťahu": channel and show of a download, for cards and the player. */
fun channelLabel(showName: String): String = when {
    showName == "prehraj" -> "Prehraj.to"
    com.ta3.downloader.channelOf(showName) != null -> com.ta3.downloader.channelOf(showName)!!.let { "${it.label} • ${it.show(showName)!!.displayName}" }
    showName.startsWith("joj24") -> "JOJ24 • ${com.ta3.downloader.JOJ24_SHOWS.find { it.name == showName }?.displayName ?: showName}"
    else -> com.ta3.downloader.CustomChannelManager.known().find { it.name == showName }?.let { "YouTube • ${it.displayName}" } ?: showName
}

/** [channelLabel] of a download; a video of a YouTube channel the app doesn't list still belongs to YouTube. */
fun channelLabel(file: DownloadedFile): String = channelLabel(file.showName).let {
    if (" • " in it || YOUTUBE_ID.find(file.episodeUrl) == null) it else "YouTube • $it"
}

/**
 * The picture for a downloaded episode: the one stored with it, or (older YouTube downloads) the one YouTube serves
 * for that video, which needs no stored address.
 */
fun downloadedThumbnail(file: DownloadedFile): String? =
    file.thumbnailUrl ?: YOUTUBE_ID.find(file.episodeUrl)
        ?.groupValues?.get(1)?.let { com.ta3.downloader.YouTubeScraper.thumbnailFor(it) }

/**
 * Downloaded list order: newest broadcast first, by date and then broadcast time where the source gives one.
 * Without a broadcast time (JOJ archív gives only a date) the download time stands in;
 * entries without a broadcast date (e.g. Prehraj.to) go by the day they were downloaded.
 */
/**
 * Home's "Najnovšie stiahnuté" row: the most recently *downloaded* files first, whatever their broadcast
 * date — a manually downloaded older episode (an archive show) would otherwise sink below fifteen newer
 * broadcasts and look like it never arrived. The Downloads list itself keeps [sortByBroadcast] order.
 */
fun newestByDownload(files: List<DownloadedFile>, limit: Int = 15): List<DownloadedFile> =
    files.sortedByDescending { it.downloadedAt }.take(limit)

fun sortByBroadcast(files: List<DownloadedFile>): List<DownloadedFile> {
    // Each file's sort key is worked out once (not on every comparison: that made Home take ~150 ms to appear).
    // Within a day: broadcast time ("HH:MM") where known, else the time of day it was downloaded, so entries
    // with and without a broadcast time still interleave sensibly.
    val zone = java.time.ZoneId.systemDefault()
    fun key(f: DownloadedFile): String {
        val at by lazy { java.time.Instant.ofEpochMilli(f.downloadedAt).atZone(zone) }
        val day = f.date.takeIf { ISO_DAY.matches(it) } ?: DAY_FORMAT.format(at)
        val clock = f.time ?: CLOCK_FORMAT.format(at)
        return "$day $clock"
    }
    return files.map { it to key(it) }
        .sortedWith(compareByDescending<Pair<DownloadedFile, String>> { it.second }.thenByDescending { it.first.downloadedAt })
        .map { it.first }
}

private val TITLE_SEPARATOR = Regex("""^\s*[:|–—-]\s+""")
private val TITLE_COLON = Regex("""^:\s*""")
private val YOUTUBE_ID = Regex("""(?:youtube\.com/watch\?v=|youtu\.be/)([\w-]{11})""")
private val ISO_DAY = Regex("""\d{4}-\d{2}-\d{2}""")
private val DAY_FORMAT = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd", java.util.Locale.US)
private val CLOCK_FORMAT = java.time.format.DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.US)
fun formatFileSize(bytes: Long): String = when {
    bytes >= 1_073_741_824 -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 10_485_760    -> "%.0f MB".format(bytes / 1_048_576.0)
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

private val SK_MONTHS = listOf("jan", "feb", "mar", "apr", "máj", "jún", "júl", "aug", "sep", "okt", "nov", "dec")
private val SK_DAYS = listOf("Po", "Ut", "St", "Št", "Pi", "So", "Ne")

/**
 * When an episode was broadcast, the way people say it: "Dnes 19:21", "Včera", "St 9. dec 19:30", "7. dec 2025".
 * [date] is "yyyy-MM-dd" (anything else is shown as it is), [time] "HH:MM" or blank.
 */
fun formatWhen(date: String, time: String, today: java.time.LocalDate = java.time.LocalDate.now()): String {
    val d = runCatching { java.time.LocalDate.parse(date) }.getOrNull()
        ?: return listOf(date, time).filter { it.isNotBlank() }.joinToString(" ")
    val day = when {
        d == today -> "Dnes"
        d == today.minusDays(1) -> "Včera"
        d.year == today.year -> "${SK_DAYS[d.dayOfWeek.value - 1]} ${d.dayOfMonth}. ${SK_MONTHS[d.monthValue - 1]}"
        else -> "${d.dayOfMonth}. ${SK_MONTHS[d.monthValue - 1]} ${d.year}"
    }
    return if (time.isBlank()) day else "$day $time"
}

/** An episode of [date] ("yyyy-MM-dd") is new for a day more: today's and yesterday's. A blank or unreadable date is not. */
fun isNewDay(date: String, today: java.time.LocalDate = java.time.LocalDate.now()): Boolean {
    val d = runCatching { java.time.LocalDate.parse(date) }.getOrNull() ?: return false
    return d == today || d == today.minusDays(1)
}

/**
 * An episode's title without its show's name in front ("Štúdio 24: Izrael môže…" on the Štúdio 24 page reads
 * "Izrael môže…"). Only a name followed by a separator is dropped, so "Hlavné správy z 10. decembra" stays whole.
 */
fun episodeTitle(title: String, showTitle: String, today: java.time.LocalDate = java.time.LocalDate.now()): String {
    // a bare date as the title (STVR "Komentáre dňa"): say it in words
    // (checked by shape first: parsing every title and catching the failure is slow on long lists)
    title.trim().takeIf { ISO_DAY.matches(it) }?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }?.let { d ->
        val day = listOf("Pondelok", "Utorok", "Streda", "Štvrtok", "Piatok", "Sobota", "Nedeľa")[d.dayOfWeek.value - 1]
        val month = listOf("januára", "februára", "marca", "apríla", "mája", "júna", "júla", "augusta", "septembra", "októbra", "novembra", "decembra")[d.monthValue - 1]
        return "$day ${d.dayOfMonth}. $month" + if (d.year != today.year) " ${d.year}" else ""
    }
    if (showTitle.isBlank() || !title.startsWith(showTitle, ignoreCase = true)) return title
    val rest = title.substring(showTitle.length)
    val m = TITLE_SEPARATOR.find(rest) ?: TITLE_COLON.find(rest) ?: return title
    val stripped = rest.substring(m.range.last + 1).trim()
    return if (stripped.length < 3) title else episodeTitle(stripped.replaceFirstChar { it.uppercase() }, "", today)
}

/** A downloaded episode's title as the show page would show it (show name dropped, bare dates spelled out). */
fun downloadTitle(file: DownloadedFile): String = episodeTitle(file.title, channelLabel(file.showName).substringAfter(" • ", ""))

/** When a download was broadcast ("Dnes 20:31"), its download day standing in for a missing stored date. */
fun DownloadedFile.whenText(): String = formatWhen(
    date.ifBlank { java.time.Instant.ofEpochMilli(downloadedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString() },
    time ?: ""
)

/** Reads a downloaded file's length from the file itself; cached per path+size so scrolling stays cheap. */
object MediaDuration {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private var saved: android.content.SharedPreferences? = null

    /** Lengths are kept between starts: a row has its final text from the first frame. */
    fun init(context: Context) { saved = context.getSharedPreferences("media_lengths", Context.MODE_PRIVATE) }

    private fun known(key: String): Int? = cache[key] ?: saved?.getInt(key, -1)?.takeIf { it >= 0 }?.also { cache[key] = it }

    /** The length when it was read before, without waiting (so rows get their final size at once). */
    fun cached(path: String, sizeBytes: Long): Int? = known("$path|$sizeBytes")?.takeIf { it > 0 }

    /** Reads what isn't known yet of [files], and forgets files that are gone. */
    suspend fun readAll(files: List<DownloadedFile>) {
        val keys = files.map { "${it.localPath}|${it.fileSizeBytes}" }.toSet()
        saved?.let { p -> p.all.keys.filter { it !in keys }.takeIf { it.isNotEmpty() && keys.isNotEmpty() }?.let { old -> p.edit().apply { old.forEach(::remove) }.apply() } }
        for (f in files) of(f.localPath, f.fileSizeBytes)
    }

    suspend fun of(path: String, sizeBytes: Long): Int? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val key = "$path|$sizeBytes"
        // a zero from an earlier failed probe is not an answer: probe again rather than staying length-less forever
        known(key)?.takeIf { it > 0 }?.let { return@withContext it }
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
        if (seconds > 0) {
            cache[key] = seconds
            saved?.edit()?.putInt(key, seconds)?.apply()
        }
        seconds.takeIf { it > 0 }
    }
}

private val AGO = Regex("""(\d+)\s+(second|minute|hour|day|week|month|year)s?\s+ago""")

/** "Streamed 3 months ago" (how YouTube says when a video came out) as "pred 3 mesiacmi"; null when it isn't that. */
fun agoInSlovak(text: String?): String? {
    val (number, unit) = AGO.find(text?.lowercase() ?: return null)?.destructured ?: return null
    val n = number.toIntOrNull() ?: return null
    val (one, many) = when (unit) {
        "second" -> return "pred chvíľou"
        "minute" -> "minútou" to "minútami"
        "hour" -> "hodinou" to "hodinami"
        "day" -> if (n == 1) return "včera" else "dňom" to "dňami"
        "week" -> "týždňom" to "týždňami"
        "month" -> "mesiacom" to "mesiacmi"
        else -> "rokom" to "rokmi"
    }
    return if (n == 1) "pred $one" else "pred $n $many"
}

/** Offers the address of [episode]'s video to other apps. */
suspend fun shareVideo(context: android.content.Context, episode: com.ta3.downloader.Episode) {
    android.widget.Toast.makeText(context, "Získavam URL videa…", android.widget.Toast.LENGTH_SHORT).show()
    try {
        val url = com.ta3.downloader.PlayResolver.resolve(episode)
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, episode.title)
            putExtra(android.content.Intent.EXTRA_TEXT, url)
        }
        context.startActivity(android.content.Intent.createChooser(intent, "Zdieľať URL videa"))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        com.ta3.downloader.AppLogger.e("Share", "Share failed for ${episode.title}: ${e.message}")
        android.widget.Toast.makeText(context, "Nepodarilo sa zdieľať: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
    }
}
