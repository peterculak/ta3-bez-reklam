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
import com.ta3.downloader.ShowRef
import com.ta3.downloader.Tab
import com.ta3.downloader.UiState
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
    val play: (android.content.Context) -> Unit,
)

/** Every episode list the app has loaded right now, each in play order (newest first). */
private fun loadedLists(state: UiState): List<List<Episode>> =
    listOf(state.episodes, state.stvrEpisodes, state.tyzdenEpisodes, state.ytEpisodes, state.jojEpisodes)
        .filter { it.isNotEmpty() }.map { sortNewestFirst(it) }

@Composable
private fun rememberInProgress(state: UiState, vm: MainViewModel): List<InProgress> {
    val context = LocalContext.current
    val changes by PlaybackPositions.changes.collectAsState()
    return remember(changes, state.downloadedFiles, state.episodes, state.stvrEpisodes, state.tyzdenEpisodes, state.ytEpisodes, state.jojEpisodes) {
        fun fraction(id: String, knownSeconds: Int = 0): Float? {
            val total = knownSeconds.takeIf { it > 0 }?.let { it * 1000L } ?: PlaybackPositions.lengthOf(context, id)
            return if (total > 0) (PlaybackPositions.resumeAt(context, id).toFloat() / total).coerceIn(0f, 1f) else null
        }
        fun started(id: String) = PlaybackPositions.resumeAt(context, id) > 0 && !PlaybackPositions.isFinished(context, id) &&
            !PlaybackPositions.isHidden(context, id)
        val files = sortByBroadcast(state.downloadedFiles).filter { f -> started(java.io.File(f.localPath).absolutePath) || started(f.episodeUrl) }
        val fileUrls = files.map { it.episodeUrl }.toSet()
        val online = loadedLists(state).flatMap { list ->
            list.mapIndexedNotNull { i, e -> if (e.url !in fileUrls && started(e.url)) Triple(e, list, i) else null }
        }
        fun at(id: String) = PlaybackPositions.savedAt(context, id)
        // Prehraj.to films and series played online (a downloaded one is among the files above)
        val prehraj = PrehrajHistory.all(context).mapNotNull { entry ->
            val id = entry.ids.filter { it !in fileUrls && started(it) }.maxByOrNull { at(it) } ?: return@mapNotNull null
            if (entry.seriesId == null) {
                InProgress(entry.key, entry.ids, entry.title, "Prehraj.to", entry.posterUrl ?: entry.artworkUrl, fraction(id), at(id)) { ctx -> entry.item?.let { vm.openBrowseItem(it, play = true) } ?: vm.resumePrehraj(ctx, entry, null) }
            } else {
                val code = Playback.codeOf(id)
                val ep = entry.episodes.firstOrNull { Playback.seriesKey(entry.seriesId, it) == id }
                val label = ep?.let { "S${it.season} E${it.episode}" + (it.name.takeIf { n -> n.isNotBlank() }?.let { n -> " · $n" } ?: "") } ?: code
                // removing a series takes all its episodes out of the row
                InProgress(entry.key, entry.ids, entry.title, label, entry.posterUrl ?: entry.artworkUrl, fraction(id), at(id)) { ctx -> entry.item?.let { vm.openBrowseItem(it, play = true) } ?: vm.resumePrehraj(ctx, entry, code) }
            }
        }
        // videos found in Hľadať, which no loaded list has
        val listed = fileUrls + online.map { it.first.url }
        val found = FoundHistory.all(context).filter { it.episode.url !in listed && started(it.episode.url) }.map { v ->
            val e = v.episode
            InProgress("found:${e.url}", listOf(e.url), e.title, v.channel, e.thumbnailUrl, fraction(e.url, e.durationSeconds), at(e.url)) { ctx ->
                Playback.playFound(ctx, v, downloads = state.downloadedFiles)
            }
        }
        // Most recently watched first; items from before times were saved keep their order at the end
        (files.map { f ->
            val path = java.io.File(f.localPath).absolutePath
            val id = path.takeIf { started(it) } ?: f.episodeUrl
            InProgress("file:$path", listOf(path, f.episodeUrl), downloadTitle(f), channelLabel(f).replace(" • ", " · "), downloadedThumbnail(f), fraction(id), at(id)) { ctx -> vm.openDownloaded(ctx, f) }
        } + online.map { (e, list, i) ->
            InProgress("ep:${e.url}", listOf(e.url), e.title, formatWhen(e.date, e.time), e.thumbnailUrl, fraction(e.url, e.durationSeconds), at(e.url)) { ctx -> Playback.playShow(ctx, list, state.downloadedFiles, i) }
        } + prehraj + found).sortedByDescending { it.at }
    }
}

/** Home, Prime style: what you were watching, the newest downloads, then each channel's shows in a row. */
@Composable
fun HomeScreen(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val inProgress = rememberInProgress(state, vm)
    val newest = remember(state.downloadedFiles) { sortByBroadcast(state.downloadedFiles).take(15) }
    val channels = channelsOf(state)
    // "Pokračovať" edit mode (hold a card): cards shake and show ✕; back, a tap elsewhere or an empty row ends it
    var editing by remember { mutableStateOf(false) }
    var rowBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    var listOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    if (inProgress.isEmpty()) editing = false
    androidx.activity.compose.BackHandler(enabled = editing) { editing = false }
    LaunchedEffect(Tab.JOJ in channels) { if (Tab.JOJ in channels && state.jojShows.isEmpty() && !state.jojShowsLoading) vm.loadJojShows() }

    LazyColumn(
        modifier.fillMaxSize()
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
            item { RowHeading("Pokračovať") }
            item {
                LazyRow(
                    Modifier.onGloballyPositioned { rowBounds = it.boundsInRoot() },
                    contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(inProgress, key = { _, p -> p.key }) { i, p ->
                        MediaCard(
                            // poster cards like Prehraj.to's browse rows (120 dp, 2:3)
                            p.picture, p.title, p.subtitle, p.fraction, 120.dp, poster = true,
                            modifier = Modifier.animateItem(),
                            onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); editing = true },
                            jiggle = if (editing) i else null,
                            onRemove = if (editing) ({ PlaybackPositions.hide(context, p.ids) }) else null,
                        ) { if (editing) editing = false else p.play(context) }
                    }
                }
            }
        }
        if (newest.isNotEmpty()) {
            item { RowHeading("Najnovšie stiahnuté") { vm.goTo(com.ta3.downloader.Dest.DOWNLOADED) } }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(newest, key = { it.episodeUrl }) { f ->
                        MediaCard(downloadedThumbnail(f), downloadTitle(f), channelLabel(f).replace(" • ", " · "), null, 240.dp) {
                            vm.openDownloaded(context, f)
                        }
                    }
                }
            }
        }
        channels.forEach { tab ->
            val shows = vm.showsOf(tab, state)
            when {
                shows.isNotEmpty() -> {
                    item(key = "h:${tab.name}") { RowHeading(channelName(tab)) { vm.openChannel(tab) } }
                    item(key = "r:${tab.name}") {
                        val logo = channelLogo(tab, vm)
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(shows, key = { it.name }) { ref ->
                                TileWithText(showPicture(ref, state), logo, ref.title, null, reserve = true, modifier = Modifier.width(200.dp)) { vm.openShow(ref) }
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
                                        .background(MaterialTheme.colorScheme.surface)
                                        .clickable { vm.openChannel(Tab.JOJ); vm.selectJojShow(show) }
                                ) {
                                    coil.compose.AsyncImage(model = show.posterUrl, contentDescription = show.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Row title; with [onMore] it gets an arrow and opens the full list. */
@Composable
fun RowHeading(title: String, onMore: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onMore != null) Modifier.clickable(onClick = onMore) else Modifier)
            .padding(start = 16.dp, end = 8.dp, top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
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
            coil.compose.AsyncImage(model = picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (fraction != null) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.Black.copy(alpha = 0.55f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(fraction).height(3.dp).background(MaterialTheme.colorScheme.primary))
            }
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

private val ACCENTS = Regex("\\p{Mn}+")

/** Lower case without accents, so "spravy" finds "Správy". */
fun fold(s: String): String =
    java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()

/**
 * Search across the app: shows of every channel, JOJ archív shows, downloaded episodes and the episode lists loaded
 * now; films and series go to Prehraj.to.
 */
@Composable
fun SearchScreen(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val q = fold(query.trim())
    val channels = channelsOf(state)
    val shows = remember(q, state.mainTabs, state.allYtChannels) {
        if (q.length < 2) emptyList() else channels.flatMap { vm.showsOf(it, state) }.filter { fold(it.title).contains(q) }
    }
    val jojShows = remember(q, state.jojShows) { if (q.length < 2) emptyList() else state.jojShows.filter { fold(it.title).contains(q) }.take(20) }
    val files = remember(q, state.downloadedFiles) { if (q.length < 2) emptyList() else sortByBroadcast(state.downloadedFiles).filter { fold(it.title).contains(q) }.take(30) }
    val episodes = remember(q, state.episodes, state.stvrEpisodes, state.tyzdenEpisodes, state.ytEpisodes) {
        if (q.length < 2) emptyList()
        else {
            val fileUrls = state.downloadedFiles.map { it.episodeUrl }.toSet()
            loadedLists(state).flatMap { list -> list.mapIndexedNotNull { i, e -> if (e.url !in fileUrls && fold(e.title).contains(q)) Triple(e, list, i) else null } }.take(30)
        }
    }

    Column(modifier.fillMaxSize()) {
        LibraryTitle("Hľadať")
        val focus = remember { FocusRequester() }
        val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        // the screen stays alive after you leave it: focus the box each time it comes on show, drop the keyboard when it goes
        val shown = LocalScreenShown.current
        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
        LaunchedEffect(shown) {
            if (shown && query.isEmpty()) focus.requestFocus()
            if (!shown) { keyboard?.hide(); focusManager.clearFocus() }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { keyboard?.hide(); vm.searchVideos(query.trim()) }),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onBackground),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.weight(1f).focusRequester(focus),
                decorationBox = { inner ->
                    if (query.isEmpty()) Text("Relácie, epizódy, YouTube", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 16.sp, maxLines = 1)
                    inner()
                }
            )
            if (query.isNotEmpty()) Icon(Icons.Default.Close, "Vymazať", tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp).clickable { query = "" })
        }
        // YouTube is asked once the typing pauses (or at once with the keyboard's search key)
        LaunchedEffect(query.trim()) {
            if (query.trim().length >= 2) kotlinx.coroutines.delay(500)
            vm.searchVideos(query.trim())
        }
        val found = state.found
        val nothingHere = shows.isEmpty() && jojShows.isEmpty() && files.isEmpty() && episodes.isEmpty()
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(found.query) { listState.scrollToItem(0) }
        LazyColumn(
            // the keyboard covers the app's bottom bar, whose room is already taken off
            Modifier.consumeWindowInsets(PaddingValues(bottom = LocalBottomBar.current)).imePadding(), state = listState, contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
            if (q.length >= 2) {
                if (shows.isNotEmpty() || jojShows.isNotEmpty()) item { RowHeading("Relácie") }
                items(shows, key = { "s:${it.channel}:${it.name}" }) { ref ->
                    ListRow(showPicture(ref, state), channelLogo(ref.channel, vm), ref.title, channelName(ref.channel)) { vm.openShow(ref) }
                }
                items(jojShows, key = { "j:${it.id}" }) { show ->
                    ListRow(show.posterUrl, null, show.title, channelName(Tab.JOJ)) { vm.openChannel(Tab.JOJ); vm.selectJojShow(show) }
                }
                if (files.isNotEmpty()) item { RowHeading("Stiahnuté") }
                items(files, key = { "f:${it.episodeUrl}" }) { f ->
                    ListRow(downloadedThumbnail(f), null, downloadTitle(f), listOf(channelLabel(f).replace(" • ", " · "), formatWhen(f.date, f.time ?: "")).filter { it.isNotBlank() }.joinToString(" · ")) {
                        vm.openDownloaded(context, f)
                    }
                }
                if (episodes.isNotEmpty()) item { RowHeading("Epizódy") }
                items(episodes, key = { "e:${it.first.url}" }) { (e, list, i) ->
                    ListRow(e.thumbnailUrl, null, e.title, formatWhen(e.date, e.time)) { Playback.playShow(context, list, state.downloadedFiles, i) }
                }
            }
            if (Tab.PREHRAJ in channels && q.length >= 2) item {
                Row(
                    Modifier.fillMaxWidth().clickable {
                        vm.setPrehrajSearchQuery(query.trim()); vm.openChannel(Tab.PREHRAJ); vm.searchPrehraj()
                    }.padding(horizontal = 16.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Movie, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(14.dp))
                    Text("Hľadať „${query.trim()}“ vo filmoch a seriáloch", fontSize = 15.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                }
            }
            // last, as it goes on and on
            if (q.length >= 2) {
                item(key = "h:found") { RowHeading("YouTube") }
                val waiting = found.loading || found.query != query.trim()
                items(found.videos, key = { "v:${it.episode.url}" }) { v ->
                    Box(Modifier.alpha(if (waiting) 0.5f else 1f)) {
                        ListRow(
                            v.episode.thumbnailUrl, null, v.episode.title, v.channel,
                            detail = if (v.live) null else agoInSlovak(v.published),
                            length = if (v.live) "Naživo" else v.episode.durationSeconds.takeIf { it > 0 }?.let { com.ta3.downloader.player.formatTime(it * 1000L) },
                            arrow = false
                        ) { Playback.playFound(context, v, found.videos, state.downloadedFiles) }
                    }
                }
                when {
                    waiting -> if (found.videos.isEmpty()) item(key = "found:wait") { Waiting() }
                    found.error != null -> item(key = "found:error") {
                        Empty(if (found.videos.isEmpty()) "Na YouTube sa nedá hľadať" else "Ďalšie videá sa nenačítali", found.error) {
                            if (found.videos.isEmpty()) vm.searchVideos(query.trim()) else vm.moreVideos()
                        }
                    }
                    found.videos.isEmpty() -> item(key = "found:none") {
                        Text(if (nothingHere) "Nič sa nenašlo" else "Na YouTube sa nič nenašlo", color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 15.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    }
                    found.more -> item(key = "found:more") {
                        LaunchedEffect(found.videos.size) { vm.moreVideos() }
                        Waiting()
                    }
                }
            }
        }
    }
}

@Composable
private fun Waiting() = Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
}
