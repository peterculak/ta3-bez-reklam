package com.ta3.downloader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.ActiveDownload
import com.ta3.downloader.DownloadStatus
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.Episode
import com.ta3.downloader.UiState
import com.ta3.downloader.player.Playback
import com.ta3.downloader.player.PlaybackPositions
import com.ta3.downloader.player.Pictures

/**
 * A show's page (Prime Video style): the newest episode's picture edge to edge with the show's name, a big button
 * that plays the newest episode and carries on into older ones, then the episodes as compact rows (date, time,
 * length, watched/continue, download). Tapping a row plays from there; episodes not downloaded stream online.
 */
@Composable
fun ShowPage(
    listKey: String,
    showName: String,
    title: String,
    channel: String,
    episodes: List<Episode>,
    state: UiState,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    onDownload: (Episode) -> Unit,
    onCancelDownload: (String) -> Unit,
    modifier: Modifier = Modifier,
    chips: @Composable () -> Unit = {}
) {
    val sorted = remember(episodes) { sortNewestFirst(episodes) }
    val showPictures = rememberPicturesDiffer(sorted)
    Column(modifier.fillMaxSize()) {
        chips()
        LazyColumn(
            state = LocalScroll.current.list(listKey),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 120.dp)
        ) {
            item(key = "hero") { ShowHero(showName, title, channel, sorted.firstOrNull { it.thumbnailUrl != null }?.thumbnailUrl, sorted.size.takeIf { !loading }) }
            when {
                loading -> item(key = "loading") {
                    Column {
                        ShowSearch(query, onQuery)
                        Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                error != null -> item(key = "error") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        ShowSearch(query, onQuery)
                        Spacer(Modifier.height(32.dp))
                        Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(error, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onRetry) { Text("Opakovať") }
                    }
                }
                else -> showEpisodes(sorted, state, showPictures, onDownload, onCancelDownload) {
                    item(key = "search") { ShowSearch(query, onQuery) }
                }
            }
        }
    }
}

/**
 * The play button and episode rows of a show, for any list that shows one (tabs, JOJ show page).
 * [episodes] must already be in play order (newest first).
 */
fun LazyListScope.showEpisodes(
    episodes: List<Episode>,
    state: UiState,
    showPictures: Boolean,
    onDownload: ((Episode) -> Unit)?,
    onCancelDownload: (String) -> Unit,
    background: Color? = null,
    onShare: ((Episode) -> Unit)? = null,
    belowPlay: LazyListScope.() -> Unit = {}
) {
    if (episodes.isEmpty()) {
        belowPlay()
        item(key = "empty") {
            Text("Žiadne epizódy", color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().then(background?.let { Modifier.background(it) } ?: Modifier).padding(24.dp))
        }
        return
    }
    item(key = "play") {
        val context = LocalContext.current
        val changes by PlaybackPositions.changes.collectAsState()
        val newest = episodes.first()
        val file = state.downloadedFiles.firstOrNull { it.episodeUrl == newest.url }
        val inProgress = remember(changes, newest, file) {
            Playback.idsOf(newest, file).any { PlaybackPositions.resumeAt(context, it) > 0 }
        }
        Box(Modifier.fillMaxWidth().then(background?.let { Modifier.background(it) } ?: Modifier).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Button(
                onClick = { Playback.playShow(context, episodes, state.downloadedFiles, 0) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (inProgress) "Pokračovať v najnovšej" else "Prehrať najnovšiu", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    belowPlay()
    item(key = "rows-header") {
        Text(
            "Epizódy (${episodes.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.fillMaxWidth().then(background?.let { Modifier.background(it) } ?: Modifier)
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
        )
    }
    itemsIndexed(episodes, key = { _, e -> e.url }) { i, episode ->
        val context = LocalContext.current
        ShowEpisodeRow(
            episode = episode,
            file = state.downloadedFiles.firstOrNull { it.episodeUrl == episode.url },
            active = state.activeDownloads[episode.url],
            showPicture = showPictures,
            onPlay = { Playback.playShow(context, episodes, state.downloadedFiles, i) },
            onDownload = onDownload?.let { { it(episode) } },
            onCancel = { onCancelDownload(episode.url) },
            onLongPress = onShare?.let { { it(episode) } },
            modifier = background?.let { Modifier.background(it) } ?: Modifier
        )
    }
}

/** Newest broadcast first: date, then time where the source gives one; same-day entries keep the source's order. */
fun sortNewestFirst(episodes: List<Episode>): List<Episode> =
    episodes.sortedWith(compareByDescending<Episode> { it.date }.thenByDescending { it.time })

/** Whether the episodes' pictures differ (else they are one show template and only take space). Cached per list. */
@Composable
fun rememberPicturesDiffer(episodes: List<Episode>): Boolean {
    val context = LocalContext.current
    val uris = remember(episodes) { episodes.mapNotNull { it.thumbnailUrl }.distinct().take(6).map(android.net.Uri::parse) }
    val key = uris.joinToString("|")
    val known = picturesDifferCache[key]
    val result by produceState(known ?: false, key) {
        if (known == null) value = Pictures.differ(context, uris).also { picturesDifferCache[key] = it }
    }
    return result
}

private val picturesDifferCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

@Composable
private fun ShowHero(showName: String, title: String, channel: String, picture: String?, count: Int?) {
    val bg = MaterialTheme.colorScheme.background
    Column {
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(MaterialTheme.colorScheme.surfaceVariant)) {
        key(picture) {
            if (picture != null) {
                coil.compose.AsyncImage(
                    model = picture, contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                )
            } else {
                // no picture: the channel's logo, centred
                val logo = remember(showName) { com.ta3.downloader.ChannelLogos.fixedLogo(showName) }
                val mod = Modifier.align(Alignment.Center).height(56.dp).clip(RoundedCornerShape(10.dp))
                when (logo) {
                    is Int -> androidx.compose.foundation.Image(
                        androidx.compose.ui.res.painterResource(logo), null, contentScale = ContentScale.Fit, modifier = mod
                    )
                    is String -> coil.compose.AsyncImage(model = logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = mod.aspectRatio(1f))
                }
            }
        }
        // only a soft fade into the page: news pictures carry captions at the bottom, so no text goes over them
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.75f to Color.Transparent, 1f to bg)))
    }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)) {
            Text(title, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground)
            Text(
                listOfNotNull(channel.takeIf { it.isNotBlank() }, count?.let { "$it " + when (it) { 1 -> "epizóda"; in 2..4 -> "epizódy"; else -> "epizód" } }).joinToString(" · "),
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ShowSearch(query: String, onQuery: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query, onValueChange = onQuery, singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onBackground),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                if (query.isEmpty()) Text("Hľadať epizódy...", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                inner()
            }
        )
        if (query.isNotEmpty()) {
            Icon(Icons.Default.Close, "Vymazať", tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp).clickable { onQuery("") })
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ShowEpisodeRow(
    episode: Episode,
    file: DownloadedFile?,
    active: ActiveDownload?,
    showPicture: Boolean,
    onPlay: () -> Unit,
    onDownload: (() -> Unit)?,
    onCancel: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val changes by PlaybackPositions.changes.collectAsState()
    val nowPlaying by Playback.nowPlaying.collectAsState()
    val ids = remember(episode, file) { Playback.idsOf(episode, file) }
    val playing = nowPlaying?.id in ids
    val finished = remember(changes, ids) { ids.any { PlaybackPositions.isFinished(context, it) } }
    val resumeMs = remember(changes, ids) { ids.maxOf { PlaybackPositions.resumeAt(context, it) } }
    val seconds by produceState(episode.durationSeconds.takeIf { it > 0 }, file?.localPath) {
        if (value == null && file != null) value = MediaDuration.of(file.localPath, file.fileSizeBytes)
    }
    val accent = MaterialTheme.colorScheme.primary

    val status = when {
        playing -> "Prehráva sa"
        finished -> "Pozreté"
        resumeMs > 0 -> "Pokračovať od ${formatClock(resumeMs)}"
        else -> null
    }
    val whenText = listOf(episode.date, episode.time.ifBlank { file?.time ?: "" }).filter { it.isNotBlank() }.joinToString(" ")
    val lengthText = seconds?.let { formatDuration(it) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val title: @Composable (Int) -> Unit = { lines ->
        Text(
            episode.title, fontSize = 15.sp, lineHeight = 20.sp, maxLines = lines,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            fontWeight = if (playing) FontWeight.Bold else FontWeight.SemiBold,
            color = if (playing) accent else MaterialTheme.colorScheme.onBackground
        )
    }
    val rowModifier = modifier
        .fillMaxWidth()
        .combinedClickable(onClick = onPlay, onLongClick = onLongPress)
        .background(if (playing) accent.copy(alpha = 0.12f) else Color.Transparent)

    if (showPicture) {
        // Prime style: picture with the facts beside it, the title underneath at full width
        Column(rowModifier.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(140.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    coil.compose.AsyncImage(
                        model = episode.thumbnailUrl, contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                    )
                    // how far it was watched: a thin bar along the bottom of the picture
                    val total = seconds?.let { it * 1000L } ?: remember(changes, ids) { ids.maxOf { PlaybackPositions.lengthOf(context, it) } }
                    if (resumeMs > 0 && total > 0) {
                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.Black.copy(alpha = 0.5f)))
                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth((resumeMs.toFloat() / total).coerceIn(0f, 1f)).height(3.dp).background(accent))
                    }
                    if (playing) {
                        Icon(Icons.Filled.PlayArrow, null, tint = Color.White,
                            modifier = Modifier.align(Alignment.Center).size(32.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.5f)))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (whenText.isNotBlank()) Text(whenText, fontSize = 13.sp, lineHeight = 17.sp, color = muted, maxLines = 1)
                    if (lengthText != null) Text(lengthText, fontSize = 13.sp, lineHeight = 17.sp, color = muted, maxLines = 1)
                    if (status != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (finished && !playing) {
                                Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(status, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1,
                                color = if (playing) accent else if (finished) MaterialTheme.colorScheme.secondary else muted)
                        }
                    }
                }
                DownloadState(file != null, active, onDownload, onCancel)
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.padding(end = 12.dp)) { title(3) }
        }
    } else {
        Row(rowModifier.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            // the mark sits beside the title's first line, not floating mid-row
            Box(Modifier.width(28.dp).align(Alignment.Top).padding(top = 1.dp), contentAlignment = Alignment.CenterStart) {
                when {
                    playing -> Icon(Icons.Filled.PlayArrow, null, tint = accent, modifier = Modifier.size(22.dp))
                    finished -> Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                title(3)
                Spacer(Modifier.height(2.dp))
                Text(
                    listOfNotNull(whenText.takeIf { it.isNotBlank() }, lengthText).joinToString(" · "),
                    fontSize = 13.sp, lineHeight = 17.sp, color = muted, maxLines = 1
                )
                // status on its own line, so it never wraps mid-sentence after a dangling "·"
                if (status != null) {
                    Text(status, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1,
                        color = if (playing) accent else if (finished) MaterialTheme.colorScheme.secondary else muted)
                }
            }
            DownloadState(file != null, active, onDownload, onCancel)
        }
    }
}

/** Right edge of a row: download, its progress (tap to cancel), or a mark that it is downloaded. */
@Composable
private fun DownloadState(downloaded: Boolean, active: ActiveDownload?, onDownload: (() -> Unit)?, onCancel: () -> Unit) {
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        when {
            active != null && active.status != DownloadStatus.DONE && active.status != DownloadStatus.FAILED ->
                IconButton(onClick = onCancel) {
                    if (active.status == DownloadStatus.DOWNLOADING) {
                        CircularProgressIndicator(progress = { active.progress }, modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant)
                    } else {
                        CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                    }
                    Icon(Icons.Default.Close, "Zrušiť sťahovanie", modifier = Modifier.size(12.dp))
                }
            downloaded || active?.status == DownloadStatus.DONE ->
                // quiet: downloaded is a fact, not news; green is kept for "watched"
                Icon(Icons.Filled.DownloadDone, "Stiahnuté", tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.size(20.dp))
            onDownload != null ->
                IconButton(onClick = onDownload) {
                    Icon(Icons.Outlined.Download, "Stiahnuť",
                        tint = if (active?.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
        }
    }
}

/** "12:34" / "1:02:03" */
private fun formatClock(ms: Long): String {
    val s = (ms / 1000).toInt()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
