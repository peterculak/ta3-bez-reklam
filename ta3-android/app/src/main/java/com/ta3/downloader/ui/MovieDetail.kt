package com.ta3.downloader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.*
import com.ta3.downloader.player.pullsPlayer
import com.ta3.downloader.player.PagePlayer
import com.ta3.downloader.player.Playback
import com.ta3.downloader.player.PlaybackPositions

/**
 * A Prehraj.to film or series: first what it is ([FilmPage]), and once something of it is to play, its player.
 * Of the player: the show player's own player on top ([PagePlayer], as on Stiahnuté), with the page's
 * contents in its sheet. A series lists its seasons (pills) and episodes, a film its files, best first ([PrehrajPick]).
 * A tap on a row plays it right there.
 */
@Composable
fun MovieDetailScreen(state: UiState, viewModel: MainViewModel) {
    val item = state.movieDetail ?: return
    val context = LocalContext.current
    val close = { viewModel.closeMovieDetail() }
    // the search that led here may have left the keyboard up: the page covers its field
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(item.id) { focus.clearFocus(); keyboard?.hide() }

    val nowPlaying by Playback.nowPlaying.collectAsState()
    val seriesPrefix = remember(item.id) { Playback.seriesKey(item.id, 0, 0).substringBeforeLast(':') + ":" }
    // what the player loads once the page has it: the series' first season shown, or the film's files
    val ready = if (item.isTv) state.browseEpisodesSeason != 0 && state.browseEpisodes.isNotEmpty()
        else !state.prehrajSearching && state.prehrajSearchResults.isNotEmpty()

    // whether the player has this film or series already (one of its files, an episode): it then stays as it is
    val ours = { c: androidx.media3.session.MediaController ->
        val id = c.currentMediaItem?.mediaId
        if (item.isTv) id?.startsWith(seriesPrefix) == true
        else id != null && Playback.isFilmKey(id) && c.mediaMetadata.title?.toString() == item.title
    }
    // something else playing stops at once, not once this one's files are found
    LaunchedEffect(item.id) { Playback.withController(context) { c -> if (!ours(c)) { if (Playback.started) Playback.stop(context) else c.pause() } } }
    // a film with no file to play: the player lets go of what it had, so the page shows nothing that isn't this film
    val nothing = !item.isTv && !state.prehrajSearching && state.prehrajSearchResults.isEmpty()
    LaunchedEffect(item.id, nothing) {
        if (nothing) Playback.withController(context) { c -> if (!ours(c) && c.mediaItemCount > 0) Playback.stop(context) }
    }

    // what was asked for on the film's page; "Pokračovať" on Home and the small picture of this film skip that page
    var file by remember(item.id) { mutableStateOf<String?>(null) }
    var episode by remember(item.id) { mutableStateOf<Int?>(null) }
    var plays by remember(item.id) { mutableStateOf(state.moviePlay || Playback.controllerOrNull()?.let(ours) == true) }
    if (!plays) FilmPage(item, state, viewModel, close) { f, e -> file = f; episode = e; plays = true }
    else {
        PagePlayer(
            shown = true, bottomInset = 0.dp, loadKey = item.id.takeIf { ready },
            load = { c ->
                // back from its small picture it goes on as it was
                if (ours(c)) { if (state.moviePlay) c.play(); return@PagePlayer }
                val play = true
                if (item.isTv) viewModel.loadSeriesEpisode(context,
                    episode ?: viewModel.seriesStart(item.id, state.browseEpisodesSeason, state.browseEpisodes.map { it.number }.sorted()), play)
                else {
                    // the file watched last (each file keeps its own place), else the best one
                    val last = state.prehrajSearchResults.map { it.pageUrl }
                        .filter { PlaybackPositions.savedAt(context, it) > 0 }.maxByOrNull { PlaybackPositions.savedAt(context, it) }
                    viewModel.loadFilmFile(context, file ?: last, play)
                }
            },
            tabs = false, onLeave = close, emptyPicture = item.heroUrl, isCurrent = ours
        ) { _, _ ->
            Column {
                Heading(item, state)
                if (item.isTv) Seasons(state, viewModel, rememberPills())
                // like the player's episode list: the loaded row comes into view once it is 4th or further down
                val listState = rememberLazyListState()
                val loadedRow = if (item.isTv) state.browseEpisodes.indexOfFirst {
                    Playback.seriesKey(item.id, state.browseEpisodesSeason, it.number) == nowPlaying?.id
                } else state.prehrajSearchResults.indexOfFirst { it.pageUrl == nowPlaying?.id }
                LaunchedEffect(loadedRow) { if (loadedRow >= 3) listState.animateScrollToItem(loadedRow) }
                LazyColumn(
                    state = listState, modifier = Modifier.fillMaxSize().pullsPlayer(listState),
                    contentPadding = PaddingValues(bottom = bottomPadding), userScrollEnabled = !focused
                ) {
                    if (item.isTv) episodes(item, state, nowPlaying?.id, onRetry = { viewModel.openBrowseItem(item) }) { ep ->
                        viewModel.loadSeriesEpisode(context, ep, play = true)
                    }
                    else files(state, nowPlaying?.id, onRetry = viewModel::retryFilmFiles) { url -> viewModel.loadFilmFile(context, url, play = true) }
                }
            }
        }
    }
}

/** The season pills of a series; with the episodes, not before them: they would push them down. */
@Composable
internal fun Seasons(state: UiState, viewModel: MainViewModel, pills: Pills) {
    if (state.browseSeasons.size > 1 && state.browseEpisodes.isNotEmpty()) LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
    ) {
        items(state.browseSeasons, key = { it.number }) { sn ->
            Pill("Séria ${sn.number}", state.browseSelectedSeason == sn.number, { viewModel.selectBrowseSeason(sn.number) }, pills)
        }
    }
}

/** The title, and the year with a film's length (a series' seasons) under it: no plot, as Prime's sheet has none. */
@Composable
private fun Heading(item: TmdbItem, state: UiState) {
    val facts = listOfNotNull(
        item.year.takeIf { it.isNotEmpty() },
        if (item.isTv) state.browseSeasons.size.takeIf { it > 0 }?.let(::seasonCount)
        else state.movieDetails?.runtimeMinutes?.takeIf { it > 0 }?.let { formatDuration(it * 60) }
    ).joinToString(" · ")
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
        Text(item.title, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 2,
            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
        if (facts.isNotEmpty()) Text(facts, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** The shown season's episodes; the previous season stays (dimmed) while the picked one loads. */
internal fun LazyListScope.episodes(item: TmdbItem, state: UiState, playingId: String?, onRetry: () -> Unit, onPlay: (Int) -> Unit) {
    if (state.browseEpisodes.isEmpty()) {
        item {
            if (state.browseError != null) Empty("Epizódy sa nepodarilo načítať", "Skontrolujte pripojenie k internetu a skúste znova.", onRetry)
            else GhostRows(titleLines = 2)
        }
        return
    }
    val pictures = state.browseEpisodes.any { it.stillUrl != null }
    val season = state.browseEpisodesSeason
    val switching = season != state.browseSelectedSeason
    itemsIndexed(state.browseEpisodes, key = { _, ep -> "ep$season-${ep.number}" }) { i, ep ->
        val id = Playback.seriesKey(item.id, season, ep.number)
        val facts = listOfNotNull(
            ep.runtimeMinutes.takeIf { it > 0 }?.let { formatDuration(it * 60) },
            ep.airDate.takeIf { it.isNotBlank() }?.let { formatWhen(it, "") }
        ).joinToString(" · ")
        Box(Modifier.graphicsLayer { alpha = if (switching) 0.4f else 1f }) {
            SheetRow(id, "${ep.number}. " + ep.name.ifBlank { "Epizóda ${ep.number}" }, facts,
                picture = ep.stillUrl, showPicture = pictures, loaderAtOnce = i < GHOST_ROWS, playing = playingId == id,
                lengthMs = ep.runtimeMinutes * 60_000L, onHold = {
                    val code = Playback.codeOf(id)
                    val names = state.movieTitles.ifEmpty { listOf(item.title) }
                    if (!switching) FilmMenu.asked = FilmChoice(
                        listOf("${item.title} $code", ep.name).filter { it.isNotBlank() }.joinToString(" · "), item.heroUrl, onPlay = { onPlay(ep.number) },
                        pages = { PrehrajScraper.episodePages(names.map { "$it $code" }, code, ep.runtimeMinutes) },
                        id = id, item = item, season = season, episode = ep.number)
                }) { if (!switching) onPlay(ep.number) }
        }
    }
}

/** A Prehraj.to file's facts, what decides first: the dubbing and quality, then [length] (unless shown elsewhere) and size. */
internal fun fileFacts(m: PrehrajMovie, length: Boolean = true): String {
    val tags = PrehrajPick.tags(m)
    return listOfNotNull(
        tags.lang.label.takeIf { it.isNotEmpty() },
        tags.height.takeIf { it > 0 }?.let { "${it}p" } ?: "HD".takeIf { tags.hd },
        m.seconds.takeIf { it > 0 && length }?.let { formatDuration(it) },
        m.bytes.takeIf { it > 0 }?.let { formatFileSize(it) }
    ).joinToString(" · ") { it.replace(' ', '\u00A0') }   // a fact never breaks across lines
}

/** The film's files, best first: what tells them apart (length, size, quality, dubbing) under each name. */
internal fun LazyListScope.files(state: UiState, playingId: String?, onRetry: () -> Unit, onPlay: (String) -> Unit) {
    when {
        state.prehrajSearching -> item { GhostRows(titleLines = 1) }
        state.prehrajSearchError != null -> item { Empty("Prehraj.to sa nepodarilo načítať", state.prehrajSearchError, onRetry) }
        state.prehrajSearchResults.isEmpty() -> item {
            // say what was looked for, so a film named differently there makes sense
            val names = state.movieTitles.joinToString(", ") { "„$it“" }
            val year = state.movieDetail?.year?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
            Empty("Na Prehraj.to sme nenašli žiadne video", "Hľadali sme $names$year. " + when (state.prehrajLogin.status) {
                PrehrajLoginStatus.LOGGED_IN -> "Nikto ho tam zatiaľ nenahral."
                PrehrajLoginStatus.FAILED -> "Prihlásenie do Prehraj.to zlyhalo a bez neho mimo Slovenska a Česka nič neukáže. Dôvod je v Nastaveniach."
                else -> "Nikto ho tam zatiaľ nenahral, alebo ho Prehraj.to mimo Slovenska a Česka neukazuje – vtedy pomôže prihlásiť sa v Nastaveniach."
            }, onRetry)
        }
        else -> itemsIndexed(state.prehrajSearchResults, key = { _, m -> m.pageUrl }) { i, m ->
            val facts = fileFacts(m)
            // a file's name says less than its facts: one line for the name, two for the facts
            SheetRow(m.pageUrl, m.title, facts, picture = m.thumbnailUrl.ifBlank { null }, showPicture = true, loaderAtOnce = i < GHOST_ROWS,
                playing = playingId == m.pageUrl, lengthMs = m.seconds * 1000L, titleLines = 1, onHold = {
                    FilmMenu.asked = FilmChoice(state.movieDetail?.title ?: m.title, state.movieDetail?.heroUrl ?: m.thumbnailUrl.ifBlank { null },
                        onPlay = { onPlay(m.pageUrl) }, pages = { listOf(m.pageUrl) }, id = m.pageUrl, item = state.movieDetail)
                }) { onPlay(m.pageUrl) }
        }
    }
}

private const val GHOST_ROWS = 3

/** The places of the first rows ([SheetRow]) while they are looked up, with a loader where each picture will be. */
@Composable
private fun GhostRows(titleLines: Int) = Column {
    repeat(GHOST_ROWS) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
            PictureLoader(Modifier.fillMaxWidth(0.42f).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                repeat(titleLines) { GhostLine(20.sp, if (it == 0) 0.95f else 0.5f) }
                Spacer(Modifier.height(4.dp))
                repeat(3 - titleLines) { GhostLine(16.sp, if (it == 0) 0.8f else 0.5f) }
            }
        }
    }
}

/** Nothing to list: what happened in a line, why underneath, and a way to try again (null: trying again won't help). */
@Composable
internal fun Empty(title: String, text: String, onRetry: (() -> Unit)?) = Column(Modifier.fillMaxWidth().padding(20.dp)) {
    Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
    Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp))
    if (onRetry != null) androidx.compose.material3.OutlinedButton(onClick = onRetry, modifier = Modifier.padding(top = 14.dp)) { Text("Skúsiť znova") }
}

/**
 * A row of the sheet, an episode or a file: its picture on the left (with the watched-so-far line, ✓ when watched,
 * ▶ when playing) and the title and facts beside it; without pictures (a season of none), the same without one.
 * Every row is one height (three lines: two of title and the facts, or one and two), so switching seasons moves nothing.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SheetRow(
    id: String, title: String, facts: String, picture: String?, showPicture: Boolean, playing: Boolean, lengthMs: Long,
    titleLines: Int = 2, loaderAtOnce: Boolean = false, onHold: () -> Unit, onClick: () -> Unit
) {
    val context = LocalContext.current
    val changes by PlaybackPositions.changes.collectAsState()
    val finished = remember(changes, id) { PlaybackPositions.isFinished(context, id) }
    val resumeMs = remember(changes, id) { PlaybackPositions.resumeAt(context, id) }
    val totalMs = lengthMs.takeIf { it > 0 } ?: remember(changes, id) { PlaybackPositions.lengthOf(context, id) }
    val progress = if (resumeMs > 0 && totalMs > 0 && !finished) (resumeMs.toFloat() / totalMs).coerceIn(0f, 1f) else null

    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onHold)
            .background(if (playing) accent.copy(alpha = 0.10f) else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            if (showPicture) {
                Box(Modifier.fillMaxWidth(0.42f).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    if (picture != null) Picture(picture, Modifier.fillMaxSize(), loaderAtOnce = loaderAtOnce)
                    else Icon(Icons.Outlined.Movie, null, tint = muted.copy(alpha = 0.5f), modifier = Modifier.align(Alignment.Center).size(28.dp))
                    if (playing) Icon(
                        Icons.Filled.GraphicEq, null, tint = Color.White,
                        modifier = Modifier.align(Alignment.Center).size(32.dp).clip(CircleShape).background(accent).padding(4.dp)
                    )
                    if (finished && !playing) Icon(
                        Icons.Filled.Check, "Pozreté", tint = Color.White,
                        modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp).clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.65f)).padding(3.dp)
                    )
                    if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomStart).fillMaxWidth(), onPicture = true)
                }
                Spacer(Modifier.width(12.dp))
            }
            Box(Modifier.weight(1f)) {
                // invisible stand-in for the tallest content: the Box takes its height whatever the font scale
                Column(Modifier.graphicsLayer { alpha = 0f }) {
                    Text(" ", fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, minLines = titleLines)
                    Spacer(Modifier.height(4.dp))
                    Text(" ", fontSize = 12.sp, lineHeight = 16.sp, minLines = 3 - titleLines)
                }
                Column {
                    Text(
                        title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, maxLines = titleLines,
                        overflow = TextOverflow.Ellipsis, color = if (playing) accent else MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(4.dp))
                    // without a picture, "watched" joins the facts
                    val line = listOfNotNull(facts.takeIf { it.isNotEmpty() }, "Pozreté".takeIf { finished && !showPicture }).joinToString(" · ")
                    Text(line.ifEmpty { " " }, fontSize = 12.sp, lineHeight = 16.sp, color = muted, maxLines = 3 - titleLines, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (!showPicture) {
            Spacer(Modifier.height(6.dp))
            if (progress != null) ProgressLine(progress, Modifier.fillMaxWidth(0.5f)) else Spacer(Modifier.height(3.dp))
        }
    }
}
