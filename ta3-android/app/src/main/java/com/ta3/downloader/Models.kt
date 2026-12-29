package com.ta3.downloader

import kotlinx.coroutines.sync.withLock
import android.os.Environment
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import java.io.File

/** Where downloads go: the phone's Download folder, or in a copy of the app made for trying ([BuildConfig.DOWNLOAD_SUBDIR]) a folder of its own in it. */
internal fun downloadsDir(): File {
    val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    return if (BuildConfig.DOWNLOAD_SUBDIR.isEmpty()) base else File(base, BuildConfig.DOWNLOAD_SUBDIR).also { it.mkdirs() }
}

// ─── Data Models ──────────────────────────────────────────────────────────────

data class Show(
    val name: String,
    val displayName: String,
    val url: String
)

data class Episode(
    val title: String,
    val date: String,
    val time: String = "",   // HH:MM extracted from article_date span, empty if not available
    val url: String,       // episode page URL
    val showName: String,
    val durationSeconds: Int = 0,
    val thumbnailUrl: String? = null,
    /** Set when the episode is a plain downloadable file (e.g. joj24 articles): skips stream resolution. Not persisted. */
    val directUrl: String? = null,
    /** Its place in its feed's list as last ordered (the site's list order for Markíza); combined rows rebuild that order from it. */
    val feedRank: Int = 0,
    /** Its place on its own channel page's headline list, or [Int.MAX_VALUE] when the channel page doesn't headline it. Sister-channel rows lead with these. */
    val channelRank: Int = Int.MAX_VALUE
)

/** A video found online in Hľadať. Its [episode] has no date: the exact one is only known once the video is looked up. */
data class FoundVideo(
    val episode: Episode,
    /** The channel's name as its site shows it. */
    val channel: String,
    /** Roughly when it came out, as the site says it ("3 months ago"); null when it doesn't. */
    val published: String? = null,
    /** On air now: no length, nothing to resume or download. */
    val live: Boolean = false,
    /** What tells a file from others of the same name ("CZ dabing · 1080p · 3,2 GB"), where a date would say nothing. */
    val facts: String? = null,
    /** Its channel on YouTube, when the list says which. */
    val from: YtChannelRef? = null,
    /** The upright picture of a Short. */
    val tall: String? = null,
    /** It is a Short, also one found by a search. */
    val short: Boolean = false,
    /** The Shorts that YouTube's list has right under it. */
    val shorts: List<FoundVideo> = emptyList(),
    /** How much of it the user has seen on YouTube, in percent (it never says less than 10); null when not started or not known. */
    val seen: Int? = null,
    /** The channel's picture where the list doesn't say which channel it is ([from] is null): YouTube's history. */
    val avatar: String? = null,
    /** Where YouTube's endless Shorts go on after this one (its sequenceParams); null when the list didn't say. */
    val sequence: String? = null
)

/** Where Hľadať looks for videos online. */
enum class FoundSource { PREHRAJ, YOUTUBE }

/** Some results of a search and, when there are more, how to get them. */
class FoundPage(val videos: List<FoundVideo>, val more: (suspend () -> FoundPage)?)

/**
 * PERSISTED (downloads_registry.json). Every field carries an explicit @SerializedName so the file format does not depend
 * on R8's renaming: new files use the real names, files written by older builds used R8's letters a, b, c, ... in
 * declaration order, which are accepted as `alternate`. Never reuse or remove a name; add new fields with a new name.
 */
data class DownloadedFile(
    @field:SerializedName(value = "episodeUrl", alternate = ["a"]) val episodeUrl: String,
    @field:SerializedName(value = "title", alternate = ["b"]) val title: String,
    @field:SerializedName(value = "date", alternate = ["c"]) val date: String,
    @field:SerializedName(value = "showName", alternate = ["d"]) val showName: String,
    @field:SerializedName(value = "localPath", alternate = ["e"]) val localPath: String,
    @field:SerializedName(value = "fileSizeBytes", alternate = ["f"]) val fileSizeBytes: Long,
    @field:SerializedName(value = "downloadedAt", alternate = ["g"]) val downloadedAt: Long = System.currentTimeMillis(),
    /** "manual" (tapped in the app), "auto" (background downloader) or null when unknown (older entries, recovered files). */
    @field:SerializedName(value = "source", alternate = ["h"]) val source: String? = null,
    /** Picture of the episode (address), for the Downloaded list. null for entries saved before this existed. */
    @field:SerializedName("thumbnailUrl") val thumbnailUrl: String? = null,
    /** Artist/album/cover the file was last tagged with (see MusicLibrary.Placement.key); null = not yet. */
    @field:SerializedName("coverKey") val coverKey: String? = null,
    /** Broadcast time "HH:MM" when the source gives one (TA3, JOJ24, STVR, .týždeň); null otherwise or for older entries until backfilled. */
    @field:SerializedName("time") val time: String? = null,
    /** True when a video was wanted but this was saved as sound for lack of Wi-Fi: it gets its video when there is one. null for older entries. */
    @field:SerializedName("wantsVideo") val wantsVideo: Boolean? = null
)

data class PendingDownload(
    @field:SerializedName(value = "episodeUrl", alternate = ["a"]) val episodeUrl: String,
    @field:SerializedName(value = "title", alternate = ["b"]) val title: String,
    @field:SerializedName(value = "date", alternate = ["c"]) val date: String,
    @field:SerializedName(value = "time", alternate = ["d"]) val time: String = "",
    @field:SerializedName(value = "showName", alternate = ["e"]) val showName: String,
    @field:SerializedName(value = "directUrl", alternate = ["f"]) val directUrl: String? = null,
    @field:SerializedName(value = "enqueuedAt", alternate = ["g"]) val enqueuedAt: Long = System.currentTimeMillis(),
    @field:SerializedName(value = "attemptCount", alternate = ["h"]) val attemptCount: Int = 0,
    /** Who started it: "manual" (user tapped), "auto" (background worker) or null (older entries). Decides the retry rule. */
    @field:SerializedName("source") val source: String? = null,
    /** True when it is downloaded as a video: such a one waits for Wi-Fi. */
    @field:SerializedName("video") val video: Boolean = false,
    /** Picture of the episode, carried over to the finished download. */
    @field:SerializedName("thumbnailUrl") val thumbnailUrl: String? = null,
    /** A video was wanted but this one is saved as sound for now (see [DownloadedFile.wantsVideo]). */
    @field:SerializedName("wantsVideo") val wantsVideo: Boolean = false
) {
    fun episode() = Episode(title = title, date = date, time = time, url = episodeUrl, showName = showName, thumbnailUrl = thumbnailUrl)
}

enum class DownloadStatus {
    IDLE,
    RESOLVING,
    DOWNLOADING,
    /** A video without Wi-Fi: it carries on by itself when there is one. */
    WAITING,
    DONE,
    FAILED
}

/** [progress] 0f..1f. [listed]: it has a row in Stiahnuté. [failureSeen]: it failed and the user has seen it. */
data class ActiveDownload(
    val episode: Episode,
    val source: String?,
    val directUrl: String?,
    val video: Boolean,
    val progress: Float,
    val status: DownloadStatus,
    val errorMessage: String? = null,
    val listed: Boolean = true,
    val failureSeen: Boolean = false,
    val startedAt: Long = System.currentTimeMillis(),
    /** The video of an episode that is downloaded as sound already: it has no row of its own, the sound stays in its place meanwhile. */
    val upgrade: Boolean = false,
    /** What its row says instead of the percent: a recording's minutes. */
    val note: String? = null
) {
    val running get() = status == DownloadStatus.RESOLVING || status == DownloadStatus.DOWNLOADING

    /** The download it is going to be, so that its row looks and sorts like one; there is no file yet. */
    fun asFile() = DownloadedFile(
        episodeUrl = episode.url, title = episode.title, date = episode.date, showName = episode.showName, localPath = "",
        fileSizeBytes = 0, downloadedAt = startedAt, source = source, thumbnailUrl = episode.thumbnailUrl,
        time = episode.time.takeIf { it.isNotBlank() }
    )
}

// ─── JOJ Archive Models ────────────────────────────────────────────────────────

/**
 * A show from the joj.sk archive (https://www.joj.sk/relacie), discovered by scraping —
 * unlike [Show], there's no fixed list; see [JojScraper].
 */
data class JojShow(
    /** The "<numericId>-<slug>" path segment from /relacie/<id>-<slug>, e.g. "101-nevinni". Doubles as Episode.showName. */
    @field:SerializedName(value = "id", alternate = ["a"]) val id: String,
    @field:SerializedName(value = "title", alternate = ["b"]) val title: String,
    @field:SerializedName(value = "url", alternate = ["c"]) val url: String,
    @field:SerializedName(value = "posterUrl", alternate = ["d"]) val posterUrl: String? = null
)

/** Hero image + short synopsis from a show's own joj.sk page, fetched lazily when it's opened. */
data class JojShowDetail(
    val backdropUrl: String? = null,
    val description: String = ""
)

/** One season from a show's season selector, e.g. id="338" label="2. séria". See JojScraper.fetchSeasons. */
data class JojSeason(val id: String, val label: String)

/**
 * On-disk cache of [JojShow.fetchShows]'s ~156-show, per-show-paywall-checked result, so the JOJ
 * tab shows something instantly on cold start instead of re-scraping the whole archive every time.
 * Kept in app-private storage (no permission, not user content) — just a performance cache.
 */
object JojShowCache {
    private const val FILE_NAME = "joj_shows_cache.json"
    /** How long a cached list is used without a refresh — see [JojShowsRefreshWorker] for the periodic background refresh. */
    const val MAX_AGE_MS = 3 * 60 * 60 * 1000L
    private val gson = Gson()

    data class Cached(
        @field:SerializedName(value = "shows", alternate = ["a"]) val shows: List<JojShow>,
        @field:SerializedName(value = "savedAt", alternate = ["b"]) val savedAt: Long
    )

    private fun file(context: android.content.Context) = File(context.filesDir, FILE_NAME)

    fun load(context: android.content.Context): Cached? = try {
        val f = file(context)
        if (!f.exists()) {
            null
        } else {
            val cached = gson.fromJson(f.readText(), Cached::class.java)
            // Gson bypasses Kotlin's constructor null-checks on a malformed/older-shape JSON file
            // (e.g. a missing "shows" key leaves it null despite the non-null type) — validate
            // explicitly and self-heal by dropping the bad file, rather than crashing later when
            // this flows into UiState.copy().
            val shows: List<JojShow>? = cached?.shows
            if (shows == null) {
                f.delete()
                null
            } else {
                cached
            }
        }
    } catch (e: Exception) {
        try { file(context).delete() } catch (_: Exception) { }
        null
    }

    fun save(context: android.content.Context, shows: List<JojShow>) {
        try {
            file(context).writeText(gson.toJson(Cached(shows, System.currentTimeMillis())))
        } catch (e: Exception) {
            // best-effort; a failed write just means no instant load next time
        }
    }

    fun isStale(cached: Cached): Boolean = System.currentTimeMillis() - cached.savedAt > MAX_AGE_MS
}

// ─── Prehraj.to Models ────────────────────────────────────────────────────────

data class PrehrajMovie(
    val title: String,
    val year: String = "",
    val pageUrl: String,        // https://prehraj.to/<slug>/<id>
    val thumbnailUrl: String = "",
    /** Length and size the search listing shows (0 = not shown), and its "HD" tag. */
    val seconds: Int = 0,
    val bytes: Long = 0,
    val hd: Boolean = false
)

// ─── TA3 archive (ta3.com/archiv) ──────────────────────────────────────────────

/** The address of a TA3 show's page, by its slug (the segment after /relacie/). */
fun ta3ShowUrl(slug: String) = "https://www.ta3.com/relacie/$slug"

/**
 * A show from TA3's archive page (https://www.ta3.com/archiv) — discovered by scraping, like
 * [JojShow]. Its slug doubles as [Episode.showName], so downloads of an archived show land in the
 * same folder (`TA3/<slug>`) as a subscribed one's. [posterUrl] is null when TA3 has only its
 * generic poster for the show; the newest episode's picture stands in then.
 */
data class Ta3ArchiveShow(
    @field:SerializedName(value = "slug", alternate = ["a"]) val slug: String,
    @field:SerializedName(value = "title", alternate = ["b"]) val title: String,
    @field:SerializedName(value = "posterUrl", alternate = ["c"]) val posterUrl: String? = null,
    @field:SerializedName(value = "description", alternate = ["d"]) val description: String = "",
    /** Under "Aktuálne relácie" on the archive page, not "Archívne relácie". */
    @field:SerializedName(value = "current", alternate = ["e"]) val current: Boolean = true
) {
    val url: String get() = ta3ShowUrl(slug)
    fun toShow() = Show(name = slug, displayName = title, url = url)
}

/**
 * On-disk cache of [Scraper.fetchArchiveShows]'s result, so the TA3 archív tab shows something
 * instantly on cold start — the same pattern as [JojShowCache].
 */
object Ta3ArchiveCache {
    private const val FILE_NAME = "ta3_archive_cache.json"
    const val MAX_AGE_MS = 3 * 60 * 60 * 1000L
    private val gson = Gson()

    data class Cached(
        @field:SerializedName(value = "shows", alternate = ["a"]) val shows: List<Ta3ArchiveShow>,
        @field:SerializedName(value = "savedAt", alternate = ["b"]) val savedAt: Long
    )

    private fun file(context: android.content.Context) = File(context.filesDir, FILE_NAME)

    fun load(context: android.content.Context): Cached? = try {
        val f = file(context)
        if (!f.exists()) {
            null
        } else {
            val cached = gson.fromJson(f.readText(), Cached::class.java)
            val shows: List<Ta3ArchiveShow>? = cached?.shows
            if (shows == null) {
                f.delete()
                null
            } else {
                cached
            }
        }
    } catch (e: Exception) {
        try { file(context).delete() } catch (_: Exception) { }
        null
    }

    fun save(context: android.content.Context, shows: List<Ta3ArchiveShow>) {
        try {
            file(context).writeText(gson.toJson(Cached(shows, System.currentTimeMillis())))
        } catch (e: Exception) {
            AppLogger.w("Ta3ArchiveCache", "save failed: ${e.message}")
        }
    }

    fun isStale(cached: Cached): Boolean = System.currentTimeMillis() - cached.savedAt > MAX_AGE_MS
}

/**
 * TA3 shows the user subscribes to, persisted on the phone — the list [Ta3Channel] is made of, in
 * place of the old fixed [TA3_SHOWS]. Seeded with those shows the first time, so an update changes
 * nothing until the user unsubscribes. A subscribed show is auto-downloaded like any picked show.
 * Also remembers the titles of archive shows ever seen, so a download of an unsubscribed show
 * still reports the show's name instead of its slug.
 */
object Ta3Shows {
    private const val PREFS = "ta3_shows"
    private const val KEY = "subscribed"

    @Volatile private var app: android.content.Context? = null
    @Volatile private var subscribed: List<Show>? = null
    private val knownTitles = java.util.concurrent.ConcurrentHashMap<String, String>()

    @Synchronized
    fun init(context: android.content.Context) {
        if (subscribed != null) return
        app = context.applicationContext
        val prefs = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        if (!prefs.contains(KEY)) prefs.edit().putString(KEY, serializeShows(TA3_SHOWS)).apply()
        subscribed = parseShows(prefs.getString(KEY, "") ?: "")
    }

    /** The subscribed shows; the seed list until [init] has run. */
    fun subscribedShows(): List<Show> = subscribed ?: TA3_SHOWS

    fun isSubscribed(slug: String): Boolean = subscribedShows().any { it.name == slug }

    fun remember(show: Ta3ArchiveShow) {
        knownTitles[show.slug] = show.title
    }

    fun rememberAll(shows: List<Ta3ArchiveShow>) = shows.forEach { remember(it) }

    /** A show for [slug] from the archive's titles, or null when it was never seen there. */
    fun knownShow(slug: String): Show? = knownTitles[slug]?.let { Show(slug, it, ta3ShowUrl(slug)) }

    @Synchronized
    fun setSubscribed(show: Show, on: Boolean) {
        knownTitles[show.name] = show.displayName
        val cur = subscribedShows().toMutableList()
        cur.removeAll { it.name == show.name }
        if (on) cur.add(show)
        subscribed = cur
        app?.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            ?.edit()?.putString(KEY, serializeShows(cur))?.apply()
    }

    internal fun serializeShows(shows: List<Show>): String =
        shows.joinToString("\n") { "${it.name}\t${it.displayName}" }

    internal fun parseShows(text: String): List<Show> = text.lines().mapNotNull { line ->
        val slug = line.substringBefore("\t").trim()
        if (slug.isEmpty()) null else Show(slug, line.substringAfter("\t", slug).trim().ifEmpty { slug }, ta3ShowUrl(slug))
    }
}

// ─── TA3 default subscriptions (the shows picked before the archive) ───────────
// The seed for [Ta3Shows]: what a fresh install subscribes to, and what an install updated from
// before the archive keeps. Same URLs as ta3-cli/config.json (ta3.com redirects them to /relacie/).

val TA3_SHOWS = listOf(
    Show(
        name = "hlavne-spravy",
        displayName = "Hlavné správy",
        url = "https://www.ta3.com/hlavne-spravy"
    ),
    Show(
        name = "tlacove-besedy",
        displayName = "Tlačové besedy",
        url = "https://www.ta3.com/tlacove-besedy"
    ),
    Show(
        name = "tema-dna",
        displayName = "Téma dňa",
        url = "https://www.ta3.com/tema-dna"
    ),
    Show(
        name = "tema",
        displayName = "Téma",
        url = "https://www.ta3.com/tema"
    ),
    Show(
        name = "kral-na-tahu",
        displayName = "Kráľ na ťahu",
        url = "https://www.ta3.com/kral-na-tahu"
    ),
    Show(
        name = "v-politike",
        displayName = "V politike",
        url = "https://www.ta3.com/v-politike"
    ),
    Show(
        name = "o-tom-potom",
        displayName = "O tom potom",
        url = "https://www.ta3.com/o-tom-potom"
    ),
    Show(
        name = "podcast-tema-z-europarlamentu",
        displayName = "Téma z europarlamentu",
        url = "https://www.ta3.com/podcast-tema-z-europarlamentu"
    ),
    Show(
        name = "udalosti-tyzdna",
        displayName = "Udalosti tyzdna",
        url = "https://www.ta3.com/udalosti-tyzdna"
    )
)

// ─── STVR Shows Downloaded By Themselves ────────────────────────────────────
// The shows picked before the full archive (see StvrChannel): still auto-downloaded under these names.

val STVR_SHOWS = listOf(
    Show(
        name = "odpovede-s-ankou-zitnou",
        displayName = "Odpovede s Ankou Žitnou",
        url = "https://www.stvr.sk/televizia/archiv/22386"
    ),
    Show(
        name = "komentare-dna",
        displayName = "Komentáre dňa",
        url = "https://www.stvr.sk/televizia/archiv/23659"
    ),
    Show(
        name = "o-5-minut-12",
        displayName = "O 5 minút 12",
        url = "https://www.stvr.sk/televizia/archiv/14036"
    ),
    Show(
        name = "sobotne-dialogy",
        displayName = "Sobotné dialógy",
        url = "https://www.stvr.sk/televizia/archiv/23649"
    )
)

/**
 * STVR archive shows the user subscribes to (the bell on a show's page), persisted on the phone — STVR's version of
 * [Ta3Shows]. A feed show is known by "<channelKey>:<title>" (see [StvrChannel.showName]), and that name is what is
 * stored. Subscribed shows join their channel's picked shows ([StvrChannel.autoShows]) and are auto-downloaded like
 * the legacy ones; unsubscribing only stops future downloads. A show that is also one of the legacy picks stays
 * under its old name instead (see [StvrChannel.legacyFor]) — it is never stored here.
 */
object StvrShows {
    private const val PREFS = "stvr_shows"
    private const val KEY = "subscribed"

    @Volatile private var app: android.content.Context? = null
    @Volatile private var subscribed: List<Show>? = null

    @Synchronized
    fun init(context: android.content.Context) {
        if (subscribed != null) return
        app = context.applicationContext
        val prefs = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        subscribed = parseShows(prefs.getString(KEY, "") ?: "")
    }

    /** The subscribed shows; none until [init] has run. */
    fun subscribedShows(): List<Show> = subscribed ?: emptyList()

    /** The subscribed shows of the channel whose key is [channelKey]. */
    fun forChannel(channelKey: String): List<Show> = subscribedShows().filter { it.name.startsWith("$channelKey:") }

    fun isSubscribed(name: String): Boolean = subscribedShows().any { it.name == name }

    @Synchronized
    fun setSubscribed(show: Show, on: Boolean) {
        val cur = subscribedShows().toMutableList()
        cur.removeAll { it.name == show.name }
        if (on) cur.add(show)
        subscribed = cur
        app?.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            ?.edit()?.putString(KEY, serializeShows(cur))?.apply()
    }

    internal fun serializeShows(shows: List<Show>): String =
        shows.joinToString("\n") { "${it.name}\t${it.displayName}" }

    internal fun parseShows(text: String): List<Show> = text.lines().mapNotNull { line ->
        val name = line.substringBefore("\t").trim()
        if (!name.contains(":")) null
        else Show(name, line.substringAfter("\t", "").trim().ifEmpty { name.substringAfter(":") }, "${StvScraper.BASE}/televizia/archiv")
    }
}

/**
 * Markíza shows the user subscribes to (the bell on a show's page), persisted on the phone — Markíza's version of
 * [StvrShows]. A feed show is known by "<channelKey>:<title>" (see [MarkizaChannel.showName]), and that name is what
 * is stored. Subscribed shows join their channel's picked shows ([MarkizaChannel.autoShows]) and are auto-downloaded;
 * unsubscribing only stops future downloads.
 */
object MarkizaShows {
    private const val PREFS = "markiza_shows"
    private const val KEY = "subscribed"

    @Volatile private var app: android.content.Context? = null
    @Volatile private var subscribed: List<Show>? = null

    @Synchronized
    fun init(context: android.content.Context) {
        if (subscribed != null) return
        app = context.applicationContext
        val prefs = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        subscribed = parseShows(prefs.getString(KEY, "") ?: "")
    }

    /** The subscribed shows; none until [init] has run. */
    fun subscribedShows(): List<Show> = subscribed ?: emptyList()

    /** The subscribed shows of the channel whose key is [channelKey]. */
    fun forChannel(channelKey: String): List<Show> = subscribedShows().filter { it.name.startsWith("$channelKey:") }

    fun isSubscribed(name: String): Boolean = subscribedShows().any { it.name == name }

    @Synchronized
    fun setSubscribed(show: Show, on: Boolean) {
        val cur = subscribedShows().toMutableList()
        cur.removeAll { it.name == show.name }
        if (on) cur.add(show)
        subscribed = cur
        app?.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            ?.edit()?.putString(KEY, serializeShows(cur))?.apply()
    }

    internal fun serializeShows(shows: List<Show>): String =
        shows.joinToString("\n") { "${it.name}\t${it.displayName}" }

    internal fun parseShows(text: String): List<Show> = text.lines().mapNotNull { line ->
        val name = line.substringBefore("\t").trim()
        if (!name.contains(":")) null
        else Show(name, line.substringAfter("\t", "").trim().ifEmpty { name.substringAfter(":") }, "${MarkizaScraper.BASE}/relacie")
    }
}

/**
 * JOJ shows the user subscribes to (the bell on a show's page), JOJ's version of [MarkizaShows]: kept as title and address. A show is
 * known by its title ([Episode.showName] of its episodes); [known] has all the archive lists with free episodes ([JojShowCache]).
 */
object JojShows {
    private const val PREFS = "joj_shows"
    private const val KEY = "subscribed"

    @Volatile private var app: android.content.Context? = null
    @Volatile private var subscribed: List<Show>? = null
    /** By title; null until it was looked for on the phone. */
    @Volatile private var archive: Map<String, JojShow>? = null
    internal val context get() = app

    @Synchronized
    fun init(context: android.content.Context) {
        if (subscribed != null) return
        app = context.applicationContext
        subscribed = parseShows(context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getString(KEY, "") ?: "")
    }

    fun subscribedShows(): List<Show> = subscribed ?: emptyList()
    fun isSubscribed(name: String): Boolean = subscribedShows().any { it.name == name }

    @Synchronized
    fun setSubscribed(show: Show, on: Boolean) {
        val cur = subscribedShows().filter { it.name != show.name } + if (on) listOf(show) else emptyList()
        subscribed = cur
        app?.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)?.edit()?.putString(KEY, serializeShows(cur))?.apply()
    }

    /** The archive's shows as last read; from the phone the first time. */
    private fun byTitle(): Map<String, JojShow> = archive ?: synchronized(this) {
        archive ?: (app ?: return emptyMap()).let { JojShowCache.load(it)?.shows.orEmpty() }.associateBy { it.title }.also { archive = it }
    }
    fun all(): List<JojShow> = byTitle().values.toList()
    fun remember(shows: List<JojShow>) { archive = shows.associateBy { it.title } }
    fun known(name: String): Show? = byTitle()[name]?.let(::showOf)

    private val reading = kotlinx.coroutines.sync.Mutex()
    /** The list and each show's first page from the site (one request a show): once when several ask at the same time. */
    suspend fun refresh(context: android.content.Context): List<JojShow> = reading.withLock {
        JojShowCache.load(context)?.takeIf { it.shows.isNotEmpty() && System.currentTimeMillis() - it.savedAt < 60_000 && JojPages.any(context) }?.let { return@withLock it.shows }
        val shows = JojScraper.fetchShows { show, newest -> JojPages.save(context, show, newest) }
        if (shows.isEmpty()) throw java.io.IOException("None of JOJ's shows could be read")
        JojShowCache.save(context, shows)
        remember(shows)
        shows
    }

    fun showOf(show: JojShow) = Show(show.title, show.title, show.url)
    internal fun pageOf(show: Show) = JojShow(id = show.url.trimEnd('/').substringAfterLast('/'), title = show.name, url = show.url)

    /** Those that get new episodes: from the pages kept on the phone ([JojPages]). Reads files. */
    fun alive(context: android.content.Context, today: java.time.LocalDate = java.time.LocalDate.now(TvGuide.zone)): List<JojShow> =
        all().filter { TvSubscriptions.alive(JojPages.of(context, it).episodes, today) }

    /** The same by [TvSubscriptions.bare] title. */
    fun current(context: android.content.Context, today: java.time.LocalDate): Map<String, String> =
        alive(context, today).associate { TvSubscriptions.bare(it.title) to it.title }

    internal fun serializeShows(shows: List<Show>): String = shows.joinToString("\n") { "${it.name}\t${it.url}" }
    internal fun parseShows(text: String): List<Show> = text.lines().mapNotNull { line ->
        val name = line.substringBefore("\t").trim(); val url = line.substringAfter("\t", "").trim()
        if (name.isEmpty() || url.isEmpty()) null else Show(name, name, url)
    }
}

// ─── Tyzden Show Definitions ──────────────────────────────────────────────────

val TYZDEN_SHOWS = listOf(
    Show(
        name = "bezpecnostny-radar",
        displayName = "Bezpečnostný radar",
        url = "https://www.tyzden.sk/podcasty/bezpecnostny-radar-generala-pavla-macka/"
    )
)

// ─── YouTube Channel Definitions ─────────────────────────────────────────────

data class YouTubeChannel(
    @field:SerializedName(value = "name", alternate = ["a"]) val name: String,           // internal key, e.g. "brano-zavodsky"
    @field:SerializedName(value = "displayName", alternate = ["b"]) val displayName: String,    // shown in UI, e.g. "Braňo Závodský"
    @field:SerializedName(value = "channelId", alternate = ["c"]) val channelId: String,      // YouTube channel ID starting with UC...
    @field:SerializedName(value = "channelUrl", alternate = ["d"]) val channelUrl: String,     // full YouTube channel URL
    @field:SerializedName(value = "tab", alternate = ["e"]) val tab: String = "streams", // which page to scrape: "streams", "videos", or e.g. "search?query=Na+telo"
    /** If set, only videos whose title contains this text (case-insensitive) are listed/downloaded. */
    @field:SerializedName(value = "titleFilter", alternate = ["f"]) val titleFilter: String? = null,
    /** Minimum episode length (minutes) used until the user changes it in Settings. */
    @field:SerializedName(value = "defaultMinDurationMinutes", alternate = ["g"]) val defaultMinDurationMinutes: Int = 0,
    /** One of [JOJ24_SHOWS] the user has changed: the saved copy is the one that counts. */
    @field:SerializedName(value = "edited") val edited: Boolean = false,
    /** One of [STARTING_CHANNELS] the user has removed. It stays in the file so that it doesn't come back; what was downloaded keeps its name by it. */
    @field:SerializedName(value = "removed") val removed: Boolean = false
)

/**
 * The YouTube channels a new installation starts with. Only a start: they are written once among the user's own
 * ([CustomChannelManager.handOver]), and from then on those saved ones count, to be changed, switched off or removed like any other.
 * One added here later reaches everybody the same way; changing one here reaches only those who don't have it yet.
 */
val STARTING_CHANNELS = listOf(
    YouTubeChannel(
        name = "brano-zavodsky",
        displayName = "Braňo Závodský",
        channelId = "UCW1pHS8ZHpI33xnOhBvSGyQ",
        channelUrl = "https://www.youtube.com/@Bra%C5%88oZ%C3%A1vodsk%C3%BDNa%C5%BEivo"
    ),
    YouTubeChannel(
        name = "bardy-a-kacer",
        displayName = "Bárdy & Káčer",
        channelId = "UC2kzV2zMZxLE1ywlO1e3GTg",
        channelUrl = "https://www.youtube.com/@BardyAndKacer",
        tab = "videos"
    ),
    YouTubeChannel(
        name = "portalmarker",
        displayName = "Marker.sk",
        channelId = "UC28hsAjds3mQzScBtYtkGsQ",
        channelUrl = "https://www.youtube.com/@PortalMarker",
        tab = "videos"
    ),
    // "Na telo PLUS" (plus the Sunday "Na telo" duels) is one series on Televízia Markíza's busy channel (dozens of uploads a day), so the plain
    // "videos" tab would push it off the first page within days. The channel's own search lists the series
    // going back months; the title filter then drops anything else the search returns. The filter is plain
    // "Na telo" so it also keeps the Sunday duels, titled "A vs. B | Na telo" (~20 min). Besides the full
    // episodes the series has 1-minute teaser clips, hence the minimum duration.
    YouTubeChannel(
        name = "na-telo-plus",
        displayName = "Na telo (PLUS + duely)",
        channelId = "",
        channelUrl = "https://www.youtube.com/@TeleviziaMarkiza",
        tab = "search?query=Na+telo",
        titleFilter = "Na telo",
        defaultMinDurationMinutes = 15
    ),
    // "tn live politika" lives on its own channel "tn live" (@tnlive-sk) as full ~45-50 min episodes, titled
    // "... | tn live Politika"; same search + title filter approach. Televízia Markíza's channel only carries
    // shorter cuts (14-22 min) and misses some episodes, so it is no longer searched. The 10 min minimum skips
    // the 1-2 min clips.
    YouTubeChannel(
        name = "tn-live-politika",
        displayName = "Tn live politika",
        channelId = "",
        channelUrl = "https://www.youtube.com/@tnlive-sk",
        tab = "search?query=tn+live+politika",
        titleFilter = "tn live politika",
        defaultMinDurationMinutes = 10
    )
)

/** JOJ24's shows: they come from its own site (see [Joj24Scraper]), not from YouTube, but are kept as the same kind of entry. */
val JOJ24_SHOWS = listOf(
    // JOJ24 shows (joj24.noviny.sk, podcast: plus.noviny.sk). Listed from the website (see Joj24Scraper) and downloaded
    // audio-only (m4a, from the 360p file) into Download/JOJ24. These replace the general TV JOJ YouTube channel and the
    // "Sme v kaviarni" YouTube search. Politika 24 = one ~50 min episode a week plus many short clips, so 10 min keeps
    // just the full episode.
    YouTubeChannel(name = "joj24-politika-24", displayName = "Politika 24", channelId = "",
        channelUrl = "https://joj24.noviny.sk/politika-24", tab = "videos", defaultMinDurationMinutes = 10),
    YouTubeChannel(name = "joj24-analyzy-24", displayName = "Analýzy 24", channelId = "",
        channelUrl = "https://joj24.noviny.sk/analyzy-24", tab = "videos", defaultMinDurationMinutes = 10),
    YouTubeChannel(name = "joj24-studio-24", displayName = "Štúdio 24", channelId = "",
        channelUrl = "https://joj24.noviny.sk/studio-joj-24", tab = "videos", defaultMinDurationMinutes = 10),
    YouTubeChannel(name = "joj24-geopolitika-24", displayName = "Geopolitika 24", channelId = "",
        channelUrl = "https://joj24.noviny.sk/geopolitika-24", tab = "videos", defaultMinDurationMinutes = 10),
    YouTubeChannel(name = "joj24-tlacove-besedy", displayName = "Tlačové besedy", channelId = "",
        channelUrl = "https://joj24.noviny.sk/tlacove-besedy", tab = "videos", defaultMinDurationMinutes = 10),
    // The 24 podcast section (plus.noviny.sk) mixes several podcasts; only "Sme v kaviarni" is wanted.
    YouTubeChannel(name = "joj24-sme-v-kaviarni", displayName = "Sme v kaviarni", channelId = "",
        channelUrl = "https://plus.noviny.sk/24podcast", tab = "videos", titleFilter = "Sme v kaviarni", defaultMinDurationMinutes = 10),
    YouTubeChannel(name = "joj24-politicky-suhrn-24", displayName = "Politický súhrn 24", channelId = "",
        channelUrl = "https://joj24.noviny.sk/politicky-suhrn-24", tab = "videos", defaultMinDurationMinutes = 10),
    YouTubeChannel(name = "joj24-europa-od-a-po-z", displayName = "Európa od A po Z", channelId = "",
        channelUrl = "https://joj24.noviny.sk/europa-od-a-po-z", tab = "videos", defaultMinDurationMinutes = 10)
)

object CustomChannelManager {
    private val gson = Gson()
    private val customChannelsFile: File
        get() {
            val dir = File(downloadsDir(), "TA3")
            if (!dir.exists()) dir.mkdirs()
            return File(dir, "custom_channels.json")
        }

    /** The file as last read, with its time and size: every card asks whose video it is. */
    @Volatile private var read: Triple<Long, Long, List<YouTubeChannel>>? = null

    /** What is saved, removed ones too. */
    private fun saved(): List<YouTubeChannel> = readSaved().orEmpty()

    /** Null when the file is there but can't be read: it must not be written over then. */
    private fun readSaved(): List<YouTubeChannel>? {
        return try {
            val at = customChannelsFile.lastModified()
            val size = customChannelsFile.length()
            read?.takeIf { it.first == at && it.second == size }?.let { return it.third }
            (if (!customChannelsFile.exists()) emptyList()
            else {
                val type = object : TypeToken<List<YouTubeChannel>>() {}.type
                val list: List<YouTubeChannel>? = gson.fromJson(customChannelsFile.readText(), type)
                list?.filter { it.name != null } ?: emptyList()
            }).also { read = Triple(at, size, it) }
        } catch (e: Exception) {
            AppLogger.w("CustomChannels", "The saved channels can't be read: ${e.message}")
            null
        }
    }

    /** Saves what [to] makes of the saved channels (with the starting ones among them). */
    @Synchronized
    private fun change(to: (List<YouTubeChannel>) -> List<YouTubeChannel>) {
        val now = readSaved() ?: return
        val new = to(withStarting(now))
        if (new == now) return
        try {
            customChannelsFile.writeText(gson.toJson(new))
            read = null
        } catch (e: Exception) {
            AppLogger.w("CustomChannels", "The channels can't be saved: ${e.message}")
        }
    }

    /** [saved] after those of [STARTING_CHANNELS] it has never had. */
    internal fun withStarting(saved: List<YouTubeChannel>): List<YouTubeChannel> {
        val names = saved.map { it.name }.toSet()
        return STARTING_CHANNELS.filter { it.name !in names } + saved
    }

    /** Writes the starting channels among the saved ones, and drops retired ones (see [RETIRED_CHANNEL_NAMES]). At each start; mostly there is nothing to do. */
    fun handOver() = change { l -> l.filter { it.name !in RETIRED_CHANNEL_NAMES } }

    fun addChannel(channel: YouTubeChannel) = change { l -> if (l.any { it.name == channel.name && !it.removed }) l else put(l, channel) }

    fun removeChannel(name: String) = change { l -> without(l, name) }

    internal fun without(l: List<YouTubeChannel>, name: String): List<YouTubeChannel> =
        if (STARTING_CHANNELS.any { it.name == name }) l.map { if (it.name == name) it.copy(removed = true) else it } else l.filter { it.name != name }

    fun updateChannel(oldName: String, updatedChannel: YouTubeChannel) = change { l -> l.map { if (it.name == oldName) updatedChannel else it } }

    /** Saves [channel] in the place of the one with its name, or as a new one. */
    fun putChannel(channel: YouTubeChannel) = change { l -> put(l, channel.copy(edited = JOJ24_SHOWS.any { it.name == channel.name })) }

    private fun put(l: List<YouTubeChannel>, channel: YouTubeChannel) =
        if (l.any { it.name == channel.name }) l.map { if (it.name == channel.name) channel else it } else l + channel

    /** A key no other channel has, made of [displayName]; its folder is called so. */
    internal fun newName(displayName: String, taken: Set<String>): String {
        val plain = java.text.Normalizer.normalize(displayName, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        val base = plain.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "kanal" }
        return (listOf(base) + (2..999).map { "$base-$it" }).first { it !in taken }
    }

    /** What can be downloaded from now on. */
    fun getAllYouTubeChannels(): List<YouTubeChannel> = known().filter { !it.removed }

    /** Also what the user has removed: what was downloaded of it still has its name and its folder. */
    fun known(): List<YouTubeChannel> {
        // a list under the player asks once per card: the file is looked at again at most every 2 s, and the merge is kept
        val now = System.nanoTime()
        val kept = merged
        if (kept != null && kept.first === read?.third && now - checkedAt < KNOWN_CHECK_NS) return kept.second
        val saved = saved()
        checkedAt = now
        if (kept != null && kept.first === saved) return kept.second
        return mergeChannels(JOJ24_SHOWS, withStarting(saved)).also { merged = saved to it }
    }
    /** The saved list [known] was made from, and what it made. */
    @Volatile private var merged: Pair<List<YouTubeChannel>, List<YouTubeChannel>>? = null
    @Volatile private var checkedAt = 0L
    private const val KNOWN_CHECK_NS = 2_000_000_000L

    /**
     * Channels the app used to ship (or users added by hand) that are now covered by the JOJ24 site. A copy of one of
     * them saved in a user's custom_channels.json would otherwise come back to life once the built-in entry is gone.
     */
    val RETIRED_CHANNEL_NAMES = setOf("tvjojofficial", "sme-v-kaviarni")

    /** One of [builtIn] wins over a saved one with the same name, unless that is its own copy with the user's changes; retired names are dropped. */
    internal fun mergeChannels(builtIn: List<YouTubeChannel>, custom: List<YouTubeChannel>): List<YouTubeChannel> {
        val builtInNames = builtIn.map { it.name }.toSet()
        val changed = custom.filter { it.edited }.associateBy { it.name }
        return builtIn.map { changed[it.name] ?: it } + custom.filter { it.name !in builtInNames && it.name !in RETIRED_CHANNEL_NAMES }
    }
}

// ─── TMDB (browse catalog for the Prehraj tab) ────────────────────────────────

data class TmdbItem(
    val id: Int,
    val mediaType: String,          // "movie" | "tv"
    val title: String,              // localized (cs-CZ) title
    val originalTitle: String,
    val year: String = "",
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val overview: String = "",
    val rating: Double = 0.0
) {
    val posterUrl: String? get() = posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }
    /** Large image for the detail page: backdrop if there is one, else the poster at high resolution. */
    val heroUrl: String? get() = backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" }
        ?: posterPath?.let { "https://image.tmdb.org/t/p/w780$it" }
    val isTv: Boolean get() = mediaType == "tv"
}

data class TmdbSearchPage(val items: List<TmdbItem>, val page: Int, val totalPages: Int)

data class TmdbDetails(
    val genres: List<String> = emptyList(),
    val runtimeMinutes: Int = 0,
    val tagline: String = "",
    val overview: String = "",
    /** Its trailers' YouTube ids, the one to play first. */
    val trailers: List<String> = emptyList(),
    val cast: List<TmdbPerson> = emptyList()
)

/** An actor and who they play. */
data class TmdbPerson(val name: String, val role: String, val photoPath: String?) {
    val photoUrl: String? get() = photoPath?.let { "https://image.tmdb.org/t/p/w185$it" }
}

data class TmdbGenre(val id: Int, val name: String) {
    companion object {
        /** Pseudo-genres shown as chips; each is backed by a TMDB list endpoint rather than a genre filter. */
        val TRENDING = TmdbGenre(-1, "Trendy")
        val POPULAR = TmdbGenre(-2, "Populárne")
        val TOP_RATED = TmdbGenre(-3, "Najlepšie hodnotené")
        val SLOVAK = TmdbGenre(-4, "Slovenské")
        val CZECH = TmdbGenre(-5, "České")
        val LISTS = listOf(TRENDING, POPULAR, TOP_RATED, SLOVAK, CZECH)

        /** ISO origin country behind the country pseudo-genres. */
        fun country(g: TmdbGenre): String? = when (g) { SLOVAK -> "SK"; CZECH -> "CZ"; else -> null }

        fun category(g: TmdbGenre): TmdbApi.Category? = when (g) {
            TRENDING -> TmdbApi.Category.TRENDING
            POPULAR -> TmdbApi.Category.POPULAR
            TOP_RATED -> TmdbApi.Category.TOP_RATED
            else -> null
        }
    }
}
/** Ordering for genre / country grids (backed by TMDB discover's sort_by). */
enum class TmdbSort(val label: String) {
    RECOMMENDED("Odporúčané"), NAME("Názov"), YEAR("Rok"), RATING("Hodnotenie");

    fun param(type: String): String = when (this) {
        RECOMMENDED -> "popularity.desc"
        NAME -> if (type == "tv") "name.asc" else "title.asc"
        YEAR -> if (type == "tv") "first_air_date.desc" else "primary_release_date.desc"
        RATING -> "vote_average.desc"
    }
    /** Minimum votes so "best rated" isn't dominated by titles with a single 10/10 vote. */
    val minVotes: Int get() = if (this == RATING) 100 else 0
}
data class TmdbSeason(val number: Int, val episodeCount: Int)
data class TmdbEpisode(
    val number: Int,
    val name: String,
    val stillPath: String? = null,
    val overview: String = "",
    val runtimeMinutes: Int = 0,
    val airDate: String = "",
) {
    /** The episode's own picture (a frame from it), 16:9. */
    val stillUrl: String? get() = stillPath?.let { "https://image.tmdb.org/t/p/w780$it" }
}
