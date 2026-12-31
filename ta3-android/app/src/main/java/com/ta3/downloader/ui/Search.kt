package com.ta3.downloader.ui

import com.ta3.downloader.isCached
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.onSizeChanged
import com.ta3.downloader.player.cardsPage
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.FoundResults
import com.ta3.downloader.FoundSource
import com.ta3.downloader.FoundVideo
import com.ta3.downloader.SearchScope
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.Tab
import com.ta3.downloader.UiState
import com.ta3.downloader.player.Playback
import com.ta3.downloader.player.formatTime
import kotlinx.coroutines.delay

private val ACCENTS = Regex("\\p{Mn}+")

/** Lower case without accents, so "spravy" finds "Správy". */
fun fold(s: String): String =
    java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()

/** Hľadať's pills: everything together, or one place only. */
private enum class Filter(val label: String) { ALL("Všetko"), PREHRAJ("Prehraj.to"), YOUTUBE("YouTube"), APP("V aplikácii") }

/** How many rows of each kind from the app "Všetko" shows, so that what was found online isn't pages below. */
private const val FEW = 3

/**
 * Search everywhere at once: what the app knows (shows of every channel, JOJ archív, downloads, the episode lists loaded
 * now), films and series, Prehraj.to's files and YouTube. "Všetko" shows the start of each, a pill only its own.
 * [scope]: opened from a page of its own (issue 20b), it looks only through that page's things and has no pills.
 */
@Composable
fun SearchScreen(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier, scope: SearchScope = SearchScope.ALL) {
    val context = LocalContext.current
    val onYouTube = scope == SearchScope.YOUTUBE
    val onPrehraj = scope == SearchScope.PREHRAJ
    // the place's own search (anything but ALL): no pills, its own words, only its own results
    val all = scope == SearchScope.ALL
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(if (onYouTube) Filter.YOUTUBE else if (onPrehraj) Filter.PREHRAJ else Filter.ALL) }
    val typed = query.trim()
    val q = fold(typed)
    val channels = channelsOf(state)
    val inChannels = all || scope == SearchScope.CHANNELS
    val shows = remember(q, state.mainTabs, state.allYtChannels, state.shows, inChannels) {
        if (q.length < 2 || !inChannels) emptyList() else channels.flatMap { vm.showsOf(it, state) }.filter { fold(it.title).contains(q) }
    }
    // (Kanály's own search shows all of them, Všetko the first twenty)
    val jojShows = remember(q, state.jojShows, inChannels) { if (q.length < 2 || !inChannels) emptyList() else state.jojShows.filter { fold(it.title).contains(q) }.let { if (all) it.take(20) else it } }
    val ta3Shows = remember(q, state.ta3Shows, inChannels) { if (q.length < 2 || !inChannels) emptyList() else state.ta3Shows.filter { fold(it.title).contains(q) }.let { if (all) it.take(20) else it } }
    val files = remember(q, state.downloadedFiles, scope) {
        if (q.length < 2 || !(all || scope == SearchScope.DOWNLOADS)) emptyList()
        else sortByBroadcast(state.downloadedFiles.filter { !it.isCached() })
            .filter { fold(it.title).contains(q) || scope == SearchScope.DOWNLOADS && fold(it.showName).contains(q) }.let { if (all) it.take(30) else it }
    }
    val episodes = remember(q, state.open, state.newest, state.ytEpisodes, all) {
        if (q.length < 2 || !all) emptyList()
        else {
            val fileUrls = state.downloadedFiles.map { it.episodeUrl }.toSet()
            loadedLists(state).flatMap { list -> list.mapIndexedNotNull { i, e -> if (e.url !in fileUrls && fold(e.title).contains(q)) Triple(e, list, i) else null } }.distinctBy { it.first.url }.take(30)
        }
    }
    val nothingHere = shows.isEmpty() && jojShows.isEmpty() && ta3Shows.isEmpty() && files.isEmpty() && episodes.isEmpty()
    val withPrehraj = onPrehraj || inChannels && Tab.PREHRAJ in channels   // Prehraj.to is one of Kanály
    val shown = LocalScreenShown.current
    androidx.activity.compose.BackHandler(enabled = shown && inChannels && filter != Filter.ALL) { filter = Filter.ALL }

    val density = androidx.compose.ui.platform.LocalDensity.current
    val listState = rememberLazyListState()
    val cards = com.ta3.downloader.player.rememberPageCards(listState).also { it.counts = false }
    val actions = remember(vm, context) { feedActions(vm, context) }
    val coroutines = rememberCoroutineScope()
    // what the own-page searches need from the composition: Vy's history and playlists, Naživo's guide, the Shorts found
    val signedIn by com.ta3.downloader.YouTubeAccount.isSignedIn.collectAsState()
    val history = if (scope == SearchScope.VY) rememberHistory(state) else emptyList()
    val historyFound = remember(history, q) {
        if (q.length < 2) emptyList()
        else history.map { d -> d.copy(videos = d.videos.filter { it.inHistory(q) }, shorts = d.shorts.filter { it.inHistory(q) }) }.filter { it.videos.isNotEmpty() || it.shorts.isNotEmpty() }
    }
    val playlistsFound = remember(state.ytPlaylists.all, q, signedIn) {
        if (q.length < 2 || !signedIn) emptyList() else state.ytPlaylists.all.filter { fold(it.title).contains(q) }
    }
    LaunchedEffect(scope, shown, signedIn) { if (scope == SearchScope.VY && shown) { vm.loadYtHistory(); if (signedIn) vm.loadYtPlaylists() } }
    val onAirNow = if (scope == SearchScope.LIVE) rememberOnAir(shown) else null
    val stills = remember { androidx.compose.runtime.mutableStateMapOf<String, String>().apply {
        if (scope == SearchScope.LIVE) com.ta3.downloader.LIVE_CHANNELS.forEach { c -> com.ta3.downloader.player.LiveStills.of(context, c)?.let { put(c.key, it) } }
    } }
    var shortsFound by remember { mutableStateOf(FoundResults()) }
    var shortsMore by remember { mutableStateOf<(suspend () -> com.ta3.downloader.FoundPage)?>(null) }
    var shortsTry by remember { mutableIntStateOf(0) }
    LaunchedEffect(scope, typed, shown, shortsTry) {
        if (scope != SearchScope.SHORTS || !shown) return@LaunchedEffect
        if (typed.length < 2) { shortsFound = FoundResults(); shortsMore = null; return@LaunchedEffect }
        if (shortsFound.query == typed && shortsFound.error == null) return@LaunchedEffect
        delay(500)
        shortsFound = shortsFound.copy(query = typed, loading = true, more = false, error = null)
        shortsFound = try {
            val page = com.ta3.downloader.YouTubeLists.searchShorts(typed)
            shortsMore = page.more
            FoundResults(typed, page.videos, more = page.more != null)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { FoundResults(typed, error = e.message ?: "Chyba pri čítaní") }
    }
    val moreShorts = {
        val next = shortsMore
        if (next != null && !shortsFound.loading) {
            val now = shortsFound
            shortsFound = now.copy(loading = true, error = null)
            coroutines.launch {
                shortsFound = try {
                    val page = next()
                    shortsMore = page.more
                    now.copy(videos = (now.videos + page.videos).distinctBy { it.episode.url }, more = page.more != null, loading = false)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { now.copy(loading = false, error = e.message ?: "Chyba pri čítaní") }
            }
        }
    }
    // as on Stiahnuté: the field and pills lie over the list and go up with it (the page's own flick sends the bottom tabs away)
    var headerPx by remember { mutableIntStateOf(0) }
    val lift = remember { androidx.compose.animation.core.Animatable(0f) }
    val headerMoves = remember(headerPx) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (consumed.y != 0f) coroutines.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { lift.snapTo((lift.value + consumed.y).coerceIn(-headerPx.toFloat(), 0f)) }
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                val to = if (lift.value < -headerPx / 2f && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > headerPx)) -headerPx.toFloat() else 0f
                coroutines.launch { lift.animateTo(to, Motion.move()) }
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    LaunchedEffect(filter, typed) { lift.animateTo(0f, Motion.move()) }

    val under = rememberBackdrop()
    Box(modifier.fillMaxSize().nestedScroll(headerMoves)) {
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        // the screen stays alive after you leave it: focus the box each time it comes on show, drop the keyboard when it goes
        val focusManager = LocalFocusManager.current
        LaunchedEffect(shown) {
            if (shown && query.isEmpty()) focus.requestFocus()
            if (!shown) { keyboard?.hide(); focusManager.clearFocus() }
        }
        // (drawn after the list below, over it)
        val pillRow = rememberLazyListState()
        val header: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(end = 16.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        HeaderGroup(if (Look.glass) Modifier.padding(start = 12.dp, end = 8.dp) else Modifier) { GlassIcon(Icons.AutoMirrored.Filled.ArrowBack, "Späť", if (Look.glass) Modifier else Modifier.padding(horizontal = 4.dp), size = if (Look.glass) 44.dp else 48.dp) {
            // Kanály's has no pills: from all of Prehraj.to's the arrow leads back to what was found, as the system back does
            if (scope == SearchScope.CHANNELS && filter != Filter.ALL) filter = Filter.ALL else vm.back()
        } }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
        if (Look.glass) StillGlass(under, Modifier.matchParentSize())
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(if (Look.glass) androidx.compose.ui.graphics.Color.Transparent else Yt.Glass).heightIn(min = if (Look.glass) 44.dp else 36.dp).padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    keyboard?.hide()
                    if (withPrehraj) vm.searchFilms(typed)
                    if (all || onYouTube) vm.searchVideos(FoundSource.YOUTUBE, typed)
                    if (withPrehraj) vm.searchVideos(FoundSource.PREHRAJ, typed)
                }),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onBackground),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.weight(1f).focusRequester(focus),
                decorationBox = { inner ->
                    if (query.isEmpty()) Text(placeholderOf(scope), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 16.sp, maxLines = 1)
                    inner()
                }
            )
            if (query.isNotEmpty()) Icon(YtIcons.Close, "Vymazať", tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp).clickable { query = ""; focus.requestFocus() })
        }
        }
        }
        if (q.length >= 2 && all) {
            val filters = Filter.entries.filter { it != Filter.PREHRAJ || withPrehraj }
            val pills = rememberPills()
            LaunchedEffect(filter) { pillRow.animateScrollToItem((filters.indexOf(filter) - 1).coerceAtLeast(0)) } // the chosen one whole
            // Home's pills: the same row, the same glass
            HeaderPills { m, sides -> LazyRow(m, state = pillRow, contentPadding = sides, verticalAlignment = Alignment.CenterVertically) {
                items(filters, key = { it.name }) { f ->
                    Pill(f.label, filter == f, { filter = f; keyboard?.hide() }, pills, glass = true)
                }
            } }
        }
        }
        // asked once the typing pauses (or at once with the keyboard's search key); Prehraj.to only after a longer
        // pause, as it refuses more than a few requests in a row
        // (only on the search in sight: the other one, kept alive, would take the results over)
        LaunchedEffect(typed, shown) {
            if (!shown) return@LaunchedEffect
            if (typed.length >= 2) delay(500)
            if (withPrehraj) vm.searchFilms(typed)
            if (all || onYouTube) vm.searchVideos(FoundSource.YOUTUBE, typed)
            if (typed.length >= 2) delay(700)
            if (withPrehraj) vm.searchVideos(FoundSource.PREHRAJ, typed)
        }
        if (q.length >= 2) {
        val prehraj = state.found[FoundSource.PREHRAJ] ?: FoundResults()
        val youtube = state.found[FoundSource.YOUTUBE] ?: FoundResults()
        // until a finger moves the list it stays at its top, whatever arrives above what is there already
        var moved by remember(filter, typed) { mutableStateOf(false) }
        LaunchedEffect(listState, filter, typed) {
            listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) moved = true }
        }
        val arrived = listOf(filter, typed, state.foundFilms, prehraj, youtube)
        val last = remember { arrayOfNulls<Any>(1) }
        SideEffect { if (last[0] != arrived) { last[0] = arrived; if (!moved) listState.requestScrollToItem(0) } }
        val found = FeedActions(actions.onDownload, actions.onCancel, actions.onShare, null, null)
        val foundOnYouTube = youTubeActions(vm, youtube.videos)
        val play = { v: FoundVideo, all: FoundResults -> Playback.playFound(context, v, all.videos, state.downloadedFiles) }
        LazyColumn(
            // the keyboard covers the app's bottom bar, whose room is already taken off
            Modifier.fillMaxSize().seenByGlass(under).cardsPage(cards).consumeWindowInsets(PaddingValues(bottom = LocalBottomBar.current)).imePadding(), state = listState,
            contentPadding = PaddingValues(top = with(density) { headerPx.toDp() } + 4.dp, bottom = 24.dp + LocalUnderTabs.current)
        ) {
            if (!all && !onYouTube && filter != Filter.PREHRAJ) {
                when (scope) {
                    SearchScope.DOWNLOADS -> {
                        items(files, key = { "f:${it.episodeUrl}" }) { f ->
                            val face = remember(f) { cardFace(f.showName, f.title, channelLabel(f)) }
                            FeedCard(remember(f) { downloadedEpisode(f) }, face.title, face.channel, face.logo, f, null, cards, actions, onLift = null) { at, _ ->
                                Playback.playFiles(context, files, from = f, open = true, at = at)
                            }
                        }
                        if (files.isEmpty()) item(key = "none") { Nothing("V stiahnutých sa nič nenašlo") }
                    }
                    SearchScope.SHORTS -> {
                        val found = shortsFound
                        val waiting = found.loading || found.query != typed
                        items(found.videos.chunked(2), key = { row -> row.first().episode.url }) { row ->
                            Row(Modifier.padding(horizontal = 3.dp).padding(bottom = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                for (v in row) ShortTile(v, state, actions, cards, Modifier.weight(1f)) {
                                    com.ta3.downloader.player.ShortsPage.show(v, com.ta3.downloader.YtFeed.HOME, found.videos.dropWhile { it.episode.url != v.episode.url })
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        when {
                            found.error != null && !found.loading -> item(key = "error") {
                                Empty("Shorts sa nedajú hľadať", found.error, { if (found.videos.isEmpty()) { shortsFound = FoundResults(); shortsTry++ } else moreShorts() })
                            }
                            waiting -> if (found.videos.isEmpty()) item(key = "wait") { Waiting() }
                            found.videos.isEmpty() -> item(key = "none") { Nothing("Nenašli sa žiadne Shorts") }
                            found.more -> item(key = "more") {
                                LaunchedEffect(found.videos.size) { moreShorts() }
                                Waiting()
                            }
                        }
                    }
                    SearchScope.LIVE -> {
                        val (onAir, now) = onAirNow ?: return@LazyColumn
                        val liveFound = onAir.filter { c ->
                            fold(c.channel.label).contains(q) || c.now?.title?.let { fold(it).contains(q) } == true || c.next?.title?.let { fold(it).contains(q) } == true
                        }
                        val onStill = { key: String, address: String -> stills[key] = address }
                        items(liveFound, key = { it.channel.key }) { c -> LiveCard(c, now, cards, stills, onStill) { Playback.playLive(context, c.channel) } }
                        if (liveFound.isEmpty()) item(key = "none") { Nothing("Nenašiel sa žiadny kanál ani program") }
                    }
                    SearchScope.VY -> {
                        val h = state.ytHistory
                        val allFound = historyFound.flatMap { it.videos + it.shorts }
                        if (historyFound.isNotEmpty()) item(key = "h:history") { RowHeading("História") }
                        historyDays(historyFound, allFound, state, cards, actions, context)
                        if (playlistsFound.isNotEmpty()) item(key = "h:playlists") { RowHeading("Playlisty") }
                        items(playlistsFound, key = { "p:${it.id}" }) { p -> PlaylistRow(p) { vm.openVyPage(com.ta3.downloader.VyPage.LIST + p.id) } }
                        when {
                            h.error != null -> item(key = "error") { Empty("História sa nenačítala", h.error, { vm.loadYtHistory(true) }) }
                            h.loading && !h.loaded -> item(key = "wait") { Waiting() }
                            h.more -> item(key = "more") { LaunchedEffect(h.days.sumOf { it.videos.size + it.shorts.size }) { vm.moreYtHistory() }; Waiting() }
                            historyFound.isEmpty() && playlistsFound.isEmpty() -> item(key = "none") { Nothing("Nič sa nenašlo") }
                        }
                    }
                    else -> {
                        // SearchScope.CHANNELS: the shows, as Všetko lists them but all, then Prehraj.to's
                        if (!nothingHere && withPrehraj) item(key = "h:shows") { RowHeading("Relácie") }
                        items(shows, key = { "s:${it.channel}:${it.name}" }) { ref ->
                            ListRow(showPicture(ref, state), channelLogo(ref.channel, vm), ref.title, channelName(ref.channel), show = showKey(ref.channel, ref.name)) { vm.openShow(ref) }
                        }
                        items(jojShows, key = { "j:${it.id}" }) { show ->
                            ListRow(show.posterUrl, null, show.title, channelName(Tab.JOJ), show = showKey(Tab.JOJ, show.id)) { vm.openChannel(Tab.JOJ); vm.selectJojShow(show) }
                        }
                        items(ta3Shows, key = { "ta3:${it.slug}" }) { show ->
                            ListRow(show.posterUrl, null, show.title, channelName(Tab.TA3_ARCHIVE), show = showKey(Tab.TA3_ARCHIVE, show.slug)) { vm.openChannel(Tab.TA3_ARCHIVE); vm.selectTa3Show(show) }
                        }
                        if (withPrehraj) {
                            films(state, waiting = com.ta3.downloader.TmdbApi.isConfigured && state.foundFilmsQuery != typed, onAll = { filter = Filter.PREHRAJ }, onMore = vm::moreFilms, onHold = { FilmMenu.of(it, vm) }) { vm.openBrowseItem(it) }
                            prehrajRow(prehraj, typed, onMore = { filter = Filter.PREHRAJ }, onRetry = { vm.searchVideos(FoundSource.PREHRAJ, typed) }) { play(it, prehraj) }
                        }
                        val noFilms = !withPrehraj || (state.foundFilms.isEmpty() && prehraj.query == typed && !prehraj.loading && prehraj.error == null && prehraj.videos.isEmpty())
                        if (nothingHere && noFilms) item(key = "none") { Nothing(if (withPrehraj) "Nič sa nenašlo" else "Nenašla sa žiadna relácia") }
                    }
                }
                return@LazyColumn
            }
            if (filter == Filter.ALL || filter == Filter.APP) {
                val few = if (filter == Filter.ALL) FEW else Int.MAX_VALUE
                // the heading leads to the rest when only a few are shown
                fun more(count: Int): (() -> Unit)? = if (count > few) ({ filter = Filter.APP }) else null
                val showCount = shows.size + jojShows.size + ta3Shows.size
                if (showCount > 0) item(key = "h:shows") { RowHeading("Relácie", onMore = more(showCount)) }
                items(shows.take(few), key = { "s:${it.channel}:${it.name}" }) { ref ->
                    ListRow(showPicture(ref, state), channelLogo(ref.channel, vm), ref.title, channelName(ref.channel), show = showKey(ref.channel, ref.name)) { vm.openShow(ref) }
                }
                items(jojShows.take((few - shows.size).coerceAtLeast(0)), key = { "j:${it.id}" }) { show ->
                    ListRow(show.posterUrl, null, show.title, channelName(Tab.JOJ), show = showKey(Tab.JOJ, show.id)) { vm.openChannel(Tab.JOJ); vm.selectJojShow(show) }
                }
                items(ta3Shows.take((few - shows.size - jojShows.size).coerceAtLeast(0)), key = { "ta3:${it.slug}" }) { show ->
                    ListRow(show.posterUrl, null, show.title, channelName(Tab.TA3_ARCHIVE), show = showKey(Tab.TA3_ARCHIVE, show.slug)) { vm.openChannel(Tab.TA3_ARCHIVE); vm.selectTa3Show(show) }
                }
                if (files.isNotEmpty()) item(key = "h:files") { RowHeading("Stiahnuté", onMore = more(files.size)) }
                items(files.take(few), key = { "f:${it.episodeUrl}" }) { f ->
                    val face = remember(f) { cardFace(f.showName, f.title, channelLabel(f)) }
                    FeedCard(
                        remember(f) { downloadedEpisode(f) }, face.title, face.channel, face.logo,
                        f, null, cards, actions, onLift = null
                    ) { at, _ -> Playback.playFiles(context, files, from = f, open = true, at = at) }
                }
                if (episodes.isNotEmpty()) item(key = "h:episodes") { RowHeading("Epizódy", onMore = more(episodes.size)) }
                items(episodes.take(few), key = { "e:${it.first.url}" }) { (e, list, i) ->
                    val face = remember(e) { cardFace(e.showName, e.title) }
                    FeedCard(
                        e, face.title, face.channel, face.logo,
                        null, state.activeDownloads[e.url], cards, actions, onLift = null
                    ) { at, address -> Playback.playShow(context, list, state.downloadedFiles, i, at = at, address = address) }
                }
                if (filter == Filter.APP && nothingHere) item(key = "app:none") { Nothing("V aplikácii sa nič nenašlo") }
            }
            if (withPrehraj && (filter == Filter.ALL || filter == Filter.PREHRAJ)) {
                films(state, waiting = com.ta3.downloader.TmdbApi.isConfigured && state.foundFilmsQuery != typed, onAll = if (filter == Filter.ALL) ({ filter = Filter.PREHRAJ }) else null, onMore = vm::moreFilms, onHold = { FilmMenu.of(it, vm) }) { vm.openBrowseItem(it) }
                if (filter == Filter.ALL) prehrajRow(prehraj, typed, onMore = { filter = Filter.PREHRAJ }, onRetry = { vm.searchVideos(FoundSource.PREHRAJ, typed) }) { play(it, prehraj) }
                else {
                    if (state.foundFilms.isNotEmpty()) item(key = "h:prehraj") { RowHeading("Videá") }
                    foundList(prehraj, cards, found, state, typed, "Prehraj.to", nothing = "Na Prehraj.to sa nič nenašlo",
                        onRetry = { vm.searchVideos(FoundSource.PREHRAJ, typed) }, onMore = { vm.moreVideos(FoundSource.PREHRAJ) }) { play(it, prehraj) }
                }
            }
            // last, as it goes on and on
            if (filter == Filter.ALL || filter == Filter.YOUTUBE) {
                fun none(r: FoundResults) = r.query == typed && !r.loading && r.error == null && r.videos.isEmpty()
                val nowhere = filter == Filter.ALL && nothingHere && none(youtube) && (!withPrehraj || (state.foundFilms.isEmpty() && none(prehraj)))
                if (filter == Filter.ALL && !nowhere) item(key = "h:youtube") { RowHeading("YouTube") { filter = Filter.YOUTUBE } }
                foundList(youtube, cards, foundOnYouTube, state, typed, "YouTube", nothing = if (nowhere) "Nič sa nenašlo" else "Na YouTube sa nič nenašlo",
                    onRetry = { vm.searchVideos(FoundSource.YOUTUBE, typed) }, onMore = { vm.moreVideos(FoundSource.YOUTUBE) }) { play(it, youtube) }
            }
        }
        }
        HeaderBand(under, { headerPx }, { lift.value })
        CompositionLocalProvider(LocalPageGlass provides under) {
        Column(
            Modifier.fillMaxWidth().onSizeChanged { headerPx = it.height }
                .graphicsLayer { translationY = lift.value; alpha = 1f + lift.value / (size.height / 2f).coerceAtLeast(1f) }
                .then(if (Look.glass) Modifier else Modifier.background(MaterialTheme.colorScheme.background))
                .pointerInput(Unit) { detectTapGestures { } }
        ) { header() }
        }
    }
}

private fun placeholderOf(scope: SearchScope) = when (scope) {
    SearchScope.ALL -> "Relácie, filmy, YouTube"
    SearchScope.YOUTUBE -> "Hľadať na YouTube"
    SearchScope.PREHRAJ -> "Hľadať filmy a seriály"
    SearchScope.DOWNLOADS -> "Hľadať v stiahnutých"
    SearchScope.SHORTS -> "Hľadať Shorts"
    SearchScope.LIVE -> "Hľadať kanál alebo program"
    SearchScope.VY -> "Hľadať v histórii a playlistoch"
    SearchScope.CHANNELS -> "Hľadať relácie a filmy"
}

/** Films and series as a sideways row of posters; more load as it nears its end. */
private fun LazyListScope.films(state: UiState, waiting: Boolean, onAll: (() -> Unit)?, onMore: () -> Unit, onHold: (com.ta3.downloader.TmdbItem) -> Unit, onOpen: (com.ta3.downloader.TmdbItem) -> Unit) {
    if (state.foundFilms.isEmpty() && !waiting) return
    item(key = "h:films") { RowHeading("Filmy a seriály", onMore = onAll) }
    item(key = "films") {
        val row = rememberLazyListState()
        LaunchedEffect(state.foundFilmsQuery) { row.scrollToItem(0) }
        val nearEnd by remember { derivedStateOf { row.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - 6 } } }
        LaunchedEffect(nearEnd, state.foundFilmsPage, waiting) { if (nearEnd && !waiting) onMore() }
        LazyRow(
            Modifier.alpha(if (waiting) 0.5f else 1f), state = row,
            contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // its room is kept while it loads, so what is under it doesn't move down
            if (state.foundFilms.isEmpty()) items(3) { MediaCard(null, "", "\u200B", null, 120.dp, poster = true, pending = true) {} }
            items(state.foundFilms, key = { "${it.mediaType}${it.id}" }) { film ->
                MediaCard(film.posterUrl, film.title, listOf(if (film.isTv) "Seriál" else "Film", film.year).filter { it.isNotBlank() }.joinToString(" · "),
                    null, 120.dp, poster = true, onLongClick = { onHold(film) }) { onOpen(film) }
            }
        }
    }
}

/**
 * Prehraj.to's files in "Všetko": a sideways row, as tall while it loads as with its cards, so that YouTube's videos
 * under it, which come sooner, don't move away from the finger.
 */
private fun LazyListScope.prehrajRow(found: FoundResults, query: String, onMore: () -> Unit, onRetry: () -> Unit, onPlay: (FoundVideo) -> Unit) {
    val waiting = found.loading || found.query != query
    if (!waiting && found.videos.isEmpty() && found.error == null) return
    item(key = "h:prehraj") { RowHeading("Prehraj.to", onMore = onMore) }
    item(key = "prehraj") {
        if (!waiting && found.error != null) { Empty("Na Prehraj.to sa nedá hľadať", found.error, onRetry); return@item }
        val row = rememberLazyListState()
        LaunchedEffect(found.query) { row.scrollToItem(0) }
        LazyRow(
            Modifier.alpha(if (waiting) 0.5f else 1f), state = row, userScrollEnabled = found.videos.isNotEmpty(),
            contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (found.videos.isEmpty()) items(3) { MediaCard(null, "", "\u200B", null, 200.dp, pending = true) {} }
            items(found.videos, key = { it.episode.url }) { v ->
                MediaCard(v.episode.thumbnailUrl, v.episode.title, v.facts ?: v.channel, null, 200.dp, length = lengthOf(v), onLongClick = {
                    FilmMenu.asked = FilmChoice(v.episode.title, v.episode.thumbnailUrl, onPlay = { onPlay(v) }, pages = { listOf(v.episode.url) }, id = v.episode.url)
                }) { onPlay(v) }
            }
        }
    }
}

/** A video found online, on the same card as Home's. */
@Composable
internal fun FoundCard(v: FoundVideo, state: UiState, cards: com.ta3.downloader.player.PageCards, actions: FeedActions, modifier: Modifier = Modifier, onPlay: () -> Unit) = Box(modifier) {
    FeedCard(
        v.episode, v.episode.title, v.channel, v.from?.avatar?.let(::Avatar), com.ta3.downloader.SameRecording.find(v, state.downloadedFiles),
        state.activeDownloads[v.episode.url], cards, actions, meta = if (v.live) "Naživo" else v.facts ?: agoInSlovak(v.published), onLift = null
    ) { _, _ -> onPlay() }
}

/** The videos found in one place, under each other, with what is said while they load, when there are none, and at the end. */
internal fun LazyListScope.foundList(
    found: FoundResults, cards: com.ta3.downloader.player.PageCards, actions: FeedActions, state: UiState, query: String, place: String, nothing: String, onRetry: () -> Unit, onMore: () -> Unit,
    onShort: ((FoundVideo) -> Unit)? = null, onPlay: (FoundVideo) -> Unit
) {
    val waiting = found.loading || found.query != query
    for (v in found.videos) {
        item(key = "v:${v.episode.url}", contentType = "video") { FoundCard(v, state, cards, actions, Modifier.alpha(if (waiting) 0.5f else 1f)) { onPlay(v) } }
        if (v.shorts.isNotEmpty()) item(key = "s:${v.episode.url}", contentType = "shorts") { ShortsBlock(v.shorts, state, actions, cards, onShort ?: onPlay) }
    }
    when {
        waiting -> if (found.videos.isEmpty()) item(key = "$place:wait") { Waiting() }
        found.error != null -> item(key = "$place:error") {
            Empty(if (found.videos.isEmpty()) "Na $place sa nedá hľadať" else "Ďalšie videá sa nenačítali", found.error, if (found.videos.isEmpty()) onRetry else onMore)
        }
        found.videos.isEmpty() -> item(key = "$place:none") { Nothing(nothing) }
        found.more -> item(key = "$place:more") {
            LaunchedEffect(found.videos.size) { onMore() }
            Waiting()
        }
    }
}

private fun lengthOf(v: FoundVideo): String? =
    if (v.live) "Naživo" else v.episode.durationSeconds.takeIf { it > 0 }?.let { formatTime(it * 1000L) }

@Composable
private fun Nothing(text: String) = Text(
    text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
)

@Composable
internal fun Waiting() = Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
}
