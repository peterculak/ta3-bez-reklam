package com.ta3.downloader.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.*
import com.ta3.downloader.R
import com.ta3.downloader.player.Playback
import com.ta3.downloader.player.cardsPage
import kotlinx.coroutines.launch

/** YouTube's pills: the user's own two lists, the channels they follow, and what the app downloads by itself. */
private enum class YtView(val label: String, val feed: YtFeed? = null) {
    HOME(YtFeed.HOME.label, YtFeed.HOME), SUBSCRIPTIONS(YtFeed.SUBSCRIPTIONS.label, YtFeed.SUBSCRIPTIONS),
    FOLLOWED("Odoberané kanály"), DOWNLOADING("Sťahované")
}

/** The cards' actions for videos of YouTube: the round picture opens the channel, ⋯ also sets up its downloading. */
@Composable
internal fun youTubeActions(vm: MainViewModel, videos: List<FoundVideo>, openChannel: Boolean = true): FeedActions {
    val context = LocalContext.current
    val from = rememberUpdatedState(remember(videos) { videos.mapNotNull { v -> v.from?.let { v.episode.url to it } }.toMap() })
    return remember(vm, context, openChannel) {
        val usual = feedActions(vm, context)
        FeedActions(
            usual.onDownload, usual.onCancel, usual.onShare, null,
            onChannel = if (openChannel) ({ e -> from.value[e.url]?.let(vm::openYtPage) }) else null,
            more = { e ->
                from.value[e.url]?.let { c ->
                    listOfNotNull(
                        if (openChannel) MenuAction(Icons.Outlined.VideoLibrary, "Otvoriť kanál") { vm.openYtPage(c) } else null,
                        MenuAction(Icons.Outlined.Add, "Sťahovať z kanála…") { vm.editYtRule(c) }
                    )
                }.orEmpty()
            }
        )
    }
}

/** YouTube in Kanály. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeHome(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var view by rememberSaveable { mutableStateOf(YtView.HOME) }
    val signedIn by YouTubeAccount.isSignedIn.collectAsState()
    LaunchedEffect(signedIn, view) {
        if (!signedIn) return@LaunchedEffect
        view.feed?.let { vm.loadYtFeed(it) }
        if (view != YtView.DOWNLOADING) vm.loadYtSubscriptions()
    }
    val lists = YtView.entries.associateWith { LocalScroll.current.list("youtube:${it.name}") }
    val list = lists.getValue(view)
    val lift = rememberHeaderLift(list, view)
    val scope = rememberCoroutineScope()
    TabRunsToTop(Dest.CHANNELS, list, lift::back)
    // a list read again is shown from its top; by itself it would stay at the card that was there before
    var shownOf by rememberSaveable { mutableLongStateOf(state.ytRefreshed) }
    LaunchedEffect(state.ytRefreshed) { if (shownOf != state.ytRefreshed) { shownOf = state.ytRefreshed; list.requestScrollToItem(0) } }
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density)
    val top = with(density) { statusTop.toDp() } + HEADER
    val backdrop = rememberBackdrop()
    val cards = com.ta3.downloader.player.rememberPageCards(list).also { it.counts = view != YtView.HOME }
    val found = view.feed?.let { state.ytFeeds[it] } ?: FoundResults(loading = true)
    val actions = youTubeActions(vm, found.videos)
    var filter by rememberSaveable { mutableStateOf("") }
    val refreshing = if (view == YtView.FOLLOWED) state.ytFollowedLoading && state.ytFollowed.isNotEmpty() else found.loading && found.videos.isNotEmpty() && state.ytRefreshing
    RefreshBox(
        refreshing && view != YtView.DOWNLOADING, { view.feed?.let { vm.loadYtFeed(it, again = true) } ?: vm.loadYtSubscriptions(again = true) }, top, modifier.fillMaxSize(),
        enabled = signedIn && view != YtView.DOWNLOADING, list = {
        LazyColumn(
            Modifier.fillMaxSize().underGlass(backdrop).nestedScroll(lift.moves).cardsPage(cards), state = list,
            contentPadding = PaddingValues(top = top, bottom = 24.dp)
        ) {
            when {
                view == YtView.DOWNLOADING -> downloading(state, vm, context, onFind = { vm.goTo(Dest.SEARCH, onYouTube = true) })
                !signedIn -> item(key = "signin") { SignInCard { context.startActivity(Intent(context, YouTubeLoginActivity::class.java)) } }
                view == YtView.FOLLOWED -> followed(state, vm, filter) { filter = it }
                else -> {
                    if (view == YtView.SUBSCRIPTIONS && state.ytFollowed.isNotEmpty()) item(key = "channels") {
                        FollowedRow(state.ytFollowed, onAll = { view = YtView.FOLLOWED }, onOpen = vm::openYtPage)
                    }
                    if (found.videos.isEmpty() && found.loading) items(3, key = { "ghost:$it" }) { GhostCard() }
                    else foundList(
                        // a refresh leaves the cards as they are until the new ones are here
                        found.copy(loading = false), cards, actions, state, found.query, "YouTube", nothing = "YouTube tu teraz nič nemá",
                        onRetry = { vm.loadYtFeed(view.feed!!, again = true) }, onMore = { vm.moreYtFeed(view.feed!!) },
                        onShort = { com.ta3.downloader.player.ShortsPage.show(it, view.feed!!) }
                    ) { Playback.playFound(context, it, found.videos, state.downloadedFiles) }
                }
            }
        }
    }) {
        GlassHeader(backdrop, { lift.value }, statusTop, top = {
            GlassIcon(Icons.AutoMirrored.Filled.ArrowBack, "Späť", Modifier.padding(horizontal = 4.dp), size = 48.dp) { vm.back() }
            Logo(R.drawable.logo_youtube, 22.dp)
            Spacer(Modifier.width(8.dp))
            Text("YouTube", fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, color = Yt.Light, maxLines = 1, modifier = Modifier.weight(1f))
            GlassIcon(Icons.Outlined.Search, "Hľadať na YouTube", size = 48.dp) { vm.goTo(Dest.SEARCH, onYouTube = true) }
            if (signedIn) Box {
                var menu by remember { mutableStateOf(false) }
                GlassIcon(Icons.Outlined.AccountCircle, "Účet YouTube", size = 48.dp) { menu = true }
                GlassMenu(menu, { menu = false }, listOf(MenuAction(Icons.AutoMirrored.Outlined.Logout, "Odhlásiť sa z YouTube") { vm.signOutOfYouTube() }))
            }
        }) { row ->
            items(YtView.entries, key = { it.name }) { v ->
                Pill(v.label, view == v, { if (view == v) scope.launch { list.runToTop() } else view = v }, row, glass = true)
            }
        }
    }
}

@Composable
private fun SignInCard(onSignIn: () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally
) {
    Logo(R.drawable.logo_youtube, 48.dp)
    Spacer(Modifier.height(20.dp))
    Text(
        if (YouTubeAccount.ended) "Prihlásenie skončilo" else "Vaše videá z YouTube", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Yt.Light, textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(8.dp))
    Text(
        (if (YouTubeAccount.ended) "Google ho ukončil, prihláste sa znova. " else "Prihláste sa a uvidíte odporúčané videá a svoje odbery. ") +
            "Prihlásenie ostáva len v tomto telefóne a slúži iba na čítanie týchto zoznamov.",
        fontSize = 14.sp, lineHeight = 20.sp, color = Yt.Grey, textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(24.dp))
    PillButton("Prihlásiť sa", onClick = onSignIn)
}

/** The followed channels' round pictures over the newest videos, as on YouTube's Subscriptions. */
@Composable
private fun FollowedRow(channels: List<YtChannelRef>, onAll: () -> Unit, onOpen: (YtChannelRef) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically
) {
    LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp)) {
        items(channels, key = { it.id }) { c ->
            Column(Modifier.width(72.dp).clip(RoundedCornerShape(8.dp)).clickable { onOpen(c) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                ChannelCircle(c.avatar?.let(::Avatar), c.name, null, 52.dp)
                Text(c.name, fontSize = 12.sp, lineHeight = 16.sp, color = Yt.Grey, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp))
            }
        }
    }
    Text("Všetky", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onAll).padding(horizontal = 14.dp, vertical = 12.dp))
}

/** Every channel the user follows, to open one or set up its downloading. */
private fun LazyListScope.followed(state: UiState, vm: MainViewModel, filter: String, onFilter: (String) -> Unit) {
    val all = state.ytFollowed
    if (all.isEmpty()) {
        val error = state.ytFollowedError
        item(key = "none") {
            if (error != null) Empty("Kanály sa nenačítali", error) { vm.loadYtSubscriptions(again = true) }
            else if (state.ytFollowedLoading) Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp) }
            else Empty("Žiadne odbery", "Na YouTube zatiaľ neodoberáte žiadny kanál.", null)
        }
        return
    }
    item(key = "filter") {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(50)).background(Yt.Glass).heightIn(min = 40.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                filter, onFilter, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = Yt.Light),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), modifier = Modifier.weight(1f),
                decorationBox = { inner -> if (filter.isEmpty()) Text("Nájsť kanál", color = Yt.Grey, fontSize = 16.sp, maxLines = 1); inner() }
            )
            if (filter.isNotEmpty()) Icon(Icons.Default.Close, "Vymazať", tint = Yt.Grey, modifier = Modifier.size(20.dp).clickable { onFilter("") })
        }
    }
    val q = fold(filter.trim())
    val shown = all.filter { q.isEmpty() || fold(it.name).contains(q) }
    if (shown.isEmpty()) item(key = "nomatch") { Text("Taký kanál medzi odbermi nie je", fontSize = 15.sp, color = Yt.Grey, modifier = Modifier.padding(16.dp)) }
    items(shown, key = { it.id }) { c ->
        val rules = state.allYtChannels.filter { it.isOf(c) }
        val on = rules.any { state.ytChannelEnabledMap[it.name] ?: true }
        Row(
            Modifier.fillMaxWidth().clickable { vm.openYtPage(c) }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            ChannelCircle(c.avatar?.let(::Avatar), c.name, null, 44.dp)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(c.name, fontSize = 16.sp, lineHeight = 20.sp, color = Yt.Light, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (on) Text("Sťahuje sa", fontSize = 13.sp, lineHeight = 17.sp, color = Yt.Grey)
            }
            if (!on) GlassIcon(Icons.Outlined.Download, "Sťahovať z kanála ${c.name}", size = 48.dp) { rules.firstOrNull()?.let(vm::editYtRule) ?: vm.editYtRule(c) }
        }
    }
}

/** What the app downloads from YouTube by itself: each channel, or part of one, with its filters. */
private fun LazyListScope.downloading(state: UiState, vm: MainViewModel, context: android.content.Context, onFind: () -> Unit) {
    val rules = state.allYtChannels.filter { !Joj24Scraper.handles(it) }
    if (!state.autoDownloadEnabled) item(key = "off") {
        Text("Automatické sťahovanie je vypnuté v Nastaveniach.", fontSize = 14.sp, color = Yt.Grey, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
    items(rules, key = { it.name }) { r ->
        Row(
            Modifier.fillMaxWidth().clickable { vm.openShow(ShowRef(Tab.YOUTUBE, r.name, r.displayName)) }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PictureTile(showPicture(ShowRef(Tab.YOUTUBE, r.name, r.displayName), state), R.drawable.logo_youtube, Modifier.width(120.dp), badge = false, show = showKey(Tab.YOUTUBE, r.name), corner = 12.dp)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(r.displayName, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(ruleText(r, state), fontSize = 13.sp, lineHeight = 17.sp, color = Yt.Grey, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            GlassIcon(Icons.Outlined.Edit, "Upraviť ${r.displayName}", size = 48.dp) { vm.editYtRule(r) }
        }
    }
    item(key = "add") {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
            PlayAllButton(loading = state.playAllLoading == Tab.YOUTUBE, pill = true) { vm.playChannel(context, Tab.YOUTUBE) }
            Spacer(Modifier.height(16.dp))
            Text(
                "Ďalší kanál pridáte z jeho stránky alebo cez ⋯ pri videu. Kanál, ktorý neodoberáte, nájdete cez vyhľadávanie.",
                fontSize = 14.sp, lineHeight = 20.sp, color = Yt.Grey, modifier = Modifier.clickable(onClick = onFind)
            )
        }
    }
}

/** "Videá · názov obsahuje „Na telo“ · od 15 min", or that it is off. */
internal fun ruleText(rule: YouTubeChannel, state: UiState): String = listOfNotNull(
    "Vypnuté".takeIf { state.ytChannelEnabledMap[rule.name] == false },
    when { rule.tab.startsWith("search") -> "Celý kanál"; rule.tab == YtPart.STREAMS.tab -> YtPart.STREAMS.label; else -> YtPart.VIDEOS.label },
    rule.titleFilter?.takeIf { it.isNotBlank() }?.let { "názov obsahuje „$it“" },
    state.showMinDurationMap[rule.name]?.takeIf { it > 0 }?.let { "od $it min" }
).joinToString(" · ")
