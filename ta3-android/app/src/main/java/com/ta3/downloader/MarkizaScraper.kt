@file:Suppress("DEPRECATION")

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
    /** Which channel each episode was on, and when ([MarkizaProgramme]). */
    private const val PROGRAM = "$BASE/program"
    /** The whole list is this many pages at most, whatever the site says. */
    private const val MAX_PAGES = 30
    private const val FRESH_MS = 10 * 60_000L

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .cookieJar(CloudflareFetcher.cookieJar) // carries the cf_clearance from cfsolve
        .build()

    /**
     * The page's HTML. The site's Cloudflare answers a plain HTTP client with a 403 managed challenge.
     * We use CloudflareFetcher (WebView) to solve the challenge and get the HTML directly.
     * The WebView leaves cf_clearance in the shared CookieManager, which OkHttp then reuses.
     */
    private suspend fun get(url: String): String {
        val html = tryHttp(url)
        if (html != null) return html

        // 403 - check if we already have a cf_clearance cookie (injected at init)
        val reqForCookies = Request.Builder().url(url).build()
        val existingCookies = client.cookieJar.loadForRequest(reqForCookies.url)
        val hasClearance = existingCookies.any { it.name == "cf_clearance" }
        if (hasClearance) {
            AppLogger.i(TAG, "Have cf_clearance cookie, retrying once before WebView for $url")
            val retry = tryHttp(url)
            if (retry != null) {
                AppLogger.i(TAG, "Retry with existing cookie worked for $url")
                return retry
            }
            AppLogger.w(TAG, "Existing cf_clearance cookie rejected, will use WebView")
        }

        // 403 - solve challenge with WebView (real Chrome engine solves Turnstile natively)
        AppLogger.i(TAG, "Cloudflare challenge for $url, solving with WebView...")
        return CloudflareFetcher.html(url)
    }

    /** Test helper: inject a known cf_clearance cookie to bypass Turnstile solving. */
    suspend fun injectTestClearance(clearance: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val url = okhttp3.HttpUrl.Builder()
                .scheme("https")
                .host("www.markiza.sk")
                .build()
            val cookie = okhttp3.Cookie.parse(
                url,
                "cf_clearance=$clearance; Domain=.markiza.sk; Path=/; Secure; HttpOnly; SameSite=Lax"
            ) ?: return@withContext false

            CloudflareFetcher.cookieJar.saveFromResponse(url, listOf(cookie))
            AppLogger.i(TAG, "Injected test cf_clearance into cookie jar")
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to set test cookie: ${e.message}")
            false
        }
    }

    /** OkHttp's try: the HTML on success, null when Cloudflare blocks it (403) so cfsolve can take over. */
    private fun tryHttp(url: String): String? {
        val req = Request.Builder().url(url)
            .header("User-Agent", CloudflareFetcher.userAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            .header("Accept-Language", "sk-SK,sk;q=0.9,cs;q=0.8,en;q=0.7")
            .build()
        // Debug: log cookies being sent
        val cookies = client.cookieJar.loadForRequest(req.url)
        if (cookies.isNotEmpty()) {
            val cookieStr = cookies.joinToString(", ") { "${it.name}=${it.value.take(20)}.." }
            AppLogger.d(TAG, "tryHttp sending cookies for $url: $cookieStr")
        }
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
     * Channel and time come from the TV programme (/program, [enrich]); episodes it doesn't know keep the channel
     * the list tile named.
     */
    suspend fun fetchNewest(onFirst: suspend (List<Episode>) -> Unit = {}): List<Episode> = withContext(Dispatchers.IO) {
        loading.withLock {
            last?.takeIf { System.currentTimeMillis() - it.first < FRESH_MS }?.let { return@withLock it.second }
            val html = getPatiently(LIST)
            val first = parseList(html, withPicks = true)
            if (first.isEmpty()) throw Exception("No episodes on $LIST")
            val pages = parsePageCount(html).coerceAtMost(MAX_PAGES)
            if (pages > 1) onFirst(enrich(first))
            val gate = Semaphore(3)
            val rest = coroutineScope {
                (2..pages).map { n -> async { gate.withPermit { parseList(getPatiently("$LIST/strana-$n"), withPicks = false) } } }.awaitAll()
            }
            // an episode added meanwhile pushes the others on to the next page
            enrich((first + rest.flatten()).distinctBy { it.url }).also {
                AppLogger.i(TAG, "${it.size} episodes on $pages pages")
                last = System.currentTimeMillis() to it
            }
        }
    }

    /**
     * Each episode's channel and broadcast time from the TV programme. Never throws the list away: when the
     * programme can't be read, the episodes keep the channel their tile named (Markíza when it named none).
     */
    private suspend fun enrich(episodes: List<Episode>): List<Episode> {
        if (episodes.isEmpty()) return episodes
        return try {
            val programme = MarkizaProgramme.get { get(PROGRAM).also(::logProgramme) }
            programme.sort(episodes).also {
                val byChannel = it.groupBy { e -> e.showName.substringBefore(':') }.mapValues { (_, v) -> v.size }
                AppLogger.i(TAG, "enrich: ${episodes.size} -> ${it.size}, $byChannel")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "Programme enrichment failed, keeping the list's channels: ${e.message}")
            episodes
        }
    }

    /** What the programme page the phone received actually holds, so a parse that finds nothing can be seen in logcat. */
    private fun logProgramme(html: String) {
        fun count(s: String) = html.split(s).size - 1
        val at = html.indexOf("playAVOD")
        val snippet = if (at >= 0) html.substring(maxOf(0, at - 160), minOf(html.length, at + 240)).replace(Regex("\\s+"), " ") else ""
        val channels = MARKIZA_CHANNELS.joinToString(",") { "${it.key}=${count("\"id\":\"${it.key}\"")}" }
        AppLogger.i(TAG, "programme: ${html.length} chars, start_at=${count("\"start_at\"")}, playAVOD=${count("playAVOD")}, video-epizoda=${count("video-epizoda")}, $channels; $snippet")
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
        // one tile's tracking attrs, to learn where the channel really is named (all currently land on "markiza")
        listed.firstOrNull()?.let { t ->
            val attrs = t.attributes().asList().filter { it.key.startsWith("data-tracking") }.joinToString(" ") { "${it.key}=${it.value}" }
            AppLogger.i(TAG, "first tile attrs: $attrs")
        }
        fun episodes(articles: List<org.jsoup.nodes.Element>) = articles.filter { it.attr("data-tracking-tile-asset") == "episode" }.mapNotNull(::parseTile)
        val out = mergeDays(episodes(picks), episodes(listed)).distinctBy { it.url }
        AppLogger.i(TAG, "parseList: ${out.size} episodes, shows=${out.map { it.showName }.distinct().take(20)}")
        return out
    }

    /** [picks] at the start of their day in [listed]; their places within it come with their times ([inOrder]). */
    private fun mergeDays(picks: List<Episode>, listed: List<Episode>): List<Episode> =
        (picks + listed).sortedByDescending { it.date }

    private fun parseTile(a: org.jsoup.nodes.Element): Episode? {
        val url = a.selectFirst("a.img[href]")?.attr("abs:href")?.takeIf(::isEpisodeUrl) ?: return null
        val show = a.attr("data-tracking-tile-show-name").trim().ifEmpty { return null }
        val name = a.attr("data-tracking-tile-name").trim()
        val date = a.selectFirst("time.date")?.attr("datetime")?.take(10).orEmpty()

        // The tile may name its channel ("Markíza", "doma"…); a section heading ("Vyberáme pre Vás") is not one,
        // and a showName channelOf() can't recognise makes the show invisible in its tab. Normalise to a known
        // channel key, else fall back to Markíza (the programme mapping can still correct it later).
        val rawChannel = a.attr("data-tracking-tile-channel").trim()
        val channel = channelKey(rawChannel) ?: "markiza"

        return Episode(
            // news are called by their day alone
            title = if (name.isEmpty() || BARE_DATE.matches(name)) "$show $name".trim() else name,
            date = date, url = url, showName = "$channel:$show",
            durationSeconds = parseLength(a.selectFirst("time.duration")?.attr("datetime")),
            thumbnailUrl = a.selectFirst("img[data-src]")?.attr("data-src")?.takeIf { it.startsWith("http") }?.replace(PICTURE_SIZE, "/r959x532n/")
        )
    }

    /** [raw] as a Markíza channel key ("Markíza"/"MARKIZA" → "markiza"), or null when it names none. */
    private fun channelKey(raw: String): String? {
        if (raw.isBlank()) return null
        fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").trim()
        val n = norm(raw)
        return MARKIZA_CHANNELS.firstOrNull { it.key == n || norm(it.label) == n }?.key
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
        AppLogger.i(TAG, "resolveM3u8: fetching episode page $episodeUrl")
        val episodeHtml = getPatiently(episodeUrl)
        AppLogger.i(TAG, "resolveM3u8: episode HTML ${episodeHtml.length} chars")
        val player = parsePlayer(episodeHtml) ?: throw Exception("Markíza túto epizódu už nemá")
        AppLogger.i(TAG, "resolveM3u8: player URL $player")
        val embedHtml = getPatiently("$player?autoplay=any")
        AppLogger.i(TAG, "resolveM3u8: embed HTML ${embedHtml.length} chars")
        // Debug: dump embed HTML to see what's there
        if (embedHtml.length < 5000) {
            AppLogger.w(TAG, "=== EMBED HTML DUMP ===")
            AppLogger.w(TAG, embedHtml)
            AppLogger.w(TAG, "=== END EMBED HTML ===")
        }
        if ("not available in your country" in embedHtml) throw Exception("Toto video je dostupné len na Slovensku")
        val stream = parseStream(embedHtml) ?: throw Exception("Markíza video tejto epizódy neponúka")
        AppLogger.i(TAG, "resolveM3u8: stream $stream")
        stream
    }
}