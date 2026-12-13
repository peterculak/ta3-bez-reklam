package com.ta3.downloader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

/**
 * markiza.sk: "Najnovšie celé epizódy" (https://www.markiza.sk/videa/cele-epizody), newest broadcast first, and the
 * streams of its episodes. Which channel each was on says [MarkizaProgramme]. Everything there plays without signing in and without a subscription.
 */
object MarkizaScraper {
    private const val TAG = "MarkizaScraper"
    const val BASE = "https://www.markiza.sk"
    private const val LIST = "$BASE/videa/cele-epizody"
    /** The whole list is this many pages at most, whatever the site says. */
    private const val MAX_PAGES = 30
    private const val FRESH_MS = 10 * 60_000L

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .cookieJar(CloudflareFetcher.cookieJar) // carries the cf_clearance the WebView wins
        .build()

    /**
     * The page's HTML. The site's Cloudflare now answers a plain HTTP client with a 403 managed challenge no headers
     * can get past, so when OkHttp is turned away a real browser reads the page instead ([CloudflareFetcher]) and
     * leaves a clearance cookie behind that lets the next OkHttp calls through the fast way.
     */
    private suspend fun get(url: String): String =
        tryHttp(url) ?: run {
            AppLogger.i(TAG, "Cloudflare turned OkHttp away, reading in a browser: $url")
            CloudflareFetcher.html(url)
        }

    /** OkHttp's try: the HTML on success, null when Cloudflare blocks it (403) so the browser can take over. */
    private fun tryHttp(url: String): String? {
        val req = Request.Builder().url(url)
            .header("User-Agent", CloudflareFetcher.userAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            .header("Accept-Language", "sk-SK,sk;q=0.9,cs;q=0.8,en;q=0.7")
            .build()
        return client.newCall(req).execute().use { resp ->
            when {
                resp.isSuccessful -> resp.body?.string() ?: ""
                resp.code == 403 -> null
                else -> throw java.io.IOException("HTTP ${resp.code} ${resp.header("cf-mitigated").orEmpty()} for $url")
            }
        }
    }

    /** The player's server fails now and then for a moment (HTTP 500), then answers. */
    private suspend fun getPatiently(url: String, tries: Int = 3): String {
        for (n in 1 until tries) try { return get(url) } catch (e: CancellationException) { throw e } catch (e: java.io.IOException) {
            AppLogger.w(TAG, "Try $n: ${e.message}")
            delay(n * 1000L)
        }
        return get(url)
    }

    // ─── The list ──────────────────────────────────────────────────────────────

    private val loading = Mutex()
    @Volatile private var last: Pair<Long, List<Episode>>? = null

    /**
     * Every full episode on the site, newest first. [onFirst] gets the first page's as soon as it is there. Asked again
     * within [FRESH_MS] it answers from memory. Throws when a page can't be read: a list with a hole would lose shows.
     */
    suspend fun fetchNewest(onFirst: suspend (List<Episode>) -> Unit = {}): List<Episode> = withContext(Dispatchers.IO) {
        loading.withLock {
            last?.takeIf { System.currentTimeMillis() - it.first < FRESH_MS }?.let { return@withLock it.second }
            val (html, programme) = coroutineScope {
                val p = async { MarkizaProgramme.get { getPatiently("$BASE/program") } }
                getPatiently(LIST) to p.await()
            }
            val first = parseList(html, withPicks = true)
            if (first.isEmpty()) throw Exception("No episodes on $LIST")
            val pages = parsePageCount(html).coerceAtMost(MAX_PAGES)
            if (pages > 1) onFirst(programme.sort(first))
            val gate = Semaphore(3)
            val rest = coroutineScope {
                (2..pages).map { n -> async { gate.withPermit { parseList(getPatiently("$LIST/strana-$n"), withPicks = false) } } }.awaitAll()
            }
            // an episode added meanwhile pushes the others on to the next page
            programme.sort((first + rest.flatten()).distinctBy { it.url }).also {
                AppLogger.i(TAG, "${it.size} episodes on $pages pages")
                last = System.currentTimeMillis() to it
            }
        }
    }

    internal fun parsePageCount(html: String): Int =
        Jsoup.parse(html).select("nav.c-pagination a, nav.c-pagination span").mapNotNull { it.text().trim().toIntOrNull() }.maxOrNull() ?: 1

    /**
     * The episodes of one page, with the bare title of their show ([MarkizaProgramme.sort] adds the channel). The site leaves the ones it puts on top ([withPicks], "Vyberáme pre Vás") out of the
     * list itself, and they are the same on every page.
     */
    internal fun parseList(html: String, withPicks: Boolean): List<Episode> {
        val doc = Jsoup.parse(html, BASE)
        val picks = if (withPicks) doc.select("section[data-tracking-section-name=Vyberáme pre Vás] article") else emptyList()
        val listed = doc.select(".js-article-load-more article")
        fun episodes(articles: List<org.jsoup.nodes.Element>) = articles.filter { it.attr("data-tracking-tile-asset") == "episode" }.mapNotNull(::parseTile)
        return mergeDays(episodes(picks), episodes(listed)).distinctBy { it.url }
    }

    /** [picks] at the start of their day in [listed]; their places within it come with their times ([inOrder]). */
    private fun mergeDays(picks: List<Episode>, listed: List<Episode>): List<Episode> =
        (picks + listed).sortedByDescending { it.date }

    private fun parseTile(a: org.jsoup.nodes.Element): Episode? {
        val url = a.selectFirst("a.img[href]")?.attr("abs:href")?.takeIf(::isEpisodeUrl) ?: return null
        val show = a.attr("data-tracking-tile-show-name").trim().ifEmpty { return null }
        val name = a.attr("data-tracking-tile-name").trim()
        val date = a.selectFirst("time.date")?.attr("datetime")?.take(10).orEmpty()
        return Episode(
            // news are called by their day alone
            title = if (name.isEmpty() || BARE_DATE.matches(name)) "$show $name".trim() else name,
            date = date, url = url, showName = show,
            durationSeconds = parseLength(a.selectFirst("time.duration")?.attr("datetime")),
            thumbnailUrl = a.selectFirst("img[data-src]")?.attr("data-src")?.takeIf { it.startsWith("http") }?.replace(PICTURE_SIZE, "/r959x532n/")
        )
    }

    private val BARE_DATE = Regex("""\d{1,2}\.\s*\d{1,2}\.\s*\d{4}""")
    private val PICTURE_SIZE = Regex("""/r\d+x\d+n?/""")
    private val LENGTH = Regex("""(?:(\d+)H)?\s*(?:(\d+)M)?\s*(?:(\d+)S)?$""")

    /** "PT 01H 32M 52S" in seconds; 0 when there is none. */
    internal fun parseLength(text: String?): Int {
        val m = LENGTH.find(text?.substringAfter("PT", "")?.trim().orEmpty()) ?: return 0
        val (h, min, s) = m.destructured
        return (h.toIntOrNull() ?: 0) * 3600 + (min.toIntOrNull() ?: 0) * 60 + (s.toIntOrNull() ?: 0)
    }

    // ─── One episode ───────────────────────────────────────────────────────────

    private val EPISODE_URL = Regex("""https?://www\.markiza\.sk/relacie/[^/]+/video-epizoda/\d+[^/]*""")
    fun isEpisodeUrl(url: String): Boolean = EPISODE_URL.matches(url)

    private val BROADCAST = Regex(""""uploadDate"\s*:\s*"(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})""")

    /** The time of broadcast on an episode's page (the site writes Slovak time), "" when it has none for [date]. */
    internal fun parseTime(html: String, date: String): String =
        BROADCAST.find(html)?.destructured?.let { (day, time) -> if (day == date && time != "00:00") time else "" } ?: ""

    /** For [BroadcastTimes]. */
    suspend fun fetchTime(episode: Episode): String = BroadcastTimes.page(client, episode.url, userAgent = null)?.let { parseTime(it, episode.date) } ?: ""

    private val STREAM = Regex(""""src"\s*:\s*"(https:[^"]+?\.m3u8[^"]*)"""")

    /** The player of the episode on its page; the one for visitors who haven't agreed to cookies. */
    internal fun parsePlayer(html: String): String? = Jsoup.parse(html).selectFirst(".js-login-player iframe, .c-player iframe")
        ?.let { f -> listOf("data-disabled-purpose-src", "data-src", "src").map { f.attr(it) }.firstOrNull { "/embed/" in it } }

    internal fun parseStream(playerHtml: String): String? = STREAM.find(playerHtml)?.groupValues?.get(1)?.replace("\\/", "/")

    suspend fun resolveM3u8(episodeUrl: String): String = withContext(Dispatchers.IO) {
        val player = parsePlayer(getPatiently(episodeUrl)) ?: throw Exception("Markíza túto epizódu už nemá")
        parseStream(getPatiently("$player?autoplay=any")) ?: throw Exception("Markíza video tejto epizódy neponúka")
    }
}
