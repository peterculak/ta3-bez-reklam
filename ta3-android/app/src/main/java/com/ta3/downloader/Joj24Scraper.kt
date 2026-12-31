package com.ta3.downloader

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * joj24.noviny.sk show pages such as https://joj24.noviny.sk/politika-24.
 *
 * The listing page only links to articles; every article carries schema.org JSON-LD with a VideoObject that has the
 * duration and a public direct .mp4 (`contentUrl`), so no player/stream resolution is needed. Episodes returned here
 * have [Episode.directUrl] set and are downloaded audio-only through DownloadManager.download (ffmpeg -vn from the 360p file).
 */
object Joj24Scraper {
    private val HOSTS = listOf("joj24.noviny.sk", "plus.noviny.sk")
    /** Show pages with more than ~20 items between two daily runs (press conferences: ~5 a day). */
    private val PAGES_BY_CHANNEL = mapOf("joj24-tlacove-besedy" to 4)
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** Articles never change once published, so a parsed one is kept for the process lifetime. null = page without video. */
    private val articleCache = ConcurrentHashMap<String, java.util.Optional<Episode>>()

    /** Articles already read, from the phone: they needn't be asked for again. */
    fun remember(episodes: List<Episode>) = episodes.forEach { if (it.directUrl != null) articleCache.putIfAbsent(it.url, java.util.Optional.of(it)) }

    fun handles(channel: YouTubeChannel): Boolean = isJoj24Url(channel.channelUrl)

    /** True for show pages and articles of the JOJ24 news site and its podcast section. */
    fun isJoj24Url(url: String): Boolean = HOSTS.any { url.contains("//$it/") || url.endsWith("//$it") }

    /**
     * The site publishes each video in several sizes (same path, "-1080p.mp4" / "-720p.mp4" / "-360p.mp4"). A 45 min
     * episode is ~1.7 GB at 1080p but ~310 MB at 360p. Only the audio track is kept, and all sizes carry AAC audio
     * (96 kbps at 360p, 193 kbps at 720p), so the smallest is read.
     */
    val PREFERRED_RENDITIONS = listOf("360p", "720p")

    /** URLs to try in order: the preferred smaller renditions first, then the original. */
    internal fun renditionCandidates(contentUrl: String): List<String> {
        val m = Regex("""-(\d{3,4}p)\.mp4$""").find(contentUrl) ?: return listOf(contentUrl)
        return PREFERRED_RENDITIONS.filter { it != m.groupValues[1] }.map { contentUrl.replaceRange(m.groups[1]!!.range, it) } + contentUrl
    }

    /** The first candidate that exists (HEAD 200); the original URL if none answer. */
    fun resolveDownloadUrl(contentUrl: String): String {
        for (candidate in renditionCandidates(contentUrl)) {
            if (candidate == contentUrl) return candidate
            try {
                val req = Request.Builder().url(candidate).head().header("User-Agent", UA).build()
                if (client.newCall(req).execute().use { it.isSuccessful }) return candidate
            } catch (e: Exception) {
                AppLogger.w("Joj24Scraper", "Rendition probe failed ($candidate): ${e.message}")
            }
        }
        return contentUrl
    }

    /** For watching: the 720p file when it exists (sharp enough, a fraction of the 1080p size), else the original. */
    fun resolvePlayUrl(contentUrl: String): String {
        val candidate = renditionCandidates(contentUrl).firstOrNull { it.contains("-720p.") } ?: return contentUrl
        if (candidate == contentUrl) return contentUrl
        return try {
            val req = Request.Builder().url(candidate).head().header("User-Agent", UA).build()
            if (client.newCall(req).execute().use { it.isSuccessful }) candidate else contentUrl
        } catch (e: Exception) { contentUrl }
    }

    /** For a TV: the 1080p file of the video at [url] when there is one. Any other address comes back as it is. */
    fun largest(url: String): String {
        val big = largestOf(url) ?: return url
        return try {
            if (client.newCall(Request.Builder().url(big).head().header("User-Agent", UA).build()).execute().use { it.isSuccessful }) big else url
        } catch (e: java.io.IOException) { url }
    }
    internal fun largestOf(url: String): String? = Regex("""^(https?://[^/]*\bjoj\.sk/.*)-(?:360|480|720)p\.mp4$""").find(url)?.let { "${it.groupValues[1]}-1080p.mp4" }

    /** The video file of the article at [url]. */
    suspend fun videoOf(url: String, showName: String): String = withContext(Dispatchers.IO) {
        parseArticle(url, get(url), showName)?.directUrl ?: throw Exception("No video in $url")
    }

    private fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept-Language", "sk,en;q=0.8").build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code} for $url")
            resp.body?.string() ?: ""
        }
    }

    /** Newest first. Reads the first [maxPages] listing pages (about 9 articles each). */
    suspend fun fetchEpisodes(channel: YouTubeChannel, maxPages: Int = PAGES_BY_CHANNEL[channel.name] ?: 2): List<Episode> = withContext(Dispatchers.IO) {
        val base = channel.channelUrl.removeSuffix("/")
        val urls = LinkedHashSet<String>()
        for (page in 1..maxPages) {
            val listingUrl = listingPageUrl(base, page)
            try {
                urls.addAll(parseListing(get(listingUrl), base))
            } catch (e: Exception) {
                AppLogger.w("Joj24Scraper", "Listing page $page failed: ${e.message}")
                if (page == 1) throw e
            }
        }
        AppLogger.d("Joj24Scraper", "${channel.name}: ${urls.size} article links")
        val gate = Semaphore(4)
        val episodes = coroutineScope {
            urls.map { url ->
                async {
                    articleCache[url]?.let { return@async it.orElse(null) }
                    gate.withPermit {
                        try {
                            val ep = parseArticle(url, get(url), channel.name)
                            articleCache[url] = java.util.Optional.ofNullable(ep)
                            ep
                        } catch (e: Exception) {
                            AppLogger.w("Joj24Scraper", "Article failed ($url): ${e.message}")
                            null // not cached, so the next refresh tries again
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        // Two articles can embed the very same video (e.g. a topic page and the full episode): keep the first one.
        // (A channel can also keep only one series out of a mixed page, e.g. "Sme v kaviarni" in the 24 podcast.)
        YouTubeScraper.filterByTitle(episodes.distinctBy { it.directUrl }, channel.titleFilter).sortedByDescending { it.date }
    }

    /** Page 1 is the show page itself; later pages are /strana-N, or /archiv/strana-N on the podcast section. */
    internal fun listingPageUrl(base: String, page: Int): String = when {
        page == 1 -> base
        base.contains("//plus.noviny.sk/") -> "$base/archiv/strana-$page"
        else -> "$base/strana-$page"
    }

    /** Article links on a listing page, in page order, without duplicates. */
    internal fun parseListing(html: String, base: String): List<String> {
        val re = Regex("""href="(${Regex.escape(base)}/\d+-[^"#?]*)"""")
        return re.findAll(html).map { it.groupValues[1] }.distinct().toList()
    }

    internal fun parseArticle(url: String, html: String, showName: String): Episode? {
        var video: JsonObject? = null
        var article: JsonObject? = null
        for (m in Regex("""<script[^>]*application/ld\+json[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).findAll(html)) {
            val root = try { JsonParser.parseString(m.groupValues[1].trim()) } catch (e: Exception) { continue }
            walk(root) { o ->
                when (o.get("@type")?.takeIf { it.isJsonPrimitive }?.asString) {
                    "VideoObject" -> if (video == null && o.has("contentUrl")) video = o
                    "NewsArticle", "Article" -> if (article == null) article = o
                }
            }
        }
        val v = video ?: return null
        val contentUrl = v.get("contentUrl")?.asString?.takeIf { it.startsWith("http") } ?: return null
        val published = article?.get("datePublished")?.asString ?: v.get("uploadDate")?.asString ?: return null
        val date = published.take(10).takeIf { Regex("""\d{4}-\d{2}-\d{2}""").matches(it) } ?: return null
        val rawTitle = article?.get("headline")?.asString
            ?: Jsoup.parse(html).title().substringBefore(" | ")
        val title = Jsoup.parse(rawTitle).text().trim().ifEmpty { return null }
        val thumb = Regex("""https?://[^'"\]\s]+""").find(v.get("thumbnailUrl")?.toString() ?: "")?.value
        return Episode(
            title = title,
            date = date,
            time = published.drop(11).take(5).takeIf { Regex("""\d{2}:\d{2}""").matches(it) } ?: "",
            url = url,
            showName = showName,
            durationSeconds = parseIsoDuration(v.get("duration")?.asString),
            thumbnailUrl = thumb,
            directUrl = contentUrl
        )
    }

    private fun walk(e: JsonElement, visit: (JsonObject) -> Unit) {
        when {
            e.isJsonObject -> { visit(e.asJsonObject); e.asJsonObject.entrySet().forEach { walk(it.value, visit) } }
            e.isJsonArray -> e.asJsonArray.forEach { walk(it, visit) }
        }
    }

    /** ISO-8601 duration such as "PT51M20S" or "PT1H2M3S" -> seconds (0 when absent/unparseable). */
    internal fun parseIsoDuration(iso: String?): Int {
        val m = Regex("""^PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?$""").find(iso?.trim() ?: return 0) ?: return 0
        val (h, min, s) = m.destructured
        return (h.toIntOrNull() ?: 0) * 3600 + (min.toIntOrNull() ?: 0) * 60 + (s.toIntOrNull() ?: 0)
    }
}
