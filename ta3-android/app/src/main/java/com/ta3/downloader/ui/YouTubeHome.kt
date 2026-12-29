package com.ta3.downloader.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

/** YouTube's pills: the user's own lists and Home's filters. The followed channels and what is downloaded live on Vy. */
internal enum class YtView(val feed: YtFeed?) {
    HOME(YtFeed.HOME), SUBSCRIPTIONS(YtFeed.SUBSCRIPTIONS), MUSIC(YtFeed.MUSIC), LIVE(YtFeed.LIVE), PODCASTS(YtFeed.PODCASTS),
    /** YouTube's last chip: no feed of videos, a list of pages (Rebríčky, Hry). */
    MORE(null);
    val label get() = feed?.label ?: "Viac"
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

/** YouTube as a part of Domov: under its [header], which also has the pills. [alone]: it is all of Domov, so what else Domov shows is over it. */
internal class OnHome(val alone: Boolean, val view: YtView, val onView: (YtView) -> Unit, val header: @Composable (Backdrop, () -> Float, Int, List<YtView>, top: () -> Unit) -> Unit)

/** YouTube in Kanály, and on Domov ([onHome]). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun YouTubeHome(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier, onHome: OnHome? = null) {
    val here = if (onHome != null) Dest.HOME else Dest.CHANNELS
    val context = LocalContext.current
    var own by rememberSaveable { mutableStateOf(YtView.HOME) }
    val view = onHome?.view ?: own
    val signedIn by YouTubeAccount.isSignedIn.collectAsState()
    // a list dropped while shown (Odbery, after a channel is followed) is read again at once
    val feed = view.feed
    val dropped = feed != null && state.ytFeeds[feed] == null
    LaunchedEffect(signedIn, view, dropped) {
        if (!signedIn) return@LaunchedEffect
        if (feed != null) vm.loadYtFeed(feed)
        // the filters' pills come from Home's answer
        if (view != YtView.HOME) vm.loadYtFeed(YtFeed.HOME)
        vm.loadYtSubscriptions(); vm.loadYtNew(); vm.loadYtUnseen()
    }
    val lists = YtView.entries.associateWith { LocalScroll.current.list((if (onHome != null) "home:" else "") + "youtube:${it.name}") }
    val list = lists.getValue(view)
    val lift = rememberHeaderLift(list, view)
    val scope = rememberCoroutineScope()
    TabRunsToTop(here, list, lift::back)
    // a list read again is shown from its top; by itself it would stay at the card that was there before
    var shownOf by rememberSaveable { mutableLongStateOf(state.ytRefreshed) }
    LaunchedEffect(state.ytRefreshed) { if (shownOf != state.ytRefreshed) { shownOf = state.ytRefreshed; list.requestScrollToItem(0) } }
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density)
    val top = with(density) { statusTop.toDp() } + HEADER
    val backdrop = rememberBackdrop()
    val cards = com.ta3.downloader.player.rememberPageCards(list).also { it.counts = view != YtView.HOME }
    val found = feed?.let { state.ytFeeds[it] } ?: FoundResults(loading = true)
    val actions = youTubeActions(vm, found.videos)
    val inProgress = if (onHome?.alone == true) rememberContinued(state, vm) else emptyList()
    val appear = rememberAppear()
    val going = rememberContinueEdit(inProgress.isEmpty())
    val refreshing = found.loading && found.videos.isNotEmpty() && state.ytRefreshing
    RefreshBox(
        refreshing, { feed?.let { vm.loadYtFeed(it, again = true) } }, top, modifier.fillMaxSize(),
        enabled = signedIn && feed != null, list = {
        LazyColumn(
            Modifier.fillMaxSize().underGlass(backdrop).nestedScroll(lift.moves).cardsPage(cards).then(if (onHome?.alone == true) Modifier.endsEdit(going) else Modifier), state = list,
            contentPadding = PaddingValues(top = top, bottom = 24.dp + LocalUnderTabs.current)
        ) {
            if (onHome?.alone == true && view == YtView.HOME) {
                continueRow(inProgress, going, context, appear)
                if (HomeSections.LIVE !in HomeSections.hidden) item(key = "live") { HomeLiveCard(cards, Modifier) }
            }
            when {
                !signedIn -> item(key = "signin") { SignInCard { context.startActivity(Intent(context, YouTubeLoginActivity::class.java)) } }
                feed == null -> {
                    item(key = "more:charts") { MoreRow(YtIcons.Trend, "Rebríčky") { vm.openVyPage(VyPage.CHARTS, from = here) } }
                    item(key = "more:gaming") { MoreRow(YtIcons.Game, "Hry") { vm.openVyPage(VyPage.GAMING, from = here) } }
                }
                else -> {
                    if (view == YtView.SUBSCRIPTIONS && state.ytFollowed.isNotEmpty()) item(key = "channels") {
                        FollowedRow(state.ytFollowed, state.ytNew, state.ytGuideOrder, onAll = { vm.openVyPage(VyPage.FOLLOWED) }, onOpen = vm::openYtPage)
                    }
                    if (found.videos.isEmpty() && found.loading) items(3, key = { "ghost:$it" }) { GhostCard() }
                    else foundList(
                        // a refresh leaves the cards as they are until the new ones are here
                        found.copy(loading = false), cards, actions, state, found.query, "YouTube", nothing = "YouTube tu teraz nič nemá",
                        onRetry = { vm.loadYtFeed(feed, again = true) }, onMore = { vm.moreYtFeed(feed) },
                        onShort = { com.ta3.downloader.player.ShortsPage.show(it, feed) }
                    ) { Playback.playFound(context, it, found.videos, state.downloadedFiles) }
                }
            }
        }
    }) {
        // the filters Home's last answer had; read in the composition of the list that read it
        val shown = YtView.entries.filter { state.ytFeeds[YtFeed.HOME]; it.feed?.let(YouTubeLists::has) ?: signedIn }
        if (onHome != null) onHome.header(backdrop, { lift.value }, statusTop, shown) { scope.launch { list.runToTop() } }
        else GlassHeader(backdrop, { lift.value }, statusTop, top = {
            // YouTube's header: only its logo at the left (the picture has a dark margin, so the red box starts at 16 dp
            // and is 28.5 dp wide); no back arrow, the system back stays
            Spacer(Modifier.width(7.dp))
            Image(painterResource(R.drawable.logo_youtube), null, contentScale = ContentScale.Fit, modifier = Modifier.height(37.4.dp).aspectRatio(222f / 76f))
            Spacer(Modifier.weight(1f))
            HeaderGroup(if (Look.glass) Modifier.padding(end = 12.dp) else Modifier) {
            if (signedIn) NoticesBell(state.ytUnseen) { vm.openVyPage(VyPage.NOTICES, from = Dest.CHANNELS) }
            GlassIcon(YtIcons.Search, "Hľadať na YouTube", size = 48.dp) { vm.goTo(Dest.SEARCH, SearchScope.YOUTUBE) }
            }
        }) { row ->
            items(shown, key = { it.name }) { v ->
                Pill(v.label, view == v, { if (view == v) scope.launch { list.runToTop() } else own = v }, row, glass = true)
            }
        }
    }
}

/** A row of Viac as YouTube's: 48 dp high, the icon 24 dp at 16 dp, the text at 54 dp. */
@Composable
internal fun MoreRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(48.dp).clickable(onClick = onClick).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically
) {
    Icon(icon, null, tint = Yt.Light, modifier = Modifier.size(24.dp))
    Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Yt.Light, modifier = Modifier.padding(start = 14.dp))
}

@Composable
internal fun SignInCard(onSignIn: () -> Unit) = Column(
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

/**
 * The followed channels' round pictures over the newest videos, as on YouTube's Subscriptions. The channels YouTube's guide
 * lists come first in its order (as YouTube's row does), the rest after them; those in [fresh] carry its blue dot.
 */
@Composable
internal fun FollowedRow(channels: List<YtChannelRef>, fresh: Set<String>, order: List<String>, onAll: () -> Unit, onOpen: (YtChannelRef) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically
) {
    val shown = remember(channels, order) {
        val rank = order.withIndex().associate { it.value to it.index }
        channels.sortedBy { rank[it.id] ?: Int.MAX_VALUE }   // stable: the rest keep their own order
    }
    LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp)) {
        items(shown, key = { it.id }) { c ->
            Column(Modifier.width(72.dp).clip(RoundedCornerShape(8.dp)).clickable { onOpen(c) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(56.dp)) {
                    ChannelCircle(c.avatar?.let(::Avatar), c.name, null, 56.dp)
                    NewDot(c.id in fresh)
                }
                Text(c.name, fontSize = 12.sp, lineHeight = 16.sp, color = Yt.Light, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp))
            }
        }
    }
    AllLink(onAll)
}

/** YouTube's blue dot of new videos: 11 dp in a 2 dp ring of the page's colour, its middle 8 dp in from the picture's right and bottom edges. */
@Composable
private fun NewDot(on: Boolean) {
    // fades in when the guide says so, moves nothing
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(on) { shown = on }
    androidx.compose.animation.AnimatedVisibility(
        shown, Modifier.offset(40.5.dp, 40.5.dp),
        enter = androidx.compose.animation.fadeIn(tween(Motion.SHORT4, easing = Motion.Blend)),
        exit = androidx.compose.animation.fadeOut(tween(Motion.SHORT4, easing = Motion.Blend))
    ) {
        Box(Modifier.size(15.dp).background(Yt.Page, CircleShape).padding(2.dp).background(Color(0xFF3EA6FF), CircleShape).semantics { contentDescription = "Nové videá" })
    }
}

/** The bell that opens the notices, with the count of the unseen ones at its corner; on Kanály → YouTube and on Vy. */
@Composable
internal fun NoticesBell(unseen: Int, onClick: () -> Unit) = Box {
    GlassIcon(YtIcons.Bell, "Upozornenia", size = 48.dp, onClick = onClick)
    UnseenBadge(unseen, Modifier.align(Alignment.TopEnd).offset(x = (-4).dp, y = 4.dp))
}

/** The red count at the bell's top right: 16 dp high, at least 16 dp wide, "9+" over 9. It fades in and moves nothing. */
@Composable
private fun UnseenBadge(count: Int, modifier: Modifier) {
    // keeps the last number while it fades out
    var last by remember { mutableIntStateOf(count) }
    if (count > 0) last = count
    androidx.compose.animation.AnimatedVisibility(
        count > 0, modifier,
        enter = androidx.compose.animation.fadeIn(tween(Motion.SHORT4, easing = Motion.Blend)),
        exit = androidx.compose.animation.fadeOut(tween(Motion.SHORT4, easing = Motion.Blend))
    ) {
        Box(Modifier.heightIn(min = 16.dp).widthIn(min = 16.dp).background(Yt.Red, RoundedCornerShape(8.dp)).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
            Text(if (last > 9) "9+" else last.toString(), fontSize = 10.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1)
        }
    }
}

/** The blue "Všetky" at the right of a row: opens the whole list. */
@Composable
internal fun AllLink(onClick: () -> Unit) =
    Text("Všetky", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp))

/** Every channel the user follows, to open one or set up its downloading. */
internal fun LazyListScope.followed(state: UiState, vm: MainViewModel, filter: String, onFilter: (String) -> Unit) {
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
    item(key = "filter") { FilterField(filter, "Nájsť kanál", onFilter) }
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
            if (!on) GlassIcon(YtIcons.Download, "Sťahovať z kanála ${c.name}", size = 48.dp) { rules.firstOrNull()?.let(vm::editYtRule) ?: vm.editYtRule(c) }
        }
    }
}

/** What the app downloads from YouTube by itself: each channel, or part of one, with its filters. */
internal fun LazyListScope.downloading(state: UiState, vm: MainViewModel, context: android.content.Context, onFind: () -> Unit) {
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

/** A rounded field that narrows a list as it is typed in. */
@Composable
internal fun FilterField(value: String, hint: String, onChange: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(50)).background(Yt.Glass).heightIn(min = 40.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicTextField(
            value, onChange, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = Yt.Light),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), modifier = Modifier.weight(1f),
            decorationBox = { inner -> if (value.isEmpty()) Text(hint, color = Yt.Grey, fontSize = 16.sp, maxLines = 1); inner() }
        )
        if (value.isNotEmpty()) Icon(YtIcons.Close, "Vymazať", tint = Yt.Grey, modifier = Modifier.size(20.dp).clickable { onChange("") })
    }
}
