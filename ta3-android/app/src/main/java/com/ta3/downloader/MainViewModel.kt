package com.ta3.downloader

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

data class UiState(
    val selectedShow: Show = TA3_SHOWS[0],
    val episodes: List<Episode> = emptyList(),
    val downloadedFiles: List<DownloadedFile> = emptyList(),
    val activeDownloads: Map<String, ActiveDownload> = emptyMap(),
    val loadingEpisodes: Boolean = false,
    val episodeLoadError: String? = null,
    val searchQuery: String = "",
    val selectedTab: Tab = Tab.EPISODES,
    // STVR
    val selectedStvrShow: Show = STVR_SHOWS[0],
    val stvrEpisodes: List<Episode> = emptyList(),
    val stvrLoadingEpisodes: Boolean = false,
    val stvrEpisodeLoadError: String? = null,
    val stvrSearchQuery: String = "",
    val stvrShowEnabledMap: Map<String, Boolean> = STVR_SHOWS.associate { it.name to true },
    // Tyzden
    val selectedTyzdenShow: Show = TYZDEN_SHOWS.firstOrNull() ?: Show("", "", ""),
    val tyzdenEpisodes: List<Episode> = emptyList(),
    val tyzdenLoadingEpisodes: Boolean = false,
    val tyzdenEpisodeLoadError: String? = null,
    val tyzdenSearchQuery: String = "",
    val tyzdenShowEnabledMap: Map<String, Boolean> = TYZDEN_SHOWS.associate { it.name to true },
    // JOJ archive — poster-tile browse of joj.sk/relacie; play/download only, no auto-download
    val jojShows: List<JojShow> = emptyList(),
    val jojShowsLoading: Boolean = false,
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
    // Settings
    val syncIntervalHours: Int = AppSettings.DEFAULT_INTERVAL_HOURS,
    val autoDownloadEnabled: Boolean = true,
    val wifiOnlyDownload: Boolean = true,
    val autoDeleteEnabled: Boolean = true,
    val autoDeleteDays: Int = 7,
    val keepYoutubeDownloads: Boolean = false,
    val showEnabledMap: Map<String, Boolean> = TA3_SHOWS.associate { it.name to true },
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
    val prehrajLoginStatus: PrehrajLoginStatus = PrehrajLoginStatus.LOGGED_OUT,
    val prehrajLoginError: String? = null,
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
    val ytChannelEnabledMap: Map<String, Boolean> = emptyMap(),
    val showMinDurationMap: Map<String, Int> = emptyMap(),
    val pendingShareUrl: String? = null,
    val customChannelUrlInput: String = "",
    val customChannelNameInput: String = "",
    val pendingSharedChannel: Pair<String, String>? = null,  // url to displayName
    // Ordering
    val mainTabs: List<Tab> = listOf(Tab.EPISODES, Tab.JOJ24, Tab.JOJ, Tab.STVR, Tab.TYZDEN, Tab.YOUTUBE, Tab.PREHRAJ, Tab.DOWNLOADS, Tab.SETTINGS),
    val sectionOrder: List<String> = listOf("tabs", "ta3", "tyzden", "stvr", "yt"),
    val ta3Shows: List<Show> = TA3_SHOWS,
    val stvrShows: List<Show> = STVR_SHOWS,
    val tyzdenShows: List<Show> = TYZDEN_SHOWS,
    val expandedSections: Set<String> = setOf("ta3", "stvr", "tyzden", "yt", "joj24", "tabs"),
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
    /** Stiahnuté's channel pill (null = all). */
    val downloadsChannel: String? = null,
    /** Where Nastavenia was opened from by a notice: back leads there. */
    val settingsFrom: Dest? = null,
    /** Stiahnuté still has to tell about swiping a row to delete it. */
    val swipeTip: Boolean = false,
    /** A download just opened from elsewhere (its path): Stiahnuté scrolls to it, once. */
    val revealDownload: String? = null,
    /** Hľadať's videos found online, by where they were found. */
    val found: Map<FoundSource, FoundResults> = emptyMap(),
    /** Hľadať's films and series (TMDB) and the query they are for. */
    val foundFilms: List<TmdbItem> = emptyList(),
    val foundFilmsQuery: String = "",
    /** How many of TMDB's pages [foundFilms] holds, and whether there are more. */
    val foundFilmsPage: Int = 0,
    val foundFilmsMore: Boolean = false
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

/** The bottom bar's places. */
enum class Dest { HOME, CHANNELS, DOWNLOADED, SEARCH, SETTINGS }

/** One show of a channel, whatever the source: its key (Episode.showName) and its name on screen. */
data class ShowRef(val channel: Tab, val name: String, val title: String)

enum class Tab { EPISODES, STVR, TYZDEN, YOUTUBE, DOWNLOADS, SETTINGS, PREHRAJ, JOJ, JOJ24 }

enum class PrehrajLoginStatus { LOGGED_OUT, LOGGING_IN, LOGGED_IN, FAILED }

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

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val browseScroll = BrowseScroll()

    private val downloadManager = DownloadManager(application)
    private val settings = AppSettings(application)
    private val workManager = WorkManager.getInstance(application)

    private val _state = MutableStateFlow(
        UiState(
            syncIntervalHours = settings.syncIntervalHours,
            autoDownloadEnabled = settings.autoDownloadEnabled,
            wifiOnlyDownload = settings.wifiOnlyDownload,
            autoDeleteEnabled = settings.autoDeleteEnabled,
            autoDeleteDays = settings.autoDeleteDays,
            keepYoutubeDownloads = settings.keepYoutubeDownloads,
            showEnabledMap = TA3_SHOWS.associate { it.name to settings.isShowEnabled(it.name) },
            stvrShowEnabledMap = STVR_SHOWS.associate { it.name to settings.isShowEnabled(it.name) },
            tyzdenShowEnabledMap = TYZDEN_SHOWS.associate { it.name to settings.isShowEnabled(it.name) },
            ytChannelEnabledMap = CustomChannelManager.getAllYouTubeChannels().associate { it.name to settings.isShowEnabled(it.name) },
            showMinDurationMap = CustomChannelManager.getAllYouTubeChannels().associate { it.name to settings.getMinDurationMinutes(it.name) },
            mainTabs = getSortedMainTabs(settings),
            ta3Shows = getSortedTa3Shows(settings),
            stvrShows = getSortedStvrShows(settings),
            tyzdenShows = getSortedTyzdenShows(settings),
            allYtChannels = getSortedYtChannels(settings),
            selectedShow = getSortedTa3Shows(settings).let { l -> l.firstOrNull { it.name == settings.selectedChip("ta3") } ?: l.firstOrNull() ?: TA3_SHOWS[0] },
            selectedStvrShow = getSortedStvrShows(settings).let { l -> l.firstOrNull { it.name == settings.selectedChip("stvr") } ?: l.firstOrNull() ?: STVR_SHOWS[0] },
            selectedTyzdenShow = getSortedTyzdenShows(settings).let { l -> l.firstOrNull { it.name == settings.selectedChip("tyzden") } ?: l.firstOrNull() ?: Show("", "", "") },
            selectedYtChannel = getSortedYtChannels(settings).let { l -> l.firstOrNull { it.name == settings.selectedChip("yt") } ?: l.firstOrNull() },
            sectionOrder = settings.sectionOrder,
            prehrajEmail = settings.prehrajEmail,
            prehrajPassword = settings.prehrajPassword,
            loggingEnabled = settings.loggingEnabled,
            gridView = settings.gridView,
            swipeTip = !settings.swipeTipSeen,
            downloadedFiles = FirstFrame.downloads().orEmpty()
        ).let { st ->
            // the open shows' lists as last loaded, until the fresh ones come
            fun last(show: String?) = show?.takeIf { it.isNotEmpty() }?.let { ShowLists.of(application, it) }.orEmpty()
            st.copy(
                episodes = last(st.selectedShow.name), stvrEpisodes = last(st.selectedStvrShow.name),
                tyzdenEpisodes = last(st.selectedTyzdenShow.name), ytEpisodes = last(st.selectedYtChannel?.name)
            )
        }
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        AppLogger.init(getApplication())
        AppLogger.isEnabled = settings.loggingEnabled
        _state.update { st -> st.copy(showPictures = allShows(st).mapNotNull { r -> settings.showPicture(r.name)?.let { r.name to it } }.toMap() +
            listOfNotNull(settings.showPicture(PREHRAJ_PICTURE)?.let { PREHRAJ_PICTURE to it })) }
        if (Tab.JOJ in _state.value.mainTabs) loadJojShows(FirstFrame.jojShows())
        refreshLogSize()
        loadRegistry()
        preloadLooks()
        observeActiveDownloads()
        viewModelScope.launch {
            // a video that was played or downloaded shows its time in the open list
            BroadcastTimes.noted.collect { _state.update { it.copy(ytEpisodes = BroadcastTimes.known(getApplication(), it.ytEpisodes)) } }
        }
        fetchEpisodes(_state.value.selectedShow)
        fetchStvrEpisodes(_state.value.selectedStvrShow)
        if (_state.value.tyzdenShows.isNotEmpty()) fetchTyzdenEpisodes(_state.value.selectedTyzdenShow)
        _state.value.selectedYtChannel?.let { fetchYtEpisodes(it) }
        // Auto-login to prehraj.to on startup if credentials are saved
        if (settings.prehrajEmail.isNotEmpty() && settings.prehrajPassword.isNotEmpty()) {
            loginPrehraj()
        }
        
        // Restore auto-download state from settings
        if (settings.autoDownloadEnabled) {
            AutoDownloadWorker.schedule(getApplication(), settings.syncIntervalHours)
        }
    }

    // ─── Auto refresh ──────────────────────────────────────────────────────────

    private var lastRefreshMs = System.currentTimeMillis()

    /** Called when the app returns to the foreground: re-fetch the episode lists if they are a few minutes old. */
    fun refreshIfStale() {
        val now = System.currentTimeMillis()
        if (now - lastRefreshMs < 5 * 60_000L) return
        lastRefreshMs = now
        AppLogger.i("MainViewModel", "Foreground refresh of episode lists")
        loadRegistry()
        val st = _state.value
        fetchEpisodes(st.selectedShow)
        fetchStvrEpisodes(st.selectedStvrShow)
        if (st.tyzdenShows.isNotEmpty()) fetchTyzdenEpisodes(st.selectedTyzdenShow)
        st.selectedYtChannel?.let { fetchYtEpisodes(it) }
    }

    // ─── Navigation: bottom bar → channel → show ──────────────────────────────

    /** Bottom bar tap. Tapping the place you are on goes back to its start (Prime does the same). */
    fun goTo(dest: Dest) {
        intoShow = false
        // the player over a tab: its own tab shows that tab again as it was; it plays on in the bar
        if (com.ta3.downloader.player.PlayerPage.open) {
            com.ta3.downloader.player.PlayerPage.open = false
            if (_state.value.dest == dest) return
        }
        _state.update {
            if (it.dest == dest) it.copy(openChannel = if (dest == Dest.CHANNELS) null else it.openChannel, showOpen = false)
            else it.copy(dest = dest, settingsFrom = null)
        }
        if (dest == Dest.CHANNELS) loadJojPicture()
        if (dest == Dest.CHANNELS && TmdbApi.isConfigured) loadBrowse()   // Prehraj.to's first page, ready before it is opened
    }

    /** Nastavenia at the switches for videos that play by themselves; back returns to the page this was asked from. */
    fun openPreviewSettings() {
        val from = _state.value.dest
        com.ta3.downloader.player.OnlineVideo.reveal = true
        if (from == Dest.SETTINGS) return
        goTo(Dest.SETTINGS)
        _state.update { it.copy(settingsFrom = from) }
    }

    /** The player of what is playing (the bar above the tabs, the notification): Stiahnuté's, or over the current tab. */
    fun openPlayer() {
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
        if (com.ta3.downloader.player.Playback.queueIsDownloads) {
            com.ta3.downloader.player.PlayerPage.open = false
            _state.update { it.copy(dest = Dest.DOWNLOADED, revealDownload = com.ta3.downloader.player.Playback.nowPlaying.value?.id) }
        } else com.ta3.downloader.player.PlayerPage.open = true
    }

    fun openChannel(tab: Tab) {
        intoShow = false
        selectTab(tab)
        _state.update { it.copy(dest = Dest.CHANNELS, openChannel = tab, showOpen = false) }
        prefetchChannel(tab)
    }

    /** The last way taken was a show's tile, whose picture grows into its page; not a tab that has the page open. */
    var intoShow = false
        private set

    /** Opens a show's page (from a channel, Home or Search). */
    fun openShow(ref: ShowRef) {
        intoShow = true
        selectTab(ref.channel)
        val st = _state.value
        when (ref.channel) {
            Tab.EPISODES -> st.ta3Shows.find { it.name == ref.name }?.let { if (it != st.selectedShow || st.episodes.isEmpty()) selectShow(it) }
            Tab.STVR -> st.stvrShows.find { it.name == ref.name }?.let { if (it != st.selectedStvrShow || st.stvrEpisodes.isEmpty()) selectStvrShow(it) }
            Tab.TYZDEN -> st.tyzdenShows.find { it.name == ref.name }?.let { if (it != st.selectedTyzdenShow || st.tyzdenEpisodes.isEmpty()) selectTyzdenShow(it) }
            Tab.YOUTUBE, Tab.JOJ24 -> st.allYtChannels.find { it.name == ref.name }?.let { if (it != st.selectedYtChannel || st.ytEpisodes.isEmpty()) selectYtChannel(it) }
            else -> {}
        }
        _state.update { it.copy(dest = Dest.CHANNELS, openChannel = ref.channel, showOpen = true) }
    }

    /** System back: show → channel → channel list → Home. False when there is nowhere left to go back to. */
    fun back(): Boolean {
        val next = backOf(_state.value) ?: return false
        _state.update { next }
        return true
    }

    /** Where back leads from [st], without going there (the back swipe shows that screen behind the current one). */
    fun backOf(st: UiState): UiState? = when {
        st.dest == Dest.CHANNELS && st.showOpen -> st.copy(showOpen = false)
        st.dest == Dest.CHANNELS && st.openChannel == Tab.JOJ && st.jojSelectedShow != null -> st.copy(jojSelectedShow = null, jojShowDetail = null)
        st.dest == Dest.CHANNELS && st.openChannel != null -> st.copy(openChannel = null)
        st.dest == Dest.SETTINGS && st.settingsFrom != null -> st.copy(dest = st.settingsFrom, settingsFrom = null)
        st.dest != Dest.HOME -> st.copy(dest = Dest.HOME)
        else -> null
    }

    fun setGridView(grid: Boolean) {
        settings.gridView = grid
        _state.update { it.copy(gridView = grid) }
    }

    /** Shows of a channel, in the user's order; empty for channels that are not lists of shows (JOJ archív, Prehraj). */
    fun showsOf(tab: Tab, st: UiState = _state.value): List<ShowRef> = when (tab) {
        Tab.EPISODES -> st.ta3Shows.map { ShowRef(tab, it.name, it.displayName) }
        Tab.STVR -> st.stvrShows.map { ShowRef(tab, it.name, it.displayName) }
        Tab.TYZDEN -> st.tyzdenShows.map { ShowRef(tab, it.name, it.displayName) }
        Tab.YOUTUBE -> st.allYtChannels.filter { !Joj24Scraper.handles(it) }.map { ShowRef(tab, it.name, it.displayName) }
        Tab.JOJ24 -> st.allYtChannels.filter { Joj24Scraper.handles(it) }.map { ShowRef(tab, it.name, it.displayName) }
        else -> emptyList()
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
            Tab.EPISODES -> st.ta3Shows.find { it.name == ref.name }?.let { Scraper.fetchEpisodes(it) }
            Tab.STVR -> st.stvrShows.find { it.name == ref.name }?.let { show ->
                StvScraper.fetchEpisodes(show, maxPages = 1).let { l -> runCatching { StvScraper.withPosters(l, limit = 1) }.getOrDefault(l) }
            }
            Tab.TYZDEN -> st.tyzdenShows.find { it.name == ref.name }?.let { TyzdenScraper.fetchEpisodes(it, maxPages = 1) }
            Tab.YOUTUBE, Tab.JOJ24 -> st.allYtChannels.find { it.name == ref.name }?.let {
                YouTubeScraper.filterByMinDuration(YouTubeScraper.fetchEpisodes(it), settings.getMinDurationMinutes(it.name) * 60)
            }
            else -> null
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

    /** Opens Stiahnuté with [file] playing in its player: a download tapped anywhere else (Home, search). */
    fun openDownloaded(context: android.content.Context, file: DownloadedFile) {
        if (!java.io.File(file.localPath).exists()) {
            android.widget.Toast.makeText(context, "Súbor sa nenašiel", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        // the whole list, as the page itself queues it, so the page finds its own queue and leaves it playing
        val all = com.ta3.downloader.ui.sortByBroadcast(_state.value.downloadedFiles)
        com.ta3.downloader.player.Playback.playFiles(context, all, from = file)
        _state.update { it.copy(dest = Dest.DOWNLOADED, downloadsChannel = null, revealDownload = file.localPath) }
    }

    fun setDownloadsChannel(channel: String?) = _state.update { it.copy(downloadsChannel = channel) }
    fun swipeTipSeen() {
        if (!_state.value.swipeTip) return
        settings.swipeTipSeen = true
        _state.update { it.copy(swipeTip = false) }
    }
    fun downloadRevealed() = _state.update { it.copy(revealDownload = null) }

    // ─── Shows ─────────────────────────────────────────────────────────────────

    fun selectShow(show: Show) {
        settings.setSelectedChip("ta3", show.name)
        _state.update { it.copy(selectedShow = show, episodes = ShowLists.of(getApplication(), show.name) ?: it.episodes) }
        fetchEpisodes(show)
    }

    // ─── Episode Fetching ──────────────────────────────────────────────────────

    fun fetchEpisodes(show: Show = _state.value.selectedShow) {
        viewModelScope.launch {
            _state.update { it.copy(loadingEpisodes = true, episodeLoadError = null) }
            try {
                val episodes = ShowLists.keepKnown(Scraper.fetchEpisodes(show), ShowLists.of(getApplication(), show.name))
                ShowLists.save(getApplication(), show.name, episodes)
                _state.update { if (it.selectedShow.name == show.name) it.copy(episodes = episodes, loadingEpisodes = false) else it }
                noteShowPicture(show.name, episodes)
                backfillThumbnails(episodes)
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        loadingEpisodes = false,
                        episodeLoadError = "Failed to load episodes: ${e.message}"
                    )
                }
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
        viewModelScope.launch {
            var done = emptySet<String>()
            DownloadStateTracker.activeDownloads.collect { activeMap ->
                _state.update { it.copy(activeDownloads = activeMap) }
                val nowDone = activeMap.values.filter { it.status == DownloadStatus.DONE }.map { it.episode.url }.toSet()
                if ((nowDone - done).isNotEmpty()) loadRegistry()
                done = nowDone
            }
        }
        viewModelScope.launch {
            val have = downloadManager.loadRegistry().map { it.episodeUrl }.toSet()
            DownloadStateTracker.restoreFailed(downloadManager.loadPendingDownloads().filter { it.episodeUrl !in have })
        }
    }

    /** Downloads an episode of any show page (TA3, STVR, .týždeň, JOJ, YouTube), the same way the player does. */
    fun startDownload(episode: Episode) = DownloadEpisodeWorker.start(getApplication(), episode)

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

    fun loginPrehraj(
        email: String = _state.value.prehrajEmail,
        password: String = _state.value.prehrajPassword
    ) {
        if (email.isEmpty() || password.isEmpty()) {
            _state.update { it.copy(prehrajLoginStatus = PrehrajLoginStatus.FAILED, prehrajLoginError = "Enter email and password in Settings first") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(prehrajLoginStatus = PrehrajLoginStatus.LOGGING_IN, prehrajLoginError = null) }
            try {
                PrehrajScraper.login(email, password)
                _state.update { it.copy(prehrajLoginStatus = PrehrajLoginStatus.LOGGED_IN, prehrajLoginError = null) }
                Log.d("MainViewModel", "Prehraj.to login successful")
            } catch (e: Exception) {
                Log.e("MainViewModel", "Prehraj.to login failed: ${e.message}")
                _state.update { it.copy(prehrajLoginStatus = PrehrajLoginStatus.FAILED, prehrajLoginError = e.message) }
            }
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
            } catch (e: Exception) {
                AppLogger.e("MainViewModel", "TMDB browse load failed: ${e.message}")
                _state.update { it.copy(browseLoading = false, browseError = "Načítanie zlyhalo: ${e.message}") }
            }
            if (browseLoadingType == type) browseLoadingType = null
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
        viewModelScope.launch {
            android.widget.Toast.makeText(context, "Získavam URL videa…", android.widget.Toast.LENGTH_SHORT).show()
            try {
                val url = PlayResolver.resolve(episode)
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_SUBJECT, episode.title)
                    putExtra(android.content.Intent.EXTRA_TEXT, url)
                }
                context.startActivity(android.content.Intent.createChooser(intent, "Zdieľať URL videa"))
            } catch (e: Exception) {
                AppLogger.e("Share", "Share failed for ${episode.title}: ${e.message}")
                android.widget.Toast.makeText(context, "Nepodarilo sa zdieľať: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
            }
        }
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
                movieDetail = item, movieDetails = null, prehrajSearchResults = emptyList(), prehrajSearchError = null,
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
                findFilmFiles(item, titles, d?.runtimeMinutes ?: 0)
            }
            details.await()?.let { d -> _state.update { if (it.movieDetail?.id == item.id) it.copy(movieDetails = d) else it } }
        }
    }

    /**
     * A film's files on Prehraj.to, best first: each name with the year (Slovak/Czech/original), merged; without the
     * year if those find nothing. Files that are not this film drop out, unless none is left (then all, unranked).
     */
    private suspend fun findFilmFiles(item: TmdbItem, titles: List<String>, minutes: Int) {
        try {
            val withYear = titles.map { "$it ${item.year}".trim() }.distinct()
            // all at once: one after another took seconds while the page waited
            suspend fun searchAll(qs: List<String>) = kotlinx.coroutines.coroutineScope {
                qs.map { q -> async { PrehrajScraper.search(q) } }.awaitAll().flatten().distinctBy { it.pageUrl }
            }
            var found = searchAll(withYear)
            if (found.isEmpty()) found = searchAll(titles)
            val ranked = PrehrajPick.rank(found, PrehrajPick.Wanted(titles, year = item.year, minutes = minutes))
            val list = ranked.ifEmpty { found }
            _state.update { if (it.movieDetail?.id == item.id) it.copy(prehrajSearchResults = list, prehrajSearching = false) else it }
        } catch (e: Exception) {
            AppLogger.e("MainViewModel", "prehraj film search failed: ${e.message}")
            // the page heads this with "Prehraj.to sa nepodarilo načítať"; the details are in the log
            val msg = if (e.message?.contains("HTTP 429") == true)
                "Prehraj.to odmietlo hľadanie, zrejme priveľa naraz. Skúste o chvíľu znova."
            else "Skontrolujte pripojenie k internetu a skúste znova."
            _state.update { if (it.movieDetail?.id == item.id) it.copy(prehrajSearching = false, prehrajSearchError = msg) else it }
        }
    }

    /** The film page's "Skúsiť znova": searches Prehraj.to again with the names already known. */
    fun retryFilmFiles() {
        val item = _state.value.movieDetail?.takeIf { !it.isTv } ?: return
        val titles = _state.value.movieTitles
        _state.update { it.copy(prehrajSearching = true, prehrajSearchError = null, prehrajSearchResults = emptyList()) }
        viewModelScope.launch { findFilmFiles(item, titles, _state.value.movieDetails?.runtimeMinutes ?: 0) }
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

    fun closeMovieDetail() = _state.update {
        leftMovie = it
        it.copy(
            movieDetail = null, movieDetails = null, browseSeasons = emptyList(), browseEpisodes = emptyList(),
            prehrajSearchResults = emptyList(), prehrajSearchError = null, prehrajSearching = false, movieTitles = emptyList()
        )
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

    fun setShowMinDuration(showName: String, minutes: Int) {
        settings.setMinDurationMinutes(showName, minutes)
        _state.update {
            it.copy(showMinDurationMap = it.showMinDurationMap.toMutableMap().apply { put(showName, minutes) })
        }
    }

    suspend fun runManualCleanup(): Int {
        val count = downloadManager.cleanupOldDownloads(_state.value.autoDeleteDays)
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

    fun setPrehrajEmail(email: String) {
        settings.prehrajEmail = email
        _state.update { it.copy(prehrajEmail = email) }
    }

    fun setPrehrajPassword(password: String) {
        settings.prehrajPassword = password
        _state.update { it.copy(prehrajPassword = password) }
    }

    // ─── UI helpers ────────────────────────────────────────────────────────────

    fun setSearchQuery(q: String) = _state.update { it.copy(searchQuery = q) }
    fun selectTab(tab: Tab) {
        _state.update { it.copy(selectedTab = tab) }
        if (tab == Tab.JOJ && _state.value.jojShows.isEmpty() && !_state.value.jojShowsLoading) loadJojShows()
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

    val filteredEpisodes: List<Episode>
        get() {
            val q = _state.value.searchQuery.lowercase()
            return if (q.isEmpty()) _state.value.episodes
            else _state.value.episodes.filter {
                it.title.lowercase().contains(q) || it.date.contains(q)
            }
        }

    // ─── STVR Shows ────────────────────────────────────────────────────────────

    fun selectStvrShow(show: Show) {
        settings.setSelectedChip("stvr", show.name)
        _state.update { it.copy(selectedStvrShow = show, stvrEpisodes = ShowLists.of(getApplication(), show.name) ?: it.stvrEpisodes) }
        fetchStvrEpisodes(show)
    }

    fun fetchStvrEpisodes(show: Show = _state.value.selectedStvrShow) {
        viewModelScope.launch {
            _state.update { it.copy(stvrLoadingEpisodes = true, stvrEpisodeLoadError = null) }
            try {
                val episodes = ShowLists.keepKnown(BroadcastTimes.known(getApplication(), StvScraper.fetchEpisodes(show, maxPages = 5)), ShowLists.of(getApplication(), show.name))
                _state.update { if (it.selectedStvrShow.name == show.name) it.copy(stvrEpisodes = episodes, stvrLoadingEpisodes = false) else it }
                // Pictures arrive a moment later; skip them if the user already switched to another show
                try {
                    val withPictures = StvScraper.withPosters(episodes)
                    _state.update { if (it.selectedStvrShow.name == show.name) it.copy(stvrEpisodes = withPictures) else it }
                    ShowLists.save(getApplication(), show.name, withPictures)
                    noteShowPicture(show.name, withPictures)
                    backfillThumbnails(withPictures)
                    fillTimes(withPictures, { it.selectedStvrShow.name == show.name }) { copy(stvrEpisodes = it) }?.let { ShowLists.save(getApplication(), show.name, it) }
                } catch (e: Exception) {
                    AppLogger.w("MainViewModel", "STVR pictures failed: ${e.message}")
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        stvrLoadingEpisodes = false,
                        stvrEpisodeLoadError = "Failed to load STVR episodes: ${e.message}"
                    )
                }
            }
        }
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

    fun setStvrSearchQuery(q: String) = _state.update { it.copy(stvrSearchQuery = q) }

    fun setStvrShowEnabled(showName: String, enabled: Boolean) {
        settings.setShowEnabled(showName, enabled)
        _state.update { it.copy(stvrShowEnabledMap = it.stvrShowEnabledMap + (showName to enabled)) }
    }

    val filteredStvrEpisodes: List<Episode>
        get() {
            val q = _state.value.stvrSearchQuery.lowercase()
            return if (q.isEmpty()) _state.value.stvrEpisodes
            else _state.value.stvrEpisodes.filter {
                it.title.lowercase().contains(q) || it.date.contains(q)
            }
        }

    // ─── JOJ Archive ───────────────────────────────────────────────────────────
    // Poster-tile browse (joj.sk/relacie) — play/download only, never auto-downloaded (see
    // AutoDownloadWorker/AppSettings.enabledShows(): JOJ shows aren't in any fixed show list).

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
            if (!JojShowCache.isStale(cached) && JojPages.any(context)) return
        }
        viewModelScope.launch {
            if (_state.value.jojShows.isEmpty()) {
                _state.update { it.copy(jojShowsLoading = true, jojShowsError = null) }
            }
            try {
                val shows = JojScraper.fetchShows { show, newest -> JojPages.save(context, show, newest) }
                JojShowCache.save(context, shows)
                _state.update { it.copy(jojShows = shows, jojShowsLoading = false, jojShowsError = null) }
            } catch (e: Exception) {
                _state.update {
                    // Keep showing the (possibly stale) cached list rather than replacing it with an error
                    if (it.jojShows.isNotEmpty()) it.copy(jojShowsLoading = false)
                    else it.copy(jojShowsLoading = false, jojShowsError = "Načítanie zlyhalo: ${e.message}")
                }
            }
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
        _state.update { it.copy(jojSelectedShow = null, jojShowDetail = null) }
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

    // ─── Tyzden Shows ──────────────────────────────────────────────────────────

    fun selectTyzdenShow(show: Show) {
        settings.setSelectedChip("tyzden", show.name)
        _state.update { it.copy(selectedTyzdenShow = show, tyzdenEpisodes = ShowLists.of(getApplication(), show.name) ?: it.tyzdenEpisodes) }
        fetchTyzdenEpisodes(show)
    }

    fun fetchTyzdenEpisodes(show: Show = _state.value.selectedTyzdenShow) {
        viewModelScope.launch {
            _state.update { it.copy(tyzdenLoadingEpisodes = true, tyzdenEpisodeLoadError = null) }
            try {
                val episodes = ShowLists.keepKnown(BroadcastTimes.known(getApplication(), TyzdenScraper.fetchEpisodes(show)), ShowLists.of(getApplication(), show.name))
                ShowLists.save(getApplication(), show.name, episodes)
                _state.update { if (it.selectedTyzdenShow.name == show.name) it.copy(tyzdenEpisodes = episodes, tyzdenLoadingEpisodes = false) else it }
                noteShowPicture(show.name, episodes)
                backfillThumbnails(episodes)
                fillTimes(episodes, { it.selectedTyzdenShow.name == show.name }) { copy(tyzdenEpisodes = it) }?.let { ShowLists.save(getApplication(), show.name, it) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        tyzdenLoadingEpisodes = false,
                        tyzdenEpisodeLoadError = "Failed to load .týždeň episodes: ${e.message}"
                    )
                }
            }
        }
    }

    fun setTyzdenSearchQuery(q: String) = _state.update { it.copy(tyzdenSearchQuery = q) }

    fun setTyzdenShowEnabled(showName: String, enabled: Boolean) {
        settings.setShowEnabled(showName, enabled)
        _state.update { it.copy(tyzdenShowEnabledMap = it.tyzdenShowEnabledMap + (showName to enabled)) }
    }

    val filteredTyzdenEpisodes: List<Episode>
        get() {
            val q = _state.value.tyzdenSearchQuery.lowercase()
            return if (q.isEmpty()) _state.value.tyzdenEpisodes
            else _state.value.tyzdenEpisodes.filter {
                it.title.lowercase().contains(q) || it.date.contains(q)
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
        CustomChannelManager.updateChannel(oldName, channel)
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
                selectedYtChannel = if (channels.none { it.name == state.selectedYtChannel?.name }) channels.firstOrNull() else state.selectedYtChannel,
                ytChannelEnabledMap = channels.associate { it.name to settings.isShowEnabled(it.name) },
                showMinDurationMap = channels.associate { it.name to settings.getMinDurationMinutes(it.name) }
            )
        }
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

    fun moveTa3Show(fromIndex: Int, toIndex: Int) {
        val shows = _state.value.ta3Shows.toMutableList()
        val item = shows.removeAt(fromIndex)
        shows.add(toIndex, item)
        settings.ta3ShowOrder = shows.map { it.name }
        _state.update { it.copy(ta3Shows = shows) }
    }

    fun moveStvrShow(fromIndex: Int, toIndex: Int) {
        val shows = _state.value.stvrShows.toMutableList()
        val item = shows.removeAt(fromIndex)
        shows.add(toIndex, item)
        settings.stvrShowOrder = shows.map { it.name }
        _state.update { it.copy(stvrShows = shows) }
    }

    fun moveTyzdenShow(fromIndex: Int, toIndex: Int) {
        val shows = _state.value.tyzdenShows.toMutableList()
        val item = shows.removeAt(fromIndex)
        shows.add(toIndex, item)
        // reuse stvrShowOrder conceptually, but let's add tyzdenShowOrder to AppSettings later if needed.
        // For now, if we don't have it in AppSettings, we just update state.
        _state.update { it.copy(tyzdenShows = shows) }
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

        private fun getSortedTa3Shows(settings: AppSettings): List<Show> {
            val order = settings.ta3ShowOrder
            return TA3_SHOWS.sortedBy { order.indexOf(it.name).takeIf { idx -> idx >= 0 } ?: Int.MAX_VALUE }
        }

        private fun getSortedStvrShows(settings: AppSettings): List<Show> {
            val order = settings.stvrShowOrder
            return STVR_SHOWS.sortedBy { order.indexOf(it.name).takeIf { idx -> idx >= 0 } ?: Int.MAX_VALUE }
        }

        private fun getSortedTyzdenShows(settings: AppSettings): List<Show> {
            return TYZDEN_SHOWS
        }

        private fun getSortedYtChannels(settings: AppSettings): List<YouTubeChannel> {
            val order = settings.ytChannelOrder
            return CustomChannelManager.getAllYouTubeChannels()
                .sortedBy { order.indexOf(it.name).takeIf { idx -> idx >= 0 } ?: Int.MAX_VALUE }
        }

        private fun getSortedMainTabs(settings: AppSettings): List<Tab> = orderTabs(settings.sectionOrder)

        /**
         * Top tab order: the user's saved order of the reorderable sections, with JOJ24 and JOJ archív (which have no
         * place in that list: no per-show settings of their own to order) pinned right after TA3, then Downloads and
         * Settings last.
         */
        internal fun orderTabs(sectionOrder: List<String>): List<Tab> {
            val tabs = sectionOrder.mapNotNull {
                when (it) {
                    "ta3" -> Tab.EPISODES
                    "stvr" -> Tab.STVR
                    "tyzden" -> Tab.TYZDEN
                    "yt" -> Tab.YOUTUBE
                    "prehraj" -> Tab.PREHRAJ
                    else -> null
                }
            }.toMutableList()
            tabs.addAll(tabs.indexOf(Tab.EPISODES) + 1, listOf(Tab.JOJ24, Tab.JOJ)) // no TA3 -> index 0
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
