package com.ta3.downloader.ui

import com.ta3.downloader.isCached
import androidx.compose.foundation.background
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import com.ta3.downloader.player.cardsPage
import com.ta3.downloader.player.formatTime
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.Episode
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.FEEDS
import com.ta3.downloader.channelOf
import com.ta3.downloader.inOrder
import com.ta3.downloader.ShowRef
import com.ta3.downloader.Tab
import com.ta3.downloader.UiState
import com.ta3.downloader.channelAt
import com.ta3.downloader.player.FoundHistory
import com.ta3.downloader.player.Playback
import com.ta3.downloader.player.PlaybackPositions
import com.ta3.downloader.player.PrehrajHistory

/** Something started and not finished: a downloaded file, or an online episode with the list it belongs to. */
private class InProgress(
    /** Stable key for the row (lets the others slide over when one is removed). */
    val key: String,
    /** Everything it is remembered under, all hidden together when it is removed from the row. */
    val ids: List<String>,
    val title: String, val subtitle: String, val picture: String?, val fraction: Float?,
    /** When it was last watched (epoch ms, 0 = unknown), for the row's order. */
    val at: Long,
    val logo: Any? = null,
    /** Seconds left to watch, 0 when the length isn't known. */
    val remainingSec: Int = 0,
    val play: (android.content.Context) -> Unit,
)

/** Every episode list the app has loaded right now, each in play order (newest first). */
internal fun loadedLists(state: UiState): List<List<Episode>> =
    // a channel's newest episodes by show, so that one of a series is followed by the others of it
    (state.open.filterKeys { it !in state.newest }.values.map { it.episodes } + state.newest.values.flatMap { l -> l.groupBy { it.showName }.values } +
        listOf(state.ytEpisodes, state.jojEpisodes))
        .filter { it.isNotEmpty() }.map { sortNewestFirst(it) }

@Composable
private fun rememberInProgress(state: UiState, vm: MainViewModel): List<InProgress> {
    val context = LocalContext.current
    val changes by PlaybackPositions.changes.collectAsState()
    return remember(changes, state.downloadedFiles, state.open, state.newest, state.ytEpisodes, state.jojEpisodes) {
        fun fraction(id: String, knownSeconds: Int = 0): Float? {
            val total = knownSeconds.takeIf { it > 0 }?.let { it * 1000L } ?: PlaybackPositions.lengthOf(context, id)
            return if (total > 0) (PlaybackPositions.resumeAt(context, id).toFloat() / total).coerceIn(0f, 1f) else null
        }
        fun remaining(id: String, knownSeconds: Int = 0): Int {
            val total = knownSeconds.takeIf { it > 0 }?.let { it * 1000L } ?: PlaybackPositions.lengthOf(context, id)
            if (total <= 0) return 0
            return (((total - PlaybackPositions.resumeAt(context, id)) / 1000).toInt()).coerceAtLeast(0)
        }
        // first, so the one-line subtitle's ellipsis eats the channel/date tail, never the time left
        fun withRemaining(base: String, remainingSec: Int): String =
            if (remainingSec > 0) "ešte ${formatDuration(remainingSec)} · $base" else base
        fun started(id: String) = PlaybackPositions.resumeAt(context, id) > 0 && !PlaybackPositions.isFinished(context, id) &&
            !PlaybackPositions.isHidden(context, id)
        val files = sortByBroadcast(state.downloadedFiles).filter { f -> started(java.io.File(f.localPath).absolutePath) || started(f.episodeUrl) }
        val fileUrls = files.map { it.episodeUrl }.toSet()
        val online = loadedLists(state).flatMap { list ->
            list.mapIndexedNotNull { i, e -> if (e.url !in fileUrls && started(e.url)) Triple(e, list, i) else null }
        }.distinctBy { it.first.url }  // one that was on two channels
        fun at(id: String) = PlaybackPositions.savedAt(context, id)
        // Prehraj.to films and series played online (a downloaded one is among the files above)
        val prehraj = PrehrajHistory.all(context).mapNotNull { entry ->
            val id = entry.ids.filter { it !in fileUrls && started(it) }.maxByOrNull { at(it) } ?: return@mapNotNull null
            if (entry.seriesId == null) {
                InProgress(entry.key, entry.ids, entry.title, withRemaining("Prehraj.to", remaining(id)), entry.posterUrl ?: entry.artworkUrl, fraction(id), at(id), remainingSec = remaining(id)) { ctx -> entry.item?.let { vm.openBrowseItem(it, play = true) } ?: vm.resumePrehraj(ctx, entry, null) }
            } else {
                val code = Playback.codeOf(id)
                val ep = entry.episodes.firstOrNull { Playback.seriesKey(entry.seriesId, it) == id }
                val label = ep?.let { "S${it.season} E${it.episode}" + (it.name.takeIf { n -> n.isNotBlank() }?.let { n -> " · $n" } ?: "") } ?: code
                // removing a series takes all its episodes out of the row
                InProgress(entry.key, entry.ids, entry.title, withRemaining(label, remaining(id)), entry.posterUrl ?: entry.artworkUrl, fraction(id), at(id), remainingSec = remaining(id)) { ctx -> entry.item?.let { vm.openBrowseItem(it, play = true) } ?: vm.resumePrehraj(ctx, entry, code) }
            }
        }
        // videos found in Hľadať, which no loaded list has
        val listed = fileUrls + online.map { it.first.url } + PrehrajHistory.all(context).flatMap { it.ids }
        val found = FoundHistory.all(context).filter { it.episode.url !in listed && started(it.episode.url) }.map { v ->
            val e = v.episode
            InProgress("found:${e.url}", listOf(e.url), e.title, withRemaining(v.channel, remaining(e.url, e.durationSeconds)), e.thumbnailUrl, fraction(e.url, e.durationSeconds), at(e.url), remainingSec = remaining(e.url, e.durationSeconds)) { ctx ->
                Playback.playFound(ctx, v, downloads = state.downloadedFiles)
            }
        }
        // Most recently watched first; items from before times were saved keep their order at the end
        (files.map { f ->
            val path = java.io.File(f.localPath).absolutePath
            val id = path.takeIf { started(it) } ?: f.episodeUrl
            InProgress("file:$path", listOf(path, f.episodeUrl), downloadTitle(f), withRemaining(channelLabel(f).replace(" • ", " · "), remaining(id)), downloadedThumbnail(f), fraction(id), at(id), com.ta3.downloader.ChannelLogos.fixedLogo(f.showName), remainingSec = remaining(id)) { ctx -> vm.openDownloaded(ctx, f) }
        } + online.map { (e, list, i) ->
            InProgress("ep:${e.url}", listOf(e.url), e.title, withRemaining(formatWhen(e.date, e.time), remaining(e.url, e.durationSeconds)), e.thumbnailUrl, fraction(e.url, e.durationSeconds), at(e.url), remainingSec = remaining(e.url, e.durationSeconds)) { ctx -> Playback.playShow(ctx, list, state.downloadedFiles, i) }
        } + prehraj + found).sortedByDescending { it.at }
    }
}

/** Chosen on top of Home: everything, or one channel. */
private const val ALL = "all"

/**
 * Home as YouTube's: one list of videos from edge to edge, newest first, under a glass header with a pill for every
 * channel. "Všetko" also has what you were watching, on top, and the newest downloads a few videos down. A channel
 * without a list of its newest episodes shows its shows.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val inProgress = rememberInProgress(state, vm)
    val channels = channelsOf(state)
    var chosen by rememberSaveable { mutableStateOf(ALL) }
    if (chosen != ALL && channels.none { it.name == chosen }) chosen = ALL
    val tab = channels.find { it.name == chosen }
    // null until they are known
    // what was downloaded is in the list as the rest: a video that is both a download and in a channel's newest is there once
    val videos = remember(chosen, state.newest, channels, state.downloadedFiles) { homeVideos(state, channels, tab) }
    // the colour under each card is worked out before it comes into view, so that it is there from its first frame
    LaunchedEffect(videos) { videos?.take(40)?.forEach { e -> e.thumbnailUrl?.let { PictureTint.of(context, it) } } }
    // the one that rose into the large card is out of the list while it plays there
    val now by Playback.nowPlaying.collectAsState()
    val away = com.ta3.downloader.player.CardPreview.let { p -> p.lifted?.takeIf { l -> p.takeover?.run { lifts && placed } == true || p.takeover == null && now?.id in l.ids }?.url }
    // (the rest stay on their side of the downloads, or the list would jump as it comes and goes)
    fun List<Episode>.stay() = if (away == null) this else filter { it.url != away }
    val files = remember(state.downloadedFiles) { state.downloadedFiles.associateBy { it.episodeUrl } }
    val list = LocalScroll.current.list("home")
    val cards = com.ta3.downloader.player.rememberPageCards(list)
    val actions = remember(vm, context) { feedActions(vm, context) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density)
    val headerPx = with(density) { HEADER.toPx() }
    val lift = rememberHeaderLift(list, chosen)
    val scope = rememberCoroutineScope()
    val backdrop = rememberBackdrop()
    // "Pokračovať" edit mode (hold a card): cards shake and show ✕; back, a tap elsewhere or an empty row ends it
    var editing by remember { mutableStateOf(false) }
    var rowBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    var listOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    if (inProgress.isEmpty()) editing = false
    androidx.activity.compose.BackHandler(enabled = editing) { editing = false }
    LaunchedEffect(Tab.JOJ in channels) { if (Tab.JOJ in channels && state.jojShows.isEmpty() && !state.jojShowsLoading) vm.loadJojShows() }
    LaunchedEffect(Tab.TA3_ARCHIVE in channels) { if (Tab.TA3_ARCHIVE in channels && state.ta3Shows.isEmpty() && !state.ta3ShowsLoading) vm.loadTa3Shows() }

    // a pull down at the very top asks only for what's newest; the disc turns until it is here
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(state.quickChecking) { if (!state.quickChecking) asked = false }
    val ask = { vm.quickCheckAll(force = true); asked = vm.state.value.quickChecking }
    TabRunsToTop(com.ta3.downloader.Dest.HOME, list, lift::back)
    RefreshBox(asked && state.quickChecking, ask, with(density) { statusTop.toDp() } + HEADER, modifier.fillMaxSize(), list = {
    LazyColumn(
        Modifier.fillMaxSize().underGlass(backdrop).nestedScroll(lift.moves).cardsPage(cards)
            .onGloballyPositioned { listOrigin = it.positionInRoot() }
            .pointerInput(editing) {
                if (!editing) return@pointerInput
                // a tap outside the row only ends edit mode (it doesn't open what's under it)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (!rowBounds.contains(down.position + listOrigin)) {
                        down.consume()
                        editing = false
                    }
                }
            },
        state = list, contentPadding = PaddingValues(top = with(density) { statusTop.toDp() } + HEADER, bottom = 24.dp)
    ) {
        if (tab == null && inProgress.isNotEmpty()) {
            item(key = "h:continue") { Box(Modifier.animateItem(placementSpec = Motion.move())) { RowHeading("Pokračovať") } }
            item(key = "r:continue") {
                LazyRow(
                    Modifier.animateItem(placementSpec = Motion.move()).onGloballyPositioned { rowBounds = it.boundsInRoot() }.headroom(FlickHeadroom),
                    state = rememberRowFromStart(inProgress.map { it.key }),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = FlickHeadroom), horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(inProgress, key = { _, p -> p.key }) { i, p ->
                        MediaCard(
                            // poster cards like Prehraj.to's browse rows (120 dp, 2:3)
                            p.picture, p.title, p.subtitle, p.fraction, 120.dp, poster = true, logo = p.logo,
                            modifier = Modifier.animateItem().flickUpToRemove(editing) { PlaybackPositions.hide(context, p.ids) },
                            // while editing a resting finger mustn't start the hold again, which would block the flick
                            onLongClick = if (editing) null else ({ haptics.performHapticFeedback(HapticFeedbackType.LongPress); editing = true }),
                            jiggle = if (editing) i else null,
                            onRemove = if (editing) ({ PlaybackPositions.hide(context, p.ids) }) else null,
                        ) { if (editing) editing = false else p.play(context) }
                    }
                }
            }
        }
        val feedCard: @Composable androidx.compose.foundation.lazy.LazyItemScope.(Episode) -> Unit = { e ->
            val face = remember(e) { cardFace(e.showName, e.title) }
            FeedCard(
                e, face.title, face.channel, face.logo,
                files[e.url], state.activeDownloads[e.url], cards, actions, Modifier.animateItem(placementSpec = Motion.move()),
                onLift = { at, address, sound ->
                    val same = videos.orEmpty().filter { it.showName == e.showName }
                    Playback.playShow(context, same, state.downloadedFiles, same.indexOf(e), at = at, address = address, open = false, unasked = true, sound = sound)
                }
            ) { at, address ->
                // after it come the older ones of the same show
                val same = videos.orEmpty().filter { it.showName == e.showName }
                Playback.playShow(context, same, state.downloadedFiles, same.indexOf(e), at = at, address = address)
            }
        }
        if (tab == null && inProgress.isNotEmpty()) item(key = "gap") { Spacer(Modifier.height(16.dp)) }
        // what is on TV now, first of the cards; swiped across for the other channels
        if (tab == null) item(key = "live") { HomeLiveCard(cards, Modifier.animateItem(placementSpec = Motion.move())) }
        val first = videos?.stay()
        if (first != null) items(first, key = { "v:${it.url}" }) { feedCard(it) }
        else if (tab == null && FEEDS.any { f -> f.channels.any { it.tab in channels } } || channelAt(tab)?.feed != null) items(3, key = { "ghost:$it" }) { GhostCard() }
        if (tab != null && channelAt(tab)?.feed == null) channelShows(tab, state, vm)
    }
    }) {
        HomeHeader(channels, chosen, backdrop, { lift.value }, statusTop, onSearch = { vm.goTo(com.ta3.downloader.Dest.SEARCH) }, onNazivo = { vm.goTo(com.ta3.downloader.Dest.NAZIVO) }, onChannels = { vm.goTo(com.ta3.downloader.Dest.CHANNELS) }) { key ->
            if (key == chosen) scope.launch { list.runToTop() }
            else { chosen = key; list.requestScrollToItem(0) }
        }
        // a check that started by itself has the classic bar: staged progress (pages and chunks as they land) from 0 to 100 under the status bar
        AnimatedVisibility(
            state.quickChecking && !asked, enter = Motion.fadeIn, exit = Motion.fadeOut,
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().graphicsLayer { translationY = statusTop + headerPx + lift.value }
        ) {
            // drawn by hand: a full-width track with the fill growing from the left in stages, no surprises from the stock indicator
            Box(Modifier.fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(state.quickProgress.coerceIn(0f, 1f)).background(Yt.Red))
            }
        }
    }
}

/** Home's videos, of all [channels] or of one [tab]; null until there are any. */
internal fun homeVideos(state: UiState, channels: List<Tab>, tab: Tab?): List<Episode>? {
    val own = state.downloadedFiles.filter { !it.isCached() && (tab == null || downloadTab(it) == tab) }.map(::downloadedEpisode)
    val online = if (tab != null) state.newest[tab] else channels.mapNotNull { state.newest[it] }.takeIf { it.isNotEmpty() }?.flatten()
    return if (online == null && own.isEmpty()) null
    else inOrder(withoutRepeats(online.orEmpty() + own), if (tab != null) channelAt(tab)?.feed?.newestByBroadcastTime ?: true else true)
}

/** A download as the episode it was, for the list. Without a date of its own it counts from the day it was downloaded. */
internal fun downloadedEpisode(f: DownloadedFile): Episode {
    val day = f.date.takeIf { d -> runCatching { java.time.LocalDate.parse(d) }.isSuccess }
        ?: java.time.Instant.ofEpochMilli(f.downloadedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
    return Episode(f.title, day, f.time.orEmpty(), f.episodeUrl, f.showName, thumbnailUrl = downloadedThumbnail(f))
}

/** The channel pill a download is under; null for one that has no pill (it is only in "Všetko"). */
private fun downloadTab(f: DownloadedFile): Tab? = channelOf(f.showName)?.tab ?: when {
    f.showName == "prehraj" -> Tab.PREHRAJ
    f.showName.startsWith("joj24") -> Tab.JOJ24
    channelLabel(f).startsWith("YouTube") -> Tab.YOUTUBE
    else -> null
}

/** [episodes] once each: by address, and by show, day and title for what the channel and the download call differently. */
private fun withoutRepeats(episodes: List<Episode>): List<Episode> =
    episodes.distinctBy { it.url }.distinctBy { Triple(it.showName, it.date, it.title) }

@Composable
private fun HomeHeader(
    channels: List<Tab>, chosen: String, backdrop: Backdrop, lift: () -> Float, statusTop: Int, onSearch: () -> Unit, onNazivo: () -> Unit, onChannels: () -> Unit, onChoose: (String) -> Unit
) = GlassHeader(backdrop, lift, statusTop, top = {
    Spacer(Modifier.width(16.dp))
    Logo(com.ta3.downloader.R.drawable.logo_ta3, 22.dp)
    Spacer(Modifier.width(8.dp))
    Text("Downloader", fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, color = Yt.Light, maxLines = 1, modifier = Modifier.weight(1f))
    PageButtons(com.ta3.downloader.Dest.HOME) { if (it == com.ta3.downloader.Dest.NAZIVO) onNazivo() else onChannels() }
    GlassIcon(YtIcons.Search, "Hľadať", size = 48.dp, onClick = onSearch)
    Spacer(Modifier.width(4.dp))
}) { row ->
    item(key = ALL) { Pill("Všetko", chosen == ALL, { onChoose(ALL) }, row, glass = true) }
    items(channels, key = { it.name }) { t -> Pill(channelName(t), chosen == t.name, { onChoose(t.name) }, row, glass = true) }
}

/** The newest downloads, sideways. */
private fun LazyListScope.downloadedRow(newest: List<DownloadedFile>, context: android.content.Context, vm: MainViewModel) {
    if (newest.isEmpty()) return
        item(key = "h:downloaded") { Box(Modifier.animateItem(placementSpec = Motion.move())) { RowHeading("Najnovšie stiahnuté") { vm.goTo(com.ta3.downloader.Dest.DOWNLOADED) } } }
        item(key = "r:downloaded") {
            LazyRow(Modifier.animateItem(placementSpec = Motion.move()), state = rememberRowFromStart(newest.map { it.episodeUrl }), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(newest, key = { it.episodeUrl }) { f ->
                    val durationSec = MediaDuration.cached(f.localPath, f.fileSizeBytes) ?: produceState<Int?>(null, f.localPath, f.fileSizeBytes) {
                        if (f.localPath.isNotEmpty()) value = MediaDuration.of(f.localPath, f.fileSizeBytes)
                    }.value
                    MediaCard(
                        downloadedThumbnail(f), downloadTitle(f),
                        listOfNotNull(f.whenText().takeIf { it.isNotBlank() }, channelLabel(f).replace(" • ", " · ")).joinToString(" · "),
                        null, 240.dp, length = durationSec?.let { formatTime(it * 1000L) },
                        logo = com.ta3.downloader.ChannelLogos.fixedLogo(f.showName)
                    ) {
                        vm.openDownloaded(context, f)
                    }
                }
            }
        }
}

/** A channel that has no list of its newest episodes: its shows, two beside each other. */
private fun LazyListScope.channelShows(tab: Tab, state: UiState, vm: MainViewModel) {
    val shows = vm.showsOf(tab, state)
    item(key = "h:shows") { RowHeading(channelName(tab)) { vm.openChannel(tab) } }
    when {
        tab == Tab.JOJ -> rowsOf(state.jojShows, 3, { "joj:${it.id}" }) { show, m ->
            Box(
                m.aspectRatio(150f / 230f).clip(RoundedCornerShape(8.dp)).tilePicture(showKey(Tab.JOJ, show.id), 8.dp)
                    .background(MaterialTheme.colorScheme.surface).clickable { vm.openChannel(Tab.JOJ); vm.selectJojShow(show) }
            ) { Picture(show.posterUrl, Modifier.fillMaxSize(), show.title) }
        }
        tab == Tab.TA3_ARCHIVE -> rowsOf(state.ta3Shows, 2, { "ta3:${it.slug}" }) { show, m ->
            Box(
                m.aspectRatio(1080f / 486f).clip(RoundedCornerShape(8.dp)).tilePicture(showKey(Tab.TA3_ARCHIVE, show.slug), 8.dp)
                    .background(MaterialTheme.colorScheme.surface).clickable { vm.openChannel(Tab.TA3_ARCHIVE); vm.selectTa3Show(show) }
            ) { Picture(show.posterUrl, Modifier.fillMaxSize(), show.title) }
        }
        else -> rowsOf(shows, 2, { "show:${it.name}" }) { ref, m ->
            TileWithText(showPicture(ref, state), channelLogo(tab, vm), ref.title, null, reserve = true, modifier = m, show = showKey(ref.channel, ref.name)) { vm.openShow(ref) }
        }
    }
}

private fun <T> LazyListScope.rowsOf(all: List<T>, across: Int, key: (T) -> String, tile: @Composable (T, Modifier) -> Unit) =
    items(all.chunked(across), key = { key(it.first()) }) { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { tile(it, Modifier.weight(1f)) }
            repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }

/**
 * Row title; with [onMore] it gets an arrow and opens the full list. [logo] (a channel's, left of the title) is optional.
 * [youTube]: YouTube's own heading on its You page, in its condensed bold face, 26 sp, with a grey arrow.
 */
@Composable
fun RowHeading(title: String, logo: Any? = null, youTube: Boolean = false, onMore: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onMore != null) Modifier.clickable(onClick = onMore) else Modifier)
            .padding(start = 16.dp, end = 8.dp, top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (logo != null) {
            val mod = Modifier.height(22.dp).clip(RoundedCornerShape(5.dp))
            when (logo) {
                is Int -> androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(logo), null, contentScale = ContentScale.Fit, modifier = mod)
                is String -> Picture(logo, mod.aspectRatio(1f), contentScale = ContentScale.Fit)
            }
            Spacer(Modifier.width(8.dp))
        }
        if (youTube) Text(title, fontFamily = com.ta3.downloader.player.TitleFace, fontWeight = FontWeight.Bold, fontSize = 26.sp, color = Yt.Light)
        else Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        if (onMore != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = if (youTube) Yt.Grey else MaterialTheme.colorScheme.onBackground)
    }
}

/** Landscape card: picture (with how far it was watched), title, one grey line. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun MediaCard(
    picture: String?, title: String, subtitle: String?, fraction: Float?, width: Dp,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    /** Shakes like a home-screen icon being edited; the value staggers neighbouring cards. */
    jiggle: Int? = null,
    /** Shows a ✕ on the picture that calls this. */
    onRemove: (() -> Unit)? = null,
    /** Prehraj.to's poster tile: a 2:3 picture and the small title under it. */
    poster: Boolean = false,
    /** The video's length, on the picture. */
    length: String? = null,
    /** Keeps a card's place while the row is looked up, with a loader in it. */
    pending: Boolean = false,
    /** Stands in for a picture that isn't known, as in [PictureTile]. */
    logo: Any? = null,
    /** YouTube's own card on its You page: a Medium title, two grey lines, and a thin red progress line. */
    youTube: Boolean = false,
    /** The ⋯ at the right of the title's first line (with [youTube]): it draws its own button and menu, in a 40 dp box at the corner of the text. */
    menu: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val angle = if (jiggle != null) {
        val t = rememberInfiniteTransition(label = "jiggle")
        t.animateFloat(
            -1.2f, 1.2f,
            infiniteRepeatable(tween(130, easing = LinearEasing), RepeatMode.Reverse, StartOffset((jiggle % 3) * 45)),
            label = "angle"
        ).value
    } else 0f
    Column(
        modifier.width(width).graphicsLayer { rotationZ = angle }.clip(RoundedCornerShape(if (poster) 10.dp else 8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (poster) 2f / 3f else 16f / 9f).clip(RoundedCornerShape(if (poster) 10.dp else 8.dp))
            .background(MaterialTheme.colorScheme.surface)) {
            if (pending) PictureLoader(Modifier.fillMaxSize()) else if (picture == null && logo != null) Logo(logo, 40.dp, Modifier.align(Alignment.Center)) else Picture(picture, Modifier.fillMaxSize())
            if (fraction != null) {
                val line = if (youTube) 2.dp else 3.dp
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(line).background(if (youTube) Color(0xFFC6C3C3) else Color.Black.copy(alpha = 0.55f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(fraction).height(line).background(if (youTube) Yt.Red else MaterialTheme.colorScheme.primary))
            }
            if (length != null) LengthBadge(length, Modifier.align(Alignment.BottomEnd))
            if (onRemove != null) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(32.dp).clip(CircleShape)
                        .background(Color(0xE6202327)).clickable(onClick = onRemove),
                    contentAlignment = Alignment.Center
                ) { Icon(YtIcons.Close, "Odstrániť z Pokračovať", tint = Color.White, modifier = Modifier.size(18.dp)) }
            }
        }
        Spacer(Modifier.height(if (poster) 4.dp else 6.dp))
        if (poster) CardText(title, subtitle, 12.sp, 16.sp)
        else if (youTube) Box {
            // with the ⋯ the text, grey lines too, ends 20 dp before the card's edge, as YouTube's
            Box(Modifier.padding(end = if (menu != null) 20.dp else 0.dp)) { CardText(title, subtitle, 14.sp, 15.5.sp, youTube = true) }
            if (menu != null) Box(Modifier.align(Alignment.TopEnd).size(40.dp)) { menu() }
        }
        else CardText(title, subtitle, 14.sp, 18.sp)
    }
}

/**
 * Card title (up to 2 lines) with its grey line right under it. Always as tall as a 2-line title,
 * with [reserve], so cards in a sideways row are the same height and the rows below don't jump when a long title scrolls in.
 */
@Composable
fun CardText(title: String, subtitle: String?, size: androidx.compose.ui.unit.TextUnit, line: androidx.compose.ui.unit.TextUnit, reserve: Boolean = true, youTube: Boolean = false) {
    val sub = subtitle?.takeIf { it.isNotBlank() }
    // YouTube's card: a Medium title, and the grey line may take two lines of 14.5 sp
    @Composable fun lines(t: String, s: String?) = Column {
        Text(t, fontSize = size, lineHeight = line, fontWeight = if (youTube) FontWeight.Medium else FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onBackground)
        if (s != null) Text(s, fontSize = 12.sp, lineHeight = if (youTube) 14.5.sp else 16.sp, maxLines = if (youTube) 2 else 1, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Box {
        if (reserve) Box(Modifier.alpha(0f)) { lines("X\nX", sub?.let { if (youTube) "X\nX" else "X" }) }
        lines(title, sub)
    }
}

/**
 * The ⋯ of a YouTube card on Vy, for [MediaCard]'s `menu`: 18 dp, its right edge at the card's edge and its middle on the title's first line (15.5 sp),
 * in a 40 dp touch area that reaches down and left. Opens [actions] as the feed's cards do.
 */
@Composable
internal fun CardMore(actions: List<MenuAction>) {
    var open by remember { mutableStateOf(false) }
    val up = with(androidx.compose.ui.platform.LocalDensity.current) { (15.5.sp / 2).toDp() } - 9.dp
    Box(Modifier.fillMaxSize().clickable(onClickLabel = "Ďalšie možnosti") { open = true }) {
        Icon(androidx.compose.material.icons.Icons.Filled.MoreHoriz, "Ďalšie možnosti", tint = Yt.Light, modifier = Modifier.align(Alignment.TopEnd).offset(y = up).size(18.dp))
        if (open) GlassMenu(true, { open = false }, actions)
    }
}
