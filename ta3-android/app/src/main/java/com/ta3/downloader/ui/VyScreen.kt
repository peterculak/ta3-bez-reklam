package com.ta3.downloader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.*
import com.ta3.downloader.player.FoundHistory
import com.ta3.downloader.player.Playback
import com.ta3.downloader.player.formatTime
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import com.ta3.downloader.player.cardsPage
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Vy: who is signed in to YouTube, what was watched (YouTube's history with what was played here), the playlists, the
 * channels followed and what is downloaded of them. Its own pages are [VyPage]; the gear opens Nastavenia.
 */
@Composable
fun VyScreen(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val page = state.vyPage
    when {
        page == VyPage.HISTORY -> VyHistoryPage(state, vm, modifier)
        page != null && page.startsWith(VyPage.LIST) -> VyPlaylistPage(page.removePrefix(VyPage.LIST), state, vm, modifier)
        page == VyPage.FOLLOWED -> VyFollowedPage(state, vm, modifier)
        page == VyPage.DOWNLOADING -> VyDownloadingPage(state, vm, modifier)
        page == VyPage.NOTICES -> VyNoticesPage(state, vm, modifier)
        page == VyPage.CHARTS -> VyChartsPage(state, vm, modifier)
        page == VyPage.GAMING -> VyGamingPage(state, vm, modifier)
        else -> VyMain(state, vm, modifier)
    }
}

/** What was watched: YouTube's days with what was played here on top of its day. Read again when something is played. */
@Composable
internal fun rememberHistory(state: UiState): List<YtDay> {
    val context = LocalContext.current
    val now by Playback.nowPlaying.collectAsState()
    return remember(state.ytHistory.days, now?.id) { VyHistory.merge(state.ytHistory.days, FoundHistory.allWithTime(context)) }
}

/** The Library's orders (YouTube's "Recent", "A-Z", "Z-A"). */
internal enum class LibraryOrder(val label: String) { RECENT("Nedávne"), A_Z("A – Z"), Z_A("Z – A") }

/** The Library's filters; Playlisty shows all of it, as every one of the user's lists is a playlist here. */
internal enum class LibraryFilter(val label: String) { PLAYLISTS("Playlisty"), MUSIC("Hudba") }

/** [all] in [order]: as YouTube gives them (the last used first, under Watch Later and Liked), or A – Z and Z – A by title with Slovak letters (Č after C, Š after S), Watch Later and Liked mixed in. */
internal fun libraryOrder(all: List<YtPlaylist>, order: LibraryOrder): List<YtPlaylist> = when (order) {
    LibraryOrder.RECENT -> all
    LibraryOrder.A_Z -> all.sortedWith(compareBy(java.text.Collator.getInstance(Locale("sk"))) { it.title })
    LibraryOrder.Z_A -> all.sortedWith(compareBy(java.text.Collator.getInstance(Locale("sk"))) { it.title }).reversed()
}

private fun videos(n: Int?) = if (n == null) "" else "$n " + when (n) { 1 -> "video"; in 2..4 -> "videá"; else -> "videí" }

/**
 * Vy as YouTube's "You" (measured on the phone 2026-12-20): a glow of the picture's colour from the top left corner that goes
 * up with the page, a top row that stays, the big picture with the name, two pills, History as a row, Library as a list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VyMain(state: UiState, vm: MainViewModel, modifier: Modifier) {
    val context = LocalContext.current
    val signedIn by YouTubeAccount.isSignedIn.collectAsState()
    val profile by YouTubeAccount.profile.collectAsState()
    var order by rememberSaveable { mutableStateOf(LibraryOrder.RECENT) }
    var filter by rememberSaveable { mutableStateOf<LibraryFilter?>(null) }
    // read when Hudba is chosen, and again when a refresh or a changed playlist dropped the list while it is
    val noMusic = state.ytPlaylists.music == null && state.ytPlaylists.musicError == null
    LaunchedEffect(signedIn, filter, noMusic) { if (signedIn && filter == LibraryFilter.MUSIC && noMusic) vm.loadYtMusicPlaylists() }
    LaunchedEffect(signedIn) {
        if (!signedIn) return@LaunchedEffect
        vm.loadYtHistory(); vm.loadYtPlaylists(); vm.loadYtSubscriptions(); vm.loadYtNew()
    }
    val list = LocalScroll.current.list("vy")
    TabRunsToTop(Dest.VY, list) {}
    val days = rememberHistory(state)
    // only download, cancel and share, as in Hľadať
    val found = remember(vm, context) { feedActions(vm, context).let { FeedActions(it.onDownload, it.onCancel, it.onShare, null, null) } }
    val recent = remember(days) { VyHistory.newest(days, 12) }
    val density = LocalDensity.current
    val tabRise = LocalTabRise.current
    val statusTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val refreshing = state.ytHistory.loading && state.ytHistory.days.isNotEmpty()
    val picture = profile?.picture?.let { android.net.Uri.fromFile(it).toString() }
    val tint = rememberTint(picture.takeIf { signedIn })
    // YouTube's corner is the picture's hue at about half way to the page's colour
    val glow = if (signedIn && tint != null) androidx.compose.ui.graphics.lerp(Yt.Page, tint, 0.6f) else Yt.Page
    // how far the list has gone up, px; the glow goes with it and the top row gets its ground
    val up by remember(list) { derivedStateOf { if (list.firstVisibleItemIndex > 0) 100_000f else list.firstVisibleItemScrollOffset.toFloat() } }
    val barPx = with(density) { 56.dp.toPx() }
    val under = rememberBackdrop()
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().seenByGlass(under)) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = -up }.drawBehind {
            // an ellipse: across 400 dp, down 520 dp, fading evenly to the page's colour
            val across = 400.dp.toPx(); val down = 520.dp.toPx()
            withTransform({ scale(1f, down / across, pivot = Offset.Zero) }) {
                drawRect(Brush.radialGradient(listOf(glow, Yt.Page), center = Offset.Zero, radius = across), size = androidx.compose.ui.geometry.Size(size.width, size.height * across / down))
            }
        })
        RefreshBox(refreshing, { vm.loadYtHistory(true); vm.loadYtPlaylists(true); vm.loadYtSubscriptions(true) }, statusTop + 56.dp, Modifier.fillMaxSize(), enabled = signedIn, list = {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = statusTop + 56.dp, bottom = 24.dp + LocalUnderTabs.current)) {
                if (!signedIn) item(key = "signin") { SignInCard { context.startActivity(android.content.Intent(context, YouTubeLoginActivity::class.java)) } }
                else item(key = "me") {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ChannelCircle(picture?.let(::Avatar), profile?.name ?: "", null, 72.dp)
                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                            Text(profile?.name ?: "YouTube", fontFamily = com.ta3.downloader.player.TitleFace, fontSize = 23.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, color = Yt.Light, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            profile?.handle?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 12.sp, lineHeight = 16.sp, color = handleInk(tint), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
                if (signedIn) item(key = "pills") {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // YouTube's own is the picture's hue, light
                        VyButton("Zobraziť kanál", channelPillGround(tint), Color.Black) {
                            profile?.let { vm.openYtPage(YtChannelRef("", it.name, it.handle)) }
                        }
                        VyButton("Sťahované", Color.White.copy(alpha = 0.1f), Yt.Light) { vm.openVyPage(VyPage.DOWNLOADING) }
                    }
                }

                // História
                item(key = "h:history") { RowHeading("História", onMore = { vm.openVyPage(VyPage.HISTORY) }, youTube = true) }
                item(key = "r:history") {
                    when {
                        recent.isNotEmpty() -> LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(recent, key = { VyHistory.keyOf(it) }) { v ->
                                MediaCard(
                                    v.episode.thumbnailUrl, v.episode.title, v.channel, v.seen?.let { it / 100f }, 144.dp,
                                    length = v.episode.durationSeconds.takeIf { it > 0 }?.let { formatTime(it * 1000L) },
                                    youTube = true,
                                    menu = { CardMore(menuOf(v.episode, state.downloadedFiles.firstOrNull { it.episodeUrl == v.episode.url }, state.activeDownloads[v.episode.url], found)) }
                                ) { Playback.playFound(context, v, recent, state.downloadedFiles) }
                            }
                        }
                        state.ytHistory.loading -> LazyRow(userScrollEnabled = false, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(3) { MediaCard(null, "", "\u200B", null, 144.dp, pending = true, youTube = true) {} }
                        }
                        state.ytHistory.error != null -> Empty("História sa nenačítala", state.ytHistory.error, { vm.loadYtHistory(true) })
                        else -> VyNothing("Zatiaľ ste nič nepozerali")
                    }
                }

                if (signedIn) {
                    // Knižnica
                    item(key = "h:library") { RowHeading("Knižnica", youTube = true) }
                    val s = state.ytPlaylists
                    // the chips stay under the heading whatever the list under them does
                    item(key = "c:library") {
                        LibraryChips(order, filter, { order = it }, { filter = if (filter == it) null else it })
                    }
                    val music = filter == LibraryFilter.MUSIC
                    val all = libraryOrder(if (music) s.music.orEmpty() else s.all, order)
                    items(all, key = { "p:${it.id}" }) { p -> PlaylistRow(p, Modifier.animateItem()) { vm.openVyPage(VyPage.LIST + p.id) } }
                    if (music) when {
                        s.musicError != null -> item(key = "p:error") { Empty("Playlisty sa nenačítali", s.musicError, { vm.loadYtMusicPlaylists(true) }) }
                        s.music == null -> items(2, key = { "ghost:$it" }) { GhostPlaylist() }
                        all.isEmpty() -> item(key = "p:none") { VyNothing("Žiadne hudobné playlisty") }
                    } else when {
                        s.error != null -> item(key = "p:error") { Empty("Playlisty sa nenačítali", s.error, { vm.loadYtPlaylists(true) }) }
                        s.loading && all.isEmpty() -> item(key = "p:wait") { Waiting() }
                        s.loaded && all.isEmpty() -> item(key = "p:none") { VyNothing("Žiadne playlisty") }
                    }

                    // Odoberané kanály
                    if (state.ytFollowed.isNotEmpty()) {
                        item(key = "h:followed") { RowHeading("Odoberané kanály", youTube = true) }
                        item(key = "r:followed") { FollowedRow(state.ytFollowed, state.ytNew, state.ytGuideOrder, onAll = { vm.openVyPage(VyPage.FOLLOWED) }, onOpen = vm::openYtPage) }
                    }
                }
            }
        }) {}
        }
        val statusPx = WindowInsets.statusBars.getTop(density)
        HeaderBand(under, { statusPx + with(density) { 48.dp.roundToPx() } }, alpha = { (up / (barPx / 2)).coerceIn(0f, 1f) })
        CompositionLocalProvider(LocalPageGlass provides under) {
        // the top row stays; its ground comes in as the page goes up under it
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().graphicsLayer { translationY = -tabRise() }.drawBehind { if (!Look.glass) drawRect(Yt.Page.copy(alpha = (up / (barPx / 2)).coerceIn(0f, 1f))) }
                .statusBarsPadding().height(48.dp).padding(start = 12.dp, end = if (Look.glass) 12.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (signedIn) HeaderGroup { Box {
                var menu by remember { mutableStateOf(false) }
                Row(
                    Modifier.height(if (Look.glass) 44.dp else 40.dp).clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = if (Look.glass) 0f else 0.1f)).clickable { menu = true }.padding(start = 16.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Účet", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = Yt.Light)
                    Icon(YtIcons.Down, null, tint = Yt.Light, modifier = Modifier.padding(start = 6.dp).size(22.dp))
                }
                GlassMenu(menu, { menu = false }, listOf(MenuAction(Icons.AutoMirrored.Outlined.Logout, "Odhlásiť sa z YouTube") { vm.signOutOfYouTube() }))
            } } else Text("Vy", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Yt.Light, modifier = Modifier.padding(start = 4.dp))
            Spacer(Modifier.weight(1f))
            HeaderGroup {
            PageButtons(Dest.VY) { vm.goTo(it) }
            if (signedIn) NoticesBell(state.ytUnseen) { vm.openVyPage(VyPage.NOTICES) }
            GlassIcon(YtIcons.Search, "Hľadať v histórii a playlistoch", size = 48.dp) { vm.goTo(Dest.SEARCH, SearchScope.VY) }
            GlassIcon(YtIcons.Settings, "Nastavenia", size = 48.dp) { vm.openSettings() }
            }
        }
        }
    }
}

/** A pill under the name: the first is the bright one. */
@Composable
private fun VyButton(label: String, ground: Color, ink: Color, onClick: () -> Unit) = Box(
    Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(ground).clickable(onClick = onClick).padding(horizontal = 18.dp), contentAlignment = Alignment.Center
) { Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1) }

/** A playlist as YouTube's Library has it: its picture with a second one peeking out above, the badge of what it is, and two lines. */
@Composable
internal fun PlaylistRow(p: YtPlaylist, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tint = rememberTint(p.picture)
    val tab = androidx.compose.ui.graphics.lerp(tint ?: Yt.Glass, Color.White, 0.3f)
    Row(modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(140.dp).padding(top = 9.dp)) {
            Box(Modifier.align(Alignment.TopCenter).offset(y = (-5).dp).width(120.dp).height(12.dp).clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)).background(tab))
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Yt.Glass)) {
                Picture(p.picture, Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                    Icon(
                        when (p.id) { YtPlaylist.WATCH_LATER -> Icons.Outlined.WatchLater; YtPlaylist.LIKED -> Icons.Outlined.ThumbUp; else -> Icons.Outlined.PlaylistPlay },
                        null, tint = Color.White, modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(p.title, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(p.kind, fontSize = 13.sp, lineHeight = 18.sp, color = Yt.Grey, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A playlist's place held while the music ones are read: the size of [PlaylistRow]. */
@Composable
private fun GhostPlaylist() = Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.width(140.dp).padding(top = 9.dp)) { Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Yt.Glass)) }
    Column(Modifier.weight(1f).padding(start = 14.dp)) {
        GhostLine(17.sp, 0.8f); Spacer(Modifier.height(6.dp)); GhostLine(13.sp, 0.4f)
    }
}

/**
 * YouTube's chips over the Library (measured 2026-12-24): 32 dp high, corners 8 dp, 8 dp apart, 16 dp from the left, 14 sp Medium;
 * the chosen one light with dark words. The first carries the order's name and opens the sheet of orders; it is never lit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryChips(order: LibraryOrder, filter: LibraryFilter?, onOrder: (LibraryOrder) -> Unit, onFilter: (LibraryFilter) -> Unit) {
    var sheet by remember { mutableStateOf(false) }
    // scrolls sideways: with large letters the three are wider than the screen
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LibraryChip(order.label, false, chevron = true) { sheet = true }
        for (f in LibraryFilter.entries) LibraryChip(f.label, filter == f) { onFilter(f) }
    }
    if (sheet) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        YtSheet({ sheet = false }, state) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                for (o in LibraryOrder.entries) Row(
                    Modifier.fillMaxWidth().clickable { onOrder(o); scope.launch { state.hide() }.invokeOnCompletion { sheet = false } }.heightIn(min = 48.dp).padding(start = 17.dp, end = 17.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // the check's place stays empty for the others, so the words line up (54 dp in)
                    Box(Modifier.size(24.dp)) { if (o == order) Icon(YtIcons.Check, null, Modifier.fillMaxSize(), tint = Yt.Light) }
                    Spacer(Modifier.width(13.dp))
                    Text(o.label, fontSize = 16.sp, lineHeight = 22.sp, color = Yt.Light)
                }
            }
        }
    }
}

@Composable
private fun LibraryChip(label: String, chosen: Boolean, chevron: Boolean = false, onClick: () -> Unit) {
    val ground by animateColorAsState(if (chosen) Yt.Light else Yt.Glass, Motion.change(), label = "chip")
    val ink by animateColorAsState(if (chosen) Yt.Page else Yt.Light, Motion.change(), label = "chip ink")
    Row(
        Modifier.height(32.dp).clip(RoundedCornerShape(if (Look.glass) 16.dp else 8.dp)).background(ground).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1)
        if (chevron) Icon(YtIcons.Down, null, tint = ink, modifier = Modifier.padding(start = 4.dp).size(18.dp))
    }
}

@Composable
private fun VyNothing(text: String) = Text(text, color = Yt.Grey, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

/** A page of Vy: the list under a top bar that goes back to Vy. */
@Composable
private fun VyPageOf(
    title: String, key: String, vm: MainViewModel, modifier: Modifier, cards: com.ta3.downloader.player.PageCards? = null,
    /** The page has its own big title in the list; the bar's comes in once that has gone up. */
    bigTitle: Boolean = false,
    /** Pulled down, the page reads again; [refreshing] while it does. */
    onRefresh: (() -> Unit)? = null,
    refreshing: Boolean = false,
    content: LazyListScope.() -> Unit
) {
    val list = LocalScroll.current.list("vy:$key")
    TabRunsToTop(Dest.VY, list) {}
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + TOP_BAR
    val under = rememberBackdrop()
    Box(modifier.fillMaxSize()) {
        val column: @Composable () -> Unit = {
            LazyColumn(
                Modifier.fillMaxSize().seenByGlass(under).then(if (cards != null) Modifier.cardsPage(cards) else Modifier), state = list,
                contentPadding = PaddingValues(top = bar + 8.dp, bottom = 24.dp + LocalUnderTabs.current), content = content
            )
        }
        if (onRefresh != null) RefreshBox(refreshing, onRefresh, bar, Modifier.fillMaxSize(), list = column) {} else column()
        val named by remember(list) { derivedStateOf { if (!bigTitle || list.firstVisibleItemIndex > 0) 1f else 0f } }
        ChannelTopBar(under, title, { named }, onBack = { vm.back() })
    }
}

/** Whether the title or channel of a video of the history matches [q] (folded); an empty [q] matches all. */
internal fun FoundVideo.inHistory(q: String) = q.isEmpty() || fold(episode.title).contains(q) || fold(channel).contains(q)

/** YouTube's chips over its history. */
private enum class HistoryKind(val label: String) { ALL("Všetko"), VIDEOS("Videá"), SHORTS("Shorts") }

@Composable
private fun VyHistoryPage(state: UiState, vm: MainViewModel, modifier: Modifier) {
    val context = LocalContext.current
    val signedIn by YouTubeAccount.isSignedIn.collectAsState()
    LaunchedEffect(signedIn) { vm.loadYtHistory() }
    val merged = rememberHistory(state)
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(HistoryKind.ALL) }
    val chips = rememberPills()
    // what the chips and the field let through; the rest of the days is read as the end of the list is reached
    val days = remember(merged, query, kind) {
        val q = fold(query.trim())
        merged.map { d ->
            d.copy(videos = if (kind == HistoryKind.SHORTS) emptyList() else d.videos.filter { it.inHistory(q) }, shorts = if (kind == HistoryKind.VIDEOS) emptyList() else d.shorts.filter { it.inHistory(q) })
        }.filter { it.videos.isNotEmpty() || it.shorts.isNotEmpty() }
    }
    val all = remember(days) { days.flatMap { it.videos + it.shorts } }
    val list = LocalScroll.current.list("vy:history")
    val cards = com.ta3.downloader.player.rememberPageCards(list)
    val actions = youTubeActions(vm, all)
    val h = state.ytHistory
    VyPageOf("História", "history", vm, modifier, cards, bigTitle = true) {
        item(key = "title") { Text("História", fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, color = Yt.Light, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        item(key = "find") { FilterField(query, "Hľadať v histórii", { query = it }) }
        item(key = "kinds") {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                items(HistoryKind.entries, key = { it.name }) { k -> Pill(k.label, kind == k, { kind = k }, chips) }
            }
        }
        historyDays(days, all, state, cards, actions, context)
        when {
            h.error != null -> item(key = "error") { Empty("História sa nenačítala", h.error, if (days.isEmpty()) ({ vm.loadYtHistory(true) }) else ({ vm.moreYtHistory() })) }
            h.loading && !h.loaded -> item(key = "wait") { Waiting() }
            h.more -> item(key = "more") { LaunchedEffect(h.days.sumOf { it.videos.size + it.shorts.size }) { vm.moreYtHistory() }; Waiting() }
            days.isEmpty() -> item(key = "none") { VyNothing(if (query.isNotBlank() || kind != HistoryKind.ALL) "Nič sa nenašlo" else "Zatiaľ ste nič nepozerali") }
        }
    }
}

/** The days of the history with their videos and blocks of Shorts, as the history page and Hľadať list them. */
internal fun LazyListScope.historyDays(
    days: List<YtDay>, all: List<FoundVideo>, state: UiState, cards: com.ta3.downloader.player.PageCards, actions: FeedActions, context: android.content.Context
) {
    for (d in days) {
        item(key = "d:${d.day}") { DayHeading(d.day) }
        for (v in d.videos) item(key = "v:${VyHistory.keyOf(v)}", contentType = "video") {
            FeedCard(
                v.episode, v.episode.title, v.channel, (v.from?.avatar ?: v.avatar)?.let(::Avatar), SameRecording.find(v, state.downloadedFiles),
                state.activeDownloads[v.episode.url], cards, actions, meta = v.facts ?: agoInSlovak(v.published), onLift = null
            ) { _, _ -> Playback.playFound(context, v, all, state.downloadedFiles) }
        }
        if (d.shorts.isNotEmpty()) item(key = "s:${d.day}", contentType = "shorts") {
            ShortsBlock(d.shorts, state, actions, cards) { Playback.playFound(context, it, all, state.downloadedFiles) }
        }
    }
}

@Composable
internal fun DayHeading(day: LocalDate?) {
    val today = LocalDate.now()
    val text = when {
        day == null -> "Skôr"
        day == today -> "Dnes"
        day == today.minusDays(1) -> "Včera"
        else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "EEEE d. MMMM" else "EEEE d. MMMM yyyy", Locale("sk")))
    }
    Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Yt.Light, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp))
}

@Composable
private fun VyPlaylistPage(id: String, state: UiState, vm: MainViewModel, modifier: Modifier) {
    val context = LocalContext.current
    LaunchedEffect(id) { vm.loadYtPlaylist(id); vm.loadYtPlaylists() }
    val found = state.ytPlaylistVideos[id] ?: FoundResults(loading = true)
    val about = state.ytPlaylists.all.find { it.id == id }
    val list = LocalScroll.current.list("vy:list:$id")
    val cards = com.ta3.downloader.player.rememberPageCards(list)
    val actions = youTubeActions(vm, found.videos)
    VyPageOf(about?.title ?: YtCharts.find { it.playlist.id == id }?.playlist?.title ?: "Playlist", "list:$id", vm, modifier, cards) {
        if (about != null) item(key = "about") {
            Text(
                listOfNotNull(about.owner?.name, videos(about.count).ifBlank { null }).joinToString(" · "),
                fontSize = 14.sp, color = Yt.Grey, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (found.videos.isEmpty() && found.loading) items(3, key = { "ghost:$it" }) { GhostCard() }
        else foundList(
            found.copy(loading = false), cards, actions, state, found.query, "YouTube", nothing = "Playlist je prázdny",
            onRetry = { vm.loadYtPlaylist(id, again = true) }, onMore = { vm.moreYtPlaylist(id) }
        ) { Playback.playFound(context, it, found.videos, state.downloadedFiles) }
    }
}

/** YouTube's chips over its charts: the music playlists of YouTube Charts, or Hype's categories. */
private enum class ChartKind(val label: String) { MUSIC("Hudba"), HYPE("Hype") }

/** Rebríčky: Hudba (YouTube Charts' playlists under their headings) and Hype (a row of pills with the categories, the videos of the chosen one). */
@Composable
private fun VyChartsPage(state: UiState, vm: MainViewModel, modifier: Modifier) {
    val context = LocalContext.current
    var kind by rememberSaveable { mutableStateOf(ChartKind.MUSIC) }
    var shelf by rememberSaveable { mutableStateOf<String?>(null) }
    val chips = rememberPills()
    val categories = rememberPills()
    // the playlists' first videos give the pictures
    LaunchedEffect(Unit) { YtCharts.forEach { vm.loadYtPlaylist(it.playlist.id) } }
    LaunchedEffect(kind) { if (kind == ChartKind.HYPE) vm.loadYtHype() }
    val hype = state.ytHype
    val chosen = hype.shelves.find { it.title == shelf } ?: hype.shelves.firstOrNull()
    val found = FoundResults(videos = chosen?.videos.orEmpty())
    val list = LocalScroll.current.list("vy:charts")
    val cards = com.ta3.downloader.player.rememberPageCards(list)
    val actions = youTubeActions(vm, found.videos)
    VyPageOf("Rebríčky", "charts", vm, modifier, cards, bigTitle = true) {
        item(key = "title") { Text("Rebríčky", fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, color = Yt.Light, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        item(key = "kinds") {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                items(ChartKind.entries, key = { it.name }) { k -> Pill(k.label, kind == k, { kind = k }, chips) }
            }
        }
        if (kind == ChartKind.MUSIC) {
            var heading: String? = null
            for (c in YtCharts) {
                if (c.heading != heading) {
                    heading = c.heading
                    item(key = "h:${c.heading}") { Text(c.heading, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Yt.Light, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp)) }
                }
                val picture = state.ytPlaylistVideos[c.playlist.id]?.videos?.firstOrNull()?.episode?.thumbnailUrl
                item(key = "c:${c.playlist.id}") { PlaylistRow(c.playlist.copy(picture = picture)) { vm.openChartList(c.playlist.id) } }
            }
        } else when {
            hype.error != null && hype.shelves.isEmpty() -> item(key = "error") { Empty("Hype sa nenačítal", hype.error, { vm.loadYtHype(true) }) }
            hype.shelves.isEmpty() -> item(key = "wait") { Waiting() }
            else -> {
                item(key = "shelves") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        items(hype.shelves, key = { it.title }) { s -> Pill(s.title, s == chosen, { shelf = s.title }, categories) }
                    }
                }
                foundList(
                    found, cards, actions, state, "", "YouTube", nothing = "Nič tu nie je", onRetry = { vm.loadYtHype(true) }, onMore = {}
                ) { Playback.playFound(context, it, found.videos, state.downloadedFiles) }
            }
        }
    }
}

/** Hry: the videos of YouTube's gaming page as one list. */
@Composable
private fun VyGamingPage(state: UiState, vm: MainViewModel, modifier: Modifier) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.loadYtGaming() }
    val found = state.ytPlaylistVideos[YT_GAMING_KEY] ?: FoundResults(loading = true)
    val list = LocalScroll.current.list("vy:gaming")
    val cards = com.ta3.downloader.player.rememberPageCards(list)
    val actions = youTubeActions(vm, found.videos)
    VyPageOf("Hry", "gaming", vm, modifier, cards) {
        if (found.videos.isEmpty() && found.loading) items(3, key = { "ghost:$it" }) { GhostCard() }
        else foundList(
            found.copy(loading = false), cards, actions, state, found.query, "YouTube", nothing = "Nič tu nie je",
            onRetry = { vm.loadYtGaming(again = true) }, onMore = {}
        ) { Playback.playFound(context, it, found.videos, state.downloadedFiles) }
    }
}

@Composable
private fun VyFollowedPage(state: UiState, vm: MainViewModel, modifier: Modifier) {
    LaunchedEffect(Unit) { vm.loadYtSubscriptions() }
    var filter by rememberSaveable { mutableStateOf("") }
    VyPageOf("Odoberané kanály", "followed", vm, modifier) { followed(state, vm, filter) { filter = it } }
}

@Composable
private fun VyDownloadingPage(state: UiState, vm: MainViewModel, modifier: Modifier) {
    val context = LocalContext.current
    VyPageOf("Sťahované", "downloading", vm, modifier) { downloading(state, vm, context, onFind = { vm.goTo(Dest.SEARCH, SearchScope.YOUTUBE) }) }
}

/** YouTube's bell page: its notifications under "Dnes", "Tento týždeň" and "Staršie". Tapping one plays the video; YouTube is told nothing, so the dot stays. */
@Composable
private fun VyNoticesPage(state: UiState, vm: MainViewModel, modifier: Modifier) {
    val context = LocalContext.current
    val signedIn by YouTubeAccount.isSignedIn.collectAsState()
    LaunchedEffect(signedIn) { vm.loadYtNotices() }
    val n = state.ytNotices
    val groups = remember(n.list) { n.list.groupBy { YouTubeLists.noticeHeading(it.ago) } }
    VyPageOf("Upozornenia", "notices", vm, modifier, onRefresh = { vm.loadYtNotices(true) }, refreshing = n.loading && n.list.isNotEmpty()) {
        when {
            n.list.isEmpty() && n.error != null -> item(key = "error") { Empty("Upozornenia sa nenačítali", n.error, { vm.loadYtNotices(true) }) }
            n.list.isEmpty() && (n.loading || !n.loaded) -> items(3, key = { "ghost:$it" }) { GhostNotice() }
            n.list.isEmpty() -> item(key = "none") { Empty("Žiadne upozornenia", "YouTube vám zatiaľ nič neposlal.", null) }
            else -> for (heading in listOf("Dnes", "Tento týždeň", "Staršie")) {
                val rows = groups[heading] ?: continue
                item(key = "h:$heading") { Text(heading, fontSize = 16.sp, lineHeight = 24.sp, color = Yt.Grey, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
                items(rows, key = { "n:${it.id}" }) { r ->
                    NoticeRow(r) {
                        val found = YouTubeLists.foundIn(r) ?: return@NoticeRow
                        if (found.short) com.ta3.downloader.player.ShortsPage.show(found, YtFeed.HOME, listOf(found))
                        else Playback.playFound(context, found, listOf(found), state.downloadedFiles)
                    }
                }
            }
        }
    }
}

private val NoticeBlue = Color(0xFF3EA6FF)

/** A notification as YouTube's: the unread dot, the channel's picture, who and what in three lines, the video's small picture. */
@Composable
private fun NoticeRow(n: YtNotice, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.Top
) {
    Box(Modifier.width(20.dp).height(36.dp), contentAlignment = Alignment.CenterStart) {
        if (!n.read) Box(Modifier.padding(start = 6.dp).size(4.dp).background(NoticeBlue, CircleShape))
    }
    ChannelCircle(n.avatar?.let(::Avatar), n.who ?: "", null, 36.dp)
    Column(Modifier.weight(1f).padding(start = 17.dp)) {
        n.who?.let { Text(it, fontSize = 16.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, color = Yt.Light, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Text(n.text, fontSize = 16.sp, lineHeight = 17.sp, color = Yt.Light, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(n.ago, fontSize = 12.sp, lineHeight = 17.sp, color = Yt.Grey, maxLines = 1)
    }
    Picture(n.picture, Modifier.padding(start = 8.dp, end = 30.dp).width(115.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Yt.Glass))
}

/** A row's place held while the notifications are read. */
@Composable
private fun GhostNotice() = Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.Top) {
    Spacer(Modifier.width(20.dp))
    Box(Modifier.size(36.dp).clip(CircleShape).background(Yt.Glass))
    Column(Modifier.weight(1f).padding(start = 17.dp)) {
        GhostLine(16.sp, 0.5f); Spacer(Modifier.height(8.dp)); GhostLine(16.sp, 0.9f); Spacer(Modifier.height(8.dp)); GhostLine(14.sp, 0.3f)
    }
    Box(Modifier.padding(start = 8.dp, end = 30.dp).width(115.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Yt.Glass))
}
