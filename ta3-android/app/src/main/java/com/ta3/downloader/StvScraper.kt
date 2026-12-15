package com.ta3.downloader

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonObject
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
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * stvr.sk: the whole free archive (https://www.stvr.sk/televizia/archiv), newest episode of every show of its
 * channels (Jednotka, Dvojka, :24, Šport — [StvScraper.parseArchiveFilters] reads them and the archive's letters
 * from the page itself), and the episodes of one show from its calendar.
 */
object StvScraper {

    const val BASE = "https://www.stvr.sk"
    private const val TAG = "StvScraper"
    private const val ARCHIVE_PAGE = "$BASE/televizia/archiv"
    private const val FEED_FRESH_MS = 10 * 60_000L
    /** The discovered archive changes slowly, so it is kept a day (like Markíza's). */
    private const val ARCHIVE_FRESH_MS = 24 * 60 * 60_000L
    /** How many months back a discovered episode's date is looked for in its show's calendar. */
    private const val DATE_MONTHS = 3

    @Volatile private var archiveFile: File? = null
    fun init(context: Context) { archiveFile = File(context.filesDir, "stvr_archive.txt") }

    /** An archive just read in this process. */
    @Volatile private var archiveMemory: Pair<Long, List<Episode>>? = null
    private val loading = Mutex()
    @Volatile private var last: Pair<Long, List<Episode>>? = null

    /** Show name (as in [Episode.showName]) -> its series id in /televizia/archiv/<id>: a show page's address. */
    private val seriesIdByShowName = ConcurrentHashMap<String, String>()

    internal fun seriesIdFor(showName: String): String? = seriesIdByShowName[showName]

    internal fun seriesIdIn(episodeUrl: String): String? =
        Regex("""televizia/archiv/(\d+)/\d+""").find(episodeUrl)?.groupValues?.get(1)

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

    /** The archive's server fails now and then for a moment, then answers. */
    private suspend fun getPatiently(url: String, tries: Int = 2): String {
        for (n in 1 until tries) try { return get(url) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            AppLogger.w(TAG, "Try $n: ${e.message}")
            delay(n * 1000L)
        }
        return get(url)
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

    /** For [BroadcastTimes]. The embedded player page that names the picture has no time, so this is a page of its own. */
    internal suspend fun fetchTime(episode: Episode): String =
        BroadcastTimes.page(client, episode.url, UA)?.let { parseTime(it, episode.date) } ?: ""

    /** The length ("PT51M0S") in the episode page's VideoObject, in seconds; 0 when it has none. */
    internal fun parseDuration(html: String): Int {
        val m = Regex(""""duration"\s*:\s*"PT(?:(\d+)H)?\s*(?:(\d+)M)?\s*(?:(\d+)S)?"""").find(html) ?: return 0
        val (h, min, s) = m.destructured
        return (h.toIntOrNull() ?: 0) * 3600 + (min.toIntOrNull() ?: 0) * 60 + (s.toIntOrNull() ?: 0)
    }

    /** For [ShowChannel.durationOf]: the same episode page as [fetchTime], for its length. */
    internal suspend fun fetchDuration(episode: Episode): Int = try {
        BroadcastTimes.page(client, episode.url, UA)?.let { parseDuration(it) } ?: 0
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        0
    }

    // ─── The whole archive (the feed) ──────────────────────────────────────────

    /** What the archive page itself says: where its list is loaded from, its channels and its letters. */
    internal data class ArchiveFilters(
        /** Where a filtered list comes from ("/chunk/tv-archiv"), as the page names it. */
        val chunkUrl: String,
        /** The page's own base params for that list ("charindex=001:008&path_url=televizia/archiv"). */
        val baseParams: String,
        /** (the site's channel value, its name) for every channel button: ("1", "Jednotka") and the like. */
        val channels: List<Pair<String, String>>,
        /** Every letter button's value ("9" for 0-9, then a-z), in the page's order. */
        val letters: List<String>
    )

    internal fun parseArchiveFilters(html: String): ArchiveFilters? {
        val doc = Jsoup.parse(html, BASE)
        val results = doc.selectFirst("#tv-archiv-results") ?: return null
        fun labelOf(b: org.jsoup.nodes.Element): String =
            b.attr("aria-label").removePrefix("Zobraziť: ").ifBlank { b.attr("data-datalayer-item") }.trim()
        val channels = doc.select("[data-archive-filter=ch] [data-filter-value]")
            .map { it.attr("data-filter-value") to labelOf(it) }
            .filter { it.first.isNotEmpty() }.distinctBy { it.first }
        val letters = doc.select("[data-archive-filter=l] [data-filter-value]")
            .map { it.attr("data-filter-value") }.filter { it.isNotEmpty() }.distinct()
        return ArchiveFilters(
            chunkUrl = results.attr("data-chunk-url").ifEmpty { "/chunk/tv-archiv" },
            baseParams = results.attr("data-chunk-base-params"),
            channels = channels,
            letters = letters
        )
    }

    /**
     * One chunk of the archive list for [channel]: its shows, each with its newest episode. A tile's link is that
     * episode, its name the show's; the date is not in the tile ([enrichDates] looks it up in the show's calendar).
     */
    internal fun parseChunkItems(html: String, channel: StvrChannel): List<Episode> {
        val doc = Jsoup.parse(html, BASE)
        return doc.select("[data-list-item][data-series-id]").mapNotNull { item ->
            val a = item.selectFirst("a[href]") ?: return@mapNotNull null
            val url = a.attr("abs:href").takeIf(::isEpisodeUrl) ?: return@mapNotNull null
            val title = a.attr("data-item-name").ifBlank { item.selectFirst("h3")?.text().orEmpty() }.trim()
            if (title.isEmpty()) return@mapNotNull null
            val showName = channel.showName(title)
            seriesIdByShowName[showName] = item.attr("data-series-id")
            Episode(
                title = title, date = "", url = url, showName = showName,
                thumbnailUrl = item.selectFirst("img[src]")?.attr("src")?.takeIf { it.startsWith("http") }
            )
        }.distinctBy { it.url }
    }

    /**
     * Every show of every channel, newest first: the archive page's own filters ([parseArchiveFilters]) give the
     * channels and letters, and each (channel, letter) chunk lists that channel's shows under that letter.
     * [onFirst] gets the kept copy at once when there is one. Asked again within [FEED_FRESH_MS] it answers from
     * memory; the discovered archive is kept on the phone for [ARCHIVE_FRESH_MS] unless [force] (the channel
     * page's sync button) re-reads the site. A failing read keeps the kept copy; with none it throws.
     */
    suspend fun fetchNewest(onFirst: suspend (List<Episode>) -> Unit = {}, force: Boolean = false): List<Episode> = withContext(Dispatchers.IO) {
        loading.withLock {
            val now = System.currentTimeMillis()
            if (!force) {
                last?.takeIf { now - it.first in 0 until FEED_FRESH_MS }?.let { return@withLock it.second }
                archiveMemory?.takeIf { now - it.first in 0 until ARCHIVE_FRESH_MS }?.let {
                    last = now to it.second
                    return@withLock it.second
                }
            }
            val f = archiveFile
            val kept = f?.takeIf { it.exists() }?.let { runCatching { archiveFromText(it.readText()) }.getOrNull() }?.takeIf { it.isNotEmpty() }
            if (!force && kept != null && f?.let { now - it.lastModified() in 0 until ARCHIVE_FRESH_MS } == true) {
                archiveMemory = now to kept
                last = now to kept
                return@withLock kept
            }
            if (kept != null) onFirst(kept)
            try {
                val fresh = discover()
                f?.writeText(archiveToText(fresh))
                val readAt = System.currentTimeMillis()
                archiveMemory = readAt to fresh
                last = readAt to fresh
                fresh
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w(TAG, "Archive not read, keeping the kept copy: ${e.message}")
                kept ?: throw e
            }
        }
    }

    /** The site read itself: every channel's every letter, then each episode's date from its show's calendar. */
    private suspend fun discover(): List<Episode> {
        val dated = enrichDates(chunkSnapshot())
        AppLogger.i(TAG, "archive: ${dated.size} episodes, ${dated.count { it.date.isNotEmpty() }} dated")
        return dated.sortedByDescending { it.date }
    }

    /** Every channel's every letter: each show's newest episode as the archive lists it now, without dates. [onProgress] follows the chunks as they land (0 to 0.8). */
    private suspend fun chunkSnapshot(onProgress: (Float) -> Unit = {}): List<Episode> {
        val filters = parseArchiveFilters(getPatiently(ARCHIVE_PAGE))
            ?: throw Exception("No archive filters on $ARCHIVE_PAGE")
        val channels = filters.channels.mapNotNull { (id, label) ->
            STVR_CHANNELS.firstOrNull { it.siteId == id || it.label == label }?.let { it to id }
        }.ifEmpty { STVR_CHANNELS.map { it to it.siteId } }
        val letters = filters.letters.ifEmpty { listOf("9") + ('a'..'z').map { it.toString() } }
        val chunkBase = if (filters.chunkUrl.startsWith("http")) filters.chunkUrl else "$BASE${filters.chunkUrl}"
        val reads = channels.size * letters.size
        AppLogger.i(TAG, "discover: ${channels.size} channels x ${letters.size} letters = $reads chunk reads")
        val gate = Semaphore(6)
        val completed = java.util.concurrent.atomic.AtomicInteger()
        val found = coroutineScope {
            channels.flatMap { (channel, id) ->
                letters.map { letter ->
                    async {
                        val items = gate.withPermit {
                            runCatching {
                                parseChunkItems(getPatiently("$chunkBase?${filters.baseParams}&ch=$id&l=$letter"), channel)
                            }.onFailure { AppLogger.w(TAG, "Chunk ${channel.key}/$letter failed: ${it.message}") }
                                .getOrDefault(emptyList())
                        }
                        val done = completed.incrementAndGet()
                        if (done % 6 == 0 || done == reads) onProgress(done.toFloat() / reads * 0.8f)
                        items
                    }
                }
            }.awaitAll().flatten()
        }
        return found.distinctBy { it.showName to it.url }.also {
            if (it.isEmpty()) throw Exception("No shows in the STVR archive")
        }
    }

    /**
     * The quick check: the chunks again, but only what changed since [known] — shows whose newest episode is a
     * different address than the known one, and shows not known yet. Their dates are looked up (the changed shows
     * only); the rest keep the dates the full discovery gave them. The merged snapshot is also written over the
     * kept archive copy (its age is preserved, so a removed show still ages out at the next full discovery).
     * Empty when nothing changed, and empty without reading the site when [known] is empty. Throws when the
     * archive can't be read, so a failed check never looks like "nothing new".
     */
    suspend fun fetchChanged(known: List<Episode>, onProgress: (Float) -> Unit = {}): List<Episode> = withContext(Dispatchers.IO) {
        if (known.isEmpty()) return@withContext emptyList()
        loading.withLock {
            val changed = changedSince(chunkSnapshot(onProgress), known.associateBy { it.showName }.mapValues { it.value.url })
            if (changed.isEmpty()) {
                AppLogger.i(TAG, "quick check: no show has a newer episode")
                onProgress(1f)
                return@withLock emptyList()
            }
            val enriched = enrichDates(changed, onProgress)
            onProgress(0.95f)
            AppLogger.i(TAG, "quick check: ${enriched.size} show(s) with a newer episode")
            val replaced = enriched.map { it.showName }.toSet()
            val merged = (enriched + known.filter { it.showName !in replaced }).sortedByDescending { it.date }
            archiveFile?.let { f ->
                val age = f.lastModified()
                f.writeText(archiveToText(merged))
                if (age > 0) f.setLastModified(age)
            }
            archiveMemory?.let { (at, _) -> archiveMemory = at to merged }
            last?.let { (at, _) -> last = at to merged }
            enriched
        }
    }

    /** The snapshot's episodes that are new for their show (a different address, or a show not known yet). */
    internal fun changedSince(snapshot: List<Episode>, knownUrlByShow: Map<String, String>): List<Episode> =
        snapshot.filter { knownUrlByShow[it.showName] != it.url }

    /**
     * The broadcast date of each episode from its show's calendar: walk back [DATE_MONTHS] months from now, a month
     * at a time for the shows still unresolved. One whose episode is older keeps no date (it sorts last).
     */
    private suspend fun enrichDates(episodes: List<Episode>, onProgress: (Float) -> Unit = {}): List<Episode> = coroutineScope {
        val bySeries = episodes.groupBy { seriesIdIn(it.url) }
        val dates = ConcurrentHashMap<String, String>() // episode url -> date
        val gate = Semaphore(6)
        val cal = Calendar.getInstance()
        var unresolved = bySeries.keys.filterNotNull().toSet()
        for (offset in 0 until DATE_MONTHS) {
            if (unresolved.isEmpty()) break
            val year = cal.get(Calendar.YEAR)
            val month = cal.get(Calendar.MONTH) + 1
            val found = coroutineScope {
                unresolved.map { sid ->
                    async {
                        gate.withPermit {
                            sid to runCatching { parseCalendarLinks(calendarHtml(sid, year, month), sid, year, month) }
                                .onFailure { AppLogger.w(TAG, "Calendar $sid $year-$month failed: ${it.message}") }
                                .getOrDefault(emptyMap())
                        }
                    }
                }.awaitAll()
            }
            for ((sid, links) in found) {
                bySeries[sid].orEmpty().forEach { e ->
                    val epId = e.url.substringAfterLast("/")
                    if (epId in links) dates[e.url] = links.getValue(epId)
                }
            }
            unresolved = unresolved.filter { sid -> bySeries[sid].orEmpty().none { dates.containsKey(it.url) } }.toSet()
            onProgress(0.8f + 0.15f * ((offset + 1) / DATE_MONTHS.toFloat()))
            cal.add(Calendar.MONTH, -1)
        }
        episodes.map { e ->
            val date = dates[e.url] ?: return@map e
            e.copy(date = date, title = if (e.title.endsWith(date)) e.title else "${e.title} – $date")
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
            .also { e -> seriesIdIn(e.url)?.let { seriesIdByShowName[e.showName] = it } }
    }

    // ─── One show's episodes (its calendar) ────────────────────────────────────

    /** The calendar HTML of one month of one series, from its snippet JSON. */
    private fun calendarHtml(seriesId: String, year: Int, month: Int): String {
        val rawJson = get("https://www.stvr.sk/json/snippet_archive_series_calendar.json?id=$seriesId&m=$year-$month")
        return try {
            gson.fromJson(rawJson, JsonObject::class.java).getAsJsonObject("snippets")
                ?.get("snippet-calendar-calendar")?.asString ?: ""
        } catch (e: Exception) {
            rawJson // the response was the HTML itself
        }
    }

    /** Episode id -> its date ("yyyy-MM-dd") in one month's calendar HTML. */
    internal fun parseCalendarLinks(calHtml: String, seriesId: String, year: Int, month: Int): Map<String, String> {
        val linkRegex = Regex(
            """href=['"/]+televizia/archiv/$seriesId/(\d+)['">\s][^>]*>(\d+)<""",
            RegexOption.IGNORE_CASE
        )
        val monthStr = month.toString().padStart(2, '0')
        return linkRegex.findAll(calHtml).associate {
            it.groupValues[1] to "$year-$monthStr-${it.groupValues[2].padStart(2, '0')}"
        }
    }

    /** The broadcast date ("yyyy-MM-dd") an episode page names, or null when it names none. */
    internal fun parseAiredDate(episodeHtml: String): String? {
        val aired = Jsoup.parse(episodeHtml).select("article.episode__info .episode__meta p")
            .firstNotNullOfOrNull { AIRED.find(it.text().trim()) } ?: return null
        val (day, month, year) = aired.destructured
        return "$year-${month.padStart(2, '0')}-${day.padStart(2, '0')}"
    }

    suspend fun fetchEpisodes(show: Show, maxPages: Int = 5): List<Episode> =
        fetchEpisodes(show.name, show.displayName, show.url.substringAfterLast("/"), maxPages)

    /**
     * [maxPages] months of [seriesId]'s calendar back from now, newest first: one episode a day a show aired.
     * A month that can't be read is skipped (an old show's calendar is not one hole in the list).
     *
     * [latest] is the show's newest episode as the archive lists it: a show that ended before the window would
     * otherwise come back empty (its hero still plays [latest]). When it is missing, its own page says when it was
     * broadcast, and that month and the [maxPages] before it are read too; when even that fails, [latest] itself
     * joins the list.
     */
    suspend fun fetchEpisodes(showName: String, displayName: String, seriesId: String, maxPages: Int = 5, latest: Episode? = null): List<Episode> = withContext(Dispatchers.IO) {
        seriesIdByShowName[showName] = seriesId
        val episodes = mutableListOf<Episode>()

        fun readMonths(from: Calendar, count: Int) {
            val cal = from.clone() as Calendar
            repeat(count) {
                val year = cal.get(Calendar.YEAR)
                val month = cal.get(Calendar.MONTH) + 1 // 1-indexed
                val links = try {
                    parseCalendarLinks(calendarHtml(seriesId, year, month), seriesId, year, month)
                } catch (e: Exception) {
                    emptyMap()
                }
                for ((episodeId, dateStr) in links) {
                    episodes.add(
                        Episode(
                            title = "$displayName – $dateStr",
                            date = dateStr,
                            time = "",
                            url = "https://www.stvr.sk/televizia/archiv/$seriesId/$episodeId",
                            showName = showName
                        )
                    )
                }
                cal.add(Calendar.MONTH, -1)
            }
        }

        readMonths(Calendar.getInstance(), maxPages)

        if (latest != null && episodes.none { it.url == latest.url }) {
            val aired = try { parseAiredDate(get(latest.url)) } catch (e: Exception) { null }
            if (aired != null) {
                val from = Calendar.getInstance().apply {
                    set(aired.substring(0, 4).toInt(), aired.substring(5, 7).toInt() - 1, 1)
                }
                runCatching { readMonths(from, maxPages) }
            }
            if (episodes.none { it.url == latest.url }) episodes.add(latest)
        }

        withAvailable(episodes.distinctBy { it.url }.sortedByDescending { it.date })
    }

    /** Episode address -> whether the site still has its video. A licence expiry takes it off the site but not off the calendar. */
    private val availabilityCache = ConcurrentHashMap<String, Boolean>()

    /** The stream addresses in an archive5f answer; empty when the site has taken the video away (only our address comes back). */
    internal fun parseClipSources(jsonStr: String): List<String> = try {
        val clip = gson.fromJson(jsonStr, JsonObject::class.java).getAsJsonObject("clip") ?: return emptyList()
        val sources = clip.getAsJsonArray("sources") ?: return emptyList()
        sources.mapNotNull { runCatching { it.asJsonObject.get("src")?.asString }.getOrNull() }
    } catch (e: Exception) {
        emptyList()
    }

    /**
     * [episodes] the site still has (its stream list answers). Checked a few at a time and remembered for this
     * process, so opening the show again asks nothing. One that can't be checked (a failed read) stays in the list.
     */
    private suspend fun withAvailable(episodes: List<Episode>): List<Episode> = coroutineScope {
        val gate = Semaphore(6)
        val alive = episodes.map { ep ->
            async {
                availabilityCache[ep.url] ?: gate.withPermit {
                    val episodeId = ep.url.substringAfterLast("/").substringBefore("?")
                    runCatching { parseClipSources(get("https://www.stvr.sk/json/archive5f.json?id=$episodeId")).isNotEmpty() }
                        .onSuccess { availabilityCache[ep.url] = it }
                        .getOrDefault(true)
                }
            }
        }.awaitAll()
        episodes.filterIndexed { i, _ -> alive[i] }.also {
            if (it.size != episodes.size) AppLogger.i(TAG, "${episodes.size - it.size} of ${episodes.size} episodes are no longer on the site")
        }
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

        // the site answers with only our address when the video is gone (its licence ran out)
        parseClipSources(jsonStr).firstOrNull()
            ?: throw Exception("Video už nie je k dispozícii z licenčných dôvodov")
    }
}
