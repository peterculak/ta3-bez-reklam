package com.ta3.downloader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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

/**
 * Vy: who is signed in to YouTube, what was watched (YouTube's history with what was played here), the playlists, the
 * channels followed and what is downloaded of them. Its own pages are [VyPage]; the gear opens Nastavenia.
 */
@Composable
fun VyScreen(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val page = state.vyPage
    when {
        page == VyPage.HISTORY -> VyHistoryPage(state, vm, modifier)
        page == VyPage.PLAYLISTS -> VyPlaylistsPage(state, vm, modifier)
        page != null && page.startsWith(VyPage.LIST) -> VyPlaylistPage(page.removePrefix(VyPage.LIST), state, vm, modifier)
        page == VyPage.FOLLOWED -> VyFollowedPage(state, vm, modifier)
        page == VyPage.DOWNLOADING -> VyDownloadingPage(state, vm, modifier)
        else -> VyMain(state, vm, modifier)
    }
}

/** What was watched: YouTube's days with what was played here on top of its day. Read again when something is played. */
@Composable
private fun rememberHistory(state: UiState): List<YtDay> {
    val context = LocalContext.current
    val now by Playback.nowPlaying.collectAsState()
    return remember(state.ytHistory.days, now?.id) { VyHistory.merge(state.ytHistory.days, FoundHistory.allWithTime(context)) }
}

private fun playlistOrder(all: List<YtPlaylist>): List<YtPlaylist> =
    all.sortedBy { when { it.id == YtPlaylist.WATCH_LATER -> 0; it.id == YtPlaylist.LIKED -> 1; it.owner == null -> 2; else -> 3 } }

private fun videos(n: Int?) = if (n == null) "" else "$n " + when (n) { 1 -> "video"; in 2..4 -> "videá"; else -> "videí" }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VyMain(state: UiState, vm: MainViewModel, modifier: Modifier) {
    val context = LocalContext.current
    val signedIn by YouTubeAccount.isSignedIn.collectAsState()
    val profile by YouTubeAccount.profile.collectAsState()
    LaunchedEffect(signedIn) {
        if (!signedIn) return@LaunchedEffect
        vm.loadYtHistory(); vm.loadYtPlaylists(); vm.loadYtSubscriptions()
    }
    val list = LocalScroll.current.list("vy")
    TabRunsToTop(Dest.VY, list) {}
    val days = rememberHistory(state)
    val recent = remember(days) { VyHistory.newest(days, 12) }
    val statusTop = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
    val refreshing = state.ytHistory.loading && state.ytHistory.days.isNotEmpty()
    val actions = remember(vm, context) { feedActions(vm, context) }
    RefreshBox(refreshing, { vm.loadYtHistory(true); vm.loadYtPlaylists(true); vm.loadYtSubscriptions(true) }, statusTop + 56.dp, modifier.fillMaxSize(), enabled = signedIn, list = {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "head") {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().height(64.dp).padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val picture = profile?.picture?.let { Avatar(android.net.Uri.fromFile(it).toString()) }
                    if (signedIn) ChannelCircle(picture, profile?.name ?: "", null, 40.dp)
                    else Icon(YtIcons.Person, null, tint = Yt.Grey, modifier = Modifier.size(40.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(if (signedIn) profile?.name ?: "YouTube" else "Vy", fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, color = Yt.Light, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        profile?.handle?.takeIf { signedIn && it.isNotBlank() }?.let { Text(it, fontSize = 13.sp, lineHeight = 17.sp, color = Yt.Grey, maxLines = 1) }
                    }
                    GlassIcon(YtIcons.Search, "Hľadať na YouTube", size = 48.dp) { vm.goTo(Dest.SEARCH, onYouTube = true) }
                    GlassIcon(YtIcons.Settings, "Nastavenia", size = 48.dp) { vm.openSettings() }
                }
            }
            if (!signedIn) item(key = "signin") { SignInCard { context.startActivity(android.content.Intent(context, YouTubeLoginActivity::class.java)) } }

            // História
            item(key = "h:history") { VyHeading("História", "Zobraziť všetko".takeIf { recent.isNotEmpty() }) { vm.openVyPage(VyPage.HISTORY) } }
            item(key = "r:history") {
                when {
                    recent.isNotEmpty() -> LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(recent, key = { VyHistory.keyOf(it) }) { v ->
                            MediaCard(
                                v.episode.thumbnailUrl, v.episode.title, v.channel, v.seen?.let { it / 100f }, 200.dp,
                                length = v.episode.durationSeconds.takeIf { it > 0 }?.let { formatTime(it * 1000L) }
                            ) { Playback.playFound(context, v, recent, state.downloadedFiles) }
                        }
                    }
                    state.ytHistory.loading -> LazyRow(userScrollEnabled = false, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(3) { MediaCard(null, "", "\u200B", null, 200.dp, pending = true) {} }
                    }
                    state.ytHistory.error != null -> Empty("História sa nenačítala", state.ytHistory.error, { vm.loadYtHistory(true) })
                    else -> VyNothing("Zatiaľ ste nič nepozerali")
                }
            }

            if (signedIn) {
                // Playlisty
                item(key = "h:playlists") { VyHeading("Playlisty", "Zobraziť všetko".takeIf { state.ytPlaylists.all.isNotEmpty() }) { vm.openVyPage(VyPage.PLAYLISTS) } }
                item(key = "r:playlists") {
                    val all = remember(state.ytPlaylists.all) { playlistOrder(state.ytPlaylists.all) }
                    when {
                        all.isNotEmpty() -> LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(all, key = { it.id }) { p ->
                                MediaCard(p.picture, p.title, videos(p.count), null, 160.dp) { vm.openVyPage(VyPage.LIST + p.id) }
                            }
                        }
                        state.ytPlaylists.loading -> LazyRow(userScrollEnabled = false, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(3) { MediaCard(null, "", "\u200B", null, 160.dp, pending = true) {} }
                        }
                        state.ytPlaylists.error != null -> Empty("Playlisty sa nenačítali", state.ytPlaylists.error, { vm.loadYtPlaylists(true) })
                        else -> VyNothing("Žiadne playlisty")
                    }
                }

                // Odoberané kanály
                if (state.ytFollowed.isNotEmpty()) {
                    item(key = "h:followed") { VyHeading("Odoberané kanály", null) {} }
                    item(key = "r:followed") { FollowedRow(state.ytFollowed, onAll = { vm.openVyPage(VyPage.FOLLOWED) }, onOpen = vm::openYtPage) }
                }
            }

            // Sťahované
            item(key = "downloading") {
                val rules = state.allYtChannels.count { !Joj24Scraper.handles(it) }
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp).clickable { vm.openVyPage(VyPage.DOWNLOADING) }.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(YtIcons.Download, null, tint = Yt.Light, modifier = Modifier.size(24.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                        Text("Sťahované", fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Yt.Light)
                        Text(if (rules == 0) "Zatiaľ nič" else "Kanály, z ktorých sa sťahuje: $rules", fontSize = 13.sp, lineHeight = 17.sp, color = Yt.Grey)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Yt.Grey)
                }
            }

            if (signedIn) item(key = "signout") {
                Text(
                    "Odhlásiť sa z YouTube", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(18.dp)).clickable { vm.signOutOfYouTube() }.padding(horizontal = 12.dp, vertical = 12.dp)
                )
            }
        }
    }) {}
}

/** A row's title with, where there is more, a word at its end that opens it all. */
@Composable
private fun VyHeading(title: String, more: String?, onMore: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically
) {
    Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Yt.Light, modifier = Modifier.weight(1f))
    if (more != null) Text(
        more, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onMore).padding(horizontal = 14.dp, vertical = 10.dp)
    )
}

@Composable
private fun VyNothing(text: String) = Text(text, color = Yt.Grey, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

/** A page of Vy: the list under a top bar that goes back to Vy. */
@Composable
private fun VyPageOf(
    title: String, key: String, vm: MainViewModel, modifier: Modifier, cards: com.ta3.downloader.player.PageCards? = null,
    content: LazyListScope.() -> Unit
) {
    val list = LocalScroll.current.list("vy:$key")
    TabRunsToTop(Dest.VY, list) {}
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + TOP_BAR
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().then(if (cards != null) Modifier.cardsPage(cards) else Modifier), state = list,
            contentPadding = PaddingValues(top = bar + 8.dp, bottom = 24.dp), content = content
        )
        ChannelTopBar(title, { 1f }, onBack = { vm.back() }) {}
    }
}

@Composable
private fun VyHistoryPage(state: UiState, vm: MainViewModel, modifier: Modifier) {
    val context = LocalContext.current
    val signedIn by YouTubeAccount.isSignedIn.collectAsState()
    LaunchedEffect(signedIn) { vm.loadYtHistory() }
    val days = rememberHistory(state)
    val all = remember(days) { days.flatMap { it.videos + it.shorts } }
    val list = LocalScroll.current.list("vy:history")
    val cards = com.ta3.downloader.player.rememberPageCards(list)
    val actions = youTubeActions(vm, all)
    val h = state.ytHistory
    VyPageOf("História", "history", vm, modifier, cards) {
        for (d in days) {
            item(key = "d:${d.day}") { DayHeading(d.day) }
            for (v in d.videos) item(key = "v:${VyHistory.keyOf(v)}", contentType = "video") {
                FeedCard(
                    v.episode, v.episode.title, v.channel, (v.from?.avatar ?: v.avatar)?.let(::Avatar), SameRecording.find(v, state.downloadedFiles),
                    state.activeDownloads[v.episode.url], cards, actions, meta = v.facts ?: agoInSlovak(v.published), onLift = null
                ) { _, _ -> Playback.playFound(context, v, all, state.downloadedFiles) }
            }
            if (d.shorts.isNotEmpty()) item(key = "s:${d.day}", contentType = "shorts") {
                ShortsBlock(d.shorts, state, actions) { Playback.playFound(context, it, all, state.downloadedFiles) }
            }
        }
        when {
            h.error != null -> item(key = "error") { Empty("História sa nenačítala", h.error, if (days.isEmpty()) ({ vm.loadYtHistory(true) }) else ({ vm.moreYtHistory() })) }
            h.loading && !h.loaded -> item(key = "wait") { Waiting() }
            h.more -> item(key = "more") { LaunchedEffect(all.size) { vm.moreYtHistory() }; Waiting() }
            days.isEmpty() -> item(key = "none") { VyNothing("Zatiaľ ste nič nepozerali") }
        }
    }
}

@Composable
private fun DayHeading(day: LocalDate?) {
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
private fun VyPlaylistsPage(state: UiState, vm: MainViewModel, modifier: Modifier) {
    LaunchedEffect(Unit) { vm.loadYtPlaylists() }
    val all = remember(state.ytPlaylists.all) { playlistOrder(state.ytPlaylists.all) }
    VyPageOf("Playlisty", "playlists", vm, modifier) {
        items(all, key = { it.id }) { p ->
            Row(
                Modifier.fillMaxWidth().clickable { vm.openVyPage(VyPage.LIST + p.id) }.padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.width(120.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Yt.Glass)) { Picture(p.picture, Modifier.fillMaxSize()) }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(p.title, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(p.owner?.name, videos(p.count).ifBlank { null }).joinToString(" · "), fontSize = 13.sp, lineHeight = 17.sp, color = Yt.Grey, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val s = state.ytPlaylists
        when {
            s.error != null -> item(key = "error") { Empty("Playlisty sa nenačítali", s.error, { vm.loadYtPlaylists(true) }) }
            s.loading -> item(key = "wait") { Waiting() }
            all.isEmpty() -> item(key = "none") { VyNothing("Žiadne playlisty") }
        }
    }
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
    VyPageOf(about?.title ?: "Playlist", "list:$id", vm, modifier, cards) {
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

@Composable
private fun VyFollowedPage(state: UiState, vm: MainViewModel, modifier: Modifier) {
    LaunchedEffect(Unit) { vm.loadYtSubscriptions() }
    var filter by rememberSaveable { mutableStateOf("") }
    VyPageOf("Odoberané kanály", "followed", vm, modifier) { followed(state, vm, filter) { filter = it } }
}

@Composable
private fun VyDownloadingPage(state: UiState, vm: MainViewModel, modifier: Modifier) {
    val context = LocalContext.current
    VyPageOf("Sťahované", "downloading", vm, modifier) { downloading(state, vm, context, onFind = { vm.goTo(Dest.SEARCH, onYouTube = true) }) }
}
