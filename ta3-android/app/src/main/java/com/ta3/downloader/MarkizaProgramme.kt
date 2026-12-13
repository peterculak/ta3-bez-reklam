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
class MarkizaProgramme(private val aired: Map<String, List<Airing>>) {
    /** [start] as the site writes it: "2026-12-12T19:00:00+01:00", Slovak time. */
    data class Airing(val channel: String, val start: String)

    /**
     * [episodes] (with the bare titles of their shows) with their channels and times. One that was on two channels is
     * there for both, the first one first; one that was on none, only on the site, is Markíza's.
     */
    fun sort(episodes: List<Episode>, now: Instant = Instant.now()): List<Episode> {
        // a repeat still to come doesn't make it that channel's yet
        fun airings(e: Episode): List<Airing> = aired[idOf(e.url)].orEmpty().let { all ->
            all.filter { !OffsetDateTime.parse(it.start).toInstant().isAfter(now) }.ifEmpty { all }.sortedBy { it.start }
        }
        val ofShow = HashMap<String, MutableSet<String>>()
        for (e in episodes) airings(e).firstOrNull()?.let { ofShow.getOrPut(e.showName) { linkedSetOf() }.add(it.channel) }
        return episodes.flatMap { e ->
            val airings = airings(e)
            val channels = airings.map { it.channel }.distinct().ifEmpty { ofShow[e.showName]?.take(1) ?: listOf(MARKIZA_CHANNELS.first().key) }
            val time = airings.firstOrNull { it.start.startsWith(e.date) }?.start?.substring(11, 16) ?: e.time
            channels.mapNotNull { key -> MARKIZA_CHANNELS.find { it.key == key } }.map { e.copy(showName = it.showName(e.showName), time = time) }
        }
    }

    internal fun toText() = aired.entries.joinToString("\n") { (id, l) -> l.joinToString(" ", "$id ") { "${it.channel}|${it.start}" } }

    companion object {
        private const val FRESH_MS = 6 * 60 * 60_000L
        private val EPISODE = Regex("""/video-epizoda/(\d+)""")
        private fun idOf(url: String) = EPISODE.find(url)?.groupValues?.get(1)

        /** What is said of a channel, then of each of its programmes: the start, then where it can be played. */
        private val PARTS = Regex("""\{"id":"([a-z0-9-]+)","url"|"start_at":"([^"]+)"|"type":"playAVOD","url":"[^"]*?video-epizoda\\?/(\d+)""")

        /** Reads the page without building all of its 5 MB of JSON. */
        internal fun parse(html: String): MarkizaProgramme {
            val aired = LinkedHashMap<String, MutableList<Airing>>()
            var channel = ""
            var start = ""
            for (m in PARTS.findAll(html)) {
                val (c, s, episode) = m.destructured
                when {
                    c.isNotEmpty() -> channel = c
                    s.isNotEmpty() -> start = s
                    MARKIZA_CHANNELS.any { it.key == channel } && start.length >= 16 -> aired.getOrPut(episode) { mutableListOf() }.add(Airing(channel, start))
                }
            }
            return MarkizaProgramme(aired)
        }

        internal fun fromText(text: String) = MarkizaProgramme(text.lines().filter { it.isNotBlank() }.associate { line ->
            val parts = line.split(' ')
            parts[0] to parts.drop(1).map { Airing(it.substringBefore('|'), it.substringAfter('|')) }
        })

        @Volatile private var file: File? = null
        fun init(context: Context) { file = File(context.filesDir, "markiza_programme.txt") }

        /** The kept programme, or a new one from [read] when it is old. An old one is better than none when the site fails. */
        internal suspend fun get(read: suspend () -> String): MarkizaProgramme {
            val f = file
            val kept = f?.takeIf { it.exists() }?.let { runCatching { fromText(it.readText()) }.getOrNull() }?.takeIf { it.aired.isNotEmpty() }
            if (kept != null && System.currentTimeMillis() - f.lastModified() in 0 until FRESH_MS) return kept
            return try {
                parse(read()).also {
                    if (it.aired.isEmpty()) throw Exception("No episodes in the programme")
                    f?.writeText(it.toText())
                    AppLogger.i("MarkizaProgramme", "${it.aired.size} episodes")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w("MarkizaProgramme", "Not read: ${e.message}")
                kept ?: throw e
            }
        }
    }
}
