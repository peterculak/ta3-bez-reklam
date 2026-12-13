package com.ta3.downloader

import java.text.Normalizer

/**
 * Picks the best Prehraj.to file for a film or a series episode from a search's results, so nobody has to choose one
 * by hand. A file must be the right title (and the right SxxEyy for an episode); then, in this order of weight: the
 * dubbing (SK, then CZ, then subtitles), the length against TMDB's runtime (trailers and cut versions lose), the
 * picture quality, and the bitrate (size ÷ length) to break ties.
 */
object PrehrajPick {
    /** What is wanted: the names to match ([titles]), a film's [year], an episode's [season]/[episode], the [minutes] TMDB gives. */
    data class Wanted(
        val titles: List<String>, val year: String = "", val season: Int = 0, val episode: Int = 0, val minutes: Int = 0
    )

    enum class Lang(val label: String) { SK("SK dabing"), CZ("CZ dabing"), SUBS("titulky"), NONE("") }

    /** What a file's name and listing tell about it: its dubbing and picture height (0 = unknown). */
    data class Tags(val lang: Lang, val height: Int, val hd: Boolean)

    fun tags(m: PrehrajMovie): Tags {
        val t = tokens(m.title)
        val dubWords = setOf("dabing", "dab", "dabingem")
        val dub = t.any { it in dubWords }
        val subs = t.any { it in SUBS }
        // the language written next to "dabing" is the dubbing ("CZ Dabing ... 4K,HD,CZ,SK" is a Czech dub with a list
        // of keywords after it); without one, any mention counts
        val nextToDub = t.indices.filter { t[it] in dubWords }.flatMap { listOfNotNull(t.getOrNull(it - 1), t.getOrNull(it + 1)) }
        val lang = when {
            subs && !dub -> Lang.SUBS          // "CZ tit", "SK titulky": the sound is the original
            nextToDub.any { it in SK } || t.any { it == "skdab" || it == "skdabing" } -> Lang.SK
            nextToDub.any { it in CZ } || t.any { it == "czdab" || it == "czdabing" } -> Lang.CZ
            t.any { it in SK } -> Lang.SK
            t.any { it in CZ } || dub -> Lang.CZ
            else -> Lang.NONE
        }
        // an explicit "1080p" says more than a loose "4K" among keywords
        val height = when {
            "2160p" in t -> 2160
            "1080p" in t -> 1080
            "720p" in t -> 720
            "480p" in t -> 480
            t.any { it == "2160" || it == "4k" || it == "uhd" } -> 2160
            t.any { it == "1080" || it == "fhd" || it == "fullhd" } -> 1080
            "720" in t -> 720
            t.any { it == "480" || it == "dvdrip" } -> 480
            else -> 0
        }
        return Tags(lang, height, m.hd)
    }

    /** One file's score, with the parts for the log; null when it is not the wanted title (or episode). */
    data class Score(val movie: PrehrajMovie, val total: Int, val why: String)

    fun score(m: PrehrajMovie, w: Wanted): Score? {
        val name = " " + tokens(m.title).joinToString(" ") + " "
        val titles = w.titles.map { tokens(it).joinToString(" ") }.filter { it.isNotBlank() }
        if (titles.isNotEmpty() && titles.none { name.contains(" $it ") }) return null
        if (w.episode > 0 && !episodeCode(w.season, w.episode).containsMatchIn(m.title)) return null

        val why = mutableListOf<String>()
        var total = 0
        val tags = tags(m)
        val lang = when (tags.lang) { Lang.SK -> 30; Lang.CZ -> 20; Lang.SUBS -> 8; Lang.NONE -> 0 }
        total += lang; why += "lang ${tags.lang}=$lang"

        if (w.year.isNotBlank()) {
            val years = YEAR.findAll(m.title).map { it.value.toInt() }.toList()
            val want = w.year.toIntOrNull()
            val y = when {
                want == null || years.isEmpty() -> 0
                years.any { kotlin.math.abs(it - want) <= 1 } -> 3
                else -> -20                     // another film of the same name (a remake)
            }
            total += y; why += "year=$y"
        }

        if (w.minutes > 0 && m.seconds > 0) {
            val r = m.seconds / (w.minutes * 60f)
            if (r < 0.6f) return null           // a trailer, a sample or a part
            val len = (10 - kotlin.math.abs(1 - r) * 50).toInt().coerceAtLeast(-10)
            total += len; why += "len ${m.seconds / 60}/${w.minutes}m=$len"
        }

        val q = when {
            tags.height >= 1080 -> 10
            tags.height == 720 || (tags.height == 0 && tags.hd) -> 7
            tags.height in 1..719 -> 2
            else -> 0
        }
        total += q; why += "q ${tags.height}${if (tags.hd) "hd" else ""}=$q"

        if (m.bytes > 0 && m.seconds > 0) {
            val mbps = m.bytes * 8f / m.seconds / 1_000_000f
            // more is better up to 5 Mbps; past 20 Mbps (a 4K remux) a phone's stream would stall
            val b = if (mbps > 20f) -3 else (mbps.coerceAtMost(5f) / 5f * 4).toInt()
            total += b; why += "rate %.1fMbps=%d".format(mbps, b)
        }
        return Score(m, total, why.joinToString(" "))
    }

    /** Whether [results] hold the film itself: a file of its name that isn't marked as another year's film. */
    fun hasFilm(results: List<PrehrajMovie>, w: Wanted): Boolean {
        val want = w.year.toIntOrNull()
        return results.any { m ->
            score(m, w) != null && (want == null || YEAR.findAll(m.title).map { it.value.toInt() }.toList()
                .let { ys -> ys.isEmpty() || ys.any { kotlin.math.abs(it - want) <= 1 } })
        }
    }

    /**
     * [results] best first, without the files that are not the wanted title. The top scores go to the log, so a bad
     * pick can be traced from shared logs. Equal scores keep Prehraj.to's order.
     */
    fun rank(results: List<PrehrajMovie>, w: Wanted, log: Boolean = true): List<PrehrajMovie> {
        val scored = results.mapNotNull { score(it, w) }.sortedByDescending { it.total }
        if (log) runCatching {
            AppLogger.i("PrehrajPick", "Wanted ${w.titles} ${w.year} S${w.season}E${w.episode} ${w.minutes}m: " +
                "${scored.size}/${results.size} match" + scored.take(5).joinToString("") { "\n  ${it.total} '${it.movie.title}' (${it.why})" })
        }
        return scored.map { it.movie }
    }

    /** "S05E03", "s5e3", "5x03"; not S05E030. */
    private fun episodeCode(season: Int, episode: Int) =
        Regex("""(?i)(?<![a-z0-9])(?:s0*${season}\s*[ex]0*${episode}|0*${season}x0*${episode})(?!\d)""")

    /** A name as plain lower-case words: diacritics and punctuation gone ("Počátek.(2010)_SK" → počatek 2010 sk). */
    private fun tokens(s: String): List<String> =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
            .split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    private val YEAR = Regex("""(?<!\d)(19\d\d|20\d\d)(?!\d)""")
    private val SK = setOf("sk", "slovak", "slovensky", "slovencina", "skdab", "skdabing")
    private val CZ = setOf("cz", "cze", "cesky", "czech", "czdab", "czdabing")
    private val SUBS = setOf("titulky", "tit", "titl", "cztit", "sktit", "subs", "sub", "subtitles")

    /** "3.28 GB" → bytes; 0 when it can't be read. */
    fun parseSize(s: String): Long {
        val m = Regex("""([\d.,]+)\s*([KMGT]?B)""", RegexOption.IGNORE_CASE).find(s) ?: return 0
        val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0
        val unit = when (m.groupValues[2].uppercase()) { "KB" -> 1e3; "MB" -> 1e6; "GB" -> 1e9; "TB" -> 1e12; else -> 1.0 }
        return (n * unit).toLong()
    }

    /** "02:28:08" or "21:57" → seconds; 0 when it can't be read. */
    fun parseLength(s: String): Int {
        val parts = s.trim().split(':').map { it.trim().toIntOrNull() ?: return 0 }
        return parts.fold(0) { acc, v -> acc * 60 + v }
    }
}
