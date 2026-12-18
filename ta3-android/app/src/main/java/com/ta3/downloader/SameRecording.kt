package com.ta3.downloader

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Finds the download of a video on YouTube: by its address, or, when it was downloaded from the broadcaster's own site
 * ("Sme v kaviarni: …" from JOJ24, on YouTube "24 podcast - Sme v kaviarni: …"), by its title and day.
 */
object SameRecording {
    private class Index(val files: List<DownloadedFile>) {
        val byUrl = files.associateBy { it.episodeUrl }
        /** Only titles that tell one episode: long enough, and no other download has the same (a daily show often does). */
        val byTitle = files.groupBy { words(it.title) }.filter { (t, f) -> f.size == 1 && t.length >= 15 && t.count { it == ' ' } >= 2 }
            .map { (t, f) -> " $t " to f.single() }
    }
    @Volatile private var index: Index? = null

    fun find(v: FoundVideo, files: List<DownloadedFile>, today: LocalDate = LocalDate.now()): DownloadedFile? {
        val all = index?.takeIf { it.files === files } ?: Index(files).also { index = it }
        all.byUrl[v.episode.url]?.let { return it }
        val (day, give) = dayOf(v.published, today) ?: return null
        val title = " ${words(v.episode.title)} "
        return all.byTitle.filter { (t, f) ->
            title.contains(t) && runCatching { abs(ChronoUnit.DAYS.between(LocalDate.parse(f.date), day)) <= give }.getOrDefault(false)
        }.maxByOrNull { it.first.length }?.second
    }

    private val MARKS = Regex("\\p{Mn}+")
    private val OTHER = Regex("[^\\p{L}\\p{N}]+")
    private fun words(title: String): String =
        java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFD).replace(MARKS, "").lowercase().replace(OTHER, " ").trim()

    private val AGO = Regex("""(\d+)\s+(minute|hour|day|week|month)s?\s+ago""")
    /** The day "6 hours ago" was, and by how many days that can be off. */
    private fun dayOf(published: String?, today: LocalDate): Pair<LocalDate, Long>? {
        val (n, unit) = AGO.find(published ?: return null)?.destructured ?: return null
        val many = n.toLongOrNull() ?: return null
        return when (unit) {
            "day" -> today.minusDays(many) to 1L
            "week" -> today.minusWeeks(many) to 7L
            "month" -> today.minusMonths(many) to 31L
            else -> today.minusDays(if (unit == "hour") many / 24 else 0) to 1L
        }
    }
}
