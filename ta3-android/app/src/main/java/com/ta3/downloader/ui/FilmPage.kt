package com.ta3.downloader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.*
import com.ta3.downloader.player.Playback
import com.ta3.downloader.player.PlaybackPositions
import com.ta3.downloader.player.Trailer
import com.ta3.downloader.player.TrailerPicture
import com.ta3.downloader.player.TrailerPlays
import kotlinx.coroutines.launch

/** Whether a film's page lies over the tab: nothing plays by itself under it. */
internal object FilmPage { var open by mutableStateOf(false) }

/**
 * What a Prehraj.to film or series is, before it plays: its trailer, what it is about, who plays in it, and its files or
 * episodes. [onPlay]: play a file (its page) or an episode (its number); null: where it was left, else the best file.
 */
@Composable
internal fun FilmPage(item: TmdbItem, state: UiState, viewModel: MainViewModel, onClose: () -> Unit, onPlay: (file: String?, episode: Int?) -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    DisposableEffect(Unit) { FilmPage.open = true; onDispose { FilmPage.open = false } }
    LaunchedEffect(Unit) { BottomTabs.show() }
    val details = state.movieDetails
    val trailer = remember(item.id) { Trailer() }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val about = details?.overview?.ifBlank { null } ?: item.overview.ifBlank { null }
    // where the description is on the page, and how high the trailer above it
    var textAt by remember { mutableStateOf(0f..0f) }
    var heroHeight by remember { mutableIntStateOf(0) }
    val panel = remember(item.id) {
        AboutPanel(scope) {
            val row = (list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "about" }?.offset ?: heroHeight) - heroHeight
            (row + textAt.start)..(row + textAt.endInclusive)
        }
    }
    val under = rememberBackdrop()
    TrailerPlays(details?.trailers.orEmpty(), trailer)
    val pills = rememberPills()
    val come = remember { Animatable(0f) }
    LaunchedEffect(Unit) { come.animateTo(1f, Motion.enter()) }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = come.value; translationY = (1f - come.value) * 16.dp.toPx() }.background(MaterialTheme.colorScheme.background)) {
        LazyColumn(Modifier.fillMaxSize().seenByGlass(under), list, userScrollEnabled = !panel.there, contentPadding = PaddingValues(bottom = LocalBottomBar.current + 24.dp)) {
            item(key = "hero") {
                Box(Modifier.onSizeChanged { heroHeight = it.height }) {
                    ShowHero(item.heroUrl, "prehraj", onBack = if (Look.glass) null else onClose, aspect = 1.55f, video = { TrailerPicture(details?.trailers.orEmpty(), trailer) })
                    if (trailer.showing && !Look.glass) IconButton(
                        onClick = { trailer.sound = !trailer.sound },
                        modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp).clip(CircleShape).background(Color(0x99000000))
                    ) {
                        Icon(if (trailer.sound) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            if (trailer.sound) "Vypnúť zvuk" else "Zapnúť zvuk", tint = Color.White)
                    }
                }
            }
            item(key = "head") { Head(item, state) }
            item(key = "play") { Play(item, state, viewModel, onPlay) }
            item(key = "about") {
                val under = with(LocalDensity.current) { 12.dp.toPx() }   // the description's own space below
                Box(Modifier.onGloballyPositioned { textAt = 0f..(it.size.height - under) }) {
                    ShowDescription(about, pending = about == null && details == null, onOpen = {
                        panel.open()
                        // the trailer comes into view above it
                        scope.launch { list.animateScrollToItem(0) }
                    })
                }
            }
            if (details != null && details.cast.isNotEmpty()) item(key = "cast") { Cast(details.cast) }
            if (item.isTv) {
                item(key = "seasons") { Title("Epizódy"); Seasons(state, viewModel, pills) }
                episodes(item, state, null, onRetry = { viewModel.openBrowseItem(item) }) { onPlay(null, it) }
            } else {
                item(key = "files") { Title("Súbory na Prehraj.to") }
                files(state, null, onRetry = viewModel::retryFilmFiles) { onPlay(it, null) }
            }
            item(key = "source") {
                Text("Údaje a obrázky: TMDB · upútavky: YouTube", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp))
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalPageGlass provides under) {
        if (Look.glass) {
            // behind the clock and the buttons once the picture has gone up under them
            val bar = WindowInsets.statusBars.getTop(LocalDensity.current) + with(LocalDensity.current) { 48.dp.roundToPx() }
            HeaderBand(under, { bar }, alpha = {
                val left = if (list.firstVisibleItemIndex > 0) 0f else (heroHeight - list.firstVisibleItemScrollOffset - bar).toFloat()
                (1f - left / bar).coerceIn(0f, 1f)
            })
            val top = Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 2.dp)
            HeaderGroup(top) { GlassIcon(Icons.AutoMirrored.Filled.ArrowBack, "Späť", size = 44.dp, onClick = onClose) }
            if (trailer.showing) HeaderGroup(top.align(Alignment.TopEnd)) {
                GlassIcon(if (trailer.sound) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff, if (trailer.sound) "Vypnúť zvuk" else "Zapnúť zvuk", size = 44.dp) { trailer.sound = !trailer.sound }
            }
        }
        AboutPanelView(panel, if (item.isTv) "O seriáli" else "O filme", details?.tagline.orEmpty(), about.orEmpty(),
            Modifier.padding(top = with(LocalDensity.current) { heroHeight.toDp() }))
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp))

/** The title, and two grey lines: year, length and rating; genres. The lines keep their places while they load. */
@Composable
private fun Head(item: TmdbItem, state: UiState) {
    val d = state.movieDetails
    val seasons = state.browseSeasons.size
    val facts = listOfNotNull(
        item.year.takeIf { it.isNotEmpty() },
        if (item.isTv) seasons.takeIf { it > 0 }?.let(::seasonCount) else d?.runtimeMinutes?.takeIf { it > 0 }?.let { formatDuration(it * 60) },
        item.rating.takeIf { it > 0 }?.let { "★ " + "%.1f".format(java.util.Locale("sk"), it) }
    ).joinToString(" · ")
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 14.dp)) {
        Text(item.title, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(4.dp))
        Text(facts.ifEmpty { " " }, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        if (d == null) GhostLine(18.sp, 0.5f)
        else if (d.genres.isNotEmpty()) Text(d.genres.joinToString(", "), fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "1 séria", "3 série", "8 sérií" */
internal fun seasonCount(n: Int) = "$n " + when (n) { 1 -> "séria"; in 2..4 -> "série"; else -> "sérií" }

@Composable
private fun Play(item: TmdbItem, state: UiState, viewModel: MainViewModel, onPlay: (String?, Int?) -> Unit) {
    val context = LocalContext.current
    val changes by PlaybackPositions.changes.collectAsState()
    val numbers = state.browseEpisodes.map { it.number }.sorted()
    val season = state.browseEpisodesSeason
    val start = remember(changes, item.id, season, numbers) { if (item.isTv && numbers.isNotEmpty()) viewModel.seriesStart(item.id, season, numbers) else null }
    val on = remember(changes, start, state.prehrajSearchResults) {
        if (item.isTv) start != null && PlaybackPositions.resumeAt(context, Playback.seriesKey(item.id, season, start)) > 0
        else state.prehrajSearchResults.any { PlaybackPositions.resumeAt(context, it.pageUrl) > 0 }
    }
    // a film can be asked for while its files are still looked up: its player waits for them
    val can = if (item.isTv) start != null else state.prehrajSearching || state.prehrajSearchResults.isNotEmpty()
    PillButton(
        (if (on) "Pokračovať" else "Prehrať") + (start?.let { " S$season E$it" } ?: ""), Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp), enabled = can,
        icon = { Icon(YtIcons.Play, null, tint = Color.Black, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
    ) { onPlay(null, start) }
}

@Composable
private fun Cast(cast: List<TmdbPerson>) {
    Title("Hrajú")
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 12.dp)) {
        items(cast) { p ->
            Column(Modifier.width(80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    if (p.photoUrl != null) Picture(p.photoUrl, Modifier.fillMaxSize())
                    else Icon(YtIcons.Person, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), modifier = Modifier.size(30.dp))
                }
                Text(p.name, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(top = 6.dp))
                if (p.role.isNotBlank()) Text(p.role, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
