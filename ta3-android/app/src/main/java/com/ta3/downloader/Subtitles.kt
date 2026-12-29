package com.ta3.downloader

import android.content.Context
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The words of a video, for reading along: YouTube's (written by people, else made by YouTube from the speech) and STVR's own for
 * its archive. The other channels publish none. What was read once is kept on the phone, a download's with it ([keep]).
 */
object Subtitles {
    private const val TAG = "Subtitles"

    data class Cue(val start: Long, val end: Long, val text: String)

    /** A video's; [auto]: made from the speech, which YouTube sets differently. */
    data class Track(val auto: Boolean, val cues: List<Cue>)

    /** One language YouTube offers; [auto]: made from the speech, so its language is the one spoken. */
    data class Offer(val lang: String, val auto: Boolean, val address: String)

    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()

    private val STVR = Regex("""stvr\.sk/televizia/archiv/\d+/(\d+)""")

    /** What the subtitles of the video at [url] are kept under; null for a source that never has any. */
    internal fun keyOf(url: String): String? = STVR.find(url)?.let { "stvr-${it.groupValues[1]}" }
        ?: url.takeIf { YouTubeScraper.isVideoUrl(it) }?.let(::youTubeVideoId)?.let { "yt-$it" }

    private fun folder(context: Context) = File(context.filesDir, "subtitles").apply { mkdirs() }
    private fun fileOf(context: Context, key: String) = File(folder(context), "$key.txt")

    /** The subtitles of the video at [url], from the phone or its source; null when it has none. Throws when that can't be told now. */
    suspend fun of(context: Context, url: String): Track? = withContext(Dispatchers.IO) {
        val key = keyOf(url) ?: return@withContext null
        val file = fileOf(context, key)
        // YouTube's kept before only Slovak and English were read may be in any language: those are read anew
        read(file, chosen = key.startsWith("yt-"))?.let { return@withContext it }
        val track = (if (key.startsWith("yt-")) fromYouTube(url) else fromStvr(key.removePrefix("stvr-")))
            ?.takeIf { it.cues.isNotEmpty() } ?: return@withContext null
        AppLogger.i(TAG, "$key: ${track.cues.size} cues")
        val new = File(file.path + "." + System.nanoTime())
        new.writeText(write(track))
        if (!new.renameTo(file)) new.delete()
        track
    }

    /** Has them on the phone for a download, for watching it without internet. Never throws, never holds the download up for long. */
    suspend fun keep(context: Context, url: String) {
        if (keyOf(url) == null) return
        try { withTimeoutOrNull(20_000) { of(context, url) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { AppLogger.w(TAG, "None kept for $url: ${e.message}") }
    }

    /** Lets go of those read a while ago for videos that aren't downloaded ([urls] are). */
    fun clean(context: Context, urls: List<String>, nowMs: Long = System.currentTimeMillis()) {
        val keys = urls.mapNotNull(::keyOf).toSet()
        folder(context).listFiles()?.filter { it.nameWithoutExtension !in keys && nowMs - it.lastModified() > KEPT_MS }?.forEach { it.delete() }
    }
    private const val KEPT_MS = 14 * 24 * 3_600_000L

    // ─── Sources ────────────────────────────────────────────────────────────────

    private suspend fun fromYouTube(url: String): Track? {
        val best = pick(YouTubeScraper.subtitlesOf(url)) ?: return null
        val text = try { get(best.address) } catch (e: IOException) {
            // the addresses given with the video stop working after some hours
            get((pick(YouTubeScraper.subtitlesOf(url, fresh = true)) ?: return null).address)
        }
        return Track(best.auto, parseYouTube(text, best.auto))
    }

    private fun fromStvr(id: String): Track? =
        stvrAddress(get("https://www.stvr.sk/json/archive5f.json?id=$id"))?.let { Track(auto = false, parseVtt(get(it))) }

    private fun get(url: String): String = client.newCall(
        Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36").build()
    ).execute().use { r ->
        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
        r.body?.string().orEmpty()
    }

    /** The one to read: Slovak, else English, by people rather than from the speech; in another language none. */
    internal fun pick(offers: List<Offer>): Offer? = LANGUAGES.firstNotNullOfOrNull { l ->
        offers.filter { it.lang.substringBefore('-') == l }.minByOrNull { it.auto }
    }
    private val LANGUAGES = listOf("sk", "en")

    /** STVR's archive5f answer names the subtitles next to the streams. */
    internal fun stvrAddress(json: String): String? = runCatching {
        val tracks = JsonParser.parseString(json).asJsonObject.getAsJsonObject("clip").getAsJsonObject("subtitles").getAsJsonArray("tracks").map { it.asJsonObject }
        LANGUAGES.firstNotNullOf { l -> tracks.find { it.get("lang")?.asString == l } }.get("src").asString
    }.getOrNull()

    // ─── Reading ────────────────────────────────────────────────────────────────

    private val SOUND = Regex("""\[[^\]]*]""")
    private val SPACES = Regex("""[ \t\u00a0]+""")

    /**
     * YouTube's json3. Those by people are cues as they are. Those from speech ([auto]) come as lines that roll up one after the
     * other, each a few words long: two lines that follow on each other make one still cue, so that there is time to read it.
     */
    internal fun parseYouTube(json: String, auto: Boolean): List<Cue> {
        val events = JsonParser.parseString(json).asJsonObject.getAsJsonArray("events") ?: return emptyList()
        val lines = events.mapNotNull { e ->
            val o: JsonObject = e.asJsonObject
            if (o.has("aAppend")) return@mapNotNull null   // the line break between rolling lines
            val raw = o.getAsJsonArray("segs")?.joinToString("") { it.asJsonObject.get("utf8")?.asString.orEmpty() } ?: return@mapNotNull null
            val words = raw.lines().map { tidy(if (auto) withoutSounds(it) else it) }.filter { it.isNotEmpty() }.joinToString("\n")
            val start = o.get("tStartMs")?.asLong ?: return@mapNotNull null
            if (words.isEmpty()) null else Cue(start, start + (o.get("dDurationMs")?.asLong ?: 3_000L), words)
        }.sortedBy { it.start }
        return oneAtATime(if (auto) paired(lines) else lines)
    }

    /** "[hudba]" in the middle of a sentence is in the way; on its own it says why nothing is said. */
    private fun withoutSounds(line: String): String = line.replace(SOUND, " ").takeIf { it.isNotBlank() } ?: line

    private fun tidy(line: String) = line.replace(">>", "–").replace(SPACES, " ").trim()

    /** Longer than this between two lines, they aren't shown together: the second would give away what is said later. */
    private const val TOGETHER_MS = 4_500L

    private fun paired(lines: List<Cue>): List<Cue> = buildList {
        var i = 0
        while (i < lines.size) {
            val a = lines[i]
            val b = lines.getOrNull(i + 1)?.takeIf { it.start - a.start <= TOGETHER_MS && it.start <= a.end + 200 && !a.text.startsWith("[") && !it.text.startsWith("[") }
            add(if (b == null) a else Cue(a.start, maxOf(a.end, b.end), a.text + "\n" + b.text))
            i += if (b == null) 1 else 2
        }
    }

    /** Each goes when the next comes; two at the very same moment are one. */
    private fun oneAtATime(cues: List<Cue>): List<Cue> {
        val out = ArrayList<Cue>()
        for (c in cues) {
            val last = out.lastOrNull()
            when {
                last == null || last.end <= c.start -> out.add(c)
                last.start == c.start -> out[out.lastIndex] = Cue(last.start, maxOf(last.end, c.end), last.text + "\n" + c.text)
                else -> { out[out.lastIndex] = last.copy(end = c.start); out.add(c) }
            }
        }
        return out
    }

    private val TIMES = Regex("""((?:\d+:)?\d{2}:\d{2}[.,]\d{3})\s+-->\s+((?:\d+:)?\d{2}:\d{2}[.,]\d{3})""")
    private val TAGS = Regex("""<[^>]*>""")

    internal fun parseVtt(text: String): List<Cue> = oneAtATime(
        text.replace("\r\n", "\n").replace('\r', '\n').split(Regex("""\n[ \t]*\n""")).mapNotNull { block ->
            val rows = block.trim('\n').lines()
            val at = rows.indexOfFirst { TIMES.containsMatchIn(it) }
            if (at < 0) return@mapNotNull null
            val (from, to) = TIMES.find(rows[at])!!.destructured
            val words = rows.drop(at + 1).map { tidy(plain(it)) }.filter { it.isNotEmpty() }.joinToString("\n")
            if (words.isEmpty()) null else Cue(ms(from), ms(to), words)
        }.sortedBy { it.start }
    )

    private fun plain(line: String) = line.replace(TAGS, "").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&lrm;", "").replace("&rlm;", "").replace("&amp;", "&")

    private fun ms(time: String): Long =
        time.split(':').fold(0.0) { sum, part -> sum * 60 + part.replace(',', '.').toDouble() }.let { Math.round(it * 1000) }

    /** Which of [cues] is on at [at], or null between them. */
    fun at(cues: List<Cue>, at: Long): Cue? {
        var low = 0; var high = cues.lastIndex
        while (low <= high) {
            val mid = (low + high) ushr 1
            val c = cues[mid]
            if (at < c.start) high = mid - 1 else if (at >= c.end) low = mid + 1 else return c
        }
        return null
    }

    // ─── Kept on the phone: "speech" or "people" and the languages it was chosen from, then a line for each, "start end text", its line breaks as tabs ─────────────────────

    private val CHOSEN = LANGUAGES.joinToString("") { " $it" }

    internal fun write(track: Track): String = (if (track.auto) "speech" else "people") + "$CHOSEN\n" + track.cues.joinToString("\n") { "${it.start} ${it.end} ${it.text.replace('\n', '\t')}" }

    internal fun parseKept(text: String): Track? = when (text.substringBefore('\n').removeSuffix(CHOSEN)) { "speech" -> true; "people" -> false; else -> null }?.let { Track(it, keptCues(text)) }

    private fun keptCues(text: String): List<Cue> = text.lines().drop(1).mapNotNull { l ->
        val p = l.split(' ', limit = 3)
        if (p.size < 3) null else Cue(p[0].toLongOrNull() ?: return@mapNotNull null, p[1].toLongOrNull() ?: return@mapNotNull null, p[2].replace('\t', '\n'))
    }

    internal fun isChosen(text: String) = text.substringBefore('\n').endsWith(CHOSEN)

    private fun read(file: File, chosen: Boolean): Track? = runCatching { file.takeIf { it.exists() }?.readText()?.takeIf { !chosen || isChosen(it) }?.let(::parseKept)?.takeIf { it.cues.isNotEmpty() } }.getOrNull()
}
