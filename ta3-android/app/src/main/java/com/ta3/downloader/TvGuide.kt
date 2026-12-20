package com.ta3.downloader

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * One programme of a channel. [start] and [end] are epoch milliseconds. [picture] is an address, or null where the source gives none
 * (TA3). [internetOff]: STVR says the programme is not to be had on the internet (`"internet":"N"`); the stream then plays a slate
 * instead. Only STVR's programme that is on now carries it — its day list does not say — so a next one is never marked.
 */
data class Programme(
    val title: String,
    val start: Long,
    val end: Long,
    val picture: String? = null,
    val internetOff: Boolean = false
) {
    /** How far it has got, 0 to 1. */
    fun progress(now: Long): Float = if (end <= start) 0f else ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f)
}

/** What a channel shows now and what follows; either can be null (nothing known, or a gap in the programme). */
data class OnAir(val channel: LiveChannel, val now: Programme?, val next: Programme?)

/** What a source knows: programmes by [LiveChannel.key], by start, and what it looked up on the way (JOJ's channel numbers). */
internal data class Guide(val programmes: Map<String, List<Programme>> = emptyMap(), val ids: Map<String, String> = emptyMap())

internal interface GuideSource {
    val name: String
    /** The programmes of [channels] from the site, [kept] being what is known already. Throws when nothing could be read. */
    suspend fun read(channels: List<LiveChannel>, now: Long, kept: Guide): Guide
}

/**
 * What is on now and next for [LIVE_CHANNELS] (task 7's Naživo page). A day's programme is kept on the phone and read again only
 * when a channel has no current or no next programme in it — that is when the programme runs out or the day changes — and at
 * most every [TRY_MS] for a source. Without a network the kept copy answers.
 */
object TvGuide {
    private const val TAG = "TvGuide"
    private const val TRY_MS = 5 * 60_000L
    private val gson = Gson()
    private val sources: List<GuideSource> by lazy { LIVE_CHANNELS.map { it.guide }.distinct() }

    @Volatile private var dir: File? = null
    fun init(context: Context) { dir = File(context.filesDir, "tv_guide").apply { mkdirs() } }

    private val guides = HashMap<String, Guide>()
    private val tried = HashMap<String, Long>()
    private val locks = HashMap<String, Mutex>()

    @Synchronized private fun lockOf(name: String) = locks.getOrPut(name) { Mutex() }

    @Synchronized private fun guideOf(source: GuideSource): Guide = guides.getOrPut(source.name) {
        val f = dir?.let { File(it, "${source.name}.json") }
        f?.takeIf { it.exists() }?.let { runCatching { gson.fromJson(it.readText(), Guide::class.java) }.getOrNull() }
            ?.let { Guide(it.programmes ?: emptyMap(), it.ids ?: emptyMap()) } ?: Guide()
    }

    @Synchronized private fun keep(source: GuideSource, guide: Guide) {
        guides[source.name] = guide
        val d = dir ?: return
        runCatching {
            val tmp = File(d, "${source.name}.tmp")
            tmp.writeText(gson.toJson(guide))
            tmp.renameTo(File(d, "${source.name}.json"))
        }.onFailure { AppLogger.w(TAG, "Not kept: ${it.message}") }
    }

    /** What [source] looked up on the way and keeps ([Guide.ids]). */
    internal fun idsOf(source: GuideSource): Map<String, String> = guideOf(source).ids

    /** Keeps [ids] with what [source] knows, its programmes untouched. */
    @Synchronized internal fun keepIds(source: GuideSource, ids: Map<String, String>) = keep(source, guideOf(source).let { it.copy(ids = it.ids + ids) })

    /** What the phone knows now, no network: the answer to show at once. */
    fun cached(now: Long = System.currentTimeMillis()): List<OnAir> = LIVE_CHANNELS.map { ch ->
        val (cur, next) = pick(guideOf(ch.guide).programmes[ch.key], now)
        OnAir(ch, cur, next)
    }

    /**
     * Every channel's current and next programme in the Naživo order. Reads a source again only where a channel has no current or
     * no next programme; a failed read keeps what was there. Never throws on a network error.
     */
    suspend fun onAir(now: Long = System.currentTimeMillis()): List<OnAir> {
        coroutineScope {
            sources.map { s -> async { refresh(s, now) } }.awaitAll()
        }
        return cached(now)
    }

    /** When the answer next changes: the earliest end of a current programme. Ask again then. */
    fun changesAt(list: List<OnAir>): Long? = list.mapNotNull { it.now?.end }.minOrNull()

    private suspend fun refresh(source: GuideSource, now: Long) = lockOf(source.name).withLock {
        val channels = LIVE_CHANNELS.filter { it.guide === source }
        fun stale() = channels.any { ch -> pick(guideOf(source).programmes[ch.key], now).let { it.first == null || it.second == null } }
        if (!stale()) return@withLock
        val last = synchronized(this) { tried[source.name] ?: 0L }
        val clock = System.currentTimeMillis()
        if (clock - last in 0 until TRY_MS) return@withLock
        synchronized(this) { tried[source.name] = clock }
        try {
            val fresh = withContext(Dispatchers.IO) { source.read(channels, now, guideOf(source)) }
            keep(source, prune(fresh, now))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "${source.name} not read: ${e.message}")
        }
    }

    /** The first programme containing [now] (the later-starting one if two do), and the first that starts after it ends. */
    internal fun pick(list: List<Programme>?, now: Long): Pair<Programme?, Programme?> {
        if (list.isNullOrEmpty()) return null to null
        val cur = list.filter { it.start <= now && now < it.end }.maxByOrNull { it.start }
        val after = cur?.end ?: now
        val next = list.filter { it.start > now && it.start >= after }.minByOrNull { it.start }
        return cur to next
    }

    /** [old] and [new] as one list by start; of two with the same start the newer wins, unless it has no length and the older has. */
    internal fun merge(old: List<Programme>, new: List<Programme>): List<Programme> =
        (old + new).groupBy { it.start }.map { (_, l) -> l.lastOrNull { it.end > it.start } ?: l.last() }.sortedBy { it.start }

    private fun prune(g: Guide, now: Long): Guide {
        val from = now - 3 * 3_600_000L
        return g.copy(programmes = g.programmes.mapValues { (_, l) -> l.filter { maxOf(it.end, it.start) >= from } })
    }

    internal val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
    internal const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    internal fun get(url: String): String =
        client.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code} for $url")
            resp.body?.string() ?: ""
        }

    internal val zone: ZoneId = ZoneId.of("Europe/Bratislava")
}

/** www.ta3.com/program: a week of the channel's programme in one page, with the start and end of each. No pictures. */
internal object Ta3Guide : GuideSource {
    override val name = "ta3"
    private const val URL = "https://www.ta3.com/program"

    internal fun parse(html: String): List<Programme> = Jsoup.parse(html).select("li.program_item").mapNotNull { li ->
        val start = li.attr("data-timestart").toLongOrNull() ?: return@mapNotNull null
        val end = li.attr("data-timeend").toLongOrNull() ?: return@mapNotNull null
        val title = li.selectFirst(".program_name")?.text()?.trim().orEmpty()
        if (title.isEmpty() || end <= start) null else Programme(title, start * 1000, end * 1000)
    }.distinctBy { it.start }.sortedBy { it.start }

    override suspend fun read(channels: List<LiveChannel>, now: Long, kept: Guide): Guide {
        val list = parse(TvGuide.get(URL))
        if (list.isEmpty()) throw java.io.IOException("No programme on $URL")
        return kept.copy(programmes = kept.programmes + (channels.first().key to TvGuide.merge(kept.programmes[channels.first().key].orEmpty(), list)))
    }
}

/**
 * stvr.sk: what is on now comes with the stream's own answer (`json/live5f.json?c=<siteId>`: title, start, stop, picture and
 * `internet`), what follows from the day list (`televizia/program?date=`, every channel in one page).
 */
internal object StvrGuide : GuideSource {
    override val name = "stvr"
    private const val BASE = "https://www.stvr.sk"

    private val SUFFIX = Regex("""\s+-\s+od\s+\d{1,2}:\d{2}\s*$""")

    /** The programme on now from `live5f.json`; its title ends with " - od 22:01" (when it was joined), which is cut off. */
    internal fun parseLive(json: String): Programme? {
        val clip = Gson().fromJson(json, JsonObject::class.java)?.getAsJsonObject("clip") ?: return null
        fun text(k: String) = clip.get(k)?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        fun time(k: String) = runCatching { LocalDateTime.parse(text(k)).atZone(TvGuide.zone).toInstant().toEpochMilli() }.getOrNull()
        val start = time("dateTimeStart") ?: return null
        val end = time("dateTimeStop") ?: return null
        val title = text("title").replace(SUFFIX, "").ifBlank { text("titleorig") }
        if (title.isBlank() || end <= start) return null
        return Programme(title, start, end, text("image").ifBlank { null }, internetOff = text("internet") == "N")
    }

    /** The section's name in the page for a channel: "jednotka", "dvojka", "24", "sport" (the channel's key without "stvr"). */
    internal fun sectionOf(key: String) = key.removePrefix("stvr")

    /**
     * A day's list by section. It starts with the evening programme of the day before and ends on [date]'s last one, so the days are
     * counted back from the end: each time the clock jumps up going backwards, it is the day before. A programme ends where the next
     * starts; the last has no end here (end = start).
     */
    internal fun parseDay(html: String, date: LocalDate): Map<String, List<Programme>> {
        val out = LinkedHashMap<String, List<Programme>>()
        for (section in Jsoup.parse(html).select("section.tvp-channel")) {
            val name = section.classNames().firstOrNull { it.startsWith("tvp-channel--") }?.removePrefix("tvp-channel--") ?: continue
            class Card(val time: LocalTime, val title: String, val picture: String?)
            val cards = section.select("div.tvp-card[data-list-item]").mapNotNull { c ->
                val time = runCatching { LocalTime.parse(c.selectFirst(".tvp-card__time")?.text()?.trim().orEmpty().padStart(5, '0')) }.getOrNull()
                val title = c.selectFirst("a.tvp-card__title")?.text()?.trim().orEmpty()
                if (time == null || title.isEmpty()) null
                else Card(time, title, c.selectFirst(".tvp-card__media img")?.attr("src")?.takeIf { it.isNotBlank() })
            }
            var day = date
            val starts = ArrayList<Long>(cards.size)
            for (i in cards.indices.reversed()) {
                if (i < cards.lastIndex && cards[i].time > cards[i + 1].time) day = day.minusDays(1)
                starts.add(0, LocalDateTime.of(day, cards[i].time).atZone(TvGuide.zone).toInstant().toEpochMilli())
            }
            out[name] = cards.mapIndexed { i, c ->
                Programme(c.title, starts[i], starts.getOrNull(i + 1) ?: starts[i], c.picture)
            }
        }
        return out
    }

    /** [list] with [live] put in: it replaces what starts with it, and what it covers is dropped or cut short. */
    internal fun overlay(list: List<Programme>, live: Programme): List<Programme> {
        val others = list.filter { it.start != live.start && !(it.start > live.start && it.start < live.end) }
            .map { if (it.start < live.start && it.end > live.start) it.copy(end = live.start) else it }
        return (others + live).sortedBy { it.start }
    }

    override suspend fun read(channels: List<LiveChannel>, now: Long, kept: Guide): Guide = coroutineScope {
        val live = channels.map { ch ->
            async(Dispatchers.IO) { runCatching { parseLive(TvGuide.get("$BASE/json/live5f.json?c=${ch.guideId}")) }.getOrNull() }
        }.awaitAll()
        val book = HashMap(kept.programmes)
        fun overlayLive() = channels.forEachIndexed { i, ch -> live[i]?.let { book[ch.key] = overlay(book[ch.key].orEmpty(), it) } }
        fun missingNext() = channels.any { TvGuide.pick(book[it.key], now).second == null }
        overlayLive()
        var read = live.any { it != null }
        var date = Instant.ofEpochMilli(now).atZone(TvGuide.zone).toLocalDate()
        var tries = 0
        while (missingNext() && tries < 2) {
            val sections = runCatching { parseDay(TvGuide.get("$BASE/televizia/program?date=$date"), date) }.getOrNull() ?: break
            for (ch in channels) sections[sectionOf(ch.key)]?.let { book[ch.key] = TvGuide.merge(book[ch.key].orEmpty(), it); read = true }
            overlayLive()
            date = date.plusDays(1)
            tries++
        }
        if (!read) throw java.io.IOException("Nothing read from stvr.sk")
        kept.copy(programmes = book)
    }
}

/** markiza.sk/program through [MarkizaScraper.programme] (the Cloudflare fallback and the kept copy included): `slots` of the page. */
internal object MarkizaGuide : GuideSource {
    override val name = "markiza"

    override suspend fun read(channels: List<LiveChannel>, now: Long, kept: Guide): Guide {
        fun covers(p: MarkizaProgramme) = p.slots.any { it.start <= now && now < it.end }
        // the kept copy of the page has no slots (only a page read in this process does), and may be old
        var p = MarkizaScraper.programme(false)
        if (!covers(p)) p = MarkizaScraper.programme(true)
        if (p.slots.isEmpty()) throw java.io.IOException("No programme slots on markiza.sk")
        val by = p.slots.groupBy { it.channel }
        return kept.copy(programmes = kept.programmes + channels.associate { ch ->
            ch.key to TvGuide.merge(kept.programmes[ch.key].orEmpty(), by[ch.guideId].orEmpty().map { Programme(it.title, it.start, it.end, it.image) })
        })
    }
}

/**
 * joj.sk: the channel numbers from the channels list of `/program` (matched by name), the day's programme from
 * `/api/v1/program/details?date=&channels=` (all channels, or only the asked ones: then 80 kB instead of 1 MB).
 */
internal object JojGuide : GuideSource {
    override val name = "joj"
    private const val BASE = "https://www.joj.sk"

    /** Channel name → number from the page's `<joj-program :data='{...,"channels":[{"id":"1","name":"JOJ",...}]}'>`. */
    internal fun parseChannels(html: String): Map<String, String> = channelField(html, "id")

    /** Channel name → its live stream's id at Tivio (`livestream_id` in the same list), for [LiveTv]. */
    internal fun parseStreams(html: String): Map<String, String> = channelField(html, "livestream_id")

    private fun channelField(html: String, field: String): Map<String, String> {
        val data = Jsoup.parse(html).selectFirst("joj-program")?.attr(":data").orEmpty()
        val channels = runCatching { Gson().fromJson(data, JsonObject::class.java).getAsJsonArray("channels") }.getOrNull() ?: return emptyMap()
        return channels.mapNotNull { it.asJsonObject }.mapNotNull { c ->
            val value = c.get(field)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
            val name = c.get("name")?.takeIf { it.isJsonPrimitive }?.asString
            if (value == null || name == null) null else name to value
        }.toMap()
    }

    /** The channel numbers and, under `live:<name>`, the live stream ids of the page: what [Guide.ids] keeps. */
    private fun idsOf(html: String) = parseChannels(html) + parseStreams(html).mapKeys { STREAM + it.key }
    private const val STREAM = "live:"

    /** The Tivio live stream id of the channel called [name] ("JOJ", "JOJ24"): kept with the programme, else read from `/program`. */
    internal fun streamOf(name: String): String {
        TvGuide.idsOf(this)[STREAM + name]?.let { return it }
        val ids = idsOf(TvGuide.get("$BASE/program"))
        TvGuide.keepIds(this, ids)
        return ids[STREAM + name] ?: throw java.io.IOException("No live stream for $name on joj.sk/program")
    }

    /** A day's answer: an object by channel number with the programmes (`title`, `start_at`, `end_at`, `image`) of each. */
    internal fun parseDetails(json: String): Map<String, List<Programme>> {
        val root = Gson().fromJson(json, JsonObject::class.java) ?: return emptyMap()
        return root.entrySet().filter { it.value.isJsonArray }.associate { (id, arr) ->
            id to arr.asJsonArray.mapNotNull { e ->
                val o = e.asJsonObject
                fun text(k: String) = o.get(k)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                fun time(k: String) = runCatching { java.time.OffsetDateTime.parse(text(k)).toInstant().toEpochMilli() }.getOrNull()
                val start = time("start_at"); val end = time("end_at"); val title = text("title").trim()
                if (start == null || end == null || end <= start || title.isEmpty()) null
                else Programme(title, start, end, text("image").ifBlank { null })
            }.distinctBy { it.start }
        }
    }

    override suspend fun read(channels: List<LiveChannel>, now: Long, kept: Guide): Guide {
        var ids = kept.ids
        if (channels.any { it.guideId !in ids || STREAM + it.guideId !in ids }) ids = idsOf(TvGuide.get("$BASE/program")).also {
            if (channels.none { c -> c.guideId in it }) throw java.io.IOException("No channels on joj.sk/program")
        }
        val local = Instant.ofEpochMilli(now).atZone(TvGuide.zone)
        // a day's list runs from about 05:00 to 05:45 the next morning
        val dates = listOfNotNull(if (local.hour < 7) local.toLocalDate().minusDays(1) else null, local.toLocalDate(),
            if (local.hour >= 20) local.toLocalDate().plusDays(1) else null)
        val wanted = channels.mapNotNull { ids[it.guideId] }.joinToString(",")
        val book = HashMap(kept.programmes)
        var read = false
        for (d in dates) {
            val day = runCatching { parseDetails(TvGuide.get("$BASE/api/v1/program/details?date=$d&channels=$wanted")) }.getOrNull() ?: continue
            for (ch in channels) day[ids[ch.guideId]]?.let { book[ch.key] = TvGuide.merge(book[ch.key].orEmpty(), it); read = true }
        }
        if (!read) throw java.io.IOException("Nothing read from joj.sk")
        return Guide(book, ids)
    }
}
