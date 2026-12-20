package com.ta3.downloader

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What the Vy page's history is made of: what YouTube says was watched and what was played here (it plays signed out, so YouTube never hears of that). */
internal object VyHistory {
    private val ID = Regex("""(?:[?&]v=|youtu\.be/|/shorts/)([\w-]{11})""")

    /** A video's identity across both lists: its YouTube id, or its address where it has none. */
    fun keyOf(v: FoundVideo): String = ID.find(v.episode.url)?.groupValues?.get(1) ?: v.episode.url

    /** [days] of the next page joined to those before it; a day that goes on across the pages is one day. */
    fun join(before: List<YtDay>, next: List<YtDay>): List<YtDay> {
        val last = before.lastOrNull()
        val first = next.firstOrNull()
        if (last == null || first == null || first.day == null || first.day != last.day) return before + next
        val one = YtDay(
            last.day, (last.videos + first.videos).distinctBy(::keyOf), (last.shorts + first.shorts).distinctBy(::keyOf)
        )
        return before.dropLast(1) + one + next.drop(1)
    }

    /**
     * YouTube's [days] with what was [played] here (video, time in ms; 0 = from before times were kept) put in on its day, in
     * front of that day's videos: it is the last thing the user did. A video on both is shown once. Newest day first; the plays of
     * unknown time end the list as a day without a date.
     */
    fun merge(days: List<YtDay>, played: List<Pair<FoundVideo, Long>>, zone: ZoneId = ZoneId.systemDefault()): List<YtDay> {
        val byDay = LinkedHashMap<LocalDate?, YtDay>()
        for (d in days) byDay[d.day] = d
        val seen = HashSet<String>()
        // plays that YouTube itself has on that day aren't put in again
        val onYouTube = days.associate { it.day to (it.videos + it.shorts).map(::keyOf).toSet() }
        val here = played.sortedByDescending { it.second }.groupBy { (_, at) -> if (at > 0) Instant.ofEpochMilli(at).atZone(zone).toLocalDate() else null }
        for ((day, plays) in here) {
            val known = onYouTube[day].orEmpty()
            val mine = plays.map { it.first }.filter { keyOf(it) !in known }
            if (mine.isEmpty()) continue
            val now = byDay[day]
            byDay[day] = YtDay(day, mine + now?.videos.orEmpty(), now?.shorts.orEmpty())
        }
        val dated = byDay.values.filter { it.day != null }.sortedByDescending { it.day }
        val undated = byDay[null]?.let { listOf(it) }.orEmpty()
        return (dated + undated).map { d -> d.copy(videos = d.videos.filter { seen.add(keyOf(it)) }, shorts = d.shorts.filter { seen.add(keyOf(it)) }) }
            .filter { it.videos.isNotEmpty() || it.shorts.isNotEmpty() }
    }

    /** The newest [n] videos (not Shorts) across the days. */
    fun newest(days: List<YtDay>, n: Int): List<FoundVideo> = days.asSequence().flatMap { it.videos }.take(n).toList()
}
