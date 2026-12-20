@file:Suppress("DEPRECATION")

package com.ta3.downloader

import android.content.Context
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
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * markiza.sk: "Najnovšie celé epizódy" (https://www.markiza.sk/videa/cele-epizody), newest broadcast first, and the
 * streams of its episodes. Which channel each was on says [MarkizaProgramme]. Everything there plays without signing in and without a subscription.
 *
 * The central list only carries about two weeks of the daily flow, so weekly shows lose their older episodes there.
 * Those still sit free on their show pages, so the feed also merges the sister-channel pages (/klasik, /krimi, … —
 * their headline episodes) and every show page listed at /relacie ([fetchArchive]). Tiles the site marks for Voyo
 * (class `-voyo`, link to voyo.markiza.sk) are subscription, never merged.
 */
object MarkizaScraper {
    private const val TAG = "MarkizaScraper"
    const val BASE = "https://www.markiza.sk"
    private const val LIST = "$BASE/videa/cele-epizody"
    /** Which channel each episode was on, and when ([MarkizaProgramme]). */
    private const val PROGRAM = "$BASE/program"
    /** The whole list is this many pages at most, whatever the site says. */
    private const val MAX_PAGES = 30
    /** A quick check reads at most this many head pages of the list — new broadcasts land on the first of them. */
    private const val QUICK_MAX_PAGES = 3
    private const val FRESH_MS = 10 * 60_000L
    /** Every show the site lists (https://www.markiza.sk/relacie): the registry of the show pages in [fetchArchive]. */
    private const val INDEX = "$BASE/relacie"
    /** The show-page archive changes slowly (a weekly show adds an episode a week), so it is kept a day. */
    private const val ARCHIVE_FRESH_MS = 24 * 60 * 60_000L

    @Volatile private var archiveFile: File? = null
    fun init(context: Context) { archiveFile = File(context.filesDir, "markiza_archive.txt") }

    /** A show archive just read in this process. */
    @Volatile private var archiveMemory: Pair<Long, List<Episode>>? = null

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
     * within [FRESH_MS] it answers from memory, unless [force] (the channel page's sync button) re-reads the site and
     * the show archive at once. Throws when a page can't be read: a list with a hole would lose shows.
     * Channel and time come from the TV programme (/program, [enrich]); episodes it doesn't know keep the channel
     * the list tile named.
     */
    suspend fun fetchNewest(onFirst: suspend (List<Episode>) -> Unit = {}, force: Boolean = false): List<Episode> = withContext(Dispatchers.IO) {
        loading.withLock {
            if (!force) last?.takeIf { System.currentTimeMillis() - it.first < FRESH_MS }?.let { return@withLock it.second }
            val html = getPatiently(LIST)
            val first = parseList(html, withPicks = true)
            if (first.isEmpty()) throw Exception("No episodes on $LIST")
            val pages = parsePageCount(html).coerceAtMost(MAX_PAGES)
            if (pages > 1) onFirst(enrich(first))
            val gate = Semaphore(3)
            val rest = coroutineScope {
                (2..pages).map { n -> async { gate.withPermit { parseList(getPatiently("$LIST/strana-$n"), withPicks = false) } } }.awaitAll()
            }
            // The channel pages and the show-page archive only ever add episodes; a source that fails keeps the list.
            val extra = coroutineScope {
                val channels = async { gate.withPermit { runCatching { fetchChannelPages() }.getOrElse { AppLogger.w(TAG, "Channel pages failed: ${it.message}"); emptyList() } } }
                val archive = async { gate.withPermit { fetchArchive(force) } }
                channels.await() + archive.await()
            }
            // an episode added meanwhile pushes the others on to the next page; tomorrow's already-published episodes are not newest yet
            val merged = airedByNow((first + rest.flatten() + extra).distinctBy { it.url }).sortedByDescending { it.date }
            // the channel page that headlines an episode is authoritative for it: once the programme has settled
            // each episode's channel, its headline place (and that page's date for it) apply within that channel only
            val headlineByChannelId = extra.filter { it.channelRank != Int.MAX_VALUE && episodeIdOf(it.url) > 0 }
                .groupBy { channelOf(it.showName)?.key to episodeIdOf(it.url) }
                .mapValues { (_, list) -> list.minByOrNull { it.channelRank }!! }
            val ranked = enrich(merged, forceProgramme = true).map { e ->
                val x = headlineByChannelId[channelOf(e.showName)?.key to episodeIdOf(e.url)] ?: return@map e
                e.copy(date = x.date.ifBlank { e.date }, channelRank = x.channelRank)
            }
            airedByNow(ranked).sortedByDescending { it.date }.also {
                AppLogger.i(TAG, "${it.size} episodes on $pages pages + ${extra.size} from channel/show pages (${merged.size} before enrichment)")
                last = System.currentTimeMillis() to it
            }
        }
    }

    /**
     * The quick check: only what broadcast since the episodes whose URLs are in [knownUrls] were last known.
     * Reads the head pages of [LIST] one by one and stops at the first page that holds nothing new (the overlap
     * with what is already known), at most [QUICK_MAX_PAGES]. No channel pages, no show archive, no other page of
     * the list than the head — that is the full sync's job; this is one or two requests. The new ones are enriched
     * (channel and time from the programme, which is cached for hours) and returned newest first; empty when
     * nothing is new, and empty without reading the site when [knownUrls] is empty (nothing to compare against —
     * the next full sync lays the baseline). [last] is kept current when a full list is already in memory, so a
     * quick find is not lost by the next [fetchNewest] inside its fresh window. Throws when the head page can't
     * be read, so a failed check never looks like "nothing new".
     */
    suspend fun fetchLatest(knownUrls: Set<String>, onProgress: (Float) -> Unit = {}): List<Episode> = withContext(Dispatchers.IO) {
        if (knownUrls.isEmpty()) return@withContext emptyList()
        loading.withLock {
            val pages = mutableListOf<List<Episode>>()
            var fresh: List<Episode> = emptyList()
            for (n in 1..QUICK_MAX_PAGES) {
                val html = getPatiently(if (n == 1) LIST else "$LIST/strana-$n")
                val page = parseList(html, withPicks = n == 1)
                if (page.isEmpty()) throw Exception("No episodes on $LIST (page $n)")
                pages += page
                onProgress((0.3f * pages.size).coerceAtMost(0.85f))
                fresh = newSince(pages, knownUrls)
                if (page.none { it.url !in knownUrls }) break
            }
            onProgress(0.9f)
            fresh = airedByNow(fresh)
            if (fresh.isEmpty()) {
                AppLogger.i(TAG, "quick check: nothing new (${pages.size} page(s) read)")
                return@withLock emptyList()
            }
            val enriched = enrich(fresh).distinctBy { it.url to it.showName }.sortedByDescending { it.date }
            AppLogger.i(TAG, "quick check: ${enriched.size} new episode(s) from ${pages.size} page(s)")
            last?.let { (at, known) ->
                val merged = (enriched + known).distinctBy { it.url to it.showName }
                last = System.currentTimeMillis() to merged
            }
            enriched
        }
    }

    /**
     * What the head [pages] hold that [knownUrls] doesn't, page by page: pages after the first one with nothing
     * unseen in it are not looked at (everything older was already known when that was the head). Empty when
     * [knownUrls] is empty — with no baseline every old episode would count as new.
     */
    internal fun newSince(pages: List<List<Episode>>, knownUrls: Set<String>): List<Episode> {
        if (knownUrls.isEmpty()) return emptyList()
        val out = mutableListOf<Episode>()
        for (page in pages) {
            val fresh = page.filter { it.url !in knownUrls }
            out += fresh
            if (fresh.isEmpty()) break
        }
        return out.distinctBy { it.url }
    }

    /** The TV programme page, kept on the phone and read again when old (or [force]d); falls back to the WebView when Cloudflare blocks it. */
    internal suspend fun programme(force: Boolean = false): MarkizaProgramme =
        MarkizaProgramme.get({ get(PROGRAM).also(::logProgramme) }, force)

    /**
     * Each episode's channel and broadcast time from the TV programme. Never throws the list away: when the
     * programme can't be read, the episodes keep the channel their tile named (Markíza when it named none).
     */
    private suspend fun enrich(episodes: List<Episode>, forceProgramme: Boolean = false): List<Episode> {
        if (episodes.isEmpty()) return episodes
        return try {
            val programme = programme(forceProgramme)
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

    /**
     * The page's own order, day by day: the main list first in its document order, then the picks the site puts
     * on top (they are not part of the list itself). The stable date sort keeps each section's order within its day.
     */
    private fun mergeDays(picks: List<Episode>, listed: List<Episode>): List<Episode> =
        (listed + picks).sortedByDescending { it.date }

    /**
     * The free episodes of one sister-channel page (https://www.markiza.sk/klasik and the like), first page only:
     * its later pages paginate the site's articles, not episodes. The page's own headline carousel is the unnamed
     * section — those tiles are that channel's; the catch-up sections further down ("Nestihli ste v TV", "Posledná
     * šanca vidieť") are the same on every page and name no channel. Voyo tiles never pass [parseTile].
     */
    internal fun parseChannelPage(html: String, channel: String): List<Episode> {
        val doc = Jsoup.parse(html, BASE)
        var headline = 0
        val out = doc.select("article[data-tracking-tile-asset=episode]").mapNotNull { a ->
            val isHeadline = sectionNameOf(a).isEmpty()
            val ep = parseTile(a, defaultChannel = if (isHeadline) channel else "markiza") ?: return@mapNotNull null
            // only the headline carousel's places rank (among themselves); the shared catch-up rails are the central list's business
            if (isHeadline) ep.copy(channelRank = headline++) else ep
        }.distinctBy { it.url }
        AppLogger.i(TAG, "parseChannelPage($channel): ${out.size} episodes")
        return out
    }

    /**
     * One show's page (https://www.markiza.sk/relacie/<show>): the free episodes of its own newest list,
     * "Najnovšie videá …". Every other section there is recommendations, catch-up or Voyo and is left out;
     * [parseTile] already drops the Voyo tiles inside the list itself.
     */
    internal fun parseShowPage(html: String): List<Episode> {
        val doc = Jsoup.parse(html, BASE)
        val out = doc.select("article[data-tracking-tile-asset=episode]")
            .filter { sectionNameOf(it).startsWith("Najnovšie videá") }
            .mapNotNull { parseTile(it) }.distinctBy { it.url }
        AppLogger.i(TAG, "parseShowPage: ${out.size} episodes")
        return out
    }

    /** The address of every show at [INDEX], as its slug, in the order the site lists them. */
    internal fun parseShowSlugs(html: String): List<String> {
        val doc = Jsoup.parse(html, BASE)
        val slug = Regex("""/relacie/([a-z0-9-]+)/?$""")
        return doc.select("a[data-tracking-tile-asset=show][href]")
            .mapNotNull { slug.find(it.attr("abs:href"))?.groupValues?.get(1) }.distinct()
    }

    /** The sister-channel pages (all but Markíza itself, which has none). A page that fails adds nothing. */
    private suspend fun fetchChannelPages(): List<Episode> = coroutineScope {
        val gate = Semaphore(3)
        MARKIZA_CHANNELS.filter { it.key != "markiza" }.map { ch ->
            async {
                gate.withPermit {
                    runCatching { parseChannelPage(getPatiently("$BASE/${ch.key}"), ch.key) }
                        .onFailure { AppLogger.w(TAG, "Channel page ${ch.key} failed: ${it.message}") }
                        .getOrDefault(emptyList())
                }
            }
        }.awaitAll().flatten()
    }

    /**
     * Every show's newest free episodes, from the show pages [INDEX] lists — the archive the central list loses
     * weekly shows from. Kept on the phone for [ARCHIVE_FRESH_MS] (the site is read again only when it is older);
     * an old copy beats none when the site fails, and never throws: [fetchNewest] keeps the central list without it.
     */
    private suspend fun fetchArchive(force: Boolean = false): List<Episode> {
        val now = System.currentTimeMillis()
        if (!force) archiveMemory?.takeIf { now - it.first in 0 until ARCHIVE_FRESH_MS }?.let { return it.second }
        val f = archiveFile
        val kept = f?.takeIf { it.exists() }?.let { runCatching { archiveFromText(it.readText()) }.getOrNull() }?.takeIf { it.isNotEmpty() }
        if (!force && kept != null && now - f.lastModified() in 0 until ARCHIVE_FRESH_MS) {
            archiveMemory = now to kept
            return kept
        }
        return try {
            val slugs = parseShowSlugs(getPatiently(INDEX))
            if (slugs.isEmpty()) throw Exception("No shows at $INDEX")
            val gate = Semaphore(3)
            val episodes = coroutineScope {
                slugs.map { slug ->
                    async {
                        gate.withPermit {
                            runCatching { parseShowPage(getPatiently("$BASE/relacie/$slug", tries = 2)) }
                                .onFailure { AppLogger.w(TAG, "Show page $slug failed: ${it.message}") }
                                .getOrDefault(emptyList())
                        }
                    }
                }.awaitAll().flatten()
            }.distinctBy { it.url }
            if (episodes.isEmpty()) throw Exception("No episodes in the show archive")
            f?.writeText(archiveToText(episodes))
            archiveMemory = System.currentTimeMillis() to episodes
            AppLogger.i(TAG, "archive: ${episodes.size} episodes from ${slugs.size} shows")
            episodes
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "Show archive not read, keeping the kept copy: ${e.message}")
            kept ?: emptyList()
        }
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")
    private fun unesc(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) {
                out.append(when (s[i + 1]) { 'n' -> '\n'; 't' -> '\t'; else -> s[i + 1] })
                i += 2
            } else out.append(s[i++])
        }
        return out.toString()
    }

    internal fun archiveToText(episodes: List<Episode>) = episodes.joinToString("\n") { e ->
        listOf(e.title, e.date, e.url, e.showName, e.durationSeconds.toString(), e.thumbnailUrl.orEmpty()).joinToString("\t") { esc(it) }
    }

    internal fun archiveFromText(text: String): List<Episode> = text.lines().filter { it.isNotBlank() }.mapNotNull { line ->
        val p = line.split('\t').map(::unesc)
        if (p.size < 6) null else Episode(title = p[0], date = p[1], url = p[2], showName = p[3], durationSeconds = p[4].toIntOrNull() ?: 0, thumbnailUrl = p[5].ifEmpty { null })
    }

    /** The tracking name of the section holding [a] ("" when the site leaves the section unnamed, e.g. a channel's headline). */
    internal fun sectionNameOf(a: org.jsoup.nodes.Element): String =
        a.closest("[data-tracking-section-name]")?.attr("data-tracking-section-name") ?: ""

    /**
     * [defaultChannel] is the channel of the page the tile was found on, used when the tile names none and the
     * caller knows the tile is that channel's own (a channel page's headline); the programme mapping can still
     * correct it later. Tiles the site marks for Voyo — class `-voyo`, or in a Voyo section, linking off to
     * voyo.markiza.sk — are subscription, never episodes of the free feed. Nor is one about to go away, whose
     * date is the day it goes.
     */
    private fun parseTile(a: org.jsoup.nodes.Element, defaultChannel: String = "markiza"): Episode? {
        if (a.className().split(Regex("\\s+")).any { it.contains("voyo", ignoreCase = true) }) return null
        if (sectionNameOf(a).contains("Voyo")) return null
        val url = a.selectFirst("a.img[href]")?.attr("abs:href")?.takeIf(::isEpisodeUrl) ?: return null
        val show = a.attr("data-tracking-tile-show-name").trim().ifEmpty { return null }
        val name = a.attr("data-tracking-tile-name").trim()
        // "Posledná šanca vidieť": the tile says when an old episode goes away ("2026-12-20 19:00:00", "Ešte 4 hodiny"), not
        // when it was on; every other tile names a day alone
        val day = a.selectFirst("time.date")
        if (day != null && (':' in day.attr("datetime") || day.text().trim().startsWith("Ešte"))) return null
        val date = day?.attr("datetime")?.take(10).orEmpty()

        // The tile may name its channel ("Markíza", "doma"…); a section heading ("Vyberáme pre Vás") is not one,
        // and a showName channelOf() can't recognise makes the show invisible in its tab. Normalise to a known
        // channel key, else fall back to Markíza (the programme mapping can still correct it later).
        val rawChannel = a.attr("data-tracking-tile-channel").trim()
        val channel = channelKey(rawChannel) ?: defaultChannel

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
    private val AIRED_AT = Regex("""Odvysielané\s*<time datetime="(\d{4}-\d{2}-\d{2})[ T](\d{2}:\d{2})""")

    /** The broadcast time (HH:MM) an episode's page names for [date]: the "Odvysielané" element first, else the upload datetime. */
    internal fun parseTime(html: String, date: String): String {
        AIRED_AT.find(html)?.destructured?.let { (day, time) -> if (day == date) return time }
        return BROADCAST.find(html)?.destructured?.let { (day, time) -> if (day == date && time != "00:00") time else "" } ?: ""
    }

    /**
     * For [BroadcastTimes]. Through [get] (with its WebView fallback), not a plain HTTP client: episode pages
     * answer plain clients with a Cloudflare 403 even when the list pages pass, which left most times unfound.
     */
    suspend fun fetchTime(episode: Episode): String = try {
        parseTime(get(episode.url), episode.date)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        ""
    }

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