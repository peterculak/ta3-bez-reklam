package com.ta3.downloader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** The page exists but has no video/podcast (e.g. an announcement article, or episode not yet published). */
class NoVideoException(val pageUrl: String) :
    Exception("No video published on this page yet (TA3 may not have uploaded it)")

object Scraper {

    private val UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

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
     * The picture of an episode block, as the 16:9 variant the cards use. TA3 serves every picture in several shapes
     * (".../4x3-medium/x.jpg" is what the list links to; the same path with "16x9-medium" exists for all of them).
     */
    internal fun thumbnailFrom(articleHtml: String): String? {
        val src = Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(articleHtml)?.groupValues?.get(1)
            ?: return null
        val abs = when {
            src.startsWith("http") -> src
            src.startsWith("//") -> "https:$src"
            src.startsWith("/") -> "https://www.ta3.com$src"
            else -> return null
        }
        return abs.replace("/4x3-medium/", "/16x9-medium/")
    }

    /** Episodes per list page on ta3.com, and the most pages of a show's archive the app ever walks:
     *  100 episodes is plenty to browse, and Hlavné správy alone has 278 pages. */
    const val ARCHIVE_PAGE_SIZE = 20
    const val ARCHIVE_MAX_PAGES = 5

    /** One page of a show's episodes, newest first, with the show's total page count as the site names it. */
    class EpisodePage(val episodes: List<Episode>, val totalPages: Int)

    internal fun episodePageUrl(showUrl: String, page: Int): String =
        if (page <= 1) showUrl else "$showUrl?page=$page"

    /** The total in the list's pagination ("strana 3 / 278"); 1 when the page carries none. */
    internal fun parseTotalPages(html: String): Int =
        Regex("""strana\s+\d+</b>\s*/\s*(\d+)""").find(html)?.groupValues?.get(1)?.toIntOrNull() ?: 1

    /**
     * Fetch episode list for a show — mirrors the CLI's articleRegex approach exactly.
     * Parses raw HTML looking for:  <article ... data-date="YYYY-MM-DD" ...>
     * Then extracts /relacia/... href and heading text.
     */
    suspend fun fetchEpisodes(show: Show): List<Episode> = fetchEpisodePage(show, 1).episodes

    /** [page] (1-indexed) of a show's episodes, newest first — the archive's `?page=N` paging. */
    suspend fun fetchEpisodePage(show: Show, page: Int): EpisodePage = withContext(Dispatchers.IO) {
        val html = get(episodePageUrl(show.url, page))

        val episodes = mutableListOf<Episode>()

        // Same regex the CLI uses: match article tags with a data-date attribute
        val articleRegex = Regex(
            """<article[^>]+data-date=["']([^"']+)["'][^>]*>([\s\S]*?)</article>""",
            RegexOption.IGNORE_CASE
        )

        for (match in articleRegex.findAll(html)) {
            val date = match.groupValues[1]
            val content = match.groupValues[2]

            // Extract /relacia/, /clanok/ or /podcast/ link (TA3 now nests them: /relacie/<show>/relacia/<id>/<slug>)
            val urlMatch = Regex("""href=["'](/(?:[a-z0-9-]+/){0,2}(?:relacia|clanok|podcast)/[^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(content) ?: continue
            val url = "https://www.ta3.com${urlMatch.groupValues[1]}"

            // Extract title from heading
            var title = ""
            val titleMatch = Regex("""<h[2-4][^>]*>[\s\S]*?<a[^>]*>([\s\S]*?)</a>[\s\S]*?</h[2-4]>""", RegexOption.IGNORE_CASE)
                .find(content)
                ?: Regex("""<h[2-4][^>]*>([\s\S]*?)</h[2-4]>""", RegexOption.IGNORE_CASE).find(content)

            if (titleMatch != null) {
                title = titleMatch.groupValues[1].replace(Regex("<[^>]+>"), "").trim()
            } else {
                val altMatch = Regex("""alt=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(content)
                title = altMatch?.groupValues?.get(1)?.trim() ?: "Episode"
            }

            if (title.isEmpty()) continue

            // Extract time from <span class="article_date">dnes 15:28</span>
            // Works for "dnes HH:MM", "včera HH:MM", or any text containing a time
            var time = ""
            val dateSpanMatch = Regex(
                """<span[^>]+class=["'][^"']*article_date[^"']*["'][^>]*>([\s\S]*?)</span>""",
                RegexOption.IGNORE_CASE
            ).find(content)
            if (dateSpanMatch != null) {
                val spanText = dateSpanMatch.groupValues[1]
                    .replace(Regex("<[^>]+>"), "").trim()
                val timeMatch = Regex("""(\d{1,2}:\d{2})""").find(spanText)
                if (timeMatch != null) {
                    // Normalise to HH:MM (zero-pad single-digit hours)
                    val parts = timeMatch.groupValues[1].split(":")
                    time = "${parts[0].padStart(2, '0')}:${parts[1]}"
                }
            }

            episodes.add(Episode(title = title, date = date, time = time, url = url, showName = show.name, thumbnailUrl = thumbnailFrom(content)))
        }

        EpisodePage(episodes, parseTotalPages(html))
    }

    /**
     * Every show on https://www.ta3.com/archiv, in the page's order ("Aktuálne relácie" first, then
     * "Archívne relácie"): slug, title, wide poster and description from its tile. A show TA3 has no
     * poster of its own for carries the site's generic one, which counts as no poster here.
     */
    suspend fun fetchArchiveShows(): List<Ta3ArchiveShow> = withContext(Dispatchers.IO) {
        parseArchiveShows(get("https://www.ta3.com/archiv"))
    }

    internal fun parseArchiveShows(html: String): List<Ta3ArchiveShow> {
        val doc = Jsoup.parse(html, "https://www.ta3.com")
        val slugRegex = Regex("""^https://www\.ta3\.com/relacie/([a-z0-9-]+)$""")
        var current = true
        val shows = mutableListOf<Ta3ArchiveShow>()
        for (el in doc.select("h2, a.tvshows_listing_item")) {
            if (el.`is`("h2")) {
                current = el.text().contains("Aktuálne")
                continue
            }
            val slug = slugRegex.find(el.attr("abs:href"))?.groupValues?.get(1) ?: continue
            val title = el.selectFirst("h4")?.text()?.trim().orEmpty()
            if (title.isEmpty()) continue
            val poster = el.selectFirst("img")?.attr("abs:src")?.takeIf { it.isNotBlank() && !it.contains("default.jpg") }
            shows.add(Ta3ArchiveShow(slug, title, poster, el.selectFirst("p")?.text()?.trim().orEmpty(), current))
        }
        return shows.distinctBy { it.slug }
    }

    /**
     * The broadcast time (HH:MM) of [episode] from its show's list page, where every tile carries its datetime
     * ("dnes 20:31", "11.12.2026 17:09"); "" when the list no longer carries it or the datetime isn't for [Episode.date].
     */
    suspend fun fetchTime(episode: Episode): String = withContext(Dispatchers.IO) {
        val relacia = Regex("""ta3\.com/relacie/([a-z0-9-]+)/relacia/(\d+)""").find(episode.url) ?: return@withContext ""
        val (slug, id) = relacia.destructured
        val html = try { get("https://www.ta3.com/relacie/$slug") } catch (e: Exception) { return@withContext "" }
        val articleRegex = Regex(
            """<article[^>]+data-date=["']([^"']+)["'][^>]*>([\s\S]*?)</article>""",
            RegexOption.IGNORE_CASE
        )
        for (m in articleRegex.findAll(html)) {
            if ("/relacia/$id/" !in m.groupValues[2]) continue
            val span = Regex("""<span[^>]+class=["'][^"']*article_date[^"']*["'][^>]*>([\s\S]*?)</span>""", RegexOption.IGNORE_CASE)
                .find(m.groupValues[2])?.groupValues?.get(1)?.replace(Regex("<[^>]+>"), "")?.trim() ?: return@withContext ""
            return@withContext parseSpanTime(span, episode.date)
        }
        ""
    }

    /** The HH:MM in a list tile's datetime span, when the span's day is [date]. */
    internal fun parseSpanTime(span: String, date: String): String {
        val time = Regex("""(\d{1,2}):(\d{2})""").find(span)?.let { "${it.groupValues[1].padStart(2, '0')}:${it.groupValues[2]}" } ?: return ""
        val day = when {
            span.contains("dnes") -> java.time.LocalDate.now().toString()
            span.contains("včera") -> java.time.LocalDate.now().minusDays(1).toString()
            else -> Regex("""(\d{1,2})\.(\d{1,2})\.(\d{4})""").find(span)?.destructured?.let { (d, mo, y) -> "$y-${mo.padStart(2, '0')}-${d.padStart(2, '0')}" } ?: return ""
        }
        return if (day == date) time else ""
    }

    /**
     * Resolve the m3u8 or mp3 stream URL for an episode.
     * 1. Check for Transistor podcast embed (mp3).
     * 2. Fetch detail page, extract videoId
     * 3. Fetch vod-source.js, get src template
     * 4. Substitute videoId into template (m3u8)
     */
    suspend fun resolveM3u8(episodeUrl: String): String = withContext(Dispatchers.IO) {
        // 1. Fetch episode detail page
        val detailHtml = get(episodeUrl)

        // 2. The video; some pages offer the same episode as a podcast too, which has no picture
        val videoId = (Regex(""""videoId"\s*:\s*"([^"]+)"""").find(detailHtml)
            ?: Regex("""videoId\s*:\s*'([^']+)'""").find(detailHtml))?.groupValues?.get(1)

        if (videoId == null) {
            // only a podcast (Transistor)
            val embedUrl = Regex("""src=["'](https://share\.transistor\.fm/e/[^"']+)["']""").find(detailHtml)?.groupValues?.get(1)
            val mp3 = embedUrl?.let { Regex("""(https?://[a-zA-Z0-9./\\_-]+\.mp3)""").find(get(it)) }
                ?: throw NoVideoException(episodeUrl)
            return@withContext mp3.groupValues[1].replace("\\/", "/")
        }

        // 3.+4. The livebox vod-source.js src template (its auth token is fresh for a while, so it
        // is kept for ten minutes rather than fetched for every episode), with the videoId in it
        "https:" + vodSrcTemplate().replace("{0}", videoId)
    }

    @Volatile private var vodTemplate: String? = null
    @Volatile private var vodTemplateAt = 0L

    private fun vodSrcTemplate(): String {
        vodTemplate?.takeIf { System.currentTimeMillis() - vodTemplateAt < 10 * 60_000L }?.let { return it }
        val jsSource = get("https://embed.livebox.cz/ta3_v2_test/vod-source.js")
        val src = Regex(""""src"\s*:\s*"([^"]+)"""").find(jsSource)?.groupValues?.get(1)
            ?: throw Exception("No src template found in vod-source.js")
        vodTemplate = src
        vodTemplateAt = System.currentTimeMillis()
        return src
    }

    /** The length of a variant playlist, in seconds: the sum of its segments' `#EXTINF` durations. */
    internal fun parseExtinfSeconds(playlist: String): Int =
        Regex("""#EXTINF:([\d.]+)""").findAll(playlist).sumOf { it.groupValues[1].toDoubleOrNull() ?: 0.0 }.roundToInt()

    /** [m3u8Url]'s length in seconds, from its variant playlist; 0 when it has none to name. */
    suspend fun playlistDurationSeconds(m3u8Url: String): Int = withContext(Dispatchers.IO) {
        val (finalUrl, text) = getWithUrl(m3u8Url)
        var playlist = text
        if (text.contains("#EXT-X-STREAM-INF")) {
            val base = finalUrl.substringBeforeLast("/") + "/"
            val variant = text.lines().map { it.trim() }.firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                ?: return@withContext 0
            playlist = getWithUrl(if (variant.startsWith("http")) variant else base + variant).second
        }
        parseExtinfSeconds(playlist)
    }

    /**
     * For [ShowChannel.durationOf]: an episode's length in seconds. TA3's pages carry no duration, so
     * it comes from the stream itself — resolve the episode, then sum the variant playlist. A podcast
     * (mp3) episode's length is not read this way and stays 0, as does anything that fails to resolve.
     */
    suspend fun fetchDuration(episode: Episode): Int = try {
        val url = resolveM3u8(episode.url)
        if (url.contains(".mp3")) 0 else playlistDurationSeconds(url)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        0
    }

    private fun getWithUrl(url: String): Pair<String, String> {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code} for $url")
            val finalUrl = resp.request.url.toString()
            finalUrl to (resp.body?.string() ?: "")
        }
    }

    /**
     * Given an m3u8 URL, resolve to a flat list of .ts segment URLs.
     * Handles master playlist -> variant -> segments and handles HTTP redirects 
     * which change the base URL for relative paths.
     */
    suspend fun resolveSegments(m3u8Url: String): List<String> = withContext(Dispatchers.IO) {
        val (finalMasterUrl, text) = getWithUrl(m3u8Url)
        var baseUrl = finalMasterUrl.substringBeforeLast("/") + "/"

        var playlistText = text
        var currentBase = baseUrl

        if (text.contains("#EXT-X-STREAM-INF")) {
            val variantLine = text.lines().firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                ?: throw Exception("No variant stream found")
            val variantUrl = if (variantLine.trim().startsWith("http")) variantLine.trim()
            else baseUrl + variantLine.trim()

            val (finalVariantUrl, variantBody) = getWithUrl(variantUrl)
            playlistText = variantBody
            currentBase = finalVariantUrl.substringBeforeLast("/") + "/"
        }

        playlistText.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { if (it.startsWith("http")) it else currentBase + it }
    }
}
