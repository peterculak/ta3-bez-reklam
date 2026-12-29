package com.ta3.downloader

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The show a channel has open (or had last), with its list. */
data class OpenShow(
    val show: Show,
    val episodes: List<Episode> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val query: String = ""
) {
    /** What the search on the show's page leaves. */
    val found: List<Episode> get() = query.lowercase().let { q -> if (q.isEmpty()) episodes else episodes.filter { q in it.title.lowercase() || q in it.date } }
}

data class UiState(
    // The channels made of shows ([SHOW_CHANNELS])
    /** Each one's shows, in the user's order. */
    val shows: Map<Tab, List<Show>> = SHOW_CHANNELS.associate { it.tab to it.shows },
    val open: Map<Tab, OpenShow> = emptyMap(),
    /** The newest episodes of all shows of a channel that has a [ShowChannel.feed]; no entry until they are known. */
    val newest: Map<Tab, List<Episode>> = emptyMap(),
    val downloadedFiles: List<DownloadedFile> = emptyList(),
    val activeDownloads: Map<String, ActiveDownload> = emptyMap(),
    val selectedTab: Tab = Tab.EPISODES,
    // JOJ archive — poster-tile browse of joj.sk/relacie; play/download only, no auto-download
    val jojShows: List<JojShow> = emptyList(),
    val jojShowsLoading: Boolean = false,
    /** Its shows that get new episodes ([JojShows.current]). */
    val jojCurrent: Map<String, String> = emptyMap(),
    val jojShowsError: String? = null,
    val jojSelectedShow: JojShow? = null,   // null = showing the shows grid, non-null = its full-screen detail page
    val jojShowDetail: JojShowDetail? = null,
    /** The open show's detail has been asked for and come, or failed. */
    val jojDetailDone: Boolean = false,
    val jojEpisodes: List<Episode> = emptyList(),
    val jojEpisodesPage: Int = 0,
    val jojHasMoreEpisodes: Boolean = true,
    val jojLoadingEpisodes: Boolean = false,
    val jojEpisodeLoadError: String? = null,
    val jojShowSearchQuery: String = "",
    // Seasons, newest first (see JojScraper.fetchSeasons) — jojSeasonIndex is the one the user
    // has picked via the season chips (defaults to the newest, index 0).
    val jojSeasons: List<JojSeason> = emptyList(),
    val jojSeasonIndex: Int = 0,
    // TA3 archive — poster-tile browse of ta3.com/archiv; subscribing to a show auto-downloads it (see Ta3Shows)
    val ta3Shows: List<Ta3ArchiveShow> = emptyList(),
    val ta3ShowsLoading: Boolean = false,
    val ta3ShowsError: String? = null,
    val ta3SelectedShow: Ta3ArchiveShow? = null,
    val ta3Episodes: List<Episode> = emptyList(),
    val ta3EpisodesPage: Int = 0,
    val ta3HasMoreEpisodes: Boolean = true,
    val ta3LoadingEpisodes: Boolean = false,
    val ta3EpisodeLoadError: String? = null,
    val ta3ShowSearchQuery: String = "",
    val ta3EpisodeQuery: String = "",
    // Settings
    val syncIntervalHours: Int = AppSettings.DEFAULT_INTERVAL_HOURS,
    val autoDownloadEnabled: Boolean = true,
    val wifiOnlyDownload: Boolean = true,
    val autoDeleteEnabled: Boolean = true,
    val autoDeleteDays: Int = 7,
    val autoDeleteVideoDays: Int = 3,
    val autoDownloadVideo: Boolean = true,
    val videoOnMobile: Boolean = false,
    val keepYoutubeDownloads: Boolean = false,
    /** Which shows are downloaded by themselves, by show name. */
    val showEnabledMap: Map<String, Boolean> = emptyMap(),
    /** STVR archive shows subscribed to with the bell, by show name ("jednotka:Názov"); see [StvrShows]. */
    val stvrSubscribed: Set<String> = emptySet(),
    /** Markíza archive shows subscribed to with the bell, by show name ("markiza:Názov"); see [MarkizaShows]. */
    val markizaSubscribed: Set<String> = emptySet(),
    val prehrajEmail: String = "",
    val prehrajPassword: String = "",
    // Prehraj.to: the open film's files
    val prehrajSearchResults: List<PrehrajMovie> = emptyList(),
    val prehrajSearching: Boolean = false,
    val prehrajSearchError: String? = null,
    // Logging
    val loggingEnabled: Boolean = false,
    val logFileSize: Long = 0L,
    val logFilePath: String = "",
    val prehrajLogin: PrehrajLogin.State = PrehrajLogin.State(),
    // Prehraj browse (TMDB)
    val browseType: String = "movie",                   // "movie" | "tv"
    val browseRows: Map<String, List<TmdbItem>> = emptyMap(),   // key "<type>:<category>"
    val browseGenres: Map<String, List<TmdbGenre>> = emptyMap(),
    val browseGenre: TmdbGenre? = null,
    val browseGenreItems: List<TmdbItem> = emptyList(),
    val browseGenrePage: Int = 1,
    val browseSort: TmdbSort = TmdbSort.RECOMMENDED,
    /** Loaded items + last page per "<type>:<chipId>", so switching chips back restores the list and its scroll. */
    val browseListCache: Map<String, Pair<List<TmdbItem>, Int>> = emptyMap(),
    val browseLoading: Boolean = false,
    val browseError: String? = null,
    val movieDetail: TmdbItem? = null,                  // full-screen movie / series page
    /** Whether the open page plays as soon as it has loaded (Home's "Pokračovať"), not paused. */
    val moviePlay: Boolean = false,
    /** The open film's or series' names to find its files with (TMDB's title, Czech title, original title). */
    val movieTitles: List<String> = emptyList(),
    val movieDetails: TmdbDetails? = null,
    val browseSeasons: List<TmdbSeason> = emptyList(),
    val browseSelectedSeason: Int = 1,
    val browseEpisodes: List<TmdbEpisode> = emptyList(),
    /** The season [browseEpisodes] belong to; differs from [browseSelectedSeason] while the picked one loads. */
    val browseEpisodesSeason: Int = 0,
    // YouTube
    val allYtChannels: List<YouTubeChannel> = emptyList(),
    val selectedYtChannel: YouTubeChannel? = null,
    val ytEpisodes: List<Episode> = emptyList(),
    val ytLoadingEpisodes: Boolean = false,
    val ytEpisodeLoadError: String? = null,
    val ytSearchQuery: String = "",
    /** The user's own lists on YouTube ([YouTubeAccount]); [ytRefreshing]: one is being read again, its cards stay. */
    val ytFeeds: Map<YtFeed, FoundResults> = emptyMap(),
    /** The Short the Shorts tab starts on when nobody is signed in. */
    val ytShortsStart: FoundResults = FoundResults(),
    val ytRefreshing: Boolean = false,
    /** When one of them last came: the page then shows it from its top. */
    val ytRefreshed: Long = 0,
    /** The channels the user follows there. */
    val ytFollowed: List<YtChannelRef> = emptyList(),
    val ytFollowedLoading: Boolean = false,
    val ytFollowedError: String? = null,
    /** The ids of the followed channels YouTube marks with new videos, and the order its guide lists them in. */
    val ytNew: Set<String> = emptySet(),
    val ytGuideOrder: List<String> = emptyList(),
    /** Vy: which of its pages is open (null = Vy itself; see [VyPage]). */
    val vyPage: String? = null,
    /** Where a Vy page was opened from (the bell over Kanály → YouTube): back returns there, not to Vy. */
    val vyFrom: Dest? = null,
    /** The Vy page under an open playlist of Rebríčky: back goes to it first (like [vyFrom], cleared when another page is opened). */
    val vyUnder: String? = null,
    /** Rebríčky → Hype. */
    val ytHype: YtHype = YtHype(),
    /** How many notifications YouTube's bell says are new, and the notifications themselves. */
    val ytUnseen: Int = 0,
    val ytNotices: YtNotices = YtNotices(),
    /** What was watched on YouTube, its playlists, and the videos of those opened. */
    val ytHistory: YtHistory = YtHistory(),
    val ytPlaylists: YtPlaylists = YtPlaylists(),
    val ytPlaylistVideos: Map<String, FoundResults> = emptyMap(),
    /** Uložiť do playlistu: the video whose sheet is open, whose "Nový playlist" is open, each video's playlists as known, the message. */
    val ytSave: YtSaveVideo? = null,
    val ytNewPlaylist: YtSaveVideo? = null,
    val ytSaveTargets: Map<String, List<YtSaveTarget>> = emptyMap(),
    val ytSaved: YtSavedNote? = null,
    /** The channel of YouTube whose page is open. */
    val ytPage: YtPage? = null,
    /** The programme whose page is open over the TV programme. */
    val programme: OpenProgramme? = null,
    /** The programme whose show's archive page is open: back leads to its page. */
    val programmeUnder: OpenProgramme? = null,
    /** What is being set up to download by itself (without a name yet: a new one). */
    val ytRule: YouTubeChannel? = null,
    /** "Uvoľniť miesto" is open; [freeSpaceChannel] is the channel it starts on (null: none picked). */
    val freeSpaceOpen: Boolean = false,
    val freeSpaceChannel: String? = null,
    /** What Hľadať looks through (issue 20b); [searchFrom] is the page it was opened from, where back leads (YOUTUBE: Kanály → YouTube). */
    val searchScope: SearchScope = SearchScope.ALL,
    val searchFrom: Dest = Dest.HOME,
    val ytChannelEnabledMap: Map<String, Boolean> = emptyMap(),
    val showMinDurationMap: Map<String, Int> = emptyMap(),
    val pendingShareUrl: String? = null,
    val customChannelUrlInput: String = "",
    val customChannelNameInput: String = "",
    val pendingSharedChannel: Pair<String, String>? = null,  // url to displayName
    // Ordering
    val mainTabs: List<Tab> = emptyList(),
    val sectionOrder: List<String> = emptyList(),
    val expandedSections: Set<String> = SHOW_CHANNELS.map { it.key }.toSet() + setOf("yt", "joj24", "tabs", "stvr", "markiza", "joj"),
    val expandedItems: Set<String> = emptySet(),
    // Navigation (bottom bar): where the user is, which channel and whether a show page is open over it
    val dest: Dest = Dest.HOME,
    val openChannel: Tab? = null,
    val showOpen: Boolean = false,
    /** Channels and shows as a grid of pictures (true) or a list. */
    val gridView: Boolean = true,
    /** Latest picture of each show (by show name), kept from the last time its episodes loaded. */
    val showPictures: Map<String, String> = emptyMap(),
    /** Channel whose "Play all" queue is being put together. */
    val playAllLoading: Tab? = null,
    /** Key of the feed a manual sync (a Markíza channel page's button) is re-reading the site for, null when none. */
    val feedSyncing: String? = null,
    /** A feed's quick check (Home's pull-to-refresh, the five-minute poll) is running. */
    val quickChecking: Boolean = false,
    /** How far the running quick checks have got against how long they usually take (0..1); 1 = just finished. */
    val quickProgress: Float = 0f,
    /** How channel pages order their shows. */
    val showsSort: ShowsSort = ShowsSort.NEWEST,
    /** Stiahnuté's channel pill (null = all). */
    val downloadsChannel: String? = null,
    /** Where Nastavenia was opened from by a notice: back leads there. */
    val settingsFrom: Dest? = null,
    /** Stiahnuté still has to tell about swiping a row to delete it. */
    val swipeTip: Boolean = false,
    /** Hľadať's videos found online, by where they were found. */
    val found: Map<FoundSource, FoundResults> = emptyMap(),
    /** Hľadať's films and series (TMDB) and the query they are for. */
    val foundFilms: List<TmdbItem> = emptyList(),
    val foundFilmsQuery: String = "",
    /** How many of TMDB's pages [foundFilms] holds, and whether there are more. */
    val foundFilmsPage: Int = 0,
    val foundFilmsMore: Boolean = false,
    /** Message shown in UpdateCard (for the update flow's own status, etc.). */
    val updateCardMessage: String? = null
)

/** Videos found online for [query]; while [loading], [videos] are still the last query's. */
data class FoundResults(
    val query: String = "",
    val videos: List<FoundVideo> = emptyList(),
    val loading: Boolean = false,
    /** There are more to load. */
    val more: Boolean = false,
    /** Why the search (or loading more) failed. */
    val error: String? = null
)

/** What was watched on YouTube as far as it is read; [more]: there are more days. */
data class YtHistory(val days: List<YtDay> = emptyList(), val loading: Boolean = false, val more: Boolean = false, val error: String? = null, val loaded: Boolean = false)

/** The user's playlists on YouTube. */
data class YtPlaylists(
    val all: List<YtPlaylist> = emptyList(), val loading: Boolean = false, val error: String? = null, val loaded: Boolean = false,
    /** The Library's "Hudba" filter: null = not read. */
    val music: List<YtPlaylist>? = null, val musicLoading: Boolean = false, val musicError: String? = null
)

/** The notifications of YouTube's bell as far as they are read. */
data class YtNotices(val list: List<YtNotice> = emptyList(), val loading: Boolean = false, val error: String? = null, val loaded: Boolean = false)

/** The categories of Rebríčky → Hype as far as they are read. */
data class YtHype(val shelves: List<YtShelf> = emptyList(), val loading: Boolean = false, val error: String? = null, val loaded: Boolean = false)

/** The names of Vy's pages ([UiState.vyPage]); a playlist's is "list:" and its id. */
object VyPage {
    const val HISTORY = "history"
    const val FOLLOWED = "followed"
    const val DOWNLOADING = "downloading"
    const val NOTICES = "notices"
    const val CHARTS = "charts"
    const val GAMING = "gaming"
    const val LIST = "list:"
}

/** A channel's open page. [key] stays the same while more of it is learned. */
data class YtPage(val key: String, val ref: YtChannelRef, val info: YtChannelInfo? = null, val part: YtPart = YtPart.VIDEOS, val found: FoundResults = FoundResults(loading = true))

/** A programme of the TV programme whose page is open; [channel] is [LiveChannel.key]. */
data class OpenProgramme(val channel: String, val programme: Programme) {
    val key get() = "$channel:${programme.start}"
}

/** The bottom bar's places. */
enum class Dest { HOME, CHANNELS, SHORTS, NAZIVO, DOWNLOADED, SEARCH, SETTINGS, VY, /** The TV programme, opened from Naživo. */ GUIDE }

/** What a Hľadať looks through: everything (from Domov), or only the page it was opened from. */
enum class SearchScope { ALL, YOUTUBE, PREHRAJ, DOWNLOADS, SHORTS, LIVE, VY, CHANNELS }

/** Back from Hľadať: to the page it was opened from, as it was; from Kanály → YouTube's or Prehraj.to's, to that. */
fun searchBack(st: UiState): UiState =
    when (st.searchScope) {
        SearchScope.YOUTUBE -> st.copy(dest = Dest.CHANNELS, openChannel = Tab.YOUTUBE, searchScope = SearchScope.ALL)
        SearchScope.PREHRAJ -> st.copy(dest = Dest.CHANNELS, openChannel = Tab.PREHRAJ, searchScope = SearchScope.ALL)
        else -> st.copy(dest = st.searchFrom)
    }

/** One show of a channel, whatever the source: its key (Episode.showName) and its name on screen. */
data class ShowRef(val channel: Tab, val name: String, val title: String)

/** How a channel page orders its shows. [NEWEST] is the order they arrive in: the show with the newest episode first. */
enum class ShowsSort(val label: String) {
    NAME_ASC("Podľa názvu A–Z"), NAME_DESC("Podľa názvu Z–A"), NEWEST("Najnovšie")
}

internal fun List<ShowRef>.sortedFor(sort: ShowsSort): List<ShowRef> = when (sort) {
    ShowsSort.NEWEST -> this
    ShowsSort.NAME_ASC -> sortedWith(compareBy(java.text.Collator.getInstance(java.util.Locale("sk"))) { it.title })
    ShowsSort.NAME_DESC -> sortedWith(compareBy(java.text.Collator.getInstance(java.util.Locale("sk"))) { it.title }).reversed()
}

enum class Tab { EPISODES, TYZDEN, YOUTUBE, DOWNLOADS, SETTINGS, PREHRAJ, JOJ, JOJ24, MARKIZA, DOMA, DAJTO, KRIMI, KLASIK, JEDNOTKA, DVOJKA, STVR24, SPORT, TA3_ARCHIVE }

/** Scroll positions of the Prehraj browse screens, kept here so they survive leaving/re-entering the composition. */
class BrowseScroll {
    private val lists = mutableMapOf<String, androidx.compose.foundation.lazy.LazyListState>()
    private val grids = mutableMapOf<String, androidx.compose.foundation.lazy.grid.LazyGridState>()
    fun list(key: String) = lists.getOrPut(key) { androidx.compose.foundation.lazy.LazyListState() }
    fun grid(key: String) = grids.getOrPut(key) { androidx.compose.foundation.lazy.grid.LazyGridState() }
    private val scrolls = mutableMapOf<String, androidx.compose.foundation.ScrollState>()
    fun scrollState(key: String) = scrolls.getOrPut(key) { androidx.compose.foundation.ScrollState(0) }
    fun resetGrids() = grids.clear()
    /** Forget a saved position so the next visit starts at the top. */
    fun dropGrid(key: String) { grids.remove(key) }
}

/** How long a JOJ show already opened is shown as it was, without asking the site again. */
private const val JOJ_FRESH_MS = 30 * 60_000L

/** How long the user's YouTube lists are shown as they were, without asking again. */
private const val YT_FRESH_MS = 15 * 60_000L
private const val YT_NEW_MS = 5 * 60_000L
/** Where Hry's videos are kept among the playlists' ([UiState.ytPlaylistVideos]); no playlist has this id. */
internal const val YT_GAMING_KEY = "yt:gaming"
/** YouTube's own `timeoutMs` for the bell's count. */
private const val YT_UNSEEN_MS = 30 * 60_000L

/** How often the open app runs each feed's quick check ([NewestFeed.quickNew]), and how old a feed's last ask must be before returning to the app asks it again. */
private const val FEED_QUICK_MS = 5 * 60_000L

/** The next estimate of a feed's quick-check length from its last ones: the two averaged, never under a blink. */
internal fun nextQuickEstimateMs(previousMs: Long, durationMs: Long): Long =
    if (previousMs <= 0) durationMs.coerceAtLeast(800) else ((previousMs + durationMs) / 2).coerceAtLeast(800)

/** The channels followed once [ref] is followed ([on]: it comes first, as on YouTube) or not any more. */
internal fun followedAfter(list: List<YtChannelRef>, ref: YtChannelRef, on: Boolean): List<YtChannelRef> {
    val rest = list.filter { it.id != ref.id }
    return if (on) listOf(ref) + rest else rest
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val browseScroll = BrowseScroll()

    private val downloadManager = DownloadManager(application)
    private val settings = AppSettings(application)
    private val workManager = WorkManager.getInstance(application)

    // before init, which loads the feeds and watches the sign-in
    private val newestJobs = HashMap<String, kotlinx.coroutines.Job>()
    private val ytMore = HashMap<YtFeed, suspend () -> FoundPage>()
    private val ytJobs = HashMap<YtFeed, kotlinx.coroutines.Job>()
    private val ytReadAt = HashMap<YtFeed, Long>()
    // forgetYtLists runs from init when nobody is signed in, so what it clears has to be made before init
    private val quickJobs = HashMap<String, kotlinx.coroutines.Job>()
    private val ytSaveChanges = HashMap<String, MutableList<YtSaveChange>>()
    private val ytSaveJobs = HashMap<Pair<String, String>, kotlinx.coroutines.Job>()
    private val ytSaveReads = HashMap<String, kotlinx.coroutines.Job>()
    private val ytPlaylistMore = HashMap<String, suspend () -> FoundPage>()
    private val ytPlaylistJobs = HashMap<String, kotlinx.coroutines.Job>()
    private var ytMusicJob: kotlinx.coroutines.Job? = null
    private var ytNewJob: kotlinx.coroutines.Job? = null
    private var ytNewAt = 0L
    private var ytUnseenJob: kotlinx.coroutines.Job? = null
    private var ytUnseenAt = 0L
    private var ytNoticesJob: kotlinx.coroutines.Job? = null
    private var ytHypeJob: kotlinx.coroutines.Job? = null
    private val _state = MutableStateFlow(
        UiState(
            syncIntervalHours = settings.syncIntervalHours,
            autoDownloadEnabled = settings.autoDownloadEnabled,
            wifiOnlyDownload = settings.wifiOnlyDownload,
            autoDeleteEnabled = settings.autoDeleteEnabled,
            autoDeleteDays = settings.autoDeleteDays,
            autoDeleteVideoDays = settings.autoDeleteVideoDays,
            autoDownloadVideo = settings.autoDownloadVideo,
            videoOnMobile = settings.videoOnMobile,
            keepYoutubeDownloads = settings.keepYoutubeDownloads,
            showEnabledMap = SHOW_CHANNELS.flatMap { it.autoShows }.associate { it.name to settings.isShowEnabled(it.name) },
            stvrSubscribed = StvrShows.subscribedShows().map { it.name }.toSet(),
            markizaSubscribed = MarkizaShows.subscribedShows().map { it.name }.toSet(),
            ytChannelEnabledMap = CustomChannelManager.getAllYouTubeChannels().associate { it.name to settings.isShowEnabled(it.name) },
            showMinDurationMap = CustomChannelManager.getAllYouTubeChannels().associate { it.name to settings.getMinDurationMinutes(it.name) },
            mainTabs = getSortedMainTabs(settings),
            shows = SHOW_CHANNELS.associate { it.tab to sortedShows(settings, it) },
            allYtChannels = getSortedYtChannels(settings),
            selectedYtChannel = getSortedYtChannels(settings).let { l -> l.firstOrNull { it.name == settings.selectedChip("yt") } ?: l.firstOrNull() },
            sectionOrder = settings.sectionOrder,
            prehrajEmail = settings.prehrajEmail,
            prehrajPassword = settings.prehrajPassword,
            loggingEnabled = settings.loggingEnabled,
            gridView = settings.gridView,
            showsSort = settings.showsSort,
            swipeTip = !settings.swipeTipSeen,
            downloadedFiles = FirstFrame.downloads().orEmpty()
        ).let { st ->
            // the open shows' lists as last loaded, until the fresh ones come
            fun last(show: String?) = show?.takeIf { it.isNotEmpty() }?.let { ShowLists.of(application, it) }.orEmpty()
            val newest = FEEDS.mapNotNull { f -> ShowLists.of(application, newestKey(f))?.let { byChannel(f, it) } }.fold(emptyMap<Tab, List<Episode>>()) { all, l -> all + l }
            st.copy(
                open = SHOW_CHANNELS.filter { it.picked }.mapNotNull { ch ->
                    val shows = st.shows[ch.tab].orEmpty()
                    val show = shows.firstOrNull { it.name == settings.selectedChip(ch.key) } ?: shows.firstOrNull() ?: return@mapNotNull null
                    ch.tab to OpenShow(show, last(show.name))
                }.toMap(),
                newest = newest, shows = st.shows + showsOfFeeds(newest),
                ytEpisodes = last(st.selectedYtChannel?.name)
            )
        }
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        AppLogger.init(getApplication())
        AppLogger.isEnabled = settings.loggingEnabled
        _state.update { st -> st.copy(showPictures = allShows(st).mapNotNull { r -> settings.showPicture(r.name)?.let { r.name to it } }.toMap() +
            st.newest.values.fold(emptyMap<String, String>()) { all, l -> all + picturesIn(l) } +
            listOfNotNull(settings.showPicture(PREHRAJ_PICTURE)?.let { PREHRAJ_PICTURE to it })) }
        if (Tab.JOJ in _state.value.mainTabs) loadJojShows(FirstFrame.jojShows())
        if (Tab.TA3_ARCHIVE in _state.value.mainTabs) loadTa3Shows(FirstFrame.ta3Shows())
        refreshLogSize()
        loadRegistry()
        Recordings.restore(getApplication())
        viewModelScope.launch(Dispatchers.IO) { TvSubscriptions.plan(getApplication()) }
        preloadLooks()
        observeActiveDownloads()
        viewModelScope.launch {
            // a video that was played or downloaded shows its time in the open list
            BroadcastTimes.noted.collect { _state.update { it.copy(ytEpisodes = BroadcastTimes.known(getApplication(), it.ytEpisodes)) } }
        }
        viewModelScope.launch {
            // the player's subscribe bell goes through [Subscriptions] (it has no viewmodel): keep the state's copies
            // of what is subscribed — the switches, the show lists, the page bells — true with it
            Subscriptions.changes.collect {
                _state.update { st -> st.copy(
                    stvrSubscribed = StvrShows.subscribedShows().map { it.name }.toSet(),
                    markizaSubscribed = MarkizaShows.subscribedShows().map { it.name }.toSet(),
                    showEnabledMap = st.showEnabledMap + AUTO_CHANNELS.flatMap { it.autoShows }.associate { it.name to settings.isShowEnabled(it.name) },
                    ytChannelEnabledMap = st.ytChannelEnabledMap + Joj24Channel.all().associate { it.name to settings.isShowEnabled(it.name) },
                    shows = st.shows + (Tab.EPISODES to sortedShows(settings, Ta3Channel))
                ) }
            }
        }
        loadChannels()
        _state.value.selectedYtChannel?.let { fetchYtEpisodes(it) }
        // while the app is open, ask every few minutes only for what is newest on the feeds' sites and slide it into Home
        viewModelScope.launch {
            while (true) {
                delay(FEED_QUICK_MS)
                quickCheckAll()
            }
        }
        viewModelScope.launch { YouTubeAccount.isSignedIn.collect { if (it) { launch(Dispatchers.IO) { YouTubeAccount.refreshProfile() }; loadNewest(YtSubsFeed) } else forgetYtLists() } }
        viewModelScope.launch { PrehrajLogin.state.collect { s -> _state.update { it.copy(prehrajLogin = s) } } }
        // at the start, so the first film needn't wait for it; should it fail, the first search tries again
        viewModelScope.launch { PrehrajLogin.ensure() }
        
        // Restore auto-download state from settings
        if (settings.autoDownloadEnabled) {
            AutoDownloadWorker.schedule(getApplication(), settings.syncIntervalHours)
        }
    }

    // ─── Auto refresh ──────────────────────────────────────────────────────────

    private var lastRefreshMs = System.currentTimeMillis()

    /** Called when the app returns to the foreground: re-fetch the episode lists if they are a few minutes old. */
    fun refreshIfStale() {
        // the cheap quick checks run even inside the full refresh's window, so coming back can bring what's new
        quickCheckAll()
        val now = System.currentTimeMillis()
        if (now - lastRefreshMs < 5 * 60_000L) return
        lastRefreshMs = now
        AppLogger.i("MainViewModel", "Foreground refresh of episode lists")
        loadRegistry()
        val st = _state.value
        loadChannels()
        st.selectedYtChannel?.let { fetchYtEpisodes(it) }
    }

    private var quickRunning = 0
    /** The current batch of quick checks: each feed's staged progress, weighted by how long it usually takes. */
    private var quickSession = 0
    private val quickLock = Any()
    private val quickFractions = HashMap<String, Float>()
    private var quickWeights = mapOf<String, Float>()

    /** How long [feed]'s quick check usually takes: the last ones kept on the phone, else a first guess per feed. */
    private fun quickEstimateMs(feed: NewestFeed): Long =
        settings.lastQuickDurationMs(feed.key).takeIf { it > 0 } ?: if (feed === StvrFeed) 12_000L else 2_500L

    /** One feed's staged progress (0..1) folded into the batch's bar: the feeds weigh by their usual lengths. */
    private fun quickProgressUpdate(feedKey: String, frac: Float) {
        val overall = synchronized(quickLock) {
            quickFractions[feedKey] = frac.coerceIn(0f, 1f)
            val total = quickWeights.values.sum()
            if (total <= 0f) return
            quickWeights.entries.sumOf { (k, w) -> (w * (quickFractions[k] ?: 0f)).toDouble() }.toFloat() / total
        }
        _state.update { if (it.quickChecking) it.copy(quickProgress = overall) else it }
    }

    /** Every feed's quick check (the five-minute poll, coming back to the app, Home's pull-to-refresh). */
    fun quickCheckAll(force: Boolean = false) = FEEDS.forEach { quickCheck(it, force) }

    /**
     * Only what is newest on [feed]'s site since the list already shown ([NewestFeed.quickNew]), merged into that
     * list and saved. What is on screen stays until the merged list is whole, the new cards then slide in at the
     * front of their rows (Home animates them); nothing scrolls the page to them. Skipped while [feed]'s full load
     * is running (it reads the site anyway) and until [FEED_QUICK_MS] after the feed's last ask — the ask time is
     * kept on the phone, so switching back from another app within five minutes asks nothing (a broadcast lands
     * far rarer than that), while a pull-to-refresh ([force]) always asks.
     */
    fun quickCheck(feed: NewestFeed, force: Boolean = false) {
        if (quickJobs[feed.key]?.isActive == true || (!force && newestJobs[feed.key]?.isActive == true)) return
        val known = feed.tabs.flatMap { _state.value.newest[it].orEmpty() }
        if (known.isEmpty()) return
        val now = System.currentTimeMillis()
        if (!force && now - settings.lastQuickCheckAt(feed.key) < FEED_QUICK_MS) return
        settings.setLastQuickCheckAt(feed.key, now)
        val app = getApplication<Application>()
        synchronized(quickLock) {
            if (quickRunning == 0) {
                quickSession++
                quickFractions.clear()
                quickWeights = mapOf(feed.key to quickEstimateMs(feed).toFloat())
            } else {
                quickWeights = quickWeights + (feed.key to quickEstimateMs(feed).toFloat())
            }
            quickFractions[feed.key] = 0f
        }
        quickRunning++
        _state.update { it.copy(quickChecking = true, quickProgress = 0f) }
        quickJobs[feed.key] = viewModelScope.launch {
            var failed = false
            try {
                val fresh = feed.quickNew(known) { frac -> quickProgressUpdate(feed.key, frac) }
                if (fresh.isEmpty()) return@launch
                // re-read: a full load may have landed while the site was read
                val current = feed.tabs.flatMap { _state.value.newest[it].orEmpty() }
                val merged = mergeQuick(feed, current, ShowLists.keepKnown(BroadcastTimes.fill(app, fresh), current))
                val lists = byChannel(feed, merged)
                val pictures = picturesIn(merged)
                _state.update { it.copy(newest = it.newest + lists, shows = it.shows + showsOfFeeds(lists), showPictures = it.showPictures + pictures) }
                ShowLists.save(app, newestKey(feed), merged)
                AppLogger.i("MainViewModel", "Quick check brought ${fresh.size} new ${feed.title} episode(s) to Home")
                backfillThumbnails(merged)
            } catch (e: kotlinx.coroutines.CancellationException) {
                failed = true
                throw e
            } catch (e: Exception) {
                failed = true
                AppLogger.w("MainViewModel", "Quick check of ${feed.title} failed, keeping what's shown: ${e.message}")
            } finally {
                // how long this one really took teaches the next one's estimate
                if (!failed) settings.setLastQuickDurationMs(feed.key, nextQuickEstimateMs(settings.lastQuickDurationMs(feed.key), System.currentTimeMillis() - now))
                quickProgressUpdate(feed.key, 1f)
                quickRunning--
                if (quickRunning <= 0) {
                    quickRunning = 0
                    // full for a breath, then gone — sooner than waiting out an estimate that overshot
                    val done = quickSession
                    viewModelScope.launch {
                        _state.update { if (quickSession == done) it.copy(quickProgress = 1f) else it }
                        delay(300)
                        if (quickSession == done) _state.update { it.copy(quickChecking = false, quickProgress = 0f) }
                    }
                }
            }
        }
    }

    // ─── Navigation: bottom bar → channel → show ──────────────────────────────

    /** Bottom bar tap. Tapping the place you are on goes back to its start (Prime does the same). */
    fun goTo(dest: Dest, scope: SearchScope = SearchScope.ALL) {
        intoShow = false
        if (com.ta3.downloader.player.ShortsPage.open) {
            com.ta3.downloader.player.ShortsPage.close()
            if (_state.value.dest == dest) return
        }
        // a film's page over a tab: likewise
        if (com.ta3.downloader.ui.FilmPage.open) {
            closeMovieDetail()
            if (_state.value.dest == dest) return
        }
        // the player over a tab: its own tab shows that tab again as it was; it plays on in the bar
        if (com.ta3.downloader.player.PlayerPage.open) {
            com.ta3.downloader.player.PlayerPage.open = false
            if (_state.value.dest == dest) return
        }
        _state.update {
            if (it.dest == dest) it.copy(openChannel = if (dest == Dest.CHANNELS) null else it.openChannel, showOpen = false, ytPage = null, vyPage = null, vyFrom = null, vyUnder = null, programme = null, programmeUnder = null)
            else it.copy(dest = dest, programme = null, programmeUnder = null, settingsFrom = null, vyFrom = null, vyUnder = null, searchScope = scope, searchFrom = if (dest == Dest.SEARCH) it.dest else it.searchFrom)
        }
        if (dest == Dest.CHANNELS) loadJojPicture()
        if (dest == Dest.CHANNELS && TmdbApi.isConfigured) loadBrowse()   // Prehraj.to's first page, ready before it is opened
    }

    /** Opens a programme's page over the TV programme; from another programme's page it takes its place. */
    fun openProgramme(channel: LiveChannel, p: Programme) = _state.update { it.copy(dest = Dest.GUIDE, programme = OpenProgramme(channel.key, p), programmeUnder = null) }

    /** Opens the archive page of a programme's show ([name]: as [TvSubscriptions.archived] gives it); back returns to the programme. */
    fun openArchiveOf(channel: LiveChannel, name: String) {
        val from = _state.value.programme
        if (channel.key == Ta3Channel.key) {
            val show = _state.value.ta3Shows.find { it.slug == name } ?: return
            selectTa3Show(show)
            _state.update { it.copy(dest = Dest.CHANNELS, openChannel = Tab.TA3_ARCHIVE, showOpen = false, ytPage = null) }
        } else if (channel.key.startsWith("joj") && _state.value.allYtChannels.none { it.name == name }) {
            openJojShow(name)
        } else if (channel.key == Joj24Channel.key) openShow(ShowRef(Tab.JOJ24, name, Joj24Channel.show(name)?.displayName.orEmpty()))
        else channelOf(name)?.let { c -> openShow(ShowRef(c.tab, name, c.show(name)?.displayName.orEmpty())) } ?: return
        _state.update { it.copy(programmeUnder = from) }
    }

    /** Nastavenia at the switches for videos that play by themselves; back returns to the page this was asked from. */
    fun openPreviewSettings() {
        com.ta3.downloader.player.OnlineVideo.reveal = true
        openSettings()
    }

    /** Nastavenia at what is on Domov; back returns to the page this was asked from. */
    fun openHomeSettings() {
        com.ta3.downloader.ui.HomeSections.reveal = true
        openSettings()
    }

    /** Nastavenia at the theme; back returns to the page this was asked from. */
    fun openLookSettings() {
        com.ta3.downloader.ui.LookNews.reveal = true
        openSettings()
    }

    /** Nastavenia at the progress on the locked screen; back returns to the page this was asked from. */
    fun openLiveSettings() {
        com.ta3.downloader.ui.LiveProgressSettings.reveal = true
        openSettings()
    }

    /** Nastavenia; back returns to the page they were opened from. */
    fun openSettings() {
        val from = _state.value.dest
        if (from == Dest.SETTINGS) return
        goTo(Dest.SETTINGS)
        _state.update { it.copy(settingsFrom = from) }
    }

    /** One of Vy's pages ([VyPage]), or Vy itself with null; with [from] back returns to that place instead of Vy. */
    fun openVyPage(page: String?, from: Dest? = null) {
        intoShow = false
        _state.update { it.copy(dest = Dest.VY, vyPage = page, vyFrom = from, vyUnder = null, settingsFrom = null) }
    }

    /** A playlist of Rebríčky → Hudba: the charts stay under it, back goes to them first. */
    fun openChartList(id: String) {
        _state.update { it.copy(vyPage = VyPage.LIST + id, vyUnder = it.vyPage) }
    }

    /** The page of what is playing (the small picture, the window over other apps, the notification), over the current tab. */
    fun openPlayer() {
        com.ta3.downloader.player.ShortsPage.close()
        if (_state.value.movieDetail != null) return   // a film's page is its player
        val playing = com.ta3.downloader.player.Playback.nowPlaying.value?.id
        leftMovie?.takeIf { playing != null && it.isOf(playing) }?.let { was ->
            _state.update {
                it.copy(
                    movieDetail = was.movieDetail, movieDetails = was.movieDetails, movieTitles = was.movieTitles, moviePlay = false,
                    browseSeasons = was.browseSeasons, browseEpisodes = was.browseEpisodes, browseSelectedSeason = was.browseEpisodesSeason,
                    browseEpisodesSeason = was.browseEpisodesSeason, prehrajSearchResults = was.prehrajSearchResults, browseError = null
                )
            }
            return
        }
        com.ta3.downloader.player.PlayerPage.open = true
    }

    fun openChannel(tab: Tab) {
        intoShow = false
        selectTab(tab)
        _state.update { it.copy(dest = Dest.CHANNELS, openChannel = tab, showOpen = false, ytPage = null, programmeUnder = null) }
        prefetchChannel(tab)
    }

    /** The last way taken was a show's tile, whose picture grows into its page; not a tab that has the page open. */
    var intoShow = false
        private set

    /** The page of a show of JOJ archív, known by its title. */
    private fun openJojShow(name: String) {
        selectJojShow(JojShows.all().find { it.title == name } ?: return)
        _state.update { it.copy(dest = Dest.CHANNELS, openChannel = Tab.JOJ, showOpen = false, ytPage = null) }
    }

    /** Opens a show's page (from a channel, Home or Search). */
    fun openShow(ref: ShowRef) {
        if (ref.channel == Tab.JOJ) {
            openJojShow(ref.name)
            return _state.update { it.copy(programmeUnder = null) }
        }
        intoShow = true
        selectTab(ref.channel)
        val st = _state.value
        val channel = channelAt(ref.channel)
        when (ref.channel) {
            Tab.YOUTUBE, Tab.JOJ24 -> st.allYtChannels.find { it.name == ref.name }?.let { if (it != st.selectedYtChannel || st.ytEpisodes.isEmpty()) selectYtChannel(it) }
            else -> if (channel != null) st.shows[ref.channel]?.find { it.name == ref.name }?.let { show ->
                val open = st.open[ref.channel]
                if (show.name != open?.show?.name || open.episodes.isEmpty()) selectShow(channel, show)
            }
        }
        _state.update { it.copy(dest = Dest.CHANNELS, openChannel = ref.channel, showOpen = true, ytPage = null, programmeUnder = null) }
    }

    /** System back: show → channel → channel list → Home. False when there is nowhere left to go back to. */
    fun back(): Boolean {
        val next = backOf(_state.value) ?: return false
        _state.update { next }
        return true
    }

    /** Where back leads from [st], without going there (the back swipe shows that screen behind the current one). */
    fun backOf(st: UiState): UiState? = when {
        st.dest == Dest.CHANNELS && st.programmeUnder != null && (st.showOpen || st.ta3SelectedShow != null || st.jojSelectedShow != null) ->
            st.copy(dest = Dest.GUIDE, programme = st.programmeUnder, programmeUnder = null, showOpen = false, ta3SelectedShow = null, jojSelectedShow = null, jojShowDetail = null)
        st.dest == Dest.CHANNELS && st.showOpen -> st.copy(showOpen = false)
        st.dest == Dest.CHANNELS && st.openChannel == Tab.YOUTUBE && st.ytPage != null -> st.copy(ytPage = null)
        st.dest == Dest.CHANNELS && st.openChannel == Tab.JOJ && st.jojSelectedShow != null -> st.copy(jojSelectedShow = null, jojShowDetail = null)
        st.dest == Dest.CHANNELS && st.openChannel == Tab.TA3_ARCHIVE && st.ta3SelectedShow != null -> st.copy(ta3SelectedShow = null)
        st.dest == Dest.CHANNELS && st.openChannel != null -> st.copy(openChannel = null)
        st.dest == Dest.VY && st.vyUnder != null -> st.copy(vyPage = st.vyUnder, vyUnder = null)
        st.dest == Dest.VY && st.vyPage != null && st.vyFrom != null -> st.copy(dest = st.vyFrom, vyPage = null, vyFrom = null)
        st.dest == Dest.VY && st.vyPage != null -> st.copy(vyPage = null)
        st.dest == Dest.SETTINGS && st.settingsFrom != null -> st.copy(dest = st.settingsFrom, settingsFrom = null)
        st.dest == Dest.SEARCH -> searchBack(st)
        st.dest == Dest.GUIDE && st.programme != null -> st.copy(programme = null)
        st.dest == Dest.GUIDE -> st.copy(dest = Dest.NAZIVO)
        st.dest != Dest.HOME -> st.copy(dest = Dest.HOME)
        else -> null
    }

    fun setGridView(grid: Boolean) {
        settings.gridView = grid
        _state.update { it.copy(gridView = grid) }
    }

    fun setShowsSort(sort: ShowsSort) {
        settings.showsSort = sort
        _state.update { it.copy(showsSort = sort) }
    }

    /** Shows of a channel, in the user's order; empty for channels that are not lists of shows (JOJ archív, Prehraj). */
    fun showsOf(tab: Tab, st: UiState = _state.value): List<ShowRef> = when (tab) {
        Tab.YOUTUBE -> st.allYtChannels.filter { !Joj24Scraper.handles(it) }.map { ShowRef(tab, it.name, it.displayName) }
        Tab.JOJ24 -> st.allYtChannels.filter { Joj24Scraper.handles(it) }.map { ShowRef(tab, it.name, it.displayName) }
        else -> st.shows[tab].orEmpty().map { ShowRef(tab, it.name, it.displayName) }
    }

    private fun allShows(st: UiState): List<ShowRef> = st.mainTabs.flatMap { showsOf(it, st) }

    private fun noteShowPicture(showName: String, episodes: List<Episode>) {
        val pic = episodes.filter { it.thumbnailUrl != null }.maxWithOrNull(compareBy<Episode> { it.date }.thenBy { it.time })?.thumbnailUrl ?: return
        if (_state.value.showPictures[showName] == pic) return
        settings.setShowPicture(showName, pic)
        _state.update { it.copy(showPictures = it.showPictures + (showName to pic)) }
    }

    /** Pictures the other screens open with, so their tiles and rows are not empty boxes first. */
    private fun preloadLooks() {
        val st = _state.value
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val rows = com.ta3.downloader.ui.sortByBroadcast(st.downloadedFiles)
            // the first rows of each of Stiahnuté's pills, and every channel's shows
            val first = rows.take(6) + rows.groupBy { com.ta3.downloader.ui.channelLabel(it).substringBefore(" • ") }.values.flatMap { it.take(4) }
            com.ta3.downloader.ui.preloadPictures(getApplication(), first.mapNotNull { com.ta3.downloader.ui.downloadedThumbnail(it) } +
                allShows(st).mapNotNull { com.ta3.downloader.ui.showPicture(it, st) } + listOfNotNull(st.jojShows.firstOrNull { it.posterUrl != null }?.posterUrl))
            com.ta3.downloader.ui.MediaDuration.readAll(st.downloadedFiles)
        }
    }

    /** Episode lists fetched for a channel's "Play all" (and its show pictures), by show name, for this session. */
    private val channelLists = java.util.concurrent.ConcurrentHashMap<String, List<Episode>>()

    private suspend fun fetchShow(ref: ShowRef): List<Episode> {
        val st = _state.value
        val list = when (ref.channel) {
            Tab.YOUTUBE, Tab.JOJ24 -> st.allYtChannels.find { it.name == ref.name }?.let {
                YouTubeScraper.filterByMinDuration(YouTubeScraper.fetchEpisodes(it), settings.getMinDurationMinutes(it.name) * 60)
            }
            else -> channelAt(ref.channel)?.let { ch ->
                st.shows[ch.tab]?.find { it.name == ref.name }?.let { ch.fetch(it, quick = true) }
                    ?.let { l -> runCatching { ch.withPictures(l, limit = 1) }.getOrDefault(l) }
            }
        } ?: emptyList()
        channelLists[ref.name] = list
        noteShowPicture(ref.name, list)
        return list
    }

    private suspend fun fetchChannel(tab: Tab, onlyMissing: Boolean): List<Episode> = kotlinx.coroutines.coroutineScope {
        val gate = kotlinx.coroutines.sync.Semaphore(4)
        showsOf(tab).map { ref ->
            async {
                gate.acquire()
                try {
                    channelLists[ref.name]?.takeIf { onlyMissing }
                        ?: runCatching { fetchShow(ref) }.onFailure { AppLogger.w("MainViewModel", "channel list ${ref.name}: ${it.message}") }.getOrDefault(emptyList())
                } finally { gate.release() }
            }
        }.flatMap { it.await() }
    }

    /** The newest episode of the show whose picture a channel has ([com.ta3.downloader.ui.channelPicture]): its highlights play there. */
    suspend fun newestOf(tab: Tab): Episode? {
        val st = _state.value
        val list = if (tab == Tab.JOJ) {
            val show = st.jojShows.firstOrNull() ?: return null
            JojPages.of(getApplication(), show).episodes.ifEmpty { JojScraper.fetchEpisodes(show) }
        } else {
            val shows = showsOf(tab, st)
            val ref = shows.firstOrNull { st.showPictures[it.name] != null } ?: shows.firstOrNull() ?: return null
            channelLists[ref.name] ?: fetchShow(ref)
        }
        return list.maxWithOrNull(compareBy<Episode> { it.date }.thenBy { it.time })
    }

    /** The wide picture of the first JOJ show, for JOJ archív's tile and page; its poster is cut badly there. */
    private fun loadJojPicture() {
        val show = _state.value.jojShows.firstOrNull() ?: return
        val key = "joj:${show.id}"
        if (_state.value.showPictures[key] != null) return
        val known = settings.showPicture(key) ?: JojPages.of(getApplication(), show).detail?.backdropUrl
        fun have(pic: String) = _state.update { it.copy(showPictures = it.showPictures + (key to pic)) }
        if (known != null) { have(known); return }
        viewModelScope.launch {
            runCatching { JojScraper.fetchShowDetail(show).backdropUrl }.getOrNull()?.let { settings.setShowPicture(key, it); have(it) }
        }
    }

    /** Loads the pictures of a channel's shows that have none yet (and keeps the lists for Play all). */
    private fun prefetchChannel(tab: Tab) {
        val missing = showsOf(tab).filter { _state.value.showPictures[it.name] == null && channelLists[it.name] == null }
        if (missing.isEmpty()) return
        viewModelScope.launch { fetchChannel(tab, onlyMissing = true) }
    }

    /** Plays every show of a channel together, newest broadcast first (downloaded episodes from the file). */
    fun playChannel(context: android.content.Context, tab: Tab) {
        if (_state.value.playAllLoading != null) return
        _state.update { it.copy(playAllLoading = tab) }
        viewModelScope.launch {
            try {
                val list = fetchChannel(tab, onlyMissing = true).distinctBy { it.url }
                // only episodes of the same day need their times to be put in order
                // (YouTube's lists put whole months on one day, so its videos aren't asked)
                val sameDay = list.groupBy { it.date }.values.filter { it.size > 1 }.flatten().filterNot { YouTubeScraper.isVideoUrl(it.url) }
                BroadcastTimes.fill(getApplication(), sameDay)
                val all = BroadcastTimes.known(getApplication(), list)
                    .sortedWith(compareByDescending<Episode> { it.date }.thenByDescending { it.time })
                if (all.isEmpty()) android.widget.Toast.makeText(context, "Nepodarilo sa načítať epizódy", android.widget.Toast.LENGTH_SHORT).show()
                else com.ta3.downloader.player.Playback.playShow(context, all, _state.value.downloadedFiles, 0)
            } finally {
                _state.update { it.copy(playAllLoading = null) }
            }
        }
    }

    /** Plays [file] on the video's page, over the current tab: a download tapped on Home. */
    fun openDownloaded(context: android.content.Context, file: DownloadedFile) {
        if (!java.io.File(file.localPath).exists()) {
            android.widget.Toast.makeText(context, "Súbor sa nenašiel", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        // followed by the rest of the list, as in Stiahnuté
        val all = com.ta3.downloader.ui.sortByBroadcast(_state.value.downloadedFiles.filter { it.isCached() == file.isCached() })
        com.ta3.downloader.player.Playback.playFiles(context, all, from = file, open = true)
    }

    /** A video tapped on a home screen widget: [openDownloaded] of the file at [path], loading the registry first if it isn't in the state. */
    fun openDownloadedPath(context: android.content.Context, path: String) {
        viewModelScope.launch {
            if (_state.value.downloadedFiles.none { it.localPath == path }) {
                val files = downloadManager.loadRegistry()
                _state.update { it.copy(downloadedFiles = files) }
            }
            val file = _state.value.downloadedFiles.firstOrNull { it.localPath == path }
            if (file == null) android.widget.Toast.makeText(context, "Súbor sa nenašiel", android.widget.Toast.LENGTH_SHORT).show()
            else openDownloaded(context, file)
        }
    }

    /** Stiahnuté, with everything in the phone or with the films on the Raspberry Pi. */
    fun openDownloads(raspberry: Boolean) {
        setDownloadsChannel(if (raspberry) com.ta3.downloader.ui.RASPBERRY_LABEL else null)
        if (_state.value.dest != Dest.DOWNLOADED || com.ta3.downloader.player.PlayerPage.open || com.ta3.downloader.player.ShortsPage.open) goTo(Dest.DOWNLOADED)
    }

    fun setDownloadsChannel(channel: String?) = _state.update { it.copy(downloadsChannel = channel) }
    fun swipeTipSeen() {
        if (!_state.value.swipeTip) return
        settings.swipeTipSeen = true
        _state.update { it.copy(swipeTip = false) }
    }

    // ─── Shows ─────────────────────────────────────────────────────────────────

    fun selectShow(channel: ShowChannel, show: Show) {
        settings.setSelectedChip(channel.key, show.name)
        _state.update { st ->
            val before = st.open[channel.tab]
            val known = st.newest[channel.tab]?.filter { it.showName == show.name }?.ifEmpty { null } ?: ShowLists.of(getApplication(), show.name)
            st.copy(open = st.open + (channel.tab to OpenShow(show, known ?: before?.episodes.orEmpty(), query = before?.query.orEmpty())))
        }
        fetchEpisodes(channel)
    }

    /** What the channels have open and their newest episodes, afresh. */
    private fun loadChannels() {
        for (ch in SHOW_CHANNELS) if (ch.feed == null) fetchEpisodes(ch)
        FEEDS.forEach(::loadNewest)
    }

    private fun isOpen(st: UiState, channel: ShowChannel, show: Show) = st.open[channel.tab]?.show?.name == show.name

    /** Changes what [channel] has open, unless it is another show than [show] by now. */
    private fun updateOpen(channel: ShowChannel, show: Show, change: (OpenShow) -> OpenShow) = _state.update { st ->
        if (isOpen(st, channel, show)) st.copy(open = st.open + (channel.tab to change(st.open.getValue(channel.tab)))) else st
    }

    fun setShowQuery(channel: ShowChannel, q: String) {
        val show = _state.value.open[channel.tab]?.show ?: return
        updateOpen(channel, show) { it.copy(query = q) }
    }

    // ─── Episode Fetching ──────────────────────────────────────────────────────

    /** Loads the list of the show [channel] has open. */
    fun fetchEpisodes(channel: ShowChannel) {
        val show = _state.value.open[channel.tab]?.show ?: return
        val app = getApplication<Application>()
        viewModelScope.launch {
            updateOpen(channel, show) { it.copy(loading = true, error = null) }
            try {
                val episodes = ShowLists.keepKnown(BroadcastTimes.known(app, channel.fetch(show)), ShowLists.of(app, show.name))
                updateOpen(channel, show) { it.copy(episodes = episodes, loading = false) }
                // pictures the list doesn't give arrive a moment later
                val pictured = try { channel.withPictures(episodes) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    AppLogger.w("MainViewModel", "${channel.label} pictures failed: ${e.message}")
                    episodes
                }
                updateOpen(channel, show) { it.copy(episodes = pictured) }
                ShowLists.save(app, show.name, pictured)
                noteShowPicture(show.name, pictured)
                backfillThumbnails(pictured)
                fillTimes(pictured, { isOpen(it, channel, show) }) { list -> copy(open = open + (channel.tab to open.getValue(channel.tab).copy(episodes = list))) }
                    ?.let { ShowLists.save(app, show.name, it) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w("MainViewModel", "${channel.label} ${show.name}: ${e.message}")
                updateOpen(channel, show) { it.copy(loading = false, error = "Načítanie zlyhalo: ${e.message}") }
            }
        }
    }

    /**
     * Loads [feed], and with it which shows its channels have. The list kept from last time stays until the fresh one
     * is whole and in order, so nothing on the page moves twice.
     */
    /** The channel page's sync button: re-read the feed's site now, caches aside. Only feeds have one. */
    fun syncFeed(tab: Tab) {
        val feed = channelAt(tab)?.feed ?: return
        if (_state.value.feedSyncing == feed.key) return
        loadNewest(feed, force = true)
    }

    private fun loadNewest(feed: NewestFeed, force: Boolean = false) {
        if (feed === YtSubsFeed && !YouTubeAccount.isSignedIn.value) return
        if (newestJobs[feed.key]?.isActive == true) {
            if (!force) return
            newestJobs[feed.key]?.cancel()
        }
        val app = getApplication<Application>()
        AppLogger.i("MainViewModel", "loadNewest: ${feed.title} (${feed.key})${if (force) " (forced)" else ""}")
        if (force) _state.update { it.copy(feedSyncing = feed.key) }
        newestJobs[feed.key] = viewModelScope.launch {
            val known = feed.tabs.flatMap { _state.value.newest[it].orEmpty() }.ifEmpty { null }
            suspend fun put(list: List<Episode>, done: Boolean) {
                // times for the cards come from the programme and the lookups here; the ordering itself is the sites' episode sequence (inOrder).
                // The lookups cover the last week — the rows' visible stretch — not just the first few episodes.
                val windowStart = java.time.LocalDate.now().minusDays(7).toString()
                val recent = list.filter { it.date >= windowStart }
                val older = list.filter { it.date < windowStart }
                val timed = BroadcastTimes.fill(app, recent)
                // lengths where the list doesn't carry them (STVR's tiles have none): from the episode's own page
                val head = kotlinx.coroutines.coroutineScope {
                    timed.map { e ->
                        async {
                            if (e.durationSeconds > 0) e else try {
                                BroadcastTimes.pages.withPermit {
                                    channelOf(e.showName)?.durationOf(e)?.takeIf { it > 0 }?.let { e.copy(durationSeconds = it) } ?: e
                                }
                            } catch (ex: kotlinx.coroutines.CancellationException) {
                                throw ex
                            } catch (ex: Exception) {
                                e
                            }
                        }
                    }.awaitAll()
                }
                val ordered = inOrder(ShowLists.keepKnown(head + BroadcastTimes.known(app, older), known), feed.newestByBroadcastTime)
                    .mapIndexed { i, e -> e.copy(feedRank = i) }
                val lists = byChannel(feed, ordered)
                val pictures = picturesIn(ordered)
                _state.update { it.copy(newest = it.newest + lists, shows = it.shows + showsOfFeeds(lists), showPictures = it.showPictures + pictures) }
                if (done) {
                    ShowLists.save(app, newestKey(feed), ordered)
                    // a full load read the site's head too: the quick check need not ask again within five minutes
                    settings.setLastQuickCheckAt(feed.key, System.currentTimeMillis())
                }
                backfillThumbnails(ordered)
            }
            try {
                put(feed.load(onFirst = { if (known == null) put(it, done = false) }, force = force), done = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w("MainViewModel", "${feed.title} failed: ${e.message}")
                // nothing to show and nothing to wait for; what is already shown stays when there is some
                if (known == null) _state.update { st -> st.copy(newest = feed.tabs.associateWith { emptyList<Episode>() } + st.newest) }
            } finally {
                if (force) _state.update { st -> if (st.feedSyncing == feed.key) st.copy(feedSyncing = null) else st }
            }
        }
    }

    // ─── Downloads ─────────────────────────────────────────────────────────────

    // ─── Logging ───────────────────────────────────────────────────────────────
    
    fun toggleLogging(enabled: Boolean) {
        settings.loggingEnabled = enabled
        AppLogger.isEnabled = enabled
        _state.update { it.copy(loggingEnabled = enabled) }
    }
    
    fun clearLogs() {
        AppLogger.clearLogs()
        refreshLogSize()
    }
    
    private fun refreshLogSize() {
        val file = AppLogger.getLogFile()
        if (file != null && file.exists()) {
            _state.update { it.copy(
                logFileSize = file.length(),
                logFilePath = file.absolutePath
            )}
        } else {
            _state.update { it.copy(
                logFileSize = 0L,
                logFilePath = file?.absolutePath ?: ""
            )}
        }
    }

    /** Downloads made before pictures were stored get theirs when a list that shows the same episode is fetched. */
    private fun backfillThumbnails(episodes: List<Episode>) {
        viewModelScope.launch {
            try {
                if (downloadManager.backfillThumbnails(episodes) > 0) {
                    _state.update { it.copy(downloadedFiles = downloadManager.loadRegistry()) }
                }
            } catch (e: Exception) {
                AppLogger.w("MainViewModel", "Picture backfill failed: ${e.message}")
            }
        }
    }

    private fun loadRegistry() {
        viewModelScope.launch {
            val files = downloadManager.loadRegistry()
            _state.update { it.copy(downloadedFiles = files) }
            if (!recoveryDone) {
                recoveryDone = true
                if (downloadManager.recoverUntrackedFiles() > 0) {
                    _state.update { it.copy(downloadedFiles = downloadManager.loadRegistry()) }
                }
                launch {
                    try {
                        val timed = downloadManager.fillMissingTimes()
                        if (timed > 0) AppLogger.i("MainViewModel", "Found the broadcast time of $timed download(s)")
                        // also when the background downloader found them: it doesn't tell the app
                        val now = downloadManager.loadRegistry()
                        if (now != _state.value.downloadedFiles) _state.update { it.copy(downloadedFiles = now) }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e
                    } catch (e: Exception) { AppLogger.w("MainViewModel", "Broadcast times failed: ${e.message}") }
                }
                // bring artist/album/cover of older downloads up to date for music apps (one pass, in the background)
                try {
                    val tagged = downloadManager.updateMusicTags()
                    if (tagged > 0) AppLogger.i("MainViewModel", "Updated artist/album/cover of $tagged download(s)")
                } catch (e: Exception) { AppLogger.w("MainViewModel", "Music tag update failed: ${e.message}") }
            }
        }
    }

    private var recoveryDone = false

    private fun observeActiveDownloads() {
        viewModelScope.launch { ScrollDownload.changed.collect { loadRegistry() } }
        viewModelScope.launch { Cuts.changed.collect { if (it > 0) loadRegistry() } }
        viewModelScope.launch {
            var done = emptySet<String>()
            DownloadStateTracker.activeDownloads.collect { activeMap ->
                // what watching is saving is not shown: it is kept ready, not downloaded
                _state.update { it.copy(activeDownloads = activeMap.filterValues { a -> a.source != SCROLL_SOURCE }) }
                val nowDone = activeMap.values.filter { it.status == DownloadStatus.DONE }.map { it.episode.url }.toSet()
                if ((nowDone - done).isNotEmpty()) loadRegistry()
                done = nowDone
            }
        }
        viewModelScope.launch {
            val registry = downloadManager.loadRegistry()
            val have = registry.map { it.episodeUrl }.toSet()
            // the video of a download that is there as sound is no failed download: the sound stays and the video is tried again
            DownloadStateTracker.restoreFailed(
                downloadManager.loadPendingDownloads().filter { it.episodeUrl !in have && !(it.video && DownloadManager.soundCopyOf(registry, it.episode()) != null) },
                OnWifi.isThere(getApplication())
            )
        }
    }

    /** Downloads an episode of any show page (TA3, STVR, .týždeň, JOJ, YouTube), the same way the player does. */
    fun startDownload(episode: Episode) {
        viewModelScope.launch {
            // an episode watching has saved is only kept: nothing to fetch
            if (ScrollDownload.keep(getApplication(), episode)) loadRegistry()
            else DownloadEpisodeWorker.start(getApplication(), episode)
        }
    }

    fun deleteDownload(episodeUrl: String) {
        viewModelScope.launch {
            downloadManager.deleteDownload(episodeUrl)
            DownloadStateTracker.removeFinished(episodeUrl)
            _state.update { it.copy(downloadedFiles = it.downloadedFiles.filter { f -> f.episodeUrl != episodeUrl }) }
        }
    }

    fun clearAllDownloads() {
        viewModelScope.launch {
            downloadManager.clearAllDownloads()
            _state.update { it.copy(downloadedFiles = emptyList()) }
        }
    }

    fun retryDownload(failed: ActiveDownload) = DownloadEpisodeWorker.retry(getApplication(), failed)

    fun cancelDownload(episodeUrl: String) = DownloadEpisodeWorker.stop(getApplication(), episodeUrl)

    fun promptSharedYouTubeVideo(url: String) {
        _state.update { it.copy(pendingShareUrl = url) }
    }

    fun dismissSharedShare() {
        _state.update { it.copy(pendingShareUrl = null) }
    }

    fun downloadSharedYouTubeVideo(url: String, isVideo: Boolean = false) {
        viewModelScope.launch {
            try {
                // Fetch basic metadata from the URL using NewPipeExtractor
                val episode = YouTubeScraper.resolveSharedVideoDetails(url)
                
                // Add it to our registry and trigger the worker exactly as AutoDownloader does
                downloadManager.markPending(episode, source = "manual", video = isVideo)
                DownloadEpisodeWorker.enqueue(getApplication(), episode, isVideo = isVideo)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to resolve shared video: ${e.message}")
            }
        }
    }

    // ─── Prehraj.to ────────────────────────────────────────────────────────────

    /** Signs in with the typed details, which are saved only if that works; with both fields empty forgets the saved ones. */
    fun loginPrehraj() {
        val email = _state.value.prehrajEmail.trim()
        val password = _state.value.prehrajPassword
        viewModelScope.launch {
            if (email.isEmpty() && password.isEmpty()) PrehrajLogin.forget()
            else if (email.isNotEmpty() && password.isNotEmpty()) PrehrajLogin.signIn(email, password)
        }
    }

    // ─── Prehraj browse (TMDB) ─────────────────────────────────────────────────

    fun setBrowseType(type: String) {
        if (_state.value.browseType == type) return
        _state.update { it.copy(browseType = type, browseGenre = null, browseGenreItems = emptyList(), movieDetail = null) }
        loadBrowse()
    }

    private var browseLoadingType: String? = null

    /** Load the trending / popular / top-rated rows and genre list for the current type (cached per type). */
    fun loadBrowse() {
        val type = _state.value.browseType
        if (browseLoadingType == type || _state.value.browseRows.containsKey("$type:${TmdbApi.Category.TRENDING.path}")) return
        browseLoadingType = type
        viewModelScope.launch {
            _state.update { it.copy(browseLoading = true, browseError = null) }
            try {
                // coroutineScope: a failing async child throws here, inside the try; launched directly in
                // viewModelScope it would cancel the parent job and crash the app (no TMDB key in a release build)
                val (loaded, g) = kotlinx.coroutines.coroutineScope {
                    val rows = TmdbApi.Category.entries.map { cat -> cat to async { TmdbApi.list(type, cat) } }
                    val genres = async { TmdbApi.genres(type) }
                    rows.associate { (cat, d) -> "$type:${cat.path}" to d.await() } to genres.await()
                }
                _state.update { it.copy(browseRows = it.browseRows + loaded, browseGenres = it.browseGenres + (type to g), browseLoading = false) }
                if (type == "movie") loaded["movie:${TmdbApi.Category.TRENDING.path}"]?.firstOrNull { it.backdropPath != null }?.heroUrl?.let { pic ->
                    settings.setShowPicture(PREHRAJ_PICTURE, pic)
                    _state.update { it.copy(showPictures = it.showPictures + (PREHRAJ_PICTURE to pic)) }
                }
                com.ta3.downloader.ui.preloadPictures(getApplication(), loaded.values.take(3).flatMap { row -> row.take(4).mapNotNull { it.posterUrl } })
                warmFilms(loaded.values.take(3).flatMap { row -> row.take(4) }.distinctBy { it.id })
            } catch (e: Exception) {
                AppLogger.e("MainViewModel", "TMDB browse load failed: ${e.message}")
                _state.update { it.copy(browseLoading = false, browseError = "Načítanie zlyhalo: ${e.message}") }
            }
            if (browseLoadingType == type) browseLoadingType = null
        }
    }

    private var warming: kotlinx.coroutines.Job? = null
    /** The films first in view: their pages are whole at once when tapped, and the first ones' trailers begin sooner. */
    private fun warmFilms(items: List<TmdbItem>) {
        warming?.cancel()
        warming = viewModelScope.launch {
            items.forEachIndexed { i, item ->
                val d = try { TmdbApi.details(item.mediaType, item.id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { return@launch }
                if (i < 3) com.ta3.downloader.player.warmTrailer(d.trailers)
            }
        }
    }

    /** Resolve [episode]'s stream and play it in the app's own player (nothing is downloaded). */
    fun playEpisode(context: android.content.Context, episode: Episode) {
        viewModelScope.launch {
            android.widget.Toast.makeText(context, "Pripravujem prehrávanie…", android.widget.Toast.LENGTH_SHORT).show()
            try {
                val url = PlayResolver.resolve(episode)
                AppLogger.i("Play", "Play ${episode.title}: ${url.take(80)}")
                com.ta3.downloader.ui.playUrl(context, url, episode.title, referer = null, artworkUrl = episode.thumbnailUrl, id = episode.url)
            } catch (e: Exception) {
                AppLogger.e("Play", "Play failed for ${episode.title}: ${e.message}")
                android.widget.Toast.makeText(context, "Nepodarilo sa prehrať: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    fun shareEpisode(context: android.content.Context, episode: Episode) {
        viewModelScope.launch { com.ta3.downloader.ui.shareVideo(context, episode) }
    }

    fun setBrowseSort(sort: TmdbSort) {
        val genre = _state.value.browseGenre ?: return
        if (_state.value.browseSort == sort) return
        _state.update { it.copy(browseSort = sort) }
        // Fixed-order lists are re-ordered on the device; only discover-backed grids need a different fetch
        if (TmdbGenre.category(genre) == null) selectBrowseGenre(genre)
    }

    fun selectBrowseGenre(genre: TmdbGenre?) {
        if (genre == null) {
            _state.update { it.copy(browseGenre = null, browseGenreItems = emptyList(), browseGenrePage = 1) }
            return
        }
        val cached = _state.value.browseListCache["${_state.value.browseType}:${genre.id}:${_state.value.browseSort}"]
        if (cached != null) {
            // Already loaded before: restore items (and, via BrowseScroll, the scroll position) without reloading
            _state.update { it.copy(browseGenre = genre, browseGenreItems = cached.first, browseGenrePage = cached.second) }
            return
        }
        _state.update { it.copy(browseGenre = genre, browseGenreItems = emptyList(), browseGenrePage = 0) }
        loadMoreGenre()
    }

    fun loadMoreGenre() {
        val st = _state.value
        val genre = st.browseGenre ?: return
        if (st.browseLoading) return
        val page = st.browseGenrePage + 1
        viewModelScope.launch {
            _state.update { it.copy(browseLoading = true, browseError = null) }
            try {
                val category = TmdbGenre.category(genre)
                val items = if (category != null) TmdbApi.list(st.browseType, category, page)
                else TmdbGenre.country(genre)?.let { TmdbApi.byCountry(st.browseType, it, page, st.browseSort) }
                    ?: TmdbApi.byGenre(st.browseType, genre.id, page, st.browseSort)
                _state.update {
                    // ignore if user switched genre/type meanwhile
                    if (it.browseGenre != genre || it.browseType != st.browseType || it.browseSort != st.browseSort) it.copy(browseLoading = false)
                    else {
                        val merged = (it.browseGenreItems + items).distinctBy { i -> i.id }
                        it.copy(
                            browseGenreItems = merged, browseGenrePage = page, browseLoading = false,
                            browseListCache = it.browseListCache + ("${st.browseType}:${genre.id}:${st.browseSort}" to (merged to page))
                        )
                    }
                }
            } catch (e: Exception) {
                _state.update { it.copy(browseLoading = false, browseError = "Načítanie zlyhalo: ${e.message}") }
            }
            // another genre or order was picked while this one loaded: its turn now
            val now = _state.value
            if (now.browseGenre != null && now.browseGenrePage == 0 &&
                (now.browseGenre != genre || now.browseType != st.browseType || now.browseSort != st.browseSort)) loadMoreGenre()
        }
    }

    /**
     * Tap on a poster: opens the full-screen page, the app's player on top. A film looks for its files straight away
     * and ranks them ([PrehrajPick], with TMDB's runtime); a series opens on the season of the episode last watched.
     */
    fun openBrowseItem(item: TmdbItem, play: Boolean = false) {
        val names = listOf(item.title, item.originalTitle).map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val startSeason = if (item.isTv) seriesContinue(item.id)?.first ?: 1 else 1
        _state.update {
            it.copy(
                movieDetail = item, movieDetails = TmdbApi.known(item.mediaType, item.id), prehrajSearchResults = emptyList(), prehrajSearchError = null,
                prehrajSearching = !item.isTv, movieTitles = names, moviePlay = play, browseError = null,
                browseSeasons = emptyList(), browseEpisodes = emptyList(), browseSelectedSeason = startSeason, browseEpisodesSeason = 0
            )
        }
        val type = if (item.isTv) "tv" else "movie"
        viewModelScope.launch {
            val details = async { try { TmdbApi.details(type, item.id) } catch (e: Exception) { AppLogger.w("MainViewModel", "TMDB details failed: ${e.message}"); null } }
            // Prehraj.to files are mostly named in Czech
            val cs = async { try { TmdbApi.czechTitle(type, item.id) } catch (e: Exception) { "" } }
            if (item.isTv) {
                launch {
                    val titles = (names + cs.await().trim()).filter { it.isNotBlank() }.distinct()
                    _state.update { if (it.movieDetail?.id == item.id) it.copy(movieTitles = titles) else it }
                }
                try {
                    val seasons = TmdbApi.seasons(item.id)
                    _state.update { if (it.movieDetail?.id == item.id) it.copy(browseSeasons = seasons) else it }
                    val pick = seasons.firstOrNull { it.number == startSeason } ?: seasons.firstOrNull()
                    pick?.let { selectBrowseSeason(it.number) }
                } catch (e: Exception) {
                    _state.update { it.copy(browseError = "Načítanie zlyhalo: ${e.message}") }
                }
            } else {
                val czech = cs.await().trim()
                val titles = (names + czech).filter { it.isNotBlank() }.distinct()
                _state.update { if (it.movieDetail?.id == item.id) it.copy(movieTitles = titles) else it }
                val d = details.await()
                // Czech first: most files are named so, and the first name that finds the film ends the search
                startFilmSearch(item, (listOf(czech) + titles).filter { it.isNotBlank() }.distinct(), d?.runtimeMinutes ?: 0)
            }
            details.await()?.let { d -> _state.update { if (it.movieDetail?.id == item.id) it.copy(movieDetails = d) else it } }
        }
    }

    private var filmSearch: kotlinx.coroutines.Job? = null
    /** The names [filmSearch] looks for, in that order. */
    private var filmNames = emptyList<String>()

    /** The open film's files on Prehraj.to ([PrehrajScraper.findFilm]); a film left meanwhile is no longer looked for. */
    private fun startFilmSearch(item: TmdbItem, names: List<String>, minutes: Int, again: Boolean = false) {
        if (_state.value.movieDetail?.id != item.id) return
        filmNames = names
        filmSearch?.cancel()
        filmSearch = viewModelScope.launch {
            try {
                val list = PrehrajScraper.findFilm(names, item.year, minutes, again)
                _state.update { if (it.movieDetail?.id == item.id) it.copy(prehrajSearchResults = list, prehrajSearching = false) else it }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e("MainViewModel", "prehraj film search failed: ${e.message}")
                // the page heads this with "Prehraj.to sa nepodarilo načítať"; the details are in the log
                val msg = PrehrajScraper.reasonOf(e) ?: "Skúste to o chvíľu znova."
                _state.update { if (it.movieDetail?.id == item.id) it.copy(prehrajSearching = false, prehrajSearchError = msg) else it }
            }
        }
    }

    /** The film page's "Skúsiť znova": searches Prehraj.to again with the names already known. */
    fun retryFilmFiles() {
        val item = _state.value.movieDetail?.takeIf { !it.isTv } ?: return
        // after an error the names that did get an answer needn't be asked again
        val again = _state.value.prehrajSearchError == null
        _state.update { it.copy(prehrajSearching = true, prehrajSearchError = null, prehrajSearchResults = emptyList()) }
        startFilmSearch(item, filmNames, _state.value.movieDetails?.runtimeMinutes ?: 0, again)
    }

    /** The series episode last watched, (season, episode), or null when none was. */
    private fun seriesContinue(seriesId: Int): Pair<Int, Int>? {
        val id = com.ta3.downloader.player.PlaybackPositions.latest(getApplication(),
            com.ta3.downloader.player.Playback.seriesKey(seriesId, 0, 0).substringBeforeLast(':') + ":") ?: return null
        val m = Regex("""S(\d+)E(\d+)$""").find(id) ?: return null
        return m.groupValues[1].toInt() to m.groupValues[2].toInt()
    }

    /**
     * The episode a series page opens on, in [season] (the one shown): the one last watched, or the next one when
     * that was watched to the end; else the season's first.
     */
    fun seriesStart(seriesId: Int, season: Int, episodes: List<Int>): Int {
        val (s, e) = seriesContinue(seriesId) ?: return episodes.first()
        if (s != season || e !in episodes) return episodes.first()
        val finished = com.ta3.downloader.player.PlaybackPositions.isFinished(getApplication(),
            com.ta3.downloader.player.Playback.seriesKey(seriesId, s, e))
        return if (finished) episodes.getOrElse(episodes.indexOf(e) + 1) { e } else e
    }

    /** The film or series page left last: its video plays on in the corner, and a tap there shows the page again. */
    private var leftMovie: UiState? = null

    /** Whether the player's item [id] is this page's film (one of its files) or series. */
    private fun UiState.isOf(id: String): Boolean {
        val item = movieDetail ?: return false
        return if (item.isTv) id.startsWith(com.ta3.downloader.player.Playback.seriesKey(item.id, 0, 0).substringBeforeLast(':') + ":")
        else prehrajSearchResults.any { it.pageUrl == id }
    }

    fun closeMovieDetail() {
        filmSearch?.cancel()
        _state.update {
            leftMovie = it
            it.copy(
                movieDetail = null, movieDetails = null, browseSeasons = emptyList(), browseEpisodes = emptyList(),
                prehrajSearchResults = emptyList(), prehrajSearchError = null, prehrajSearching = false, movieTitles = emptyList()
            )
        }
    }

    /** Seasons already loaded for the open series, so switching back to one is instant. */
    private val seasonCache = mutableMapOf<Pair<Int, Int>, List<TmdbEpisode>>()

    fun selectBrowseSeason(season: Int) {
        val item = _state.value.movieDetail ?: return
        // the shown season stays until the picked one arrives: the page keeps its length, so it doesn't jump up
        seasonCache[item.id to season]?.let { eps ->
            _state.update { it.copy(browseSelectedSeason = season, browseEpisodes = eps, browseEpisodesSeason = season) }
            return
        }
        _state.update { it.copy(browseSelectedSeason = season) }
        viewModelScope.launch {
            try {
                val eps = TmdbApi.episodes(item.id, season)
                seasonCache[item.id to season] = eps
                _state.update {
                    if (it.browseSelectedSeason == season && it.movieDetail?.id == item.id)
                        it.copy(browseEpisodes = eps, browseEpisodesSeason = season) else it
                }
            } catch (e: Exception) {
                _state.update { it.copy(browseError = "Načítanie zlyhalo: ${e.message}") }
            }
        }
    }

    /**
     * The open series' shown season into the page's player, on [episode]: paused when the page opens ([play] false),
     * playing on a tap. It carries on through the season, each episode taking the best file found for it.
     */
    fun loadSeriesEpisode(context: android.content.Context, episode: Int, play: Boolean) {
        val st = _state.value
        val item = st.movieDetail ?: return
        val season = st.browseEpisodesSeason
        if (st.browseEpisodes.isEmpty() || season == 0) return
        val titles = st.movieTitles.ifEmpty { listOf(item.title) }
        val list = st.browseEpisodes.sortedBy { it.number }.map { e ->
            val code = "S%02dE%02d".format(season, e.number)
            com.ta3.downloader.player.Playback.SeriesEpisode(season, e.number, e.name, titles.map { "$it $code" }, e.runtimeMinutes)
        }
        val index = list.indexOfFirst { it.episode == episode }.coerceAtLeast(0)
        com.ta3.downloader.player.PrehrajHistory.record(context, com.ta3.downloader.player.PrehrajHistory.Entry(
            item.title, item.heroUrl, "", item.id, list, posterUrl = item.posterUrl, item = item))
        com.ta3.downloader.player.Playback.playSeries(context, item.id, item.title, item.heroUrl, list, index, play = play, open = false)
    }

    /**
     * The open film into the page's player from [pageUrl] (else the best file), the other files behind it in case it
     * gives no stream: paused when the page opens ([play] false), playing on a tap.
     */
    fun loadFilmFile(context: android.content.Context, pageUrl: String?, play: Boolean) {
        val st = _state.value
        val item = st.movieDetail ?: return
        val files = st.prehrajSearchResults.map { it.pageUrl }
        val first = pageUrl ?: files.firstOrNull() ?: return
        com.ta3.downloader.player.PrehrajHistory.record(context, com.ta3.downloader.player.PrehrajHistory.Entry(
            item.title, item.heroUrl, first, posterUrl = item.posterUrl, item = item))
        com.ta3.downloader.player.Playback.playFilm(context, item.title, item.heroUrl, listOf(first) + (files - first),
            st.movieDetails?.runtimeMinutes ?: 0, play = play, open = false)
    }

    /**
     * Home's "Pokračovať" for a Prehraj.to film or series saved before pages remembered their TMDB item (newer ones
     * open their page): looks the stream up again (its links expire) and resumes.
     * A series resumes at [code], from the file picked for it if it is the one first played, else the first file found.
     */
    fun resumePrehraj(context: android.content.Context, entry: com.ta3.downloader.player.PrehrajHistory.Entry, code: String?) {
        viewModelScope.launch {
            android.widget.Toast.makeText(context, "Pripravujem prehrávanie…", android.widget.Toast.LENGTH_SHORT).show()
            try {
                val sid = entry.seriesId
                if (sid == null) {
                    val url = PrehrajScraper.resolveVideoUrl(entry.pageUrl)
                    com.ta3.downloader.ui.playUrl(context, url, entry.title, id = entry.pageUrl, artworkUrl = entry.artworkUrl)
                } else {
                    val index = entry.episodes.indexOfFirst { com.ta3.downloader.player.Playback.codeOf(com.ta3.downloader.player.Playback.seriesKey(sid, it)) == code }
                        .coerceAtLeast(0)
                    val ep = entry.episodes[index]
                    val epCode = com.ta3.downloader.player.Playback.codeOf(com.ta3.downloader.player.Playback.seriesKey(sid, ep))
                    val url = if (epCode == entry.pickedCode) PrehrajScraper.resolveVideoUrl(entry.pageUrl)
                    else PrehrajScraper.resolveEpisode(ep.queries, epCode, ep.minutes)
                    com.ta3.downloader.player.Playback.playSeries(context, sid, entry.title, entry.artworkUrl, entry.episodes, index, url)
                }
            } catch (e: Exception) {
                AppLogger.e("Play", "Prehraj resume failed for ${entry.title}: ${e.message}")
                android.widget.Toast.makeText(context, "Nepodarilo sa prehrať: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    // ─── Settings ──────────────────────────────────────────────────────────────

    fun setSyncInterval(hours: Int) {
        settings.syncIntervalHours = hours
        _state.update { it.copy(syncIntervalHours = hours) }
        if (_state.value.autoDownloadEnabled) {
            AutoDownloadWorker.schedule(getApplication(), hours)
        }
    }

    fun setAutoDownloadEnabled(enabled: Boolean) {
        settings.autoDownloadEnabled = enabled
        _state.update { it.copy(autoDownloadEnabled = enabled) }
        if (enabled) AutoDownloadWorker.schedule(getApplication(), settings.syncIntervalHours)
        else AutoDownloadWorker.cancel(getApplication())
    }

    fun setAutoDeleteEnabled(enabled: Boolean) {
        settings.autoDeleteEnabled = enabled
        _state.update { it.copy(autoDeleteEnabled = enabled) }
    }

    fun setKeepYoutubeDownloads(keep: Boolean) {
        settings.keepYoutubeDownloads = keep
        _state.update { it.copy(keepYoutubeDownloads = keep) }
    }

    fun setAutoDeleteDays(days: Int) {
        settings.autoDeleteDays = days
        _state.update { it.copy(autoDeleteDays = days) }
    }

    fun setAutoDeleteVideoDays(days: Int) {
        settings.autoDeleteVideoDays = days
        _state.update { it.copy(autoDeleteVideoDays = days) }
    }

    fun setAutoDownloadVideo(on: Boolean) {
        settings.autoDownloadVideo = on
        _state.update { it.copy(autoDownloadVideo = on) }
    }

    fun setVideoOnMobile(on: Boolean) {
        settings.videoOnMobile = on
        _state.update { it.copy(videoOnMobile = on) }
        // sound saved on mobile data meanwhile can get its video now
        if (on && settings.autoDownloadEnabled) AutoDownloadWorker.runNow(getApplication())
    }

    fun setShowMinDuration(showName: String, minutes: Int) {
        settings.setMinDurationMinutes(showName, minutes)
        _state.update {
            it.copy(showMinDurationMap = it.showMinDurationMap.toMutableMap().apply { put(showName, minutes) })
        }
    }

    suspend fun runManualCleanup(): Int {
        val count = downloadManager.cleanupOldDownloads(_state.value.autoDeleteDays, _state.value.autoDeleteVideoDays)
        if (count > 0) {
            loadRegistry() // Refresh UI after cleanup
        }
        return count
    }

    fun setShowEnabled(showName: String, enabled: Boolean) {
        settings.setShowEnabled(showName, enabled)
        _state.update { it.copy(showEnabledMap = it.showEnabledMap + (showName to enabled)) }
    }

    fun setWifiOnly(wifiOnly: Boolean) {
        settings.wifiOnlyDownload = wifiOnly
        _state.update { it.copy(wifiOnlyDownload = wifiOnly) }
        // Re-schedule so the new network constraint takes effect immediately
        if (settings.autoDownloadEnabled) {
            AutoDownloadWorker.schedule(getApplication(), settings.syncIntervalHours)
        }
    }

    // typed only: saved once a sign-in with them works ([loginPrehraj])
    fun setPrehrajEmail(email: String) {
        _state.update { it.copy(prehrajEmail = email) }
    }

    fun setPrehrajPassword(password: String) {
        _state.update { it.copy(prehrajPassword = password) }
    }

    // ─── UI helpers ────────────────────────────────────────────────────────────

    fun selectTab(tab: Tab) {
        _state.update { it.copy(selectedTab = tab) }
        if (tab == Tab.JOJ && _state.value.jojShows.isEmpty() && !_state.value.jojShowsLoading) loadJojShows()
        if (tab == Tab.TA3_ARCHIVE && _state.value.ta3Shows.isEmpty() && !_state.value.ta3ShowsLoading) loadTa3Shows()
        if (tab == Tab.YOUTUBE) ensureYtGroupSelection(joj24 = false)
        if (tab == Tab.JOJ24) ensureYtGroupSelection(joj24 = true)
    }

    /**
     * The YouTube tab and the JOJ24 tab share one channel list and one episode list; each shows only its own group of
     * channels. Make sure the selected channel belongs to the tab being shown (remembering the last pick per tab).
     */
    fun ensureYtGroupSelection(joj24: Boolean) {
        val st = _state.value
        val group = st.allYtChannels.filter { Joj24Scraper.handles(it) == joj24 }
        if (group.isEmpty()) return
        val current = st.selectedYtChannel
        if (current != null && group.any { it.name == current.name }) return
        selectYtChannel(group.firstOrNull { it.name == settings.selectedChip(if (joj24) "yt24" else "yt") } ?: group.first())
    }

    /**
     * The times of an open show's list arrive last, the newest episodes' first; stops when the user switched to
     * another show ([isOpen]). [show] puts the list on the page.
     */
    private suspend fun fillTimes(episodes: List<Episode>, isOpen: (UiState) -> Boolean, show: UiState.(List<Episode>) -> UiState): List<Episode>? {
        if (episodes.none { BroadcastTimes.isMissing(getApplication(), it) }) return null
        var list = episodes
        for (count in listOf(12, episodes.size)) {
            if (!isOpen(_state.value)) return null
            list = BroadcastTimes.fill(getApplication(), list.take(count)) + list.drop(count)
            _state.update { if (isOpen(it)) it.show(list) else it }
        }
        backfillThumbnails(list)
        return list
    }

    // ─── JOJ Archive ───────────────────────────────────────────────────────────
    // Poster-tile browse (joj.sk/relacie); the shows subscribed to with the bell download by themselves ([JojChannel]).

    /**
     * Loads the shows grid — instantly from the on-disk cache if there is one (see
     * [JojShowCache]), then silently re-scrapes in the background to refresh it once the cache
     * is more than a day old. A cold start with no cache yet shows the loading spinner as before.
     */
    fun loadJojShows(saved: JojShowCache.Cached? = null) {
        val context = getApplication<Application>()
        val cached = saved ?: JojShowCache.load(context)
        if (cached != null) {
            _state.update { it.copy(jojShows = cached.shows, jojShowsLoading = false, jojShowsError = null) }
            seeJojCurrent(cached.shows)
            if (!JojShowCache.isStale(cached) && JojPages.any(context)) return
        }
        viewModelScope.launch {
            if (_state.value.jojShows.isEmpty()) {
                _state.update { it.copy(jojShowsLoading = true, jojShowsError = null) }
            }
            try {
                val shows = JojShows.refresh(context)
                _state.update { it.copy(jojShows = shows, jojShowsLoading = false, jojShowsError = null) }
                seeJojCurrent(shows)
            } catch (e: Exception) {
                _state.update {
                    // Keep showing the (possibly stale) cached list rather than replacing it with an error
                    if (it.jojShows.isNotEmpty()) it.copy(jojShowsLoading = false)
                    else it.copy(jojShowsLoading = false, jojShowsError = "Načítanie zlyhalo: ${e.message}")
                }
            }
        }
    }

    private fun seeJojCurrent(shows: List<JojShow>) {
        JojShows.remember(shows)
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val current = JojShows.current(getApplication(), java.time.LocalDate.now(TvGuide.zone))
            _state.update { it.copy(jojCurrent = current) }
        }
    }

    /** JOJ shows opened since the app started: opening one again shows it whole at once. */
    private class JojSeen(val detail: JojShowDetail?, val episodes: List<Episode>, val page: Int, val more: Boolean, val seasons: List<JojSeason>, val season: Int, val at: Long)
    private val jojSeen = HashMap<String, JojSeen>()

    private fun rememberJojShow(st: UiState) {
        val show = st.jojSelectedShow ?: return
        if (!st.jojDetailDone || st.jojEpisodes.isEmpty()) return
        val at = jojSeen[show.id]?.at?.takeIf { System.currentTimeMillis() - it < JOJ_FRESH_MS } ?: System.currentTimeMillis()
        jojSeen[show.id] = JojSeen(st.jojShowDetail, st.jojEpisodes, st.jojEpisodesPage, st.jojHasMoreEpisodes, st.jojSeasons, st.jojSeasonIndex, at)
    }

    fun selectJojShow(show: JojShow) {
        intoShow = true
        settings.showPicture("joj:${show.id}")?.let { pic -> _state.update { it.copy(showPictures = it.showPictures + ("joj:${show.id}" to pic)) } }
        jojSeen[show.id]?.takeIf { System.currentTimeMillis() - it.at < JOJ_FRESH_MS }?.let { seen ->
            _state.update {
                it.copy(
                    jojSelectedShow = show, jojShowDetail = seen.detail, jojDetailDone = true, jojEpisodes = seen.episodes,
                    jojEpisodesPage = seen.page, jojHasMoreEpisodes = seen.more, jojEpisodeLoadError = null,
                    jojSeasons = seen.seasons, jojSeasonIndex = seen.season, jojLoadingEpisodes = false
                )
            }
            return
        }
        // as last loaded; what is new comes into it
        val known = JojPages.of(getApplication(), show)
        _state.update {
            it.copy(
                jojSelectedShow = show, jojShowDetail = known.detail, jojDetailDone = known.detail != null, jojEpisodes = known.episodes,
                jojEpisodesPage = 0, jojHasMoreEpisodes = true, jojEpisodeLoadError = null,
                jojSeasons = known.seasons, jojSeasonIndex = 0, jojLoadingEpisodes = false
            )
        }
        jojListJob?.cancel()
        loadMoreJojEpisodes()
        viewModelScope.launch {
            val detail = JojScraper.fetchShowDetail(show)   // empty when it can't be loaded: the list still works without it
            val loaded = detail.backdropUrl != null || detail.description.isNotBlank()
            if (loaded) JojPages.save(getApplication(), show, detail)
            detail.backdropUrl?.let { pic ->   // the page's picture, there from the first frame next time
                settings.setShowPicture("joj:${show.id}", pic)
                _state.update { it.copy(showPictures = it.showPictures + ("joj:${show.id}" to pic)) }
            }
            _state.update { if (it.jojSelectedShow == show) it.copy(jojShowDetail = if (loaded) detail else it.jojShowDetail, jojDetailDone = true) else it }
            rememberJojShow(_state.value)
        }
    }

    fun backToJojShows() {
        if (_state.value.programmeUnder != null) back() else _state.update { it.copy(jojSelectedShow = null, jojShowDetail = null) }
    }

    fun setJojShowSearchQuery(q: String) = _state.update { it.copy(jojShowSearchQuery = q) }

    val filteredJojShows: List<JojShow>
        get() {
            val q = _state.value.jojShowSearchQuery.trim().lowercase()
            return if (q.isEmpty()) _state.value.jojShows
            else _state.value.jojShows.filter { it.title.lowercase().contains(q) }
        }

    /** Switches to a different season chip: clears the episode list and loads that season from page 1. */
    fun selectJojSeason(seasonIndex: Int) {
        if (_state.value.jojSeasonIndex == seasonIndex) return
        jojListJob?.cancel()
        _state.update {
            it.copy(
                jojSeasonIndex = seasonIndex, jojEpisodes = emptyList(),
                jojEpisodesPage = 0, jojHasMoreEpisodes = true, jojEpisodeLoadError = null, jojLoadingEpisodes = false
            )
        }
        loadMoreJojEpisodes()
    }

    /** The load of the open JOJ show's list; another show or season stops it. */
    private var jojListJob: kotlinx.coroutines.Job? = null

    fun loadMoreJojEpisodes() {
        val st = _state.value
        val show = st.jojSelectedShow ?: return
        if (st.jojLoadingEpisodes || !st.jojHasMoreEpisodes) return
        val page = st.jojEpisodesPage + 1
        val seasonId = st.jojSeasons.getOrNull(st.jojSeasonIndex)?.id
        _state.update { it.copy(jojLoadingEpisodes = true, jojEpisodeLoadError = null) }
        jojListJob = viewModelScope.launch {
            try {
                if (page == 1 && st.jojSeasonIndex == 0) {
                    // the newest season's first page brings the seasons too, and takes the place of the list kept on the phone
                    val newest = JojScraper.fetchNewest(show)
                    JojPages.save(getApplication(), show, newest)
                    _state.update {
                        if (it.jojSelectedShow != show) it
                        else it.copy(
                            jojSeasons = newest.seasons.ifEmpty { it.jojSeasons }, jojEpisodes = newest.episodes.ifEmpty { it.jojEpisodes },
                            jojEpisodesPage = 1, jojHasMoreEpisodes = newest.episodes.isNotEmpty(), jojLoadingEpisodes = false
                        )
                    }
                } else {
                    val newEpisodes = JojScraper.fetchEpisodes(show, page, seasonId)
                    _state.update {
                        if (it.jojSelectedShow != show) it
                        else it.copy(
                            jojEpisodes = (it.jojEpisodes + newEpisodes).distinctBy { e -> e.url },
                            jojEpisodesPage = page,
                            jojHasMoreEpisodes = newEpisodes.isNotEmpty(),
                            jojLoadingEpisodes = false
                        )
                    }
                }
                rememberJojShow(_state.value)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { if (it.jojSelectedShow == show) it.copy(jojLoadingEpisodes = false, jojEpisodeLoadError = "Načítanie zlyhalo: ${e.message}") else it }
            }
        }
    }

    // ─── TA3 Archive ───────────────────────────────────────────────────────────
    // Poster-tile browse of ta3.com/archiv. An episode list is walked a page at a time as the user
    // scrolls, up to [Scraper.ARCHIVE_MAX_PAGES] pages — never a show's whole history. Subscribing
    // to a show ([Ta3Shows]) puts it among TA3's picked shows, auto-downloaded like the ones that
    // were picked by hand before the archive existed.

    /** Loads the shows grid — instantly from the on-disk cache if there is one, then silently refreshed once it is stale. */
    fun loadTa3Shows(saved: Ta3ArchiveCache.Cached? = null) {
        val context = getApplication<Application>()
        val cached = saved ?: Ta3ArchiveCache.load(context)
        if (cached != null) {
            Ta3Shows.rememberAll(cached.shows)
            _state.update { it.copy(ta3Shows = cached.shows, ta3ShowsLoading = false, ta3ShowsError = null) }
            if (!Ta3ArchiveCache.isStale(cached)) return
        }
        viewModelScope.launch {
            if (_state.value.ta3Shows.isEmpty()) {
                _state.update { it.copy(ta3ShowsLoading = true, ta3ShowsError = null) }
            }
            try {
                val shows = Scraper.fetchArchiveShows()
                Ta3Shows.rememberAll(shows)
                Ta3ArchiveCache.save(context, shows)
                _state.update { it.copy(ta3Shows = shows, ta3ShowsLoading = false, ta3ShowsError = null) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    if (it.ta3Shows.isNotEmpty()) it.copy(ta3ShowsLoading = false)
                    else it.copy(ta3ShowsLoading = false, ta3ShowsError = "Načítanie zlyhalo: ${e.message}")
                }
            }
        }
    }

    /** TA3 archive shows opened since the app started: opening one again shows it whole at once. */
    private class Ta3Seen(val episodes: List<Episode>, val page: Int, val more: Boolean, val at: Long)
    private val ta3Seen = HashMap<String, Ta3Seen>()

    private fun rememberTa3Show(st: UiState) {
        val show = st.ta3SelectedShow ?: return
        if (st.ta3Episodes.isEmpty() || st.ta3EpisodesPage == 0) return
        val at = ta3Seen[show.slug]?.at?.takeIf { System.currentTimeMillis() - it < JOJ_FRESH_MS } ?: System.currentTimeMillis()
        ta3Seen[show.slug] = Ta3Seen(st.ta3Episodes, st.ta3EpisodesPage, st.ta3HasMoreEpisodes, at)
    }

    fun selectTa3Show(show: Ta3ArchiveShow) {
        intoShow = true
        Ta3Shows.remember(show)
        // the archive poster is the show page's picture, there from the first frame next time
        show.posterUrl?.let { pic ->
            settings.setShowPicture(show.slug, pic)
            _state.update { it.copy(showPictures = it.showPictures + (show.slug to pic)) }
        }
        ta3Seen[show.slug]?.takeIf { System.currentTimeMillis() - it.at < JOJ_FRESH_MS }?.let { seen ->
            _state.update {
                it.copy(
                    ta3SelectedShow = show, ta3Episodes = seen.episodes, ta3EpisodesPage = seen.page,
                    ta3HasMoreEpisodes = seen.more, ta3EpisodeLoadError = null, ta3EpisodeQuery = "", ta3LoadingEpisodes = false
                )
            }
            return
        }
        // as last loaded; what is new comes into it
        val known = ShowLists.of(getApplication(), show.slug).orEmpty()
        _state.update {
            it.copy(
                ta3SelectedShow = show, ta3Episodes = known, ta3EpisodesPage = 0, ta3HasMoreEpisodes = true,
                ta3EpisodeLoadError = null, ta3EpisodeQuery = "", ta3LoadingEpisodes = false
            )
        }
        ta3ListJob?.cancel()
        loadMoreTa3Episodes()
    }

    fun backToTa3Shows() {
        rememberTa3Show(_state.value)
        if (_state.value.programmeUnder != null) back() else _state.update { it.copy(ta3SelectedShow = null) }
    }

    fun setTa3ShowSearchQuery(q: String) = _state.update { it.copy(ta3ShowSearchQuery = q) }

    fun setTa3EpisodeQuery(q: String) = _state.update { it.copy(ta3EpisodeQuery = q) }

    val filteredTa3Shows: List<Ta3ArchiveShow>
        get() {
            val q = _state.value.ta3ShowSearchQuery.trim().lowercase()
            return if (q.isEmpty()) _state.value.ta3Shows
            else _state.value.ta3Shows.filter { it.title.lowercase().contains(q) }
        }

    /** Subscribes to (or unsubscribes from) [show]: the picked TA3 shows — and with them auto-download — follow. */
    fun setTa3Subscribed(show: Ta3ArchiveShow, on: Boolean) {
        Ta3Shows.setSubscribed(show.toShow(), on)
        settings.setShowEnabled(show.slug, on)
        if (!on) TvSubscriptions.unfollowed(show.slug)
        _state.update { st ->
            st.copy(
                shows = st.shows + (Tab.EPISODES to sortedShows(settings, Ta3Channel)),
                showEnabledMap = st.showEnabledMap + (show.slug to on)
            )
        }
    }

    fun toggleTa3Subscription(show: Ta3ArchiveShow) = setTa3Subscribed(show, !Ta3Shows.isSubscribed(show.slug))

    // ─── STVR archive subscriptions ───────────────────────────────────────────
    // The bell on an STVR show's page: subscribing puts the show among the channel's
    // auto-downloaded shows ([StvrChannel.autoShows]) like TA3's. A show that is also a legacy pick is toggled
    // under its old name instead ([StvrChannel.legacyFor]), so it is never downloaded twice under two names.

    /** Whether [show] of STVR [channel] is subscribed to (auto-downloaded). */
    fun isStvrSubscribed(channel: StvrChannel, show: Show): Boolean {
        val st = _state.value
        channel.legacyFor(show.displayName)?.let { return st.showEnabledMap[it.name] ?: settings.isShowEnabled(it.name) }
        return show.name in st.stvrSubscribed
    }

    /** Subscribes to (or unsubscribes from) [show] of STVR [channel]. */
    fun setStvrSubscribed(channel: StvrChannel, show: Show, on: Boolean) {
        channel.legacyFor(show.displayName)?.let { legacy ->
            settings.setShowEnabled(legacy.name, on)
            if (!on) TvSubscriptions.unfollowed(legacy.name)
            _state.update { it.copy(showEnabledMap = it.showEnabledMap + (legacy.name to on)) }
            return
        }
        StvrShows.setSubscribed(show, on)
        settings.setShowEnabled(show.name, on)
        if (!on) TvSubscriptions.unfollowed(show.name)
        _state.update { st ->
            st.copy(
                stvrSubscribed = if (on) st.stvrSubscribed + show.name else st.stvrSubscribed - show.name,
                showEnabledMap = st.showEnabledMap + (show.name to on)
            )
        }
    }

    fun toggleStvrSubscription(channel: StvrChannel, show: Show) = setStvrSubscribed(channel, show, !isStvrSubscribed(channel, show))

    // The bell on a Markíza show's page: subscribing puts the show among the channel's
    // auto-downloaded shows ([MarkizaChannel.autoShows]) like STVR's, no legacy picks to reconcile.

    /** Whether [show] is subscribed to (auto-downloaded). */
    fun isMarkizaSubscribed(show: Show): Boolean = show.name in _state.value.markizaSubscribed

    /** Subscribes to (or unsubscribes from) [show]. */
    fun setMarkizaSubscribed(show: Show, on: Boolean) {
        MarkizaShows.setSubscribed(show, on)
        settings.setShowEnabled(show.name, on)
        if (!on) TvSubscriptions.unfollowed(show.name)
        _state.update { st ->
            st.copy(
                markizaSubscribed = if (on) st.markizaSubscribed + show.name else st.markizaSubscribed - show.name,
                showEnabledMap = st.showEnabledMap + (show.name to on)
            )
        }
    }

    fun toggleMarkizaSubscription(show: Show) = setMarkizaSubscribed(show, !isMarkizaSubscribed(show))

    /** The load of the open archive show's list; another show stops it. */
    private var ta3ListJob: kotlinx.coroutines.Job? = null

    fun loadMoreTa3Episodes() {
        val st = _state.value
        val show = st.ta3SelectedShow ?: return
        if (st.ta3LoadingEpisodes || !st.ta3HasMoreEpisodes) return
        val page = st.ta3EpisodesPage + 1
        if (page > Scraper.ARCHIVE_MAX_PAGES) {
            _state.update { it.copy(ta3HasMoreEpisodes = false) }
            return
        }
        _state.update { it.copy(ta3LoadingEpisodes = true, ta3EpisodeLoadError = null) }
        ta3ListJob = viewModelScope.launch {
            try {
                val result = Scraper.fetchEpisodePage(show.toShow(), page)
                val current = _state.value
                if (current.ta3SelectedShow != show) return@launch
                val known = current.ta3Episodes.ifEmpty { ShowLists.of(getApplication(), show.slug).orEmpty() }
                val merged = ShowLists.keepKnown(result.episodes, known)
                val all = if (page == 1) merged else (current.ta3Episodes + merged).distinctBy { it.url }
                val hasMore = result.episodes.isNotEmpty() && page < minOf(result.totalPages, Scraper.ARCHIVE_MAX_PAGES)
                _state.update {
                    if (it.ta3SelectedShow != show) it
                    else it.copy(ta3Episodes = all, ta3EpisodesPage = page, ta3HasMoreEpisodes = hasMore, ta3LoadingEpisodes = false)
                }
                ShowLists.save(getApplication(), show.slug, all)
                rememberTa3Show(_state.value)
                fillTa3Durations(merged)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    if (it.ta3SelectedShow != show) it
                    else it.copy(ta3LoadingEpisodes = false, ta3EpisodeLoadError = "Načítanie zlyhalo: ${e.message}")
                }
            }
        }
    }

    /**
     * The lengths of [episodes] that don't have one yet, from their streams (see [Scraper.fetchDuration]),
     * a few pages at a time in the background; the list keeps what it already showed while they come.
     */
    private fun fillTa3Durations(episodes: List<Episode>) {
        val todo = episodes.filter { it.durationSeconds == 0 }
        if (todo.isEmpty()) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            val found = coroutineScope {
                todo.map { e ->
                    async {
                        val seconds = try {
                            BroadcastTimes.pages.withPermit { Ta3Channel.durationOf(e) }
                        } catch (ex: kotlinx.coroutines.CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            0
                        }
                        e.url to seconds
                    }
                }.awaitAll()
            }.filter { it.second > 0 }
            if (found.isEmpty()) return@launch
            val byUrl = found.toMap()
            _state.update { st ->
                val list = st.ta3Episodes.map { e -> byUrl[e.url]?.let { e.copy(durationSeconds = it) } ?: e }
                if (list == st.ta3Episodes) st else st.copy(ta3Episodes = list)
            }
            _state.value.ta3SelectedShow?.slug?.let { slug ->
                ShowLists.of(app, slug)?.let { saved ->
                    ShowLists.save(app, slug, saved.map { e -> byUrl[e.url]?.let { e.copy(durationSeconds = it) } ?: e })
                }
            }
        }
    }

    // ─── YouTube Channels ──────────────────────────────────────────────────────

    fun selectYtChannel(channel: YouTubeChannel) {
        settings.setSelectedChip(if (Joj24Scraper.handles(channel)) "yt24" else "yt", channel.name)
        _state.update { it.copy(selectedYtChannel = channel, ytEpisodes = ShowLists.of(getApplication(), channel.name) ?: it.ytEpisodes) }
        fetchYtEpisodes(channel)
    }

    fun fetchYtEpisodes(channel: YouTubeChannel? = _state.value.selectedYtChannel) {
        if (channel == null) return
        viewModelScope.launch {
            _state.update { it.copy(ytLoadingEpisodes = true, ytEpisodeLoadError = null) }
            try {
                val minSeconds = settings.getMinDurationMinutes(channel.name) * 60
                val episodes = ShowLists.keepKnown(BroadcastTimes.known(getApplication(), YouTubeScraper.filterByMinDuration(YouTubeScraper.fetchEpisodes(channel), minSeconds)), ShowLists.of(getApplication(), channel.name))
                ShowLists.save(getApplication(), channel.name, episodes)
                _state.update { if (it.selectedYtChannel?.name == channel.name) it.copy(ytEpisodes = episodes, ytLoadingEpisodes = false) else it }
                noteShowPicture(channel.name, episodes)
                backfillThumbnails(episodes)
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        ytLoadingEpisodes = false,
                        ytEpisodeLoadError = "Failed to load YouTube episodes: ${e.message}"
                    )
                }
            }
        }
    }

    // ─── Hľadať: videos online ─────────────────────────────────────────────────

    private val foundJobs = mutableMapOf<FoundSource, kotlinx.coroutines.Job>()
    private val foundMore = mutableMapOf<FoundSource, suspend () -> FoundPage>()
    private var filmsJob: kotlinx.coroutines.Job? = null

    private fun setFound(source: FoundSource, results: FoundResults) = _state.update { it.copy(found = it.found + (source to results)) }

    private fun reasonOf(source: FoundSource, e: Exception): String {
        AppLogger.e("MainViewModel", "$source search failed", e)
        return when (source) {
            FoundSource.PREHRAJ -> PrehrajScraper.reasonOf(e)
            FoundSource.YOUTUBE -> YouTubeScraper.reasonOf(e)
        } ?: "Skúste to o chvíľu znova."
    }

    /** Searches [source] for [query]; asking again for the same only retries a failed search. */
    fun searchVideos(source: FoundSource, query: String) {
        val now = _state.value.found[source] ?: FoundResults()
        if (query == now.query && now.error == null) return
        foundJobs[source]?.cancel()
        foundMore.remove(source)
        if (query.length < 2) { setFound(source, FoundResults()); return }
        setFound(source, now.copy(query = query, loading = true, more = false, error = null))
        foundJobs[source] = viewModelScope.launch {
            val results = try {
                val page = when (source) {
                    FoundSource.PREHRAJ -> PrehrajScraper.find(query)
                    FoundSource.YOUTUBE -> YouTubeScraper.search(query)
                }
                page.more?.let { foundMore[source] = it }
                FoundResults(query, page.videos.distinctBy { it.episode.url }, more = page.more != null)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                FoundResults(query, error = reasonOf(source, e))
            }
            setFound(source, results)
        }
    }

    /** The next results, when the list is scrolled to its end. */
    fun moreVideos(source: FoundSource) {
        val more = foundMore[source] ?: return
        val now = _state.value.found[source] ?: return
        if (foundJobs[source]?.isActive == true) return
        setFound(source, now.copy(error = null))
        foundJobs[source] = viewModelScope.launch {
            val results = try {
                val page = more()
                if (page.more != null) foundMore[source] = page.more else foundMore.remove(source)
                now.copy(videos = (now.videos + page.videos).distinctBy { it.episode.url }, more = page.more != null, error = null)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                now.copy(error = reasonOf(source, e))
            }
            setFound(source, results)
        }
    }

    /** Films and series named like [query], for Hľadať's poster row; when TMDB fails there is just no row. */
    fun searchFilms(query: String) {
        if (query == _state.value.foundFilmsQuery) return
        filmsJob?.cancel()
        if (query.length < 2 || !TmdbApi.isConfigured) { _state.update { it.copy(foundFilms = emptyList(), foundFilmsQuery = query, foundFilmsMore = false) }; return }
        filmsJob = viewModelScope.launch {
            val r = filmsPage(query, 1)
            _state.update {
                it.copy(foundFilms = r?.items.orEmpty(), foundFilmsQuery = query, foundFilmsPage = 1, foundFilmsMore = r != null && r.totalPages > 1)
            }
        }
    }

    /** The next page of Hľadať's films, as its row nears the end. */
    fun moreFilms() {
        val st = _state.value
        if (!st.foundFilmsMore || filmsJob?.isActive == true) return
        filmsJob = viewModelScope.launch {
            val page = st.foundFilmsPage + 1
            val r = filmsPage(st.foundFilmsQuery, page)
            _state.update {
                it.copy(foundFilms = (it.foundFilms + r?.items.orEmpty()).distinctBy { f -> "${f.mediaType}${f.id}" },
                    foundFilmsPage = page, foundFilmsMore = r != null && page < r.totalPages)
            }
        }
    }

    /** One page of films and series that have a poster; null when TMDB fails. */
    private suspend fun filmsPage(query: String, page: Int): TmdbSearchPage? = try {
        val r = TmdbApi.search(query, page)
        r.copy(items = r.items.filter { it.posterUrl != null }.distinctBy { "${it.mediaType}${it.id}" })
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w("MainViewModel", "Films for Hľadať failed: ${e.message}")
        null
    }

    fun setYtSearchQuery(q: String) = _state.update { it.copy(ytSearchQuery = q) }

    fun setYtChannelEnabled(channelName: String, enabled: Boolean) {
        settings.setShowEnabled(channelName, enabled)
        _state.update { it.copy(ytChannelEnabledMap = it.ytChannelEnabledMap + (channelName to enabled)) }
    }

    fun setYtMinDuration(channelName: String, minutes: Int) {
        settings.setMinDurationMinutes(channelName, minutes)
        _state.update { it.copy(showMinDurationMap = it.showMinDurationMap + (channelName to minutes)) }
        if (_state.value.selectedYtChannel?.name == channelName) fetchYtEpisodes()
    }

    fun addCustomYouTubeChannel(channelUrl: String, displayName: String, minDurationMinutes: Int = 0) {
        val url = channelUrl.trim()
        if (url.isEmpty() || displayName.isBlank()) return
        val internalName = displayName.lowercase().replace(Regex("[^a-z0-9]"), "-").replace(Regex("-+"), "-").trim('-')
        val channel = YouTubeChannel(
            name = internalName,
            displayName = displayName,
            channelId = "", // Not strictly needed
            channelUrl = url,
            tab = if (url.contains("/streams")) "streams" else "videos"
        )
        CustomChannelManager.addChannel(channel)
        settings.setShowEnabled(internalName, true)   // one of this name may have been stopped before
        if (minDurationMinutes > 0) {
            setShowMinDuration(internalName, minDurationMinutes)
        }
        _state.update { it.copy(
            customChannelUrlInput = "", 
            customChannelNameInput = "",
            selectedTab = Tab.YOUTUBE,
            selectedYtChannel = channel
        ) }
        refreshYouTubeChannels()
        fetchYtEpisodes(channel)
    }

    fun editCustomYouTubeChannel(oldName: String, channelUrl: String, displayName: String) {
        val url = channelUrl.trim()
        if (url.isEmpty() || displayName.isBlank()) return
        val channel = YouTubeChannel(
            name = oldName, // Preserve the old ID so preferences (min_duration, enabled) stay mapped
            displayName = displayName,
            channelId = "",
            channelUrl = url,
            tab = if (url.contains("/streams")) "streams" else "videos"
        )
        // only the name changed: what it downloads of the channel stays as it was set up
        val old = CustomChannelManager.getAllYouTubeChannels().find { it.name == oldName }
        CustomChannelManager.updateChannel(oldName, if (old != null && old.channelUrl == url) old.copy(displayName = displayName) else channel)
        refreshYouTubeChannels()
    }

    fun setCustomChannelUrlInput(url: String) = _state.update { it.copy(customChannelUrlInput = url) }
    fun setCustomChannelNameInput(name: String) = _state.update { it.copy(customChannelNameInput = name) }
    
    fun setPendingSharedChannel(url: String, name: String) {
        _state.update { it.copy(pendingSharedChannel = Pair(url, name)) }
    }

    fun toggleSection(sectionId: String) {
        _state.update {
            val newSet = if (it.expandedSections.contains(sectionId)) {
                it.expandedSections - sectionId
            } else {
                it.expandedSections + sectionId
            }
            it.copy(expandedSections = newSet)
        }
    }

    fun toggleItem(itemId: String) {
        _state.update {
            val newSet = if (it.expandedItems.contains(itemId)) {
                it.expandedItems - itemId
            } else {
                it.expandedItems + itemId
            }
            it.copy(expandedItems = newSet)
        }
    }

    fun dismissSharedChannel() {
        _state.update { it.copy(pendingSharedChannel = null) }
    }

    fun removeCustomYouTubeChannel(name: String) {
        CustomChannelManager.removeChannel(name)
        refreshYouTubeChannels()
    }

    private fun refreshYouTubeChannels() {
        val channels = getSortedYtChannels(settings)
        _state.update { state ->
            state.copy(
                allYtChannels = channels,
                selectedYtChannel = channels.find { it.name == state.selectedYtChannel?.name } ?: channels.firstOrNull(),
                ytChannelEnabledMap = channels.associate { it.name to settings.isShowEnabled(it.name) },
                showMinDurationMap = channels.associate { it.name to settings.getMinDurationMinutes(it.name) }
            )
        }
    }

    // ─── YouTube: the user's own lists, channels and what to download of them ──

    private var ytFollowedJob: kotlinx.coroutines.Job? = null
    private var ytPageMore: (suspend () -> FoundPage)? = null
    private var ytPageJob: kotlinx.coroutines.Job? = null

    private fun whyNot(e: Exception): String {
        if (e is SignedOutException) YouTubeAccount.signOut(byGoogle = true)
        return reasonOf(FoundSource.YOUTUBE, e)
    }

    private fun setFeed(feed: YtFeed, found: FoundResults) = _state.update { it.copy(ytFeeds = it.ytFeeds + (feed to found)) }

    /** Reads [feed] when it wasn't yet, is old, or [again] when the user pulls it down. */
    fun loadYtFeed(feed: YtFeed, again: Boolean = false, freshMs: Long = YT_FRESH_MS) {
        val now = _state.value.ytFeeds[feed] ?: FoundResults()
        val fresh = System.currentTimeMillis() - (ytReadAt[feed] ?: 0L) < freshMs
        if (!again && (ytJobs[feed]?.isActive == true || fresh && now.error == null)) return
        ytJobs[feed]?.cancel()
        _state.update { it.copy(ytRefreshing = again) }
        setFeed(feed, now.copy(loading = true, error = null))
        ytJobs[feed] = viewModelScope.launch {
            try {
                // a filter is read again from fresh tokens: Home's first page first, which feed() does when it has none
                if (again && feed.chip != null) YouTubeLists.feed(YtFeed.HOME)
                val page = if (again && feed == YtFeed.HOME && now.videos.isNotEmpty()) YouTubeLists.newRecommendations(now.videos) else YouTubeLists.feed(feed)
                ytReadAt[feed] = System.currentTimeMillis()
                if (page.more != null) ytMore[feed] = page.more else ytMore.remove(feed)
                setFeed(feed, FoundResults(videos = page.videos, more = page.more != null))
                _state.update { it.copy(ytRefreshed = System.currentTimeMillis()) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                val why = whyNot(e)
                setFeed(feed, now.copy(loading = false, error = why))
                // with the cards still there the reason would be out of sight at their end
                if (again && now.videos.isNotEmpty()) android.widget.Toast.makeText(getApplication(), "Obnovenie zlyhalo. $why", android.widget.Toast.LENGTH_LONG).show()
            }
            _state.update { it.copy(ytRefreshing = false) }
        }
    }

    private var ytShortsStartJob: kotlinx.coroutines.Job? = null

    /** Reads the Short the Shorts tab starts on without a sign-in, when it hasn't one or [again]. */
    fun loadYtShortsStart(again: Boolean = false) {
        val now = _state.value.ytShortsStart
        if (ytShortsStartJob?.isActive == true || (now.videos.isNotEmpty() && !again)) return
        _state.update { it.copy(ytShortsStart = now.copy(loading = true, error = null)) }
        ytShortsStartJob = viewModelScope.launch {
            try {
                val short = YouTubeLists.shortsStart()
                _state.update { it.copy(ytShortsStart = FoundResults(videos = listOf(short))) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                _state.update { it.copy(ytShortsStart = now.copy(loading = false, error = whyNot(e))) }
            }
        }
    }

    fun moreYtFeed(feed: YtFeed) {
        val more = ytMore[feed] ?: return
        val now = _state.value.ytFeeds[feed] ?: return
        if (ytJobs[feed]?.isActive == true) return
        setFeed(feed, now.copy(error = null))
        ytJobs[feed] = viewModelScope.launch {
            setFeed(feed, joined(now, more) { if (it != null) ytMore[feed] = it else ytMore.remove(feed) })
        }
    }

    /** [now] with the next videos after it. */
    private suspend fun joined(now: FoundResults, more: suspend () -> FoundPage, next: ((suspend () -> FoundPage)?) -> Unit): FoundResults = try {
        val page = more()
        val videos = (now.videos + page.videos).distinctBy { it.episode.url }
        // a page that brings nothing new would be asked for over and over
        val on = page.more?.takeIf { videos.size > now.videos.size }
        next(on)
        now.copy(videos = videos, more = on != null, error = null)
    } catch (e: kotlinx.coroutines.CancellationException) { throw e
    } catch (e: Exception) { now.copy(error = whyNot(e)) }

    fun loadYtSubscriptions(again: Boolean = false) {
        if (ytFollowedJob?.isActive == true || !again && _state.value.ytFollowed.isNotEmpty()) return
        _state.update { it.copy(ytFollowedLoading = true, ytFollowedError = null) }
        ytFollowedJob = viewModelScope.launch {
            try {
                val all = YouTubeLists.subscriptions()
                _state.update { it.copy(ytFollowed = all, ytFollowedLoading = false) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { _state.update { it.copy(ytFollowedLoading = false, ytFollowedError = whyNot(e)) } }
        }
    }

    /** Reads which followed channels have new videos, at most once in 5 minutes. A failure leaves the row without dots. */
    fun loadYtNew() {
        if (!YouTubeAccount.isSignedIn.value || ytNewJob?.isActive == true || System.currentTimeMillis() - ytNewAt < YT_NEW_MS) return
        ytNewJob = viewModelScope.launch {
            try {
                val guide = YouTubeLists.guideChannels()
                ytNewAt = System.currentTimeMillis()
                _state.update { st -> st.copy(ytNew = guide.filter { it.second }.map { it.first }.toSet(), ytGuideOrder = guide.map { it.first }) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { AppLogger.d("MainViewModel", "guide: ${e.message}") }
        }
    }

    /** Reads the bell's count, at most every 30 minutes (YouTube's own timeout). A failure leaves the bell as it was. */
    fun loadYtUnseen() {
        if (!YouTubeAccount.isSignedIn.value || ytUnseenJob?.isActive == true || System.currentTimeMillis() - ytUnseenAt < YT_UNSEEN_MS) return
        ytUnseenJob = viewModelScope.launch {
            try {
                val count = YouTubeLists.unseenNotices()
                ytUnseenAt = System.currentTimeMillis()
                _state.update { it.copy(ytUnseen = count) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { AppLogger.d("MainViewModel", "unseen count: ${e.message}") }
        }
    }

    /** Reads the notifications when they weren't yet, or [again]; the badge is gone as the page opens. */
    fun loadYtNotices(again: Boolean = false) {
        if (!YouTubeAccount.isSignedIn.value) return
        _state.update { it.copy(ytUnseen = 0) }
        val now = _state.value.ytNotices
        if (ytNoticesJob?.isActive == true || !again && now.loaded && now.error == null) return
        _state.update { it.copy(ytNotices = now.copy(loading = true, error = null)) }
        ytNoticesJob = viewModelScope.launch {
            try {
                val list = YouTubeLists.notices()
                _state.update { it.copy(ytNotices = YtNotices(list, loaded = true)) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { _state.update { it.copy(ytNotices = it.ytNotices.copy(loading = false, error = whyNot(e))) } }
        }
    }

    private val ytSubscribeJobs = HashMap<String, kotlinx.coroutines.Job>()

    /**
     * Follows [ref] on YouTube, or stops. The list says so at once; it goes back as it was when YouTube refuses. Tapped
     * again before YouTube answered, the last tap is the one that counts.
     */
    fun setYtSubscribed(ref: YtChannelRef, on: Boolean) {
        ytSubscribeJobs[ref.id]?.cancel()
        val before = _state.value.ytFollowed
        val after = followedAfter(before, ref, on)
        _state.update { it.copy(ytFollowed = after) }
        ytSubscribeJobs[ref.id] = viewModelScope.launch {
            try {
                YouTubeLists.subscribe(ref.id, on)
                // Odbery lists other videos now: read again when next shown
                ytJobs[YtFeed.SUBSCRIPTIONS]?.cancel()
                ytMore.remove(YtFeed.SUBSCRIPTIONS)
                ytReadAt.remove(YtFeed.SUBSCRIPTIONS)
                _state.update { it.copy(ytFeeds = it.ytFeeds - YtFeed.SUBSCRIPTIONS) }
                // a channel no longer followed isn't wanted: its downloads stop with it (user, 2026-12-21)
                val rules = if (on) emptyList() else _state.value.allYtChannels.filter { it.isOf(ref) && _state.value.ytChannelEnabledMap[it.name] != false }
                if (rules.isNotEmpty()) {
                    rules.forEach(::stopYtRule)
                    android.widget.Toast.makeText(getApplication(), "Odber zrušený, sťahovanie zastavené", android.widget.Toast.LENGTH_SHORT).show()
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                whyNot(e)
                _state.update { it.copy(ytFollowed = if (it.ytFollowed == after) before else followedAfter(it.ytFollowed, ref, !on)) }
                android.widget.Toast.makeText(getApplication(), "Odber sa nepodarilo zmeniť", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ─── YouTube: Uložiť do playlistu ──────────────────────────────────────────

    private var ytSavedSerial = 0L

    private fun setSaveTargets(videoId: String, targets: List<YtSaveTarget>) = _state.update { it.copy(ytSaveTargets = it.ytSaveTargets + (videoId to targets)) }

    /** Reads which playlists [videoId] is in, once, or [again] (each time its sheet opens, as YouTube's does). */
    fun loadYtSaveTargets(videoId: String, again: Boolean = false) {
        if (!YouTubeAccount.isSignedIn.value || ytSaveReads[videoId]?.isActive == true) return
        if (!again && _state.value.ytSaveTargets.containsKey(videoId)) return
        ytSaveReads[videoId] = viewModelScope.launch {
            try {
                val read = YouTubeLists.saveTargets(videoId)
                setSaveTargets(videoId, withChanges(read, ytSaveChanges[videoId].orEmpty(), System.currentTimeMillis()))
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                val why = whyNot(e)
                // an open sheet with nothing in it says why
                if (_state.value.ytSave?.id == videoId && _state.value.ytSaveTargets[videoId] == null) {
                    android.widget.Toast.makeText(getApplication(), why, android.widget.Toast.LENGTH_SHORT).show()
                    closeYtSave()
                }
            }
        }
    }

    /** The Save sheet of [video]; the playlists' pictures come from Vy's list. */
    fun openYtSave(video: YtSaveVideo) {
        _state.update { it.copy(ytSave = video) }
        loadYtSaveTargets(video.id, again = true)
        loadYtPlaylists()
    }
    fun closeYtSave() = _state.update { it.copy(ytSave = null) }

    /**
     * Puts [video] into [target], or takes it out. The sheet says so at once, and goes back with a short message when YouTube
     * refuses. Put in, the light message says where.
     */
    fun setYtSaved(video: YtSaveVideo, target: YtSaveTarget, on: Boolean) {
        val key = video.id to target.id
        ytSaveJobs[key]?.cancel()
        val now = target.copy(has = on)
        val before = _state.value.ytSaveTargets[video.id]
        setSaveTargets(video.id, savedIn(before.orEmpty(), now))
        if (on) showYtSaved(video, "Uložené do", target.title, "Zmeniť", null)
        ytSaveJobs[key] = viewModelScope.launch {
            try {
                YouTubeLists.setInPlaylist(target.id, video.id, on)
                ytSaveChanges.getOrPut(video.id) { mutableListOf() }.apply { removeAll { it.target.id == target.id }; add(YtSaveChange(now, System.currentTimeMillis())) }
                ytPlaylistsChanged(target.id)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                whyNot(e)
                _state.update { st -> st.copy(
                    ytSaveTargets = st.ytSaveTargets + (video.id to savedIn(st.ytSaveTargets[video.id].orEmpty(), target.copy(has = !on))),
                    ytSaved = st.ytSaved?.takeIf { !(on && it.video.id == video.id && it.second == target.title) }
                ) }
                android.widget.Toast.makeText(getApplication(), "Uloženie sa nepodarilo", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** "Uložiť do Pozrieť neskôr" of a card's menu: straight in, with the message. */
    fun saveToWatchLater(video: YtSaveVideo) {
        if (!YouTubeAccount.isSignedIn.value) return
        setYtSaved(video, YtSaveTarget(YtPlaylist.WATCH_LATER, "Pozrieť neskôr", "PRIVATE", false), true)
    }

    fun openYtNewPlaylist(video: YtSaveVideo) = _state.update { it.copy(ytNewPlaylist = video, ytSave = null) }
    fun closeYtNewPlaylist() = _state.update { it.copy(ytNewPlaylist = null) }

    /** A new playlist [title] with [video] in it; the message then leads to it. */
    fun createYtPlaylist(video: YtSaveVideo, title: String, privacy: YtPrivacy) {
        closeYtNewPlaylist()
        viewModelScope.launch {
            try {
                val id = YouTubeLists.createPlaylist(title, privacy, video.id)
                val made = YtSaveTarget(id, title, privacy.key, true)
                ytSaveChanges.getOrPut(video.id) { mutableListOf() }.add(YtSaveChange(made, System.currentTimeMillis()))
                _state.value.ytSaveTargets[video.id]?.let { setSaveTargets(video.id, savedIn(it, made)) }
                ytPlaylistsChanged(id)
                showYtSaved(video, "Playlist bol vytvorený", null, "Zobraziť", id)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                whyNot(e)
                android.widget.Toast.makeText(getApplication(), "Playlist sa nepodarilo vytvoriť", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showYtSaved(video: YtSaveVideo, first: String, second: String?, button: String, playlistId: String?) =
        _state.update { it.copy(ytSaved = YtSavedNote(++ytSavedSerial, video, first, second, button, playlistId)) }
    fun dismissYtSaved(serial: Long) = _state.update { if (it.ytSaved?.serial == serial) it.copy(ytSaved = null) else it }

    /** Vy reads its playlists again when next shown, keeping what it has meanwhile; the changed one's videos too. */
    private fun ytPlaylistsChanged(id: String) {
        ytPlaylistJobs.remove(id)?.cancel()
        ytMusicJob?.cancel()
        ytPlaylistMore.remove(id)
        _state.update { it.copy(ytPlaylists = it.ytPlaylists.copy(loaded = false, music = null, musicError = null), ytPlaylistVideos = it.ytPlaylistVideos - id) }
    }

    private var ytHistoryJob: kotlinx.coroutines.Job? = null
    private var ytHistoryMore: (suspend () -> YtHistoryPage)? = null
    private var ytHistoryAt = 0L
    private var ytPlaylistsJob: kotlinx.coroutines.Job? = null

    /** Reads what was watched on YouTube when it wasn't yet, is old, or [again]. */
    fun loadYtHistory(again: Boolean = false) {
        if (!YouTubeAccount.isSignedIn.value) return
        val now = _state.value.ytHistory
        val fresh = System.currentTimeMillis() - ytHistoryAt < YT_FRESH_MS
        if (ytHistoryJob?.isActive == true || !again && now.loaded && fresh && now.error == null) return
        _state.update { it.copy(ytHistory = now.copy(loading = true, error = null)) }
        ytHistoryJob = viewModelScope.launch {
            try {
                val page = YouTubeLists.history()
                ytHistoryAt = System.currentTimeMillis()
                ytHistoryMore = page.more
                _state.update { it.copy(ytHistory = YtHistory(page.days, more = page.more != null, loaded = true)) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { _state.update { it.copy(ytHistory = it.ytHistory.copy(loading = false, error = whyNot(e))) } }
        }
    }

    fun moreYtHistory() {
        val more = ytHistoryMore ?: return
        if (ytHistoryJob?.isActive == true) return
        _state.update { it.copy(ytHistory = it.ytHistory.copy(loading = true, error = null)) }
        ytHistoryJob = viewModelScope.launch {
            try {
                val page = more()
                ytHistoryMore = page.more
                _state.update { st ->
                    val days = VyHistory.join(st.ytHistory.days, page.days)
                    // a page that brings nothing new would be asked for over and over
                    val on = page.more != null && days.sumOf { it.videos.size + it.shorts.size } > st.ytHistory.days.sumOf { it.videos.size + it.shorts.size }
                    if (!on) ytHistoryMore = null
                    st.copy(ytHistory = YtHistory(days, more = on, loaded = true))
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { _state.update { it.copy(ytHistory = it.ytHistory.copy(loading = false, error = whyNot(e))) } }
        }
    }

    fun loadYtPlaylists(again: Boolean = false) {
        if (!YouTubeAccount.isSignedIn.value) return
        val now = _state.value.ytPlaylists
        if (ytPlaylistsJob?.isActive == true || !again && now.loaded && now.error == null) return
        // the music list goes with the rest: it is read again when Hudba is next chosen
        ytMusicJob?.cancel()
        _state.update { it.copy(ytPlaylists = now.copy(loading = true, error = null, music = null, musicError = null)) }
        ytPlaylistsJob = viewModelScope.launch {
            try {
                val all = YouTubeLists.playlists()
                _state.update { it.copy(ytPlaylists = YtPlaylists(all, loaded = true)) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { _state.update { it.copy(ytPlaylists = it.ytPlaylists.copy(loading = false, error = whyNot(e))) } }
        }
    }

    /** Reads the playlists YouTube takes for music when Hudba is chosen, if not yet, or [again]. */
    fun loadYtMusicPlaylists(again: Boolean = false) {
        if (!YouTubeAccount.isSignedIn.value) return
        val now = _state.value.ytPlaylists
        if (ytMusicJob?.isActive == true || !again && now.music != null) return
        _state.update { it.copy(ytPlaylists = it.ytPlaylists.copy(musicLoading = true, musicError = null)) }
        ytMusicJob = viewModelScope.launch {
            try {
                val music = YouTubeLists.musicPlaylists()
                _state.update { it.copy(ytPlaylists = it.ytPlaylists.copy(music = music, musicLoading = false)) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { _state.update { it.copy(ytPlaylists = it.ytPlaylists.copy(musicLoading = false, musicError = whyNot(e))) } }
        }
    }

    private fun setPlaylist(id: String, found: FoundResults) = _state.update { it.copy(ytPlaylistVideos = it.ytPlaylistVideos + (id to found)) }

    fun loadYtPlaylist(id: String, again: Boolean = false) = loadFound(id, again) { YouTubeLists.playlist(id) }

    /** Hry's videos, kept with the playlists' (under a key no playlist has). */
    fun loadYtGaming(again: Boolean = false) = loadFound(YT_GAMING_KEY, again) { YouTubeLists.gaming() }

    private fun loadFound(id: String, again: Boolean, read: suspend () -> FoundPage) {
        val now = _state.value.ytPlaylistVideos[id] ?: FoundResults()
        if (ytPlaylistJobs[id]?.isActive == true || !again && (now.videos.isNotEmpty() || now.loading) && now.error == null) return
        setPlaylist(id, now.copy(loading = true, error = null))
        ytPlaylistJobs[id] = viewModelScope.launch {
            try {
                val page = read()
                if (page.more != null) ytPlaylistMore[id] = page.more else ytPlaylistMore.remove(id)
                setPlaylist(id, FoundResults(videos = page.videos, more = page.more != null))
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { setPlaylist(id, now.copy(loading = false, error = whyNot(e))) }
        }
    }

    /** Reads Hype's categories when they weren't yet, or [again]. */
    fun loadYtHype(again: Boolean = false) {
        if (!YouTubeAccount.isSignedIn.value) return
        val now = _state.value.ytHype
        if (ytHypeJob?.isActive == true || !again && now.loaded && now.error == null) return
        _state.update { it.copy(ytHype = now.copy(loading = true, error = null)) }
        ytHypeJob = viewModelScope.launch {
            try {
                val shelves = YouTubeLists.hype()
                _state.update { it.copy(ytHype = YtHype(shelves, loaded = true)) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { _state.update { it.copy(ytHype = it.ytHype.copy(loading = false, error = whyNot(e))) } }
        }
    }

    fun moreYtPlaylist(id: String) {
        val more = ytPlaylistMore[id] ?: return
        val now = _state.value.ytPlaylistVideos[id] ?: return
        if (ytPlaylistJobs[id]?.isActive == true) return
        setPlaylist(id, now.copy(error = null))
        ytPlaylistJobs[id] = viewModelScope.launch {
            setPlaylist(id, joined(now, more) { if (it != null) ytPlaylistMore[id] = it else ytPlaylistMore.remove(id) })
        }
    }

    fun signOutOfYouTube() {
        ytJobs.values.forEach { it.cancel() }
        ytFollowedJob?.cancel()
        YouTubeAccount.signOut()
        forgetYtLists()
    }

    /** Nothing of one account's lists stays for the next one. */
    private fun forgetYtLists() {
        newestJobs[YtSubsFeed.key]?.cancel(); quickJobs[YtSubsFeed.key]?.cancel()
        YtSubsFeed.forget(getApplication())
        ytMore.clear()
        ytReadAt.clear()
        ytHistoryJob?.cancel(); ytPlaylistsJob?.cancel(); ytMusicJob?.cancel(); ytPlaylistJobs.values.forEach { it.cancel() }
        ytNewJob?.cancel(); ytNewAt = 0L
        ytUnseenJob?.cancel(); ytUnseenAt = 0L; ytNoticesJob?.cancel(); ytHypeJob?.cancel()
        ytHistoryMore = null; ytHistoryAt = 0L; ytPlaylistMore.clear(); ytPlaylistJobs.clear()
        ytSaveJobs.values.forEach { it.cancel() }; ytSaveJobs.clear(); ytSaveReads.values.forEach { it.cancel() }; ytSaveReads.clear(); ytSaveChanges.clear()
        _state.update { it.copy(newest = it.newest - Tab.YOUTUBE, ytHistory = YtHistory(), ytPlaylists = YtPlaylists(), ytPlaylistVideos = emptyMap(), ytSave = null, ytNewPlaylist = null, ytSaveTargets = emptyMap(), ytSaved = null, ytFeeds = emptyMap(), ytFollowed = emptyList(), ytFollowedLoading = false, ytFollowedError = null, ytNew = emptySet(), ytGuideOrder = emptyList(), ytRefreshing = false, ytUnseen = 0, ytNotices = YtNotices(), ytHype = YtHype(), vyFrom = null, vyUnder = null) }
    }

    fun openYtPage(ref: YtChannelRef) {
        intoShow = false
        browseScroll.list("ytpage:${ref.id.ifBlank { ref.at }}").requestScrollToItem(0)
        _state.update { it.copy(dest = Dest.CHANNELS, openChannel = Tab.YOUTUBE, showOpen = false, ytPage = YtPage(ref.id.ifBlank { ref.at }, ref)) }
        reloadYtPage()
    }

    private fun setPage(key: String, change: (YtPage) -> YtPage) = _state.update { st -> st.ytPage?.takeIf { it.key == key }?.let { st.copy(ytPage = change(it)) } ?: st }

    fun reloadYtPage() {
        val page = _state.value.ytPage ?: return
        ytPageJob?.cancel()
        ytPageMore = null
        setPage(page.key) { it.copy(found = FoundResults(loading = true)) }
        ytPageJob = viewModelScope.launch {
            try {
                val (info, first) = if (page.info == null) YouTubeLists.channel(page.ref) else page.info to YouTubeLists.videos(page.ref, page.part)
                ytPageMore = first.more
                setPage(page.key) { it.copy(ref = info.ref, info = info, found = FoundResults(videos = first.videos, more = first.more != null)) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { setPage(page.key) { it.copy(found = FoundResults(error = whyNot(e))) } }
        }
    }

    fun showYtPart(part: YtPart) {
        val page = _state.value.ytPage ?: return
        if (page.part == part) return
        setPage(page.key) { it.copy(part = part) }
        reloadYtPage()
    }

    fun moreYtPage() {
        val page = _state.value.ytPage ?: return
        val more = ytPageMore ?: return
        if (ytPageJob?.isActive == true) return
        setPage(page.key) { it.copy(found = it.found.copy(error = null)) }
        ytPageJob = viewModelScope.launch {
            val found = joined(page.found, more) { ytPageMore = it }
            setPage(page.key) { it.copy(found = found) }
        }
    }

    /** Opens the sheet that sets up downloading from [ref]. */
    fun editYtRule(ref: YtChannelRef) = editYtRule(YouTubeChannel(name = "", displayName = ref.name, channelId = ref.id, channelUrl = ref.address, tab = YtPart.VIDEOS.tab))
    fun editYtRule(rule: YouTubeChannel) = _state.update { it.copy(ytRule = rule) }
    fun closeYtRule() = _state.update { it.copy(ytRule = null) }

    fun openFreeSpace(channel: String? = null) = _state.update { it.copy(freeSpaceOpen = true, freeSpaceChannel = channel) }
    fun closeFreeSpace() = _state.update { it.copy(freeSpaceOpen = false) }
    fun freeBytes(): Long? = FreeSpace.freeBytes()

    /** Removes the videos the "Uvoľniť miesto" sheet picked; returns how many went. */
    suspend fun freeSpace(urls: Set<String>): Int {
        val n = downloadManager.removeVideos(urls)
        if (n > 0) loadRegistry()
        return n
    }

    /** Keeps [rule] (a new one gets its name here). One just set up, or switched on again, starts downloading at once ([startRule]). */
    fun saveYtRule(rule: YouTubeChannel, minMinutes: Int) {
        val all = CustomChannelManager.getAllYouTubeChannels()
        val saved = if (rule.name.isNotBlank()) rule else rule.copy(
            name = CustomChannelManager.newName(rule.displayName, all.map { it.name }.toSet() + CustomChannelManager.RETIRED_CHANNEL_NAMES)
        )
        val starts = rule.name.isBlank() || !settings.isShowEnabled(saved.name)
        if (saved !in all) CustomChannelManager.putChannel(saved)
        settings.setShowEnabled(saved.name, true)
        settings.setMinDurationMinutes(saved.name, minMinutes)
        refreshYouTubeChannels()
        closeYtRule()
        viewModelScope.launch {
            val episodes = try { fetchShow(ShowRef(Tab.YOUTUBE, saved.name, saved.displayName)) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { AppLogger.w("MainViewModel", "First look at ${saved.displayName}: ${e.message}"); return@launch }
            if (starts && settings.autoDownloadEnabled) startRule(saved, episodes)
        }
        if (_state.value.selectedYtChannel?.name == saved.name) fetchYtEpisodes()
    }

    /** The first download of a channel just set up: what came out these days, else its latest video. */
    private suspend fun startRule(rule: YouTubeChannel, episodes: List<Episode>) {
        val latest = AutoDownloadWorker.firstOf(episodes, AutoDownloadWorker.datesNow(settings))
        if (latest == null) {
            if (episodes.isNotEmpty()) AutoDownloadWorker.runNow(getApplication())
            return
        }
        if (downloadManager.isDownloaded(latest)) return
        AppLogger.i("MainViewModel", "Nothing new from ${rule.displayName}, downloading its latest: ${latest.title}")
        DownloadEpisodeWorker.start(getApplication(), latest, video = settings.autoDownloadVideo)
    }

    /** Stops downloading by [rule]; what it has downloaded stays. One of JOJ24's shows is only switched off. */
    fun stopYtRule(rule: YouTubeChannel) {
        settings.setShowEnabled(rule.name, false)
        if (JOJ24_SHOWS.none { it.name == rule.name }) CustomChannelManager.removeChannel(rule.name)
        refreshYouTubeChannels()
        closeYtRule()
    }

    // ─── Reordering ────────────────────────────────────────────────────────────

    fun moveMainTab(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in _state.value.mainTabs.indices || toIndex !in _state.value.mainTabs.indices) return
        val tabs = _state.value.mainTabs.toMutableList()
        val item = tabs.removeAt(fromIndex)
        tabs.add(toIndex, item)
        settings.mainTabOrder = tabs.map { it.name }
        _state.update { it.copy(mainTabs = tabs) }
    }

    fun moveSection(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in _state.value.sectionOrder.indices || toIndex !in _state.value.sectionOrder.indices) return
        val sections = _state.value.sectionOrder.toMutableList()
        val item = sections.removeAt(fromIndex)
        sections.add(toIndex, item)
        settings.sectionOrder = sections
        _state.update { it.copy(sectionOrder = sections, mainTabs = getSortedMainTabs(settings)) }
    }

    fun moveShow(channel: ShowChannel, fromIndex: Int, toIndex: Int) {
        val shows = _state.value.shows[channel.tab].orEmpty().toMutableList()
        if (fromIndex !in shows.indices || toIndex !in shows.indices) return
        shows.add(toIndex, shows.removeAt(fromIndex))
        settings.setShowOrder(channel, shows.map { it.name })
        _state.update { it.copy(shows = it.shows + (channel.tab to shows)) }
    }

    fun moveYtChannel(fromIndex: Int, toIndex: Int) {
        val channels = _state.value.allYtChannels.toMutableList()
        val item = channels.removeAt(fromIndex)
        channels.add(toIndex, item)
        settings.ytChannelOrder = channels.map { it.name }
        _state.update { it.copy(allYtChannels = channels) }
    }

    companion object {
        /** Prehraj.to's picture among [UiState.showPictures]. */
        const val PREHRAJ_PICTURE = "prehraj:top"

        private fun newestKey(feed: NewestFeed) = "newest:${feed.key}"
        private fun byChannel(feed: NewestFeed, episodes: List<Episode>): Map<Tab, List<Episode>> =
            episodes.groupBy(feed::tabOf).let { by ->
                feed.tabs.associateWith { tab -> by[tab].orEmpty().let { if (feed.newestByBroadcastTime) it else channelOrder(it) } }
            }
        /** What the feeds' [lists] say of the shows there are; JOJ's and JOJ24's have lists of their own ([UiState.jojShows], [UiState.allYtChannels]). */
        private fun showsOfFeeds(lists: Map<Tab, List<Episode>>) = lists.filterKeys { channelAt(it) != null }.mapValues { showsIn(it.value) }
        /** The shows of a list of several shows' episodes, the one with the newest episode first. */
        internal fun showsIn(episodes: List<Episode>): List<Show> =
            episodes.map { it.showName }.distinct().mapNotNull { channelOf(it)?.show(it) }
        /** Each show's picture: its newest episode's. */
        private fun picturesIn(episodes: List<Episode>): Map<String, String> =
            episodes.asReversed().mapNotNull { e -> e.thumbnailUrl?.let { e.showName to it } }.toMap()

        private fun sortedShows(settings: AppSettings, channel: ShowChannel): List<Show> {
            val order = settings.showOrder(channel)
            return channel.shows.sortedBy { order.indexOf(it.name).takeIf { idx -> idx >= 0 } ?: Int.MAX_VALUE }
        }

        private fun getSortedYtChannels(settings: AppSettings): List<YouTubeChannel> {
            val order = settings.ytChannelOrder
            return CustomChannelManager.getAllYouTubeChannels()
                .sortedBy { order.indexOf(it.name).takeIf { idx -> idx >= 0 } ?: Int.MAX_VALUE }
        }

        private fun getSortedMainTabs(settings: AppSettings): List<Tab> = orderTabs(settings.sectionOrder)

        /**
         * Top tab order: the user's saved order of the reorderable sections, with Markíza and its sisters, JOJ24 and JOJ archív (which
         * have no place in that list: no per-show settings of their own to order) pinned right after TA3, then Downloads and
         * Settings last.
         */
        internal fun orderTabs(sectionOrder: List<String>): List<Tab> {
            val tabs = sectionOrder.mapNotNull {
                when (it) {
                    "yt" -> Tab.YOUTUBE
                    "prehraj" -> Tab.PREHRAJ
                    // (the settings have a section for Markíza too, which is pinned below: twice in the list, its shows crash it)
                    else -> SHOW_CHANNELS.find { ch -> ch.picked && ch.key == it }?.tab
                }
            }.toMutableList()
            tabs.addAll(tabs.indexOf(Tab.EPISODES) + 1, SHOW_CHANNELS.filter { !it.picked }.map { it.tab } + listOf(Tab.JOJ24, Tab.JOJ, Tab.TA3_ARCHIVE)) // no TA3 -> index 0
            return tabs + listOf(Tab.DOWNLOADS, Tab.SETTINGS)
        }
    }

    val filteredYtEpisodes: List<Episode>
        get() {
            val q = _state.value.ytSearchQuery.lowercase()
            return if (q.isEmpty()) _state.value.ytEpisodes
            else _state.value.ytEpisodes.filter {
                it.title.lowercase().contains(q) || it.date.contains(q)
            }
        }
}
