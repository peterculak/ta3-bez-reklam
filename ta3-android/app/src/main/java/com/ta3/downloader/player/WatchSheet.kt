package com.ta3.downloader.player

import com.ta3.downloader.ui.YtIcons
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import com.ta3.downloader.ActiveDownload
import com.ta3.downloader.DownloadEpisodeWorker
import com.ta3.downloader.DownloadStateTracker
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.Episode
import com.ta3.downloader.LiveTv
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.UiState
import com.ta3.downloader.channelOf
import com.ta3.downloader.ui.ChannelCircle
import com.ta3.downloader.ui.FeedActions
import com.ta3.downloader.ui.FeedCard
import com.ta3.downloader.ui.GlassIcon
import com.ta3.downloader.ui.seenByGlass
import com.ta3.downloader.ui.rememberBackdrop
import com.ta3.downloader.ui.panelGlass
import com.ta3.downloader.ui.PillStrip
import com.ta3.downloader.ui.Look
import com.ta3.downloader.ui.LocalPageGlass
import com.ta3.downloader.ui.HeaderBand
import com.ta3.downloader.ui.Backdrop
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.onSizeChanged
import com.ta3.downloader.ui.LocalScreenShown
import com.ta3.downloader.ui.MediaDuration
import com.ta3.downloader.ui.Motion
import com.ta3.downloader.ui.Pill
import com.ta3.downloader.ui.Yt
import com.ta3.downloader.ui.channelLabel
import com.ta3.downloader.ui.cardFace
import com.ta3.downloader.ui.channelsOf
import com.ta3.downloader.ui.feedActions
import com.ta3.downloader.ui.formatWhen
import com.ta3.downloader.ui.homeVideos
import com.ta3.downloader.ui.rememberPills
import com.ta3.downloader.ui.shareVideo
import kotlinx.coroutines.launch

/** The app's own videos, for the list under the one that plays; the player screen outside the app has none. */
internal class WatchFeed(val state: UiState, val vm: MainViewModel)
internal val LocalWatchFeed = staticCompositionLocalOf<WatchFeed?> { null }

/** One video in the list under the player. */
private class WatchCard(
    val episode: Episode, val title: String, val channel: String, val logo: Any?, val file: DownloadedFile?, val meta: String?, val play: () -> Unit
)

/** What a chip over the list shows. */
private class WatchList(val name: String, val cards: List<WatchCard>)

/** In glass the strip of chips floats: it keeps this far from the video over it. */
private val CHIPS_GAP = 8.dp
private val CHIPS_HEIGHT get() = if (Look.glass) 50.dp + CHIPS_GAP else 50.dp
/** The chips come once the first card is this close to the picture, and go when it is further again. */
private val CHIPS_FROM get() = CHIPS_HEIGHT + 7.dp
private const val CHIPS_MS = 100
/** So many of the same show or queue come first, then everything else there is. */
private const val OWN_FIRST = 4
private const val ABOUT_IN_MS = 225
private const val ABOUT_OUT_MS = 150
private const val PAGE_BACK_MS = 300
private val SlowsDown = Easing { 1f - (1f - it) * (1f - it) }

/**
 * The page under a playing video, as YouTube's (measured 2026-12-20, docs/spec-youtube-ui.md): the video's title and buttons on
 * its light, then cards from edge to edge. Once these reach the picture, a row of chips comes in under it and stays.
 * The title opens a panel about the video over it all.
 */
@Composable
internal fun WatchSheet(scope: PortraitSheetScope, c: MediaController, s: PlayerSnapshot) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val run = rememberCoroutineScope()
    val list = rememberLazyListState()
    val now = s.queue.getOrNull(s.current)
    val lists = rememberWatchLists(c, s)
    // another video: YouTube's page starts anew with it
    var chosen by remember(now?.mediaId) { mutableStateOf(0) }
    var about by remember(now?.mediaId) { mutableStateOf(false) }
    LaunchedEffect(now?.mediaId) { list.scrollToItem(0) }
    val shown = lists.getOrNull(chosen) ?: lists.firstOrNull()
    val failure by Playback.failure.collectAsState()
    val failed = failure?.takeIf { now != null && it.id == Playback.addressOf(now) && s.queue.size == 1 }
    val headers = if (failed != null) 2 else 1

    val from = with(density) { CHIPS_FROM.roundToPx() }
    val high = with(density) { CHIPS_HEIGHT.toPx() }
    val chipsNeeded by remember(headers) {
        derivedStateOf {
            list.firstVisibleItemIndex >= headers || list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == headers }?.let { it.offset <= from } == true
        }
    }
    val chips = remember { Animatable(0f) }
    val chipsIn = chipsNeeded && lists.size > 1
    LaunchedEffect(chipsIn) { chips.animateTo(if (chipsIn) 1f else 0f, tween(CHIPS_MS, easing = LinearEasing)) }
    val fresh = remember { Animatable(1f) }

    // the panel about the video: how far in it is, and how much of the page is left to see under it
    val panel = remember { Animatable(0f) }
    val page = remember { Animatable(1f) }
    LaunchedEffect(about) {
        if (about) {
            if (!Look.glass) launch { page.animateTo(0f, tween(ABOUT_IN_MS, easing = SlowsDown)) }
            panel.animateTo(1f, tween(ABOUT_IN_MS, easing = SlowsDown))
        } else if (panel.value > 0f || page.value < 1f) {
            launch { page.animateTo(1f, tween(PAGE_BACK_MS, easing = LinearEasing)) }
            panel.animateTo(0f, tween(ABOUT_OUT_MS, easing = SlowsDown))
        }
    }

    val under = rememberBackdrop()   // the cards, for the chips and the panel over them
    val cards = rememberSilentCards(list)
    val files = LocalWatchFeed.current?.state?.activeDownloads ?: DownloadStateTracker.activeDownloads.collectAsState().value
    val actions = rememberWatchActions()
    // nothing plays by itself under a video that plays
    CompositionLocalProvider(LocalScreenShown provides false) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = page.value }) {
                Box(Modifier.fillMaxSize().seenByGlass(under)) {
                // the ground is black under the video's title, and the page's grey from the very frame the chips start to come
                if (chipsIn) Box(Modifier.fillMaxSize().background(Yt.Page))
                LazyColumn(Modifier.fillMaxSize().pullsPlayer(list), state = list, userScrollEnabled = !scope.focused && !about, contentPadding = PaddingValues(bottom = scope.bottomPadding)) {
                    item(key = "head") { WatchHeader(c, s) { about = true } }
                    if (failed != null) item(key = "note") {
                        com.ta3.downloader.ui.Empty("Video sa nedá prehrať", failed.reason ?: "Skúste to o chvíľu znova.", if (failed.final) null else ({
                            Playback.found.firstOrNull { it.episode.url == failed.id }?.let { Playback.playFound(context, it, Playback.found) }
                        }))
                    }
                    items(shown?.cards.orEmpty(), key = { "${shown?.name}|${it.episode.url}" }) { card ->
                        FeedCard(
                            card.episode, card.title, card.channel, card.logo, card.file, files[card.episode.url], cards, actions,
                            Modifier.graphicsLayer { alpha = fresh.value }, meta = card.meta, plain = true, onLift = null
                        ) { _, _ -> card.play() }
                    }
                    // a short list can be scrolled up to the chips too
                    if (lists.size > 1 && (shown?.cards?.size ?: 0) < 3) item(key = "rest") { Spacer(Modifier.fillParentMaxHeight().fillMaxWidth()) }
                }
                }
                val there by remember { derivedStateOf { chips.value > 0f } }
                if (there) CompositionLocalProvider(LocalPageGlass provides under) { WatchChips(
                    lists, lists.indexOf(shown),
                    Modifier.graphicsLayer { alpha = chips.value; translationY = size.height * (1f - chips.value) }
                ) { i ->
                    if (i != chosen) run.launch {
                        fresh.snapTo(0f)
                        chosen = i
                        list.scrollToItem(headers, -high.toInt())
                        fresh.animateTo(1f, tween(Motion.SHORT3))
                    } else run.launch { list.animateScrollToItem(headers, -high.toInt()) }
                } }
            }
            val open by remember { derivedStateOf { panel.value > 0f } }
            if (about) BackHandler { about = false }
            if ((open || about) && now != null) AboutPanel(under, now, c, scope.bottomPadding, { panel.value }, onPull = { by -> run.launch { panel.snapTo((panel.value - by).coerceIn(0f, 1f)) } }, onLetGo = { speed ->
                if (speed > 800f || speed > -800f && panel.value < 0.7f) about = false
                else run.launch { panel.animateTo(1f, tween(ABOUT_OUT_MS, easing = SlowsDown)) }
            }) { about = false }
        }
    }
}

@Composable
private fun rememberSilentCards(list: androidx.compose.foundation.lazy.LazyListState): PageCards = remember(list) { PageCards(list) }

/** The card menus' actions: the app's own, with the player made small where they lead elsewhere. */
@Composable
private fun rememberWatchActions(): FeedActions {
    val context = LocalContext.current
    val vm = LocalWatchFeed.current?.vm
    val scope = rememberCoroutineScope()
    return remember(vm, context) {
        if (vm != null) feedActions(vm, context).let { a ->
            FeedActions(a.onDownload, a.onCancel, a.onShare, onShow = a.onShow?.let { go -> { e -> PlayerPage.close(); go(e) } }, onChannel = a.onChannel?.let { go -> { e -> PlayerPage.close(); go(e) } })
        } else FeedActions(
            onDownload = { e -> scope.launch { DownloadEpisodeWorker.start(context, e) } }, onCancel = { e -> DownloadEpisodeWorker.stop(context, e.url) },
            onShare = { e -> scope.launch { shareVideo(context, e) } }, onShow = null, onChannel = null
        )
    }
}

/**
 * The lists under the chips: everything (the next ones of the queue, then the app's newest videos), the queue alone, and the
 * channel's newest. A video found in Hľadať has the results it was picked from. What plays is in none of them.
 */
@Composable
private fun rememberWatchLists(c: MediaController, s: PlayerSnapshot): List<WatchList> {
    val context = LocalContext.current
    val feed = LocalWatchFeed.current
    val state = feed?.state
    val found = Playback.found
    val now = s.queue.getOrNull(s.current)
    val ids = s.queue.map { it.mediaId }
    val files = remember(state?.downloadedFiles) { state?.downloadedFiles.orEmpty().associateBy { it.episodeUrl } }
    // a YouTube video opened alone has no list of its own: youtube.com's next to it stands in
    val address0 = now?.let(Playback::addressOf)
    val related by remember(now?.mediaId) { mutableStateOf<List<com.ta3.downloader.FoundVideo>>(emptyList()) }.also { st ->
        LaunchedEffect(now?.mediaId) {
            st.value = emptyList()
            if (s.queue.size == 1 && found.all { it.episode.url == address0 }) address0?.let { com.ta3.downloader.youTubeVideoId(it) }?.let { st.value = com.ta3.downloader.YouTubeLists.watchFacts(it)?.related.orEmpty() }
        }
    }
    val home = remember(state?.newest, state?.downloadedFiles, state?.mainTabs, com.ta3.downloader.ui.HomeSections.hidden) { state?.let { homeVideos(it, com.ta3.downloader.ui.homeChannels(it), null) }.orEmpty() }
    return remember(ids, s.current, found, home, files, related) {
        val address = now?.let(Playback::addressOf)
        fun of(e: Episode, meta: String? = null, name: String? = null, play: () -> Unit): WatchCard {
            val face = com.ta3.downloader.ui.homeFace(e)
            return WatchCard(e, face.title, name ?: face.channel, face.logo, files[e.url], meta, play)
        }
        // a video opened by link is "found" alone: its own list has nothing else in it
        val alone = s.queue.size == 1 && found.all { it.episode.url == address } && related.isNotEmpty()
        if (s.queue.size == 1 && (alone || found.any { it.episode.url == address })) {
            val list = if (alone) related else found
            return@remember listOf(WatchList("Všetko", list.filter { it.episode.url != address && !it.short }.distinctBy { it.episode.url }.map { v ->
                val said = if (v.live) "Naživo" else v.facts ?: com.ta3.downloader.ui.agoInSlovak(v.published)
                WatchCard(v.episode, v.episode.title, v.channel,
                    Playback.avatarOf(v)?.let { com.ta3.downloader.ui.Avatar(com.ta3.downloader.YouTubeLists.larger(it)) }
                        ?: v.from?.id?.let { com.ta3.downloader.ui.ChannelPicture("https://www.youtube.com/channel/$it") },
                    files[v.episode.url], said ?: "") { Playback.playFound(context, v, list) }
            }))
        }
        // the ones that play next first, then those before
        val order = (s.current + 1 until s.queue.size) + (0 until s.current.coerceAtLeast(0))
        val own = order.map { i ->
            val item = s.queue[i]
            val e = Playback.shownEpisode(item).let { e -> if (e.durationSeconds > 0) e else e.copy(durationSeconds = lengthOf(item)) }
            of(e) { Playback.jumpTo(context, c, i) }
        }.distinctBy { it.episode.url }
        val mine = own.map { it.episode.url }.toSet() + listOfNotNull(address)
        val others = home.filter { it.url !in mine }.map { e ->
            of(e) {
                com.ta3.downloader.YtSubsFeed.foundOf(e)?.let { return@of Playback.playFound(context, it, listOf(it), state?.downloadedFiles.orEmpty()) }
                val same = home.filter { it.showName == e.showName }
                Playback.playShow(context, same, state?.downloadedFiles.orEmpty(), same.indexOf(e))
            }
        }
        val show = now?.mediaMetadata?.extras?.getString(Playback.EXTRA_SHOW).orEmpty()
        // under a TV channel's live stream: that channel's newest episodes first (what was missed), then the rest
        val tv = LiveTv.channelOf(now?.mediaId)
        if (tv != null) {
            val mine = others.filter { channelOf(it.episode.showName)?.key == tv.key }
            return@remember listOfNotNull(
                WatchList("Všetko", mine + others.filter { it !in mine }),
                WatchList(tv.label, mine).takeIf { mine.isNotEmpty() && mine.size < others.size }
            )
        }
        val channel = channelOf(show)
        val oneShow = own.all { it.episode.showName == show }
        val queueName = if (oneShow) channel?.show(show)?.displayName ?: channelLabel(show).substringAfter(" • ") else if (now?.mediaId?.startsWith("/") == true) "Stiahnuté" else "Ďalšie"
        val sameChannel = others.filter { channel != null && channelOf(it.episode.showName)?.tab == channel.tab }
        listOfNotNull(
            WatchList("Všetko", own.take(if (others.isEmpty()) own.size else OWN_FIRST) + others),
            WatchList(queueName, own).takeIf { own.isNotEmpty() && others.isNotEmpty() },
            channel?.let { WatchList(it.label, sameChannel) }?.takeIf { it.cards.isNotEmpty() && it.name != queueName }
        )
    }
}

private fun lengthOf(item: MediaItem): Int =
    if (item.mediaId.startsWith("/")) MediaDuration.cached(item.mediaId, item.mediaMetadata.extras?.getLong(Playback.EXTRA_SIZE) ?: 0L) ?: 0 else 0

@Composable
private fun WatchChips(lists: List<WatchList>, chosen: Int, modifier: Modifier, onChoose: (Int) -> Unit) {
    val row = rememberPills()
    val glass = LocalPageGlass.current?.takeIf { Look.glass }
    val chipsPx = with(LocalDensity.current) { CHIPS_HEIGHT.roundToPx() }
    if (glass != null) Box(modifier) { HeaderBand(glass, { chipsPx }) }
    // (takes the touches: the card under it isn't tapped)
    Column(modifier.fillMaxWidth().height(CHIPS_HEIGHT).then(if (glass != null) Modifier else Modifier.background(Yt.Page)).clickable(remember { MutableInteractionSource() }, null) {}) {
        if (glass != null) { Spacer(Modifier.height(CHIPS_GAP)); PillStrip { m, sides -> LazyRow(m, contentPadding = sides, verticalAlignment = Alignment.CenterVertically) {
            items(lists.size, key = { it }) { i -> Pill(lists[i].name, i == chosen, { onChoose(i) }, row, glass = true) }
        } }; return@Column }
        LazyRow(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            items(lists.size, key = { it }) { i -> Pill(lists[i].name, i == chosen, { onChoose(i) }, row) }
        }
        HorizontalDivider(thickness = 0.5.dp, color = Yt.Divider)
    }
}

/** About the video that plays: its whole title, the channel and what is known of it. Pulled down or crossed out, it goes. */
@Composable
private fun AboutPanel(under: Backdrop, item: MediaItem, c: MediaController, below: Dp, way: () -> Float, onPull: (Float) -> Unit, onLetGo: (Float) -> Unit, onClose: () -> Unit) {
    val facts = remember(item) { WatchFacts(item) }
    val seconds = (c.duration.takeIf { it > 0 }?.let { (it / 1000).toInt() } ?: facts.seconds)
    var high by remember { mutableStateOf(1f) }
    Column(
        Modifier.fillMaxSize().onSizeChanged { high = it.height.toFloat() }
            // (in glass by placing it, so that it keeps to what is behind it)
            .then(if (Look.glass) Modifier.offset { androidx.compose.ui.unit.IntOffset(0, (high * (1f - way())).toInt()) } else Modifier.graphicsLayer { translationY = size.height * (1f - way()) })
            .clip(if (Look.glass) RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp) else RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).then(if (Look.glass) Modifier.panelGlass(under) else Modifier.background(Yt.Page))
            .clickable(remember { MutableInteractionSource() }, null) {}
            .draggable(rememberDraggableState { onPull(it / high.coerceAtLeast(1f)) }, Orientation.Vertical, onDragStopped = { onLetGo(it) })
    ) {
        Box(Modifier.fillMaxWidth().height(22.dp).padding(top = 9.dp), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.size(width = 40.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(if (Look.glass) Color.White.copy(alpha = 0.35f) else Color(0xFF3F3F3F)))
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp)) {
            Text(facts.title, Modifier.weight(1f).padding(top = 6.dp), fontFamily = TitleFace, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp, color = Yt.Light, maxLines = 6, overflow = TextOverflow.Ellipsis)
            GlassIcon(YtIcons.Close, "Zavrieť", onClick = onClose)
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = below)) {
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                ChannelCircle(facts.logo, facts.name, null, 24.dp)
                Spacer(Modifier.width(8.dp))
                Text(facts.name, fontSize = 16.sp, lineHeight = 20.sp, color = Yt.Light, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val numbers = listOfNotNull(
                facts.date.takeIf { it.isNotBlank() }?.let { formatWhen(it, "") to "Dátum" },
                facts.time.takeIf { it.isNotBlank() }?.let { it to "Čas" },
                seconds.takeIf { it > 0 }?.let { formatTime(it * 1000L) to "Dĺžka" }
            )
            if (numbers.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                for ((value, name) in numbers) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(value, fontFamily = TitleFace, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 22.sp, color = Yt.Light, maxLines = 1)
                    Text(name, fontSize = 13.sp, lineHeight = 18.sp, color = Yt.Grey, maxLines = 1)
                }
            }
            val more = listOfNotNull(
                facts.showTitle?.let { "Relácia: $it" }, facts.about,
                facts.size.takeIf { it > 0 }?.let { "Stiahnuté: ${it / 1_000_000} MB" }
            )
            if (more.isNotEmpty()) Text(
                more.joinToString("\n"), fontSize = 15.sp, lineHeight = 21.sp, color = Yt.Light,
                modifier = Modifier.padding(top = 18.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Yt.Glass).padding(14.dp)
            )
        }
    }
}
