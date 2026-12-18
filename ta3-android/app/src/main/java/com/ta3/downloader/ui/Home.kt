package com.ta3.downloader.ui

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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import com.ta3.downloader.NewestFeed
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

/** Home, Prime style: what you were watching, the newest downloads, then each channel's shows in a row. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val inProgress = rememberInProgress(state, vm)
    val feeds = FEEDS.map { it to rememberNewest(it, state) }
    val newest = remember(state.downloadedFiles) { newestByDownload(state.downloadedFiles) }
    val channels = channelsOf(state)
    // the newest episodes of each feed's other channels, each in play order; null until they are known
    val channelRows = FEEDS.flatMap { feed ->
        feed.channels.drop(1).filter { it.tab in channels }.map { channel ->
            val channelEpisodes = state.newest[channel.tab]
            channel to remember(channelEpisodes) { channelEpisodes?.let { inOrder(it, channel.feed?.newestByBroadcastTime ?: true) } }
        }
    }
    // "Pokračovať" edit mode (hold a card): cards shake and show ✕; back, a tap elsewhere or an empty row ends it
    var editing by remember { mutableStateOf(false) }
    var rowBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    var listOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    if (inProgress.isEmpty()) editing = false
    androidx.activity.compose.BackHandler(enabled = editing) { editing = false }
    LaunchedEffect(Tab.JOJ in channels) { if (Tab.JOJ in channels && state.jojShows.isEmpty() && !state.jojShowsLoading) vm.loadJojShows() }
    LaunchedEffect(Tab.TA3_ARCHIVE in channels) { if (Tab.TA3_ARCHIVE in channels && state.ta3Shows.isEmpty() && !state.ta3ShowsLoading) vm.loadTa3Shows() }

    // an extra swipe down at the very top (nowhere left to scroll to) asks only for what's newest on Markíza
    val ptrState = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = state.quickChecking, onRefresh = { vm.quickCheckAll(force = true) }, modifier = modifier.fillMaxSize(),
        state = ptrState,
        indicator = {
            // while the finger pulls, the usual arrow; once checking, it hands over to the classic bar at the page's top edge (below)
            if (!state.quickChecking && ptrState.distanceFraction > 0f) {
                // brighter than the default container, which all but vanishes on Home's black ground;
                // clear of the status bar (and the band drawn over it), instead of clipping at the screen's top edge
                androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(
                    state = ptrState, isRefreshing = false,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 44.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    ) {
    LazyColumn(
        Modifier.fillMaxSize()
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
        state = LocalScroll.current.list("home"), contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item { LibraryTitle("Domov") }
        if (inProgress.isNotEmpty()) {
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
        if (newest.isNotEmpty()) {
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
                            null, 240.dp, length = durationSec?.let(::formatDuration),
                            logo = com.ta3.downloader.ChannelLogos.fixedLogo(f.showName)
                        ) {
                            vm.openDownloaded(context, f)
                        }
                    }
                }
            }
        }
        feeds.forEach { (feed, episodes) -> newestRow(feed.key, feed.title, feed.channels.firstOrNull()?.logo, episodes, state) }
        // each other channel of a feed gets its own newest row too, under its own name — not the feed's title repeated
        channelRows.forEach { (channel, episodes) -> newestRow(channel.key, channel.label, channel.logo, episodes, state) { vm.openChannel(channel.tab) } }
        channels.forEach { tab ->
            val shows = vm.showsOf(tab, state)
            when {
                // its newest episodes are above, and its shows on its page
                channelAt(tab)?.feed != null -> {}
                shows.isNotEmpty() -> {
                    item(key = "h:${tab.name}") { RowHeading(channelName(tab)) { vm.openChannel(tab) } }
                    item(key = "r:${tab.name}") {
                        val logo = channelLogo(tab, vm)
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(shows, key = { it.name }) { ref ->
                                TileWithText(showPicture(ref, state), logo, ref.title, null, reserve = true, modifier = Modifier.width(200.dp), show = showKey(ref.channel, ref.name)) { vm.openShow(ref) }
                            }
                        }
                    }
                }
                tab == Tab.JOJ && state.jojShows.isNotEmpty() -> {
                    item(key = "h:joj") { RowHeading(channelName(tab)) { vm.openChannel(tab) } }
                    item(key = "r:joj") {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(state.jojShows.take(20), key = { it.id }) { show ->
                                Box(
                                    Modifier.width(110.dp).aspectRatio(150f / 230f).clip(RoundedCornerShape(8.dp))
                                        .tilePicture(showKey(Tab.JOJ, show.id), 8.dp)
                                        .background(MaterialTheme.colorScheme.surface)
                                        .clickable { vm.openChannel(Tab.JOJ); vm.selectJojShow(show) }
                                ) {
                                    Picture(show.posterUrl, Modifier.fillMaxSize(), show.title)
                                }
                            }
                        }
                    }
                }
                tab == Tab.TA3_ARCHIVE && state.ta3Shows.isNotEmpty() -> {
                    item(key = "h:ta3archiv") { RowHeading(channelName(tab)) { vm.openChannel(tab) } }
                    item(key = "r:ta3archiv") {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(state.ta3Shows.take(20), key = { it.slug }) { show ->
                                Box(
                                    Modifier.width(200.dp).aspectRatio(1080f / 486f).clip(RoundedCornerShape(8.dp))
                                        .tilePicture(showKey(Tab.TA3_ARCHIVE, show.slug), 8.dp)
                                        .background(MaterialTheme.colorScheme.surface)
                                        .clickable { vm.openChannel(Tab.TA3_ARCHIVE); vm.selectTa3Show(show) }
                                ) {
                                    Picture(show.posterUrl, Modifier.fillMaxSize(), show.title)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
        // the classic bar: staged progress (pages and chunks as they land) from 0 to 100 under the status bar
        AnimatedVisibility(
            state.quickChecking, enter = Motion.fadeIn, exit = Motion.fadeOut,
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = 28.dp)
        ) {
            // drawn by hand: a full-width track with the fill growing from the left in stages, no surprises from the stock indicator
            Box(Modifier.fillMaxWidth().height(4.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(state.quickProgress.coerceIn(0f, 1f)).background(MaterialTheme.colorScheme.primary))
            }
        }
    }
}

/** A feed's episodes, each once, in order; null until they are known. */
@Composable
private fun rememberNewest(feed: NewestFeed, state: UiState): List<Episode>? {
    val lists = feed.channels.map { state.newest[it.tab] ?: return null }
    return remember(lists) {
        val gathered = lists.flatten().distinctBy { it.url }
        if (feed.newestByBroadcastTime) inOrder(gathered) else com.ta3.downloader.combinedOrder(gathered)
    }
}

/** Newest episodes under [title] (a feed's heading, or one of its channels' own name), newest first. */
private fun LazyListScope.newestRow(key: String, title: String, logo: Any?, episodes: List<Episode>?, state: UiState, onMore: (() -> Unit)? = null) {
    if (episodes?.isEmpty() == true) return
    // a row that appears (or, with the quick check, grows) moves in its place: nothing scrolls the page to it,
    // and rows below slide rather than jump when it arrives above them
    item(key = "h:new:$key") { Box(Modifier.animateItem(placementSpec = Motion.move())) { RowHeading(title, logo, onMore) } }
    item(key = "r:new:$key") {
        val context = LocalContext.current
        // its place is kept while the list comes for the first time
        if (episodes == null) LazyRow(Modifier.animateItem(placementSpec = Motion.move()), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), userScrollEnabled = false) {
            items(3) { MediaCard(null, "", "Načítavam…", null, 240.dp, pending = true) {} }
        } else LazyRow(Modifier.animateItem(placementSpec = Motion.move()), state = rememberRowFromStart(episodes.map { it.url }), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(episodes, key = { it.url }) { e ->
                val channel = channelOf(e.showName)
                val show = channel?.show(e.showName)?.displayName.orEmpty()
                // "Televízne noviny 12. 12. 2026" says no more than the show and the day do
                val about = e.title.takeUnless { it.startsWith(show) }
                MediaCard(
                    e.thumbnailUrl, show, listOfNotNull(formatWhen(e.date, e.time), about).joinToString(" · "), null, 240.dp,
                    modifier = Modifier.animateItem(
                        fadeInSpec = tween(Motion.MEDIUM1, easing = Motion.StandardDecelerate),
                        fadeOutSpec = tween(Motion.SHORT4, easing = Motion.StandardAccelerate),
                        placementSpec = Motion.move()
                    ),
                    length = e.durationSeconds.takeIf { it > 0 }?.let(::formatDuration), logo = channel?.logo
                ) {
                    // after it come the older ones of the same show
                    val list = episodes.filter { it.showName == e.showName }
                    Playback.playShow(context, list, state.downloadedFiles, list.indexOf(e))
                }
            }
        }
    }
}

/** Row title; with [onMore] it gets an arrow and opens the full list. [logo] (a channel's, left of the title) is optional. */
@Composable
fun RowHeading(title: String, logo: Any? = null, onMore: (() -> Unit)? = null) {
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
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        if (onMore != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onBackground)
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
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.Black.copy(alpha = 0.55f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(fraction).height(3.dp).background(MaterialTheme.colorScheme.primary))
            }
            if (length != null) LengthBadge(length, Modifier.align(Alignment.BottomEnd))
            if (onRemove != null) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(32.dp).clip(CircleShape)
                        .background(Color(0xE6202327)).clickable(onClick = onRemove),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.Close, "Odstrániť z Pokračovať", tint = Color.White, modifier = Modifier.size(18.dp)) }
            }
        }
        Spacer(Modifier.height(if (poster) 4.dp else 6.dp))
        if (poster) CardText(title, subtitle, 12.sp, 16.sp) else CardText(title, subtitle, 14.sp, 18.sp)
    }
}

/**
 * Card title (up to 2 lines) with its grey line right under it. Always as tall as a 2-line title,
 * with [reserve], so cards in a sideways row are the same height and the rows below don't jump when a long title scrolls in.
 */
@Composable
fun CardText(title: String, subtitle: String?, size: androidx.compose.ui.unit.TextUnit, line: androidx.compose.ui.unit.TextUnit, reserve: Boolean = true) {
    val sub = subtitle?.takeIf { it.isNotBlank() }
    @Composable fun lines(t: String, s: String?) = Column {
        Text(t, fontSize = size, lineHeight = line, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onBackground)
        if (s != null) Text(s, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Box {
        if (reserve) Box(Modifier.alpha(0f)) { lines("X\nX", sub?.let { "X" }) }
        lines(title, sub)
    }
}
