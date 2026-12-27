package com.ta3.downloader

import android.content.Context
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime

/**
 * The TV programme of markiza.sk (https://www.markiza.sk/program, about four weeks): which channel each free episode
 * was on, and when. The page is big (1 MB on the way), so what it says is kept on the phone and it is read again only
 * after [FRESH_MS]. An episode that came since is put where its show was.
 */
class MarkizaProgramme(
    private val aired: Map<String, List<Airing>>,
    /** What each channel shows when, for the days the page lists (yesterday to tomorrow); only a programme just read from the site has it ([TvGuide] keeps it). */
    val slots: List<Slot> = emptyList()
) {
    /** [start] as the site writes it: "2026-12-12T19:00:00+01:00", Slovak time. */
    data class Airing(val channel: String, val start: String)

    /** One programme of a channel: [start] and [end] in epoch milliseconds, [image] as the site gives it (small), or null. */
    data class Slot(val channel: String, val title: String, val start: Long, val end: Long, val image: String?, val about: String? = null)

    /**
     * [episodes] (with the bare titles of their shows) with their channels and times. One that was on two channels is
     * there for both, the first one first; one the programme doesn't know keeps the channel its tile named, and
     * one that named none is Markíza's.
     */
    fun sort(episodes: List<Episode>, now: Instant = Instant.now()): List<Episode> {
        // the list already names a channel (Markíza when the tile names none); this replaces it, so strip any known prefix first
        fun bare(name: String) = MARKIZA_CHANNELS.firstOrNull { name.startsWith("${it.key}:") }
            ?.let { name.removePrefix("${it.key}:") } ?: name
        // a repeat still to come doesn't make it that channel's yet; one whose start can't be read still counts
        fun airings(e: Episode): List<Airing> = aired[idOf(e.url)].orEmpty().let { all ->
            all.filter { runCatching { OffsetDateTime.parse(it.start).toInstant() }.getOrNull()?.let { t -> !t.isAfter(now) } ?: true }
                .ifEmpty { all }.sortedBy { it.start }
        }
        val ofShow = HashMap<String, MutableSet<String>>()
        for (e in episodes) airings(e).firstOrNull()?.let { ofShow.getOrPut(bare(e.showName)) { linkedSetOf() }.add(it.channel) }
        return episodes.flatMap { e ->
            val airings = airings(e)
            // no airing of its own: where its show is, then the channel its tile named (a channel page's headline),
            // then Markíza, which also has what was never on TV
            val named = MARKIZA_CHANNELS.firstOrNull { e.showName.startsWith("${it.key}:") }?.key
            val channels = airings.map { it.channel }.distinct()
                .ifEmpty { listOf(ofShow[bare(e.showName)]?.firstOrNull() ?: named ?: MARKIZA_CHANNELS.first().key) }
            val time = airings.firstOrNull { it.start.startsWith(e.date) }?.start?.takeIf { it.length >= 16 }?.substring(11, 16) ?: e.time
            channels.mapNotNull { key -> MARKIZA_CHANNELS.find { it.key == key } }.map { e.copy(showName = it.showName(bare(e.showName)), time = time) }
        }
    }

    internal fun toText() = aired.entries.joinToString("\n") { (id, l) -> l.joinToString(" ", "$id ") { "${it.channel}|${it.start}" } }

    companion object {
        private const val FRESH_MS = 6 * 60 * 60_000L
        private val EPISODE = Regex("""/video-epizoda/(\d+)""")
        private fun idOf(url: String) = EPISODE.find(url)?.groupValues?.get(1)

        /**
         * Reads the page without building all of its 5 MB of JSON: what is said of a channel, then of each of its
         * programmes the start, then where it can be played. Scanned by hand — a regex over 5 MB took a minute on
         * the phone; looking for the three openings in turn is the same reading in well under a second.
         */
        internal fun parse(html: String): MarkizaProgramme {
            val aired = LinkedHashMap<String, MutableList<Airing>>()
            var channel = ""
            var start = ""
            val channelOpen = "{\"id\":\""
            val startOpen = "\"start_at\":\""
            val playOpen = "\"type\":\"playAVOD\",\"url\":\""
            // each opening's next place, renewed only when it is the one read: every character is scanned once
            var atChannel = html.indexOf(channelOpen)
            var atStart = html.indexOf(startOpen)
            var atPlay = html.indexOf(playOpen)
            while (true) {
                val next = listOf(atChannel, atStart, atPlay).filter { it >= 0 }.minOrNull() ?: break
                when (next) {
                    atChannel -> {
                        val idEnd = html.indexOf('"', atChannel + channelOpen.length)
                        if (idEnd < 0) break
                        // a channel object names its address next; a segment's id does not
                        if (html.startsWith("\",\"url\"", idEnd)) channel = html.substring(atChannel + channelOpen.length, idEnd)
                        atChannel = html.indexOf(channelOpen, idEnd + 1)
                    }
                    atStart -> {
                        val valueEnd = html.indexOf('"', atStart + startOpen.length)
                        if (valueEnd < 0) break
                        start = html.substring(atStart + startOpen.length, valueEnd)
                        atStart = html.indexOf(startOpen, valueEnd + 1)
                    }
                    else -> {
                        val urlStart = atPlay + playOpen.length
                        val urlEnd = html.indexOf('"', urlStart)
                        val epizoda = html.indexOf("video-epizoda", urlStart)
                        var pos = urlStart
                        if (epizoda >= 0 && (urlEnd < 0 || epizoda < urlEnd)) {
                            var d = epizoda + "video-epizoda".length
                            if (html.getOrNull(d) == '\\') d++
                            if (html.getOrNull(d) == '/') {
                                val id = html.substring(d + 1).takeWhile { it.isDigit() }
                                if (id.isNotEmpty() && MARKIZA_CHANNELS.any { it.key == channel } && start.length >= 16)
                                    aired.getOrPut(id) { mutableListOf() }.add(Airing(channel, start))
                                pos = d + 1 + id.length
                            }
                        }
                        atPlay = html.indexOf(playOpen, pos)
                    }
                }
            }
            return MarkizaProgramme(aired, parseSlots(html))
        }

        /**
         * The programme of every channel of [MARKIZA_CHANNELS] by the clock: the page's `program` list is days, each with
         * channels, each with segments of items (`title`, `image`, `start_at`, `end_at`). Streamed, so the page's size
         * costs nothing but time; the other channels of the page (Nova Sport and the like) are skipped.
         */
        internal fun parseSlots(html: String): List<Slot> {
            val open = "\"program\":[{\"id\":\""
            val at = html.indexOf(open)
            if (at < 0) return emptyList()
            val out = LinkedHashMap<Pair<String, Long>, Slot>()
            try {
                val r = com.google.gson.stream.JsonReader(java.io.StringReader(html.substring(at + "\"program\":".length)))
                r.beginArray()
                while (r.hasNext()) {
                    r.beginObject()
                    while (r.hasNext()) {
                        if (r.nextName() != "channels") { r.skipValue(); continue }
                        r.beginArray()
                        while (r.hasNext()) {
                            r.beginObject()
                            var channel = ""
                            while (r.hasNext()) {
                                when (r.nextName()) {
                                    "id" -> channel = r.nextString()
                                    "segments" -> if (MARKIZA_CHANNELS.none { it.key == channel }) r.skipValue() else {
                                        r.beginArray()
                                        while (r.hasNext()) {
                                            r.beginObject()
                                            while (r.hasNext()) {
                                                if (r.nextName() != "items") { r.skipValue(); continue }
                                                r.beginArray()
                                                while (r.hasNext()) slotOf(r, channel)?.let { out[it.channel to it.start] = it }
                                                r.endArray()
                                            }
                                            r.endObject()
                                        }
                                        r.endArray()
                                    }
                                    else -> r.skipValue()
                                }
                            }
                            r.endObject()
                        }
                        r.endArray()
                    }
                    r.endObject()
                }
            } catch (e: java.io.IOException) {
                // a page cut short still gives what came before the cut
            } catch (e: IllegalStateException) {
            }
            return out.values.sortedWith(compareBy({ it.channel }, { it.start }))
        }

        private fun slotOf(r: com.google.gson.stream.JsonReader, channel: String): Slot? {
            var title = ""; var image: String? = null; var about: String? = null; var start: Long? = null; var end: Long? = null
            fun time(s: String) = runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
            r.beginObject()
            while (r.hasNext()) when (r.nextName()) {
                "title" -> title = r.nextString()
                "image" -> if (r.peek() == com.google.gson.stream.JsonToken.NULL) r.nextNull() else image = r.nextString()
                "description" -> if (r.peek() == com.google.gson.stream.JsonToken.NULL) r.nextNull() else about = r.nextString()
                "start_at" -> start = time(r.nextString())
                "end_at" -> end = time(r.nextString())
                else -> r.skipValue()
            }
            r.endObject()
            val s = start ?: return null
            val e = end ?: return null
            return if (title.isBlank() || e <= s) null else Slot(channel, title.trim(), s, e, image?.takeIf { it.isNotBlank() }, about)
        }

        internal fun fromText(text: String) = MarkizaProgramme(text.lines().filter { it.isNotBlank() }.associate { line ->
            val parts = line.split(' ')
            parts[0] to parts.drop(1).map { Airing(it.substringBefore('|'), it.substringAfter('|')) }
        })

        @Volatile private var file: File? = null
        fun init(context: Context) { file = File(context.filesDir, "markiza_programme.txt") }

        /** A programme just read in this process, so reading episodes twice in one load reads the site once. */
        @Volatile private var memory: Pair<Long, MarkizaProgramme>? = null
        /** When reading last failed; a fresh failure is not retried straight away (the caller falls back meanwhile). */
        @Volatile private var failedAt = 0L
        private const val FAILED_MS = 10 * 60_000L

        /**
         * The kept programme, or a new one from [read] when it is old (or when [force]: a full sync re-reads it, because
         * episodes broadcast since the kept copy was read are in it with their times only once the site links their pages).
         * An old one is better than none when the site fails.
         */
        internal suspend fun get(read: suspend () -> String, force: Boolean = false): MarkizaProgramme {
            val now = System.currentTimeMillis()
            if (!force) memory?.takeIf { now - it.first in 0 until FRESH_MS }?.let { return it.second }
            val f = file
            val kept = f?.takeIf { it.exists() }?.let { runCatching { fromText(it.readText()) }.getOrNull() }?.takeIf { it.aired.isNotEmpty() }
            if (!force && kept != null && now - f.lastModified() in 0 until FRESH_MS) {
                memory = now to kept
                return kept
            }
            if (failedAt != 0L && now - failedAt in 0 until FAILED_MS) {
                if (kept != null) return kept
                throw Exception("Programme read failed a moment ago")
            }
            return try {
                val html = read()
                val readAt = System.currentTimeMillis()
                parse(html).also {
                    if (it.aired.isEmpty()) throw Exception("No episodes in the programme")
                    f?.writeText(it.toText())
                    memory = System.currentTimeMillis() to it
                    failedAt = 0L
                    AppLogger.i("MarkizaProgramme", "${it.aired.size} episodes (${html.length} chars in ${System.currentTimeMillis() - readAt} ms)")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failedAt = System.currentTimeMillis()
                AppLogger.w("MarkizaProgramme", "Not read: ${e.message}")
                kept ?: throw e
            }
        }
    }
}
