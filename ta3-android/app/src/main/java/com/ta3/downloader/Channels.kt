package com.ta3.downloader

import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers

/**
 * A channel made of shows. Everything the app has to know about one is here, and every screen, the downloader and the
 * player ask [SHOW_CHANNELS]. To add a channel: write its object below, put it in [SHOW_CHANNELS] and give it a [Tab].
 *
 * (YouTube and JOJ24 have channels the user can add, JOJ archív has seasons and Prehraj.to films: they are their own.)
 */
abstract class ShowChannel(
    val tab: Tab,
    /** Its name in the saved settings (order of shows, last show, section of Nastavenia). Never change it. */
    val key: String,
    /** Its name on screen. */
    val label: String,
    /** Its folder in Download. */
    val folder: String,
    /** A drawable or an address. */
    val logo: Any?
) {
    /** The shows picked for the app, with a switch each for downloading by itself; empty when the site says which there are ([feed]). */
    open val shows: List<Show> = emptyList()
    val picked get() = shows.isNotEmpty()

    /** The shows downloaded by themselves (the Settings switches); a feed channel can still carry a few legacy picks. */
    open val autoShows: List<Show> get() = shows

    /** The show an episode names ([Episode.showName]), or null when it isn't one of this channel's. */
    open fun show(name: String): Show? = shows.find { it.name == name }

    /** Only sound, there is no video of it. */
    open val soundOnly = false

    /** [show]'s episodes, newest first; [quick]: the newest are enough. */
    abstract suspend fun fetch(show: Show, quick: Boolean = false): List<Episode>

    /** Pictures the list doesn't give, for the first [limit] episodes. */
    open suspend fun withPictures(episodes: List<Episode>, limit: Int = 12): List<Episode> = episodes

    /** The address of an episode's stream. */
    abstract suspend fun resolve(episodeUrl: String): String

    /** Whether [timeOf] can tell when the episode at this address was broadcast; not for lists that give the time. */
    open fun tellsTime(episodeUrl: String) = false
    /** For [BroadcastTimes]. */
    open suspend fun timeOf(episode: Episode): String = ""
    /** The episode's length in seconds from its own page, 0 when the source's list already carries it or it can't be had. */
    open suspend fun durationOf(episode: Episode): Int = 0

    /** The list its shows and episodes come from, when the site has one list for all of them. */
    open val feed: NewestFeed? = null

    /** Folder of a show's downloads, inside Download. */
    open fun folderOf(show: Show) = "$folder/${show.name}"
    /** What the file of a download is called. */
    open fun fileTitle(episode: Episode) = episode.title
}

object Ta3Channel : ShowChannel(Tab.EPISODES, "ta3", "TA3", "TA3", R.drawable.logo_ta3) {
    /** The shows the user subscribes to in the TA3 archive ([Ta3Shows]) — those are auto-downloaded. */
    override val shows get() = Ta3Shows.subscribedShows()
    /** A subscribed show, else an archive show by the title it was seen under (its downloads keep their name). */
    override fun show(name: String): Show? = shows.find { it.name == name } ?: Ta3Shows.knownShow(name)
    override suspend fun fetch(show: Show, quick: Boolean) = Scraper.fetchEpisodes(show)
    override suspend fun resolve(episodeUrl: String) = Scraper.resolveM3u8(episodeUrl)
    override fun tellsTime(episodeUrl: String) = episodeUrl.startsWith("https://www.ta3.com/")
    override suspend fun timeOf(episode: Episode) = Scraper.fetchTime(episode)
    override suspend fun durationOf(episode: Episode) = Scraper.fetchDuration(episode)
}

/** The archive's newest episode of every show of stvr.sk's channels ([StvFeed]) — the whole free archive. */
object StvrFeed : NewestFeed("stvr", "STVR") {
    override suspend fun load(onFirst: suspend (List<Episode>) -> Unit, force: Boolean) = StvScraper.fetchNewest(onFirst, force)
    override val quickReplacesByShow = true
    override suspend fun quickNew(known: List<Episode>, onProgress: (Float) -> Unit) = StvScraper.fetchChanged(known, onProgress)
}

/**
 * The shows STVR picked before the full archive: still downloaded by themselves (under their old names, so their
 * folders and switches stay), each under the channel that carries it now.
 */
internal val STVR_LEGACY_CHANNEL = mapOf(
    "odpovede-s-ankou-zitnou" to "stvr24",
    "komentare-dna" to "jednotka",
    "o-5-minut-12" to "jednotka",
    "sobotne-dialogy" to "jednotka"
)

/** One of STVR's channels ([siteId] is its value in the archive's channel filter); the full archive, played and downloaded by hand. */
class StvrChannel(tab: Tab, key: String, label: String, folder: String, logo: Int, val siteId: String) : ShowChannel(tab, key, label, folder, logo) {
    /** A show is known by its channel and title, so a download keeps its name after the show has left the site. */
    fun showName(title: String) = "$key:$title"

    override fun show(name: String): Show? = when {
        name.startsWith("$key:") -> Show(name, name.removePrefix("$key:"), "${StvScraper.BASE}/televizia/archiv")
        // downloads from before the full archive keep the name (and folder) they were saved under
        STVR_LEGACY_CHANNEL[name] == key -> STVR_SHOWS.find { it.name == name }
        else -> null
    }

    override val feed get() = StvrFeed
    /** The legacy picks under their old names, plus the archive shows subscribed to on this channel ([StvrShows]). */
    override val autoShows get() = STVR_SHOWS.filter { STVR_LEGACY_CHANNEL[it.name] == key } + StvrShows.forChannel(key)

    /** The legacy pick this channel carries under the archive title [title], if there is one: such a show is
     * subscribed to under its old name (its switch, its folder), never under the archive name as well. */
    fun legacyFor(title: String): Show? =
        STVR_SHOWS.find { STVR_LEGACY_CHANNEL[it.name] == key && it.displayName == title }

    override suspend fun fetch(show: Show, quick: Boolean): List<Episode> {
        if (show.name in STVR_LEGACY_CHANNEL) return StvScraper.fetchEpisodes(show, maxPages = if (quick) 1 else 5)
        if (quick) return feed.load().filter { it.showName == show.name }
        // the feed's newest episode of this show: its series id, and the guarantee that a show which ended
        // before the calendar window still lists (the calendar is then read around that episode instead)
        val latest = runCatching { feed.load().firstOrNull { it.showName == show.name } }
            .onFailure { AppLogger.w("StvrChannel", "Feed for ${show.name}: ${it.message}") }.getOrNull()
        val seriesId = StvScraper.seriesIdFor(show.name)
            ?: latest?.let { StvScraper.seriesIdIn(it.url) }
            ?: throw Exception("Reláciu ${show.displayName} sa nepodarilo nájsť v archíve STVR")
        return StvScraper.fetchEpisodes(show.name, show.displayName, seriesId, maxPages = 5, latest = latest)
    }

    override suspend fun withPictures(episodes: List<Episode>, limit: Int) = StvScraper.withPosters(episodes, limit)
    override suspend fun resolve(episodeUrl: String) = StvScraper.resolveM3u8(episodeUrl)
    override fun tellsTime(episodeUrl: String) = StvScraper.isEpisodeUrl(episodeUrl)
    override suspend fun timeOf(episode: Episode) = StvScraper.fetchTime(episode)
    override suspend fun durationOf(episode: Episode) = StvScraper.fetchDuration(episode)

    override fun folderOf(show: Show) =
        if (show.name.startsWith("$key:")) "$folder/${DownloadManager.folderName(show.displayName)}" else "STVR/${show.name}"
}

object TyzdenChannel : ShowChannel(Tab.TYZDEN, "tyzden", ".týždeň", "Tyzden", ChannelLogos.TYZDEN) {
    override val shows get() = TYZDEN_SHOWS
    override val soundOnly = true
    override suspend fun fetch(show: Show, quick: Boolean) = TyzdenScraper.fetchEpisodes(show, maxPages = if (quick) 1 else 3)
    override suspend fun resolve(episodeUrl: String) = TyzdenScraper.resolveMp3Url(episodeUrl)
    override fun tellsTime(episodeUrl: String) = TyzdenScraper.isEpisodeUrl(episodeUrl)
    override suspend fun timeOf(episode: Episode) = TyzdenScraper.fetchTime(episode)
}

/**
 * The newest episodes of all shows of one or more channels (those that name it as their [ShowChannel.feed]), in one
 * list. Home has a row of it.
 */
abstract class NewestFeed(
    /** Its name on the phone. */
    val key: String,
    /** Its heading on Home. */
    val title: String
) {
    /** The channels it is for. */
    open val channels: List<ShowChannel> by lazy { SHOW_CHANNELS.filter { it.feed === this } }
    /** Where its episodes are on Home: the pill of each of [channels]. */
    open val tabs: List<Tab> get() = channels.map { it.tab }
    /** The one of [tabs] [episode] is under. */
    open fun tabOf(episode: Episode): Tab? = channelOf(episode.showName)?.tab

    /**
     * The newest first, each with the show of its channel ([ShowChannel.show]); one that was on two channels is there
     * for both. [onFirst] gets the first of them while the rest load.
     */
    abstract suspend fun load(onFirst: suspend (List<Episode>) -> Unit = {}, force: Boolean = false): List<Episode>

    /**
     * The quick check between full loads, against the episodes already known ([known] is this feed's saved list):
     * only what is newest on the site since — a head page or two for Markíza, the archive chunks' newest episode
     * of every show for STVR — never the archive a full [load] reads. Empty when nothing is new, and empty for
     * feeds with no cheap head. What it returns merges by [mergeQuick].
     */
    open suspend fun quickNew(known: List<Episode>, onProgress: (Float) -> Unit = {}): List<Episode> = emptyList()

    /**
     * Whether [quickNew]'s episodes replace [known]'s of the same show (a feed of each show's newest episode,
     * STVR) instead of joining them (a feed of many episodes per show, Markíza).
     */
    open val quickReplacesByShow = false

    /**
     * Whether a day's episodes order by their broadcast times, or keep the order they arrived in. Markíza's rows
     * follow the site's own cele-epizody list (its order is publication sequence, not the clock: a 17:00 episode
     * published at 18:30 heads the list ahead of a 20:00 one published before it aired). STVR has no single list
     * to follow, so its days order by broadcast time.
     */
    open val newestByBroadcastTime = true
}

/** [known] with a quick check's [fresh] merged in (see [NewestFeed.quickReplacesByShow]), newest first. */
internal fun mergeQuick(feed: NewestFeed, known: List<Episode>, fresh: List<Episode>): List<Episode> {
    val joined = if (feed.quickReplacesByShow) {
        val replaced = fresh.map { it.showName }.toSet()
        known.filter { it.showName !in replaced } + fresh
    } else known + fresh
    return inOrder(joined, feed.newestByBroadcastTime).distinctBy { it.url to it.showName }
        .mapIndexed { i, e -> e.copy(feedRank = i) }
}

/** A feed's combined list rebuilt from its per-channel lists: by day, then the feed order the episodes were saved in (the site's list order for Markíza). */
internal fun combinedOrder(episodes: List<Episode>): List<Episode> =
    airedByNow(episodes).sortedWith(compareByDescending<Episode> { it.date }.thenBy { it.feedRank })

/** One channel's list as its own page headlines it: by day, then channel-page headline place, then feed order. */
internal fun channelOrder(episodes: List<Episode>): List<Episode> =
    episodes.sortedWith(compareByDescending<Episode> { it.date }.thenBy { it.channelRank }.thenBy { it.feedRank })

/** Every full episode markiza.sk has free now, about two weeks of them. */
object MarkizaFeed : NewestFeed("markiza", "Nestihli ste v TV") {
    override val newestByBroadcastTime = false
    override suspend fun load(onFirst: suspend (List<Episode>) -> Unit, force: Boolean) = MarkizaScraper.fetchNewest(onFirst, force)
    override suspend fun quickNew(known: List<Episode>, onProgress: (Float) -> Unit) = MarkizaScraper.fetchLatest(known.map { it.url }.toSet(), onProgress)
}

/** One of the channels of markiza.sk; [key] is what the site calls it in its TV programme. */
class MarkizaChannel(tab: Tab, key: String, label: String, folder: String, logo: Int) : ShowChannel(tab, key, label, folder, logo) {
    /** A show is known by its channel and title, so a download keeps its name after the show has left the site. */
    fun showName(title: String) = "$key:$title"

    override fun show(name: String) =
        if (name.startsWith("$key:")) Show(name, name.removePrefix("$key:"), "${MarkizaScraper.BASE}/relacie") else null

    /** The archive shows subscribed to on this channel ([MarkizaShows]) — those are auto-downloaded. */
    override val autoShows get() = MarkizaShows.forChannel(key)

    override val feed get() = MarkizaFeed
    override suspend fun fetch(show: Show, quick: Boolean) = feed.load().filter { it.showName == show.name }
    override suspend fun resolve(episodeUrl: String) = MarkizaScraper.resolveM3u8(episodeUrl)
    override fun tellsTime(episodeUrl: String) = MarkizaScraper.isEpisodeUrl(episodeUrl)
    override suspend fun timeOf(episode: Episode) = MarkizaScraper.fetchTime(episode)

    override fun folderOf(show: Show) = "$folder/${DownloadManager.folderName(show.displayName)}"
    /** "22. epizóda" comes back with every series of a show. */
    override fun fileTitle(episode: Episode) = if (episode.date.isBlank()) episode.title else "${episode.date} ${episode.title}"
}

/** The first one also has what was never on TV, only on the site. */
val MARKIZA_CHANNELS = listOf(
    MarkizaChannel(Tab.MARKIZA, "markiza", "Markíza", "Markiza", R.drawable.logo_markiza_circle),
    MarkizaChannel(Tab.DOMA, "doma", "Doma", "Doma", R.drawable.logo_doma),
    MarkizaChannel(Tab.DAJTO, "dajto", "Dajto", "Dajto", R.drawable.logo_dajto),
    MarkizaChannel(Tab.KRIMI, "krimi", "Krimi", "Krimi", R.drawable.logo_krimi),
    MarkizaChannel(Tab.KLASIK, "klasik", "Klasik", "Klasik", R.drawable.logo_klasik)
)

/** The channels of stvr.sk; Jednotka also carries what was never on TV, only in the archive. */
val STVR_CHANNELS = listOf(
    StvrChannel(Tab.JEDNOTKA, "jednotka", "Jednotka", "Jednotka", R.drawable.logo_jednotka, siteId = "1"),
    StvrChannel(Tab.DVOJKA, "dvojka", "Dvojka", "Dvojka", R.drawable.logo_dvojka, siteId = "2"),
    StvrChannel(Tab.STVR24, "stvr24", ":24", "Stvr24", R.drawable.logo_stvr24, siteId = "3"),
    StvrChannel(Tab.SPORT, "sport", "Šport", "Sport", R.drawable.logo_sport, siteId = "15")
)

val SHOW_CHANNELS: List<ShowChannel> = listOf(Ta3Channel, TyzdenChannel) + MARKIZA_CHANNELS + STVR_CHANNELS

/** The lists of newest episodes that channels share. */
val FEEDS: List<NewestFeed> = SHOW_CHANNELS.mapNotNull { it.feed }.distinct() + JojFeed + Joj24Feed + YtSubsFeed

/** The feed [tab]'s newest episodes come from. */
fun feedAt(tab: Tab?): NewestFeed? = FEEDS.find { tab in it.tabs }

/**
 * JOJ archív as far as subscribing and Home go: its shows subscribed to ([JojShows]) are downloaded by themselves. Not in [SHOW_CHANNELS]: its
 * pages, with seasons, are its own. A show's name is its title, as its episodes and the folders of its downloads have it.
 */
object JojChannel : ShowChannel(Tab.JOJ, "joj", "JOJ", DownloadManager.ROOT_JOJ, R.drawable.logo_joj) {
    override val autoShows get() = JojShows.subscribedShows()
    override fun show(name: String): Show? = autoShows.find { it.name == name } ?: JojShows.known(name)
    override suspend fun fetch(show: Show, quick: Boolean) = JojScraper.fetchNewest(JojShows.pageOf(show)).episodes
    override suspend fun resolve(episodeUrl: String) = JojScraper.resolvePlayableUrl(episodeUrl)
    override val feed get() = JojFeed
    override fun tellsTime(episodeUrl: String) = "joj.sk/relacia/" in episodeUrl || "play.joj.sk/player/" in episodeUrl
    /** The site gives only the day; when it was on that day is in JOJ's programme, which goes back a few days. */
    override suspend fun timeOf(episode: Episode): String =
        JojGuide.firstRuns(java.time.LocalDate.parse(episode.date))[TvSubscriptions.bare(episode.showName)].orEmpty()
}

/** The newest episodes of JOJ's shows, from the page of each show that still gets some ([JojShows.alive]): there is no one list of them. */
object JojFeed : NewestFeed("joj", "JOJ") {
    override val channels get() = listOf<ShowChannel>(JojChannel)

    override suspend fun load(onFirst: suspend (List<Episode>) -> Unit, force: Boolean): List<Episode> = withContext(Dispatchers.IO) {
        val context = JojShows.context ?: return@withContext emptyList()
        if (JojShows.all().isEmpty() || !JojPages.any(context)) JojShows.refresh(context)
        val kept = recent(JojShows.alive(context).flatMap { JojPages.of(context, it).episodes })
        if (kept.isNotEmpty()) onFirst(kept)
        mergeQuick(this@JojFeed, kept, quickNew(kept))
    }

    override suspend fun quickNew(known: List<Episode>, onProgress: (Float) -> Unit): List<Episode> = withContext(Dispatchers.IO) {
        val context = JojShows.context ?: return@withContext emptyList()
        val shows = JojShows.alive(context)
        val gate = Semaphore(5)
        val done = java.util.concurrent.atomic.AtomicInteger()
        val read = coroutineScope {
            shows.map { show ->
                async {
                    gate.withPermit {
                        try { JojScraper.fetchNewest(show).also { JojPages.save(context, show, it) }.episodes }
                        catch (e: java.io.IOException) { AppLogger.w("JojFeed", "${show.title}: ${e.message}"); null }
                    }.also { onProgress(done.incrementAndGet() / shows.size.toFloat()) }
                }
            }.awaitAll()
        }
        if (read.isNotEmpty() && read.all { it == null }) throw java.io.IOException("None of JOJ's shows could be read")
        val had = known.mapTo(HashSet()) { it.url }
        recent(read.filterNotNull().flatten()).filter { it.url !in had }
    }

    private fun recent(episodes: List<Episode>): List<Episode> {
        val since = java.time.LocalDate.now(TvGuide.zone).minusDays(TvSubscriptions.ALIVE_DAYS).toString()
        return inOrder(episodes.filter { it.date >= since })
    }
}

/** JOJ24's shows as far as subscribing goes: they are among the YouTube channels, each with its switch, and downloaded with them. */
object Joj24Channel : ShowChannel(Tab.JOJ24, "joj24", "JOJ24", DownloadManager.ROOT_JOJ24, R.drawable.logo_joj24) {
    fun all(): List<YouTubeChannel> = CustomChannelManager.getAllYouTubeChannels().filter { Joj24Scraper.handles(it) }

    /**
     * Those of [channels] whose whole programmes get to the site. Of Štúdio 24 only single interviews do (7 to 28 minutes, days with
     * none; seen 2026-12-27), so who wants the programme has to record it.
     */
    fun whole(channels: List<YouTubeChannel>) = channels.filter { Joj24Scraper.handles(it) && it.name != "joj24-studio-24" }
    override fun show(name: String): Show? = all().find { it.name == name }?.let { Show(it.name, it.displayName, it.channelUrl) }
    override suspend fun fetch(show: Show, quick: Boolean): List<Episode> = all().find { it.name == show.name }?.let { YouTubeScraper.fetchEpisodes(it) }.orEmpty()
    override suspend fun resolve(episodeUrl: String) = Joj24Scraper.resolvePlayUrl(Joj24Scraper.videoOf(episodeUrl, ""))
    override val feed get() = Joj24Feed
    /** One folder for all its shows. */
    override fun folderOf(show: Show) = folder
}

/** The newest episodes of JOJ24's shows: the first page of each, and the articles on it that aren't known yet. */
object Joj24Feed : NewestFeed("joj24", "JOJ24") {
    override val channels get() = listOf<ShowChannel>(Joj24Channel)

    override suspend fun load(onFirst: suspend (List<Episode>) -> Unit, force: Boolean): List<Episode> {
        JojShows.context?.let { ShowLists.of(it, "newest:$key") }?.let(Joj24Scraper::remember)
        return read {}
    }

    override suspend fun quickNew(known: List<Episode>, onProgress: (Float) -> Unit): List<Episode> {
        Joj24Scraper.remember(known)
        val had = known.mapTo(HashSet()) { it.url }
        return read(onProgress).filter { it.url !in had }
    }

    private suspend fun read(onProgress: (Float) -> Unit): List<Episode> = coroutineScope {
        val shows = Joj24Channel.all()
        val gate = Semaphore(3)
        val done = java.util.concurrent.atomic.AtomicInteger()
        val lists = shows.map { show ->
            async {
                gate.withPermit {
                    try { Joj24Scraper.fetchEpisodes(show, maxPages = 1) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { AppLogger.w("Joj24Feed", "${show.displayName}: ${e.message}"); null }
                }.also { onProgress(done.incrementAndGet() / shows.size.toFloat()) }
            }
        }.awaitAll()
        if (lists.isNotEmpty() && lists.all { it == null }) throw java.io.IOException("None of JOJ24's shows could be read")
        inOrder(lists.filterNotNull().flatten()).distinctBy { it.url }
    }
}

/**
 * The newest videos of the channels followed on YouTube (its Odbery), without Shorts and what is on air. They are no shows of the
 * app's: whose each is stays beside them ([foundOf]), for the card's round picture and the player.
 */
object YtSubsFeed : NewestFeed("ytsubs", "YouTube") {
    override val tabs get() = listOf(Tab.YOUTUBE)
    override fun tabOf(episode: Episode) = Tab.YOUTUBE

    /** Older ones keep the day YouTube's "3 weeks ago" gives; asking every page for the exact time would be a lot of reading. */
    private const val EXACT_DAYS = 7L
    private const val PREFS = "yt_subs"
    private val from = java.util.concurrent.ConcurrentHashMap<String, YtChannelRef>()
    @Volatile private var app: android.content.Context? = null

    fun init(context: android.content.Context) {
        app = context.applicationContext
        val kept = context.getSharedPreferences(PREFS, 0).all
        for ((url, ref) in kept) (ref as? String)?.let { s ->
            runCatching { org.json.JSONObject(s) }.getOrNull()?.let { from[url] = YtChannelRef(it.optString("id"), it.optString("name"), it.optString("handle"), it.optString("avatar").ifBlank { null }) }
        }
    }

    /** [episode] of this feed as the video it is on YouTube; null for any other episode. */
    fun foundOf(episode: Episode): FoundVideo? = from[episode.url]?.let { FoundVideo(episode, channel = it.name, from = it) }

    override suspend fun load(onFirst: suspend (List<Episode>) -> Unit, force: Boolean): List<Episode> {
        if (!YouTubeAccount.isSignedIn.value) return emptyList()
        val page = YouTubeLists.feed(YtFeed.SUBSCRIPTIONS).videos.filter { !it.live && !it.short }
        return exact(page).also { keep(page) }
    }

    override suspend fun quickNew(known: List<Episode>, onProgress: (Float) -> Unit): List<Episode> {
        if (!YouTubeAccount.isSignedIn.value) return emptyList()
        val had = known.mapTo(HashSet()) { it.url }
        val fresh = YouTubeLists.feed(YtFeed.SUBSCRIPTIONS).videos.filter { !it.live && !it.short && it.episode.url !in had }
        onProgress(0.5f)
        fresh.forEach(::name)
        app?.getSharedPreferences(PREFS, 0)?.edit()?.apply { fresh.forEach { v -> v.from?.let { putString(v.episode.url, json(it)) } } }?.apply()
        return exact(fresh)
    }

    private fun name(v: FoundVideo) { v.from?.let { from[v.episode.url] = it } }
    private fun json(c: YtChannelRef) = org.json.JSONObject().put("id", c.id).put("name", c.name).put("handle", c.handle).put("avatar", c.avatar ?: "").toString()

    /** Whose the videos of a whole list are, in place of the last list's. */
    private fun keep(videos: List<FoundVideo>) {
        videos.forEach(::name)
        app?.getSharedPreferences(PREFS, 0)?.edit()?.clear()?.apply { videos.forEach { v -> v.from?.let { putString(v.episode.url, json(it)) } } }?.apply()
    }

    /** The videos with their day and time: from each one's page, once ([BroadcastTimes]); one that can't be read has the day only. */
    private suspend fun exact(videos: List<FoundVideo>): List<Episode> = coroutineScope {
        val since = java.time.LocalDate.now().minusDays(EXACT_DAYS).toString()
        videos.map { v ->
            async {
                val e = v.episode.copy(date = dayOf(v.published))
                val context = app
                if (context == null || e.date < since) return@async e
                BroadcastTimes.ask(context, e)
                BroadcastTimes.moment(context, e.url)?.let { (day, time) -> e.copy(date = day, time = time) } ?: e
            }
        }.awaitAll()
    }

    /** The day of "5 hours ago", "Streamed 2 days ago"; today for what says nothing: the list has the newest. */
    internal fun dayOf(published: String?, now: java.time.LocalDateTime = java.time.LocalDateTime.now()): String {
        val (n, unit) = AGO.find(published?.lowercase().orEmpty())?.destructured?.let { (n, u) -> n.toLong() to u } ?: return now.toLocalDate().toString()
        return when (unit) {
            "second" -> now
            "minute" -> now.minusMinutes(n)
            "hour" -> now.minusHours(n)
            "day" -> now.minusDays(n)
            "week" -> now.minusWeeks(n)
            "month" -> now.minusMonths(n)
            else -> now.minusYears(n)
        }.toLocalDate().toString()
    }
    private val AGO = Regex("""(\d+) (second|minute|hour|day|week|month|year)s? ago""")

    /** Nothing of one account's list stays for the next one. */
    fun forget(context: android.content.Context) {
        from.clear()
        context.getSharedPreferences(PREFS, 0).edit().clear().apply()
        ShowLists.forget(context, "newest:$key")
    }
}

/** The channels whose subscribed shows [AutoDownloadWorker] looks through (JOJ24's are among the YouTube channels there). */
val AUTO_CHANNELS: List<ShowChannel> by lazy { SHOW_CHANNELS + JojChannel }

private val NAMED_CHANNELS: List<ShowChannel> by lazy { AUTO_CHANNELS + Joj24Channel }

fun channelAt(tab: Tab?): ShowChannel? = SHOW_CHANNELS.find { it.tab == tab }
/** The channel of the show an episode or a download names ([Episode.showName]). */
fun channelOf(showName: String): ShowChannel? = NAMED_CHANNELS.find { it.show(showName) != null }

/**
 * [episodes] newest first, by day. Within a day: by broadcast time when [byTime] (the timed ones sort among
 * themselves, newest first, the timeless keep their places), else in the order they arrived — the site's own
 * list order for Markíza.
 */
fun inOrder(episodes: List<Episode>, byTime: Boolean = true): List<Episode> =
    airedByNow(episodes).groupBy { it.date }.toSortedMap(reverseOrder()).values.flatMap { day ->
        if (!byTime) day else {
            val timed = day.filter { it.time.isNotBlank() }.sortedByDescending { it.time }.iterator()
            day.map { if (it.time.isBlank()) it else timed.next() }
        }
    }

/**
 * [episodes] without the ones dated in the future: a morning show's next episode is often published the evening
 * before, and sorting by date would put tomorrow's Teleráno ahead of tonight's news. Undated ones stay (they sort
 * last), as do dates that don't parse. Tomorrow they are picked up again like any new episode.
 */
private val EPISODE_ID = Regex("""(?:video-epizoda|archiv/\d+)/(\d+)""")

/** The episode's number in its site's own sequence (Markíza's video-epizoda id, STVR's archive id), 0 when its address has none. */
internal fun episodeIdOf(url: String): Long = EPISODE_ID.find(url)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

internal fun airedByNow(episodes: List<Episode>): List<Episode> {
    val today = java.time.LocalDate.now()
    return episodes.filter { e ->
        e.date.isBlank() || runCatching { java.time.LocalDate.parse(e.date) }.getOrNull()?.let { !it.isAfter(today) } ?: true
    }
}
