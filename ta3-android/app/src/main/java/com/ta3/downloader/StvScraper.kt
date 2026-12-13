package com.ta3.downloader

import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.Calendar
import java.util.concurrent.TimeUnit

object StvScraper {

    private val UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private val gson = Gson()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun get(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code} for $url")
            resp.body?.string() ?: ""
        }
    }

    /**
     * Fetch episodes for an STVR archive show using the calendar API.
     *
     * The STVR archive shows one episode per page and uses a calendar widget
     * to navigate between episodes. The calendar is loaded via:
     *   GET /json/snippet_archive_series_calendar.json?id=<showId>&m=<YYYY-M>
     *
     * Response: {"snippets": {"snippet-calendar-calendar": "<html calendar>"}}
     *
     * Episode links in the calendar HTML:
     *   <a href='/televizia/archiv/<showId>/<episodeId>'>DAY</a>
     * where DAY is the day-of-month number as text.
     *
     * We walk back [maxPages] months from the current month to build the list.
     */
    /** Episode address -> poster address. An episode's poster never changes, so it is fetched once per process. */
    private val posterCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * The calendar the episode list is built from has no pictures. The embedded player page of each episode
     * (/embed/archive/<show>/<episode>) names its own poster: `poster: 'https://www.stvr.sk/media/.../x.jpg'`.
     */
    internal fun parsePoster(embedHtml: String): String? =
        Regex("""poster:\s*['"](https?://[^'"]+)['"]""").find(embedHtml)?.groupValues?.get(1)

    internal fun embedUrlFor(episodeUrl: String): String = episodeUrl.replace("/televizia/archiv/", "/embed/archive/")

    /**
     * Fills in thumbnails for the newest [limit] episodes (one small request each, four at a time, cached). Older
     * ones get the newest poster found, so the show still looks the same all the way down. Used by the browse list
     * only: the background downloader never needs pictures.
     */
    suspend fun withPosters(episodes: List<Episode>, limit: Int = 12): List<Episode> = withContext(Dispatchers.IO) {
        val head = episodes.take(limit)
        val posters = coroutineScope {
            head.map { ep ->
                async {
                    posterCache[ep.url] ?: BroadcastTimes.pages.withPermit {
                        try {
                            parsePoster(get(embedUrlFor(ep.url)))?.also { posterCache[ep.url] = it }
                        } catch (e: Exception) {
                            AppLogger.w("StvScraper", "Poster failed for ${ep.url}: ${e.message}")
                            null
                        }
                    }
                }
            }.awaitAll()
        }
        val fallback = posters.firstOrNull { it != null }
        episodes.mapIndexed { i, ep -> ep.copy(thumbnailUrl = (if (i < head.size) posters[i] else null) ?: fallback) }
    }

    private val EPISODE_URL = Regex("""https?://www\.stvr\.sk/televizia/archiv/\d+/\d+""")
    internal fun isEpisodeUrl(url: String): Boolean = EPISODE_URL.matches(url)

    private val AIRED = Regex("""^Odvysielané:\s*(\d{1,2})\.\s*(\d{1,2})\.\s*(\d{4}),\s*(\d{1,2}):(\d{2})(?!\d)""")

    /**
     * The broadcast time on an episode's page, "" when it has none for [date] (yyyy-MM-dd). Only the episode's own
     * "Odvysielané" counts: further down, "Naposledy odvysielané" says the same about the show's latest repeat.
     */
    internal fun parseTime(episodeHtml: String, date: String): String {
        val aired = Jsoup.parse(episodeHtml).select("article.episode__info .episode__meta p")
            .firstNotNullOfOrNull { AIRED.find(it.text().trim()) } ?: return ""
        val (day, month, year, hour, minute) = aired.destructured
        if ("$year-${month.padStart(2, '0')}-${day.padStart(2, '0')}" != date) return ""
        return if (hour.toInt() < 24 && minute.toInt() < 60) "${hour.padStart(2, '0')}:$minute" else ""
    }

    /** A download waits for this page, so it gets less time than the others. */
    private val timeClient by lazy { client.newBuilder().callTimeout(10, TimeUnit.SECONDS).build() }

    /** For [BroadcastTimes]. The embedded player page that names the picture has no time, so this is a page of its own. */
    internal suspend fun fetchTime(episode: Episode): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(episode.url).header("User-Agent", UA).build()
        timeClient.newCall(req).execute().use { resp ->
            if (resp.code == 404 || resp.code == 410) return@use ""   // taken down: there is nothing to ask again
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
            parseTime(resp.body?.string() ?: "", episode.date)
        }
    }

    suspend fun fetchEpisodes(show: Show, maxPages: Int = 5): List<Episode> = withContext(Dispatchers.IO) {
        val showId = show.url.substringAfterLast("/")
        val episodes = mutableListOf<Episode>()

        val cal = Calendar.getInstance()

        for (monthOffset in 0 until maxPages) {
            val year = cal.get(Calendar.YEAR)
            val month = cal.get(Calendar.MONTH) + 1  // 1-indexed

            val apiUrl = "https://www.stvr.sk/json/snippet_archive_series_calendar.json?id=$showId&m=$year-$month"
            val rawJson = try {
                get(apiUrl)
            } catch (e: Exception) {
                cal.add(Calendar.MONTH, -1)
                continue
            }

            // Parse the JSON wrapper to get the calendar HTML snippet
            val calHtml: String = try {
                val json = gson.fromJson(rawJson, JsonObject::class.java)
                json.getAsJsonObject("snippets")
                    ?.get("snippet-calendar-calendar")?.asString ?: ""
            } catch (e: Exception) {
                // Fallback: treat raw response as HTML directly
                rawJson
            }

            if (calHtml.isEmpty()) {
                cal.add(Calendar.MONTH, -1)
                continue
            }

            // Extract episode links and their day numbers
            // Pattern: <a href='/televizia/archiv/<showId>/<episodeId>' ...>DAY</a>
            val linkRegex = Regex(
                """href=['"/]+televizia/archiv/$showId/(\d+)['">\s][^>]*>(\d+)<""",
                RegexOption.IGNORE_CASE
            )
            val monthStr = month.toString().padStart(2, '0')

            for (match in linkRegex.findAll(calHtml)) {
                val episodeId = match.groupValues[1]
                val day = match.groupValues[2].padStart(2, '0')
                val dateStr = "$year-$monthStr-$day"
                val episodeUrl = "https://www.stvr.sk/televizia/archiv/$showId/$episodeId"

                episodes.add(
                    Episode(
                        title = "${show.displayName} – $dateStr",
                        date = dateStr,
                        time = "",
                        url = episodeUrl,
                        showName = show.name
                    )
                )
            }

            cal.add(Calendar.MONTH, -1)
        }

        episodes.sortedByDescending { it.date }
    }

    /**
     * Resolve the m3u8 streaming URL for a given STVR episode URL.
     * URL format: https://www.stvr.sk/televizia/archiv/<showId>/<episodeId>
     *
     * API: GET https://www.stvr.sk/json/archive5f.json?id=<episodeId>
     * Response: { "clip": { "sources": [{ "src": "https://...m3u8" }] } }
     */
    suspend fun resolveM3u8(episodeUrl: String): String = withContext(Dispatchers.IO) {
        val episodeId = episodeUrl.substringAfterLast("/").substringBefore("?")
        if (episodeId.isEmpty() || !episodeId.all { it.isDigit() }) {
            throw Exception("Invalid STVR episode URL, cannot extract episodeId: $episodeUrl")
        }

        val apiUrl = "https://www.stvr.sk/json/archive5f.json?id=$episodeId"
        val jsonStr = get(apiUrl)

        val json = gson.fromJson(jsonStr, JsonObject::class.java)
        val clip = json.getAsJsonObject("clip")
            ?: throw Exception("No 'clip' field in JSON response for episode $episodeId")
        val sources = clip.getAsJsonArray("sources")
            ?: throw Exception("No 'sources' array in JSON response for episode $episodeId")
        if (sources.size() == 0) {
            throw Exception("Empty 'sources' array in JSON response for episode $episodeId")
        }
        sources.get(0).asJsonObject.get("src")?.asString
            ?: throw Exception("No 'src' field in stream source for episode $episodeId")
    }
}
