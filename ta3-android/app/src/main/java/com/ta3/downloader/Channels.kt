package com.ta3.downloader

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

    /** The list its shows and episodes come from, when the site has one list for all of them. */
    open val feed: NewestFeed? = null

    /** Folder of a show's downloads, inside Download. */
    open fun folderOf(show: Show) = "$folder/${show.name}"
    /** What the file of a download is called. */
    open fun fileTitle(episode: Episode) = episode.title
}

object Ta3Channel : ShowChannel(Tab.EPISODES, "ta3", "TA3", "TA3", R.drawable.logo_ta3) {
    override val shows get() = TA3_SHOWS
    override suspend fun fetch(show: Show, quick: Boolean) = Scraper.fetchEpisodes(show)
    override suspend fun resolve(episodeUrl: String) = Scraper.resolveM3u8(episodeUrl)
}

object StvrChannel : ShowChannel(Tab.STVR, "stvr", "STVR", "STVR", R.drawable.logo_stvr) {
    override val shows get() = STVR_SHOWS
    override suspend fun fetch(show: Show, quick: Boolean) = StvScraper.fetchEpisodes(show, maxPages = if (quick) 1 else 5)
    override suspend fun withPictures(episodes: List<Episode>, limit: Int) = StvScraper.withPosters(episodes, limit)
    override suspend fun resolve(episodeUrl: String) = StvScraper.resolveM3u8(episodeUrl)
    override fun tellsTime(episodeUrl: String) = StvScraper.isEpisodeUrl(episodeUrl)
    override suspend fun timeOf(episode: Episode) = StvScraper.fetchTime(episode)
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
    val channels by lazy { SHOW_CHANNELS.filter { it.feed === this } }

    /**
     * The newest first, each with the show of its channel ([ShowChannel.show]); one that was on two channels is there
     * for both. [onFirst] gets the first of them while the rest load.
     */
    abstract suspend fun load(onFirst: suspend (List<Episode>) -> Unit = {}, force: Boolean = false): List<Episode>
}

/** Every full episode markiza.sk has free now, about two weeks of them. */
object MarkizaFeed : NewestFeed("markiza", "Nestihli ste v TV") {
    override suspend fun load(onFirst: suspend (List<Episode>) -> Unit, force: Boolean) = MarkizaScraper.fetchNewest(onFirst, force)
}

/** One of the channels of markiza.sk; [key] is what the site calls it in its TV programme. Played and downloaded by hand only. */
class MarkizaChannel(tab: Tab, key: String, label: String, folder: String, logo: Int) : ShowChannel(tab, key, label, folder, logo) {
    /** A show is known by its channel and title, so a download keeps its name after the show has left the site. */
    fun showName(title: String) = "$key:$title"

    override fun show(name: String) =
        if (name.startsWith("$key:")) Show(name, name.removePrefix("$key:"), "${MarkizaScraper.BASE}/relacie") else null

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

val SHOW_CHANNELS: List<ShowChannel> = listOf(Ta3Channel, StvrChannel, TyzdenChannel) + MARKIZA_CHANNELS

/** The lists of newest episodes that channels share. */
val FEEDS: List<NewestFeed> = SHOW_CHANNELS.mapNotNull { it.feed }.distinct()

fun channelAt(tab: Tab?): ShowChannel? = SHOW_CHANNELS.find { it.tab == tab }
/** The channel of the show an episode or a download names ([Episode.showName]). */
fun channelOf(showName: String): ShowChannel? = SHOW_CHANNELS.find { it.show(showName) != null }

/**
 * [episodes] with each day's in the order of their times. A day with a time missing keeps the site's order, which
 * is the order of broadcast except for the few it puts on top.
 */
fun inOrder(episodes: List<Episode>): List<Episode> =
    episodes.groupBy { it.date }.toSortedMap(reverseOrder()).values.flatMap { day ->
        if (day.any { it.time.isBlank() }) day else day.sortedByDescending { it.time }
    }
