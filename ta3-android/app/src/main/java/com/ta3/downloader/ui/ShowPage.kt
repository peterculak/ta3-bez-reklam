package com.ta3.downloader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.util.lerp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.ActiveDownload
import com.ta3.downloader.DownloadStatus
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.Episode
import com.ta3.downloader.UiState
import com.ta3.downloader.player.Playback
import com.ta3.downloader.player.CardSigns
import com.ta3.downloader.player.cardGround
import com.ta3.downloader.player.underFinger
import com.ta3.downloader.player.PageCards
import com.ta3.downloader.player.isVideo
import com.ta3.downloader.player.cardPicture
import com.ta3.downloader.player.cardsPage
import com.ta3.downloader.player.rememberPageCards
import com.ta3.downloader.player.PlaybackPositions
import com.ta3.downloader.player.Pictures

/*
 * Show page, Prime Video style:
 *   (JOJ archív: picture, no text on it) · show name · one grey line · Play button that says what it plays ·
 *   "Epizódy" with a search icon · episode cards, the same for every show.
 * Sizes are chosen for a large system font scale and long Slovak news titles.
 */

private val TitleSize = 15.sp
private val TitleLine = 20.sp
private val MetaSize = 12.sp
private val MetaLine = 16.sp

/** A show's page inside a tab (TA3, STVR, .týždeň, YouTube, JOJ24). Tapping a row plays from there. */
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
    onBack: () -> Unit = {},
    /** The channel's, beside the name, as on the channel's page. */
    logo: Any? = null,
    /** Whether the show is subscribed to (auto-downloaded); null hides the subscribe button. */
    subscribed: Boolean? = null,
    onSubscribe: (() -> Unit)? = null,
    /** More of the show's episodes wait beyond these (the archive walks the list a page at a time). */
    hasMoreEpisodes: Boolean = false,
    loadingMoreEpisodes: Boolean = false,
    onLoadMoreEpisodes: (() -> Unit)? = null
) {
    // while another show's list is still loading, the old show's episodes are still in the state: don't show them
    @Suppress("NAME_SHADOWING")
    val episodes = if (loading && episodes.firstOrNull()?.let { it.showName != showName } == true) emptyList() else episodes
    val sorted = remember(episodes) { sortNewestFirst(episodes) }
    val listState = LocalScroll.current.list(listKey)
    val cards = rememberPageCards(listState)
    var waited by remember(showName) { mutableStateOf(false) }
    if (loading && episodes.isEmpty() && !waited) waited = true
    // the tile's picture; a newer one that comes with the list waits for the next visit
    val kept = remember(showName) { mutableStateOf<String?>(null) }
    val picture = kept.value ?: (state.showPictures[showName] ?: sorted.firstNotNullOfOrNull { it.thumbnailUrl })?.also { kept.value = it }
    cards.topPicture = picture
    val newest = rememberNewest(showName, sorted)
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().cardsPage(cards),
            contentPadding = PaddingValues(bottom = 120.dp)
        ) {
            item(key = "hero") { ShowHero(picture, logoFor = showName, pending = loading && episodes.isEmpty()) { ShowHighlights(showName, newest, state, cards) } }
            item(key = "head") {
                val meta = listOfNotNull(channel.takeIf { it.isNotBlank() }, if (loading && episodes.isEmpty()) null else episodeCount(episodes.size)).joinToString(" · ")
                Box(Modifier.padding(horizontal = 16.dp)) {
                    LogoHeading(logo, title, meta, trailing = {
                        if (subscribed != null && onSubscribe != null) SubscribeIconButton(subscribed, onSubscribe)
                    })
                }
            }
            when {
                loading && episodes.isEmpty() -> episodesLoading()
                error != null && episodes.isEmpty() -> item(key = "error") {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(error, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onRetry) { Text("Opakovať") }
                    }
                }
                else -> {
                    showEpisodes(
                        sorted, state, cards, showTitle = title, afterLoading = waited,
                        onDownload = onDownload, onCancelDownload = onCancelDownload,
                        search = EpisodeSearch(query, onQuery)
                    )
                    if (onLoadMoreEpisodes != null && hasMoreEpisodes && episodes.isNotEmpty()) {
                        item(key = "more") {
                            LaunchedEffect(episodes.size) { onLoadMoreEpisodes() }
                            if (loadingMoreEpisodes) {
                                Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
        val scrolled by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
        BackOnPicture(scrolled, title, onBack)
    }
}

/** The newest of a [show]'s episodes as its page opened; a search or another season doesn't change it. */
@Composable
internal fun rememberNewest(show: Any, sorted: List<Episode>): Episode? {
    val kept = remember(show) { mutableStateOf<Episode?>(null) }
    return kept.value ?: sorted.firstOrNull()?.also { kept.value = it }
}

/** Pieces of the episode the play button plays, in the picture on top, as on a channel's page. A podcast has none. */
@Composable
internal fun ShowHighlights(show: Any, newest: Episode?, state: UiState, cards: PageCards) {
    if (newest == null || com.ta3.downloader.player.isPodcast(newest)) return
    com.ta3.downloader.player.HeroVideo(show, cards, state.downloadedFiles.firstOrNull { it.episodeUrl == newest.url }) { newest }
}

/** The search box behind the "Epizódy" heading's icon. */
class EpisodeSearch(val query: String, val onQuery: (String) -> Unit)

/** "1 epizóda", "3 epizódy", "20 epizód" */
fun episodeCount(n: Int): String = "$n " + when (n) { 1 -> "epizóda"; in 2..4 -> "epizódy"; else -> "epizód" }

/**
 * The play button, the "Epizódy" heading and the episode rows of a show, for any list that shows one (tabs, JOJ show
 * page). [episodes] must already be in play order (newest first). [showTitle] is dropped from the front of titles.
 * [afterLoading]: it takes the place of [episodesLoading], whose loaders the first pictures carry on.
 * [cards]: the page's; the one properly in view plays silently.
 */
internal fun LazyListScope.showEpisodes(
    episodes: List<Episode>,
    state: UiState,
    cards: PageCards,
    showTitle: String,
    onDownload: ((Episode) -> Unit)?,
    onCancelDownload: (String) -> Unit,
    onShare: ((Episode) -> Unit)? = null,
    search: EpisodeSearch? = null,
    afterLoading: Boolean = false,
    belowPlay: LazyListScope.() -> Unit = {}
) {
    // while searching, the list is the matches; the play button still plays the show from its newest
    if (episodes.isEmpty() && search?.query.isNullOrEmpty()) {
        belowPlay()
        item(key = "empty") {
            Text("Žiadne epizódy", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(24.dp))
        }
        return
    }
    if (episodes.isNotEmpty() && search?.query.isNullOrEmpty()) item(key = "play") { PlayNewest(episodes, state) }
    belowPlay()
    item(key = "rows-header") { EpisodesHeading(search) }
    if (episodes.isEmpty()) {
        item(key = "no-match") {
            Text("Nič sa nenašlo", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp))
        }
        return
    }
    val pictures = episodes.groupingBy { it.thumbnailUrl }.eachCount()
    itemsIndexed(episodes, key = { _, e -> e.url }) { i, episode ->
        val context = LocalContext.current
        ShowEpisodeRow(
            episode = episode,
            title = remember(episode.title, showTitle) { episodeTitle(episode.title, showTitle) },
            file = state.downloadedFiles.firstOrNull { it.episodeUrl == episode.url },
            active = state.activeDownloads[episode.url],
            cards = cards,
            loaderAtOnce = afterLoading && i < 2,
            pictureAgain = (pictures[episode.thumbnailUrl] ?: 0) > 1,
            onPlay = { at, address ->
                // with a small player in the corner the episode plays in it, and the page stays; the one in it already gets big
                val file = state.downloadedFiles.firstOrNull { it.episodeUrl == episode.url }
                val small = com.ta3.downloader.player.PlayerStage.floats && Playback.nowPlaying.value?.id !in Playback.idsOf(episode, file)
                Playback.playShow(context, episodes, state.downloadedFiles, i, at, address, open = !small)
            },
            onDownload = onDownload?.let { { it(episode) } },
            onCancel = { onCancelDownload(episode.url) },
            onLongPress = onShare?.let { { it(episode) } }
        )
    }
}

/**
 * Newest broadcast first: date, then time. A day on which some time is missing (YouTube gives one only to videos
 * played or downloaded) keeps the source's order.
 */
fun sortNewestFirst(episodes: List<Episode>): List<Episode> {
    val partly = episodes.filter { it.time.isBlank() }.map { it.date }.toSet()
    return episodes.sortedWith(compareByDescending<Episode> { it.date }.thenByDescending { if (it.date in partly) "" else it.time })
}

/**
 * Whether the episodes' [pictures] differ (else they are one show template and only take space). Kept per [show], so a
 * page has its final layout from the first frame; null while it isn't known (a show opened for the first time). What is
 * shown doesn't change while the page is open: a new verdict counts from the next visit. [some]: there are episodes.
 * [assume]: what to go by the first time instead of waiting (never null then).
 */
@Composable
fun rememberPicturesDiffer(show: String, pictures: List<String>, some: Boolean, assume: Boolean? = null): Boolean? {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("pictures_differ", android.content.Context.MODE_PRIVATE) }
    var verdict by remember(show) { mutableStateOf(if (prefs.contains(show)) prefs.getBoolean(show, false) else null) }
    val uris = remember(pictures) { pictures.distinct().take(6) }
    LaunchedEffect(show, uris) {
        if (uris.size < 2) { if (some && verdict == null) verdict = false; return@LaunchedEffect }
        val key = uris.joinToString("|")
        val now = picturesDifferCache[key] ?: Pictures.differ(context, uris.map(android.net.Uri::parse))?.also {
            picturesDifferCache[key] = it
            prefs.edit().putBoolean(show, it).apply()
        }
        if (verdict == null) verdict = assume ?: now ?: false
    }
    return verdict ?: if (some && uris.size < 2) false else assume
}

private val picturesDifferCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

/**
 * Edge-to-edge 16:9 picture with a soft fade into the page and nothing written on it (news pictures carry their own
 * captions). Without a picture, the channel's logo, or a loader while its address is still looked up ([pending]). A
 * round back button sits on it when [onBack] is given. [standIn]: the picture of the tile that grew into it, which stays
 * until this one is there. [video]: lies on it.
 */
@Composable
fun ShowHero(picture: String?, logoFor: String, onBack: (() -> Unit)? = null, aspect: Float = 16f / 9f, pending: Boolean = false, standIn: String? = null, video: @Composable () -> Unit = {}) {
    val bg = MaterialTheme.colorScheme.background
    val waited = remember { pending && picture == null }
    Box(Modifier.fillMaxWidth().aspectRatio(aspect)) {
        Box(Modifier.fillMaxSize().pagePicture().background(MaterialTheme.colorScheme.surface)) {
        key(picture) {
            if (picture != null) {
                Picture(picture, Modifier.fillMaxSize(), loaderAtOnce = waited, standIn = standIn)
            } else if (standIn != null && (pending || waited)) {
                Picture(standIn, Modifier.fillMaxSize())
            } else if (pending) {
                PictureLoader(Modifier.fillMaxSize())
            } else {
                val logo = remember(logoFor) { com.ta3.downloader.ChannelLogos.fixedLogo(logoFor) }
                val mod = Modifier.align(Alignment.Center).height(56.dp).clip(RoundedCornerShape(10.dp))
                when (logo) {
                    is Int -> androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(logo), null, contentScale = ContentScale.Fit, modifier = mod)
                    is String -> Picture(logo, mod.aspectRatio(1f), contentScale = ContentScale.Fit)
                }
            }
        }
        video()
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.8f to Color.Transparent, 1f to bg)))
        }
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.statusBarsPadding().padding(8.dp).overPagePicture().clip(CircleShape).background(Color(0x99000000))
            ) { Icon(Icons.Default.ArrowBack, "Späť", tint = Color.White) }
        }
    }
}

/**
 * A show's short description, three lines of it until it is tapped. [pending]: it is still on its way; its three lines
 * are kept for it, so it pushes nothing down when it comes.
 */
@Composable
fun ShowDescription(description: String?, pending: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val kept = remember { pending }
        if (kept || !description.isNullOrBlank()) {
            var open by remember(description) { mutableStateOf(false) }
            val way by animateFloatAsState(if (open) 1f else 0f, Motion.move(), label = "description")
            val whole by remember { derivedStateOf { way > 0f } }   // until it is closed, else its end would be gone at once
            val closed = remember { intArrayOf(0) }
            Box(Modifier.padding(bottom = 12.dp).clipToBounds().layout { m, c ->
                val p = m.measure(c)
                val shut = !open && !whole
                if (shut) closed[0] = p.height   // as it really is: worked out from the line height it comes out a little off
                layout(p.width, if (shut) p.height else lerp(minOf(closed[0], p.height), p.height, way)) { p.place(0, 0) }
            }) {
                Text(
                    description.orEmpty(), fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    minLines = if (kept) 3 else 1, maxLines = if (open || whole) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = !description.isNullOrBlank()) { open = !open }
                )
                if (pending && description.isNullOrBlank()) Column { GhostLine(20.sp, 0.95f); GhostLine(20.sp, 0.9f); GhostLine(20.sp, 0.6f) }
            }
        }
    }
}

/**
 * Subscribe to the show (its newest episodes then download by themselves), or that it is subscribed:
 * just the bell, on the title's line. Subscribing swings the bell once, like a struck one, and fills
 * it; unsubscribing morphs it back to the outline. Downloads already made stay put — this only
 * starts and stops future ones. [onPicture]: drawn white, over a player's picture (the player's bell uses it).
 */
@Composable
internal fun SubscribeIconButton(subscribed: Boolean, onClick: () -> Unit, onPicture: Boolean = false) {
    val swing = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(subscribed) {
        if (subscribed) {
            swing.animateTo(0f, animationSpec = androidx.compose.animation.core.keyframes {
                durationMillis = 600
                0f at 0
                -20f at 110
                15f at 270
                -9f at 410
                0f at 600
            })
        }
    }
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp)) {
        androidx.compose.animation.Crossfade(subscribed, animationSpec = Motion.touched(), label = "subscribe bell") { on ->
            Icon(
                if (on) Icons.Filled.Notifications else Icons.Outlined.Notifications,
                contentDescription = if (on) "Odobraté" else "Odoberať reláciu",
                modifier = Modifier.size(24.dp).graphicsLayer {
                    rotationZ = swing.value
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                },
                tint = when {
                    onPicture -> Color.White
                    on -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

/** The place of a line of text that is still loading: [line] high, with a quiet bar in it. */
@Composable
internal fun GhostLine(line: androidx.compose.ui.unit.TextUnit, width: Float) {
    val height = with(androidx.compose.ui.platform.LocalDensity.current) { line.toDp() }
    Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth(width).height(height * 0.55f).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surface))
    }
}

/**
 * Stands in for [showEpisodes] while the list loads: the same button, heading and rows in the same places, each
 * picture's place kept with a loader in it.
 */
fun LazyListScope.episodesLoading() {
    item(key = "play") {
        Column(Modifier.padding(horizontal = 16.dp)) {
            PlayButton("Prehrať najnovšiu", enabled = false) {}
            UnderPlay { GhostLine(12.sp, 0.5f) }
        }
    }
    item(key = "rows-header") { EpisodesHeading(null) }
    items(2, key = { "ghost$it" }) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface)) {
                PictureLoader(Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(10.dp))
            Spacer(Modifier.height(2.dp))
            GhostLine(TitleLine, 0.7f)
            Spacer(Modifier.height(4.dp))
            GhostLine(MetaLine, 0.35f)
        }
    }
}

@Composable
private fun PlayButton(label: String, enabled: Boolean = true, onClick: () -> Unit) = Button(
    onClick = onClick,
    enabled = enabled,
    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
    shape = RoundedCornerShape(8.dp),
    colors = ButtonDefaults.buttonColors(
        containerColor = Color.White, contentColor = Color.Black,
        disabledContainerColor = Color.White.copy(alpha = 0.7f), disabledContentColor = Color.Black
    ),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
) {
    Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(26.dp))
    Spacer(Modifier.width(8.dp))
    Text(label, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
}

/**
 * Prime's Play: a white full-width button ("Prehrať najnovšiu" / "Pokračovať"), and when part-watched a progress bar
 * with the time left under it. Plays the newest episode and carries on into older ones.
 */
@Composable
private fun PlayNewest(episodes: List<Episode>, state: UiState) {
    val context = LocalContext.current
    val changes by PlaybackPositions.changes.collectAsState()
    val newest = episodes.first()
    val file = state.downloadedFiles.firstOrNull { it.episodeUrl == newest.url }
    val ids = remember(newest, file) { Playback.idsOf(newest, file) }
    val resumeMs = remember(changes, ids) { ids.maxOf { PlaybackPositions.resumeAt(context, it) } }
    val totalMs = remember(changes, ids, newest) {
        newest.durationSeconds.takeIf { it > 0 }?.let { it * 1000L } ?: ids.maxOf { PlaybackPositions.lengthOf(context, it) }
    }
    val resuming = resumeMs > 0

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        PlayButton(if (resuming) "Pokračovať" else "Prehrať najnovšiu") { Playback.playShow(context, episodes, state.downloadedFiles, 0) }
        val left: (@Composable RowScope.() -> Unit)? = if (resuming && totalMs > resumeMs) ({
            ProgressLine(resumeMs.toFloat() / totalMs, Modifier.weight(1f), white = true)
            Spacer(Modifier.width(10.dp))
            Text("zostáva ${formatDuration(((totalMs - resumeMs) / 1000).toInt())}", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground)
        }) else null
        // always there, so that nothing moves when the newest one begins to be watched
        UnderPlay(left ?: {
            Text(listOf("Najnovšia", formatWhen(newest.date, newest.time)).filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        })
    }
}

/** "Epizódy" with a search icon on the right; the icon opens a search field in place. */
@Composable
private fun EpisodesHeading(search: EpisodeSearch?) {
    var open by remember { mutableStateOf(!search?.query.isNullOrEmpty()) }
    // the first row brings 10 dp of its own
    Column(Modifier.fillMaxWidth().padding(bottom = UnderListHeading - 10.dp)) {
        ListHeading("Epizódy", Modifier.padding(horizontal = 16.dp)) {
            if (search != null) {
                IconButton(onClick = { if (open) search.onQuery(""); open = !open }) {
                    Icon(if (open) Icons.Default.Close else Icons.Default.Search, if (open) "Zavrieť hľadanie" else "Hľadať epizódy",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (search != null && open) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { if (search.query.isEmpty()) focus.requestFocus() }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 4.dp)
                    .clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = search.query, onValueChange = search.onQuery, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onBackground),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    decorationBox = { inner ->
                        if (search.query.isEmpty()) Text("Hľadať v epizódach", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                        inner()
                    }
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ShowEpisodeRow(
    episode: Episode,
    title: String,
    file: DownloadedFile?,
    active: ActiveDownload?,
    cards: PageCards?,
    loaderAtOnce: Boolean,
    /** Other episodes have the same picture. */
    pictureAgain: Boolean,
    onPlay: (at: Long?, address: String?) -> Unit,
    onDownload: (() -> Unit)?,
    onCancel: () -> Unit,
    onLongPress: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val changes by PlaybackPositions.changes.collectAsState()
    val nowPlaying by Playback.nowPlaying.collectAsState()
    val ids = remember(episode, file) { Playback.idsOf(episode, file) }
    // (its card growing into the player: the mark comes when the page is out of sight)
    val playing = nowPlaying?.id in ids && com.ta3.downloader.player.CardPreview.takeover?.ids != ids
    val finished = remember(changes, ids) { ids.any { PlaybackPositions.isFinished(context, it) } }
    val resumeMs = remember(changes, ids) { ids.maxOf { PlaybackPositions.resumeAt(context, it) } }
    // the length known right away where possible: from the list, read before, or saved by the player; reading the file
    // comes late and made the grey line wrap and push the rows below down as the page opened
    val known = episode.durationSeconds.takeIf { it > 0 }
        ?: file?.let { MediaDuration.cached(it.localPath, it.fileSizeBytes) }
        ?: remember(ids) { (ids.maxOf { PlaybackPositions.lengthOf(context, it) } / 1000).toInt().takeIf { it > 0 } }
    val seconds by produceState(known, file?.localPath) {
        if (value == null && file != null) value = MediaDuration.of(file.localPath, file.fileSizeBytes)
    }
    val totalMs = seconds?.let { it * 1000L } ?: remember(changes, ids) { ids.maxOf { PlaybackPositions.lengthOf(context, it) } }
    val progress = if (resumeMs > 0 && totalMs > 0 && !finished) (resumeMs.toFloat() / totalMs).coerceIn(0f, 1f) else null

    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val whenText = formatWhen(episode.date, episode.time.ifBlank { file?.takeIf { it.date == episode.date }?.time ?: "" })
    val lengthText = seconds?.let { formatDuration(it) }
    // time left when the length is known, else where it stopped (JOJ archív gives no length)
    val leftText = when {
        progress != null -> "zostáva ${formatDuration(((totalMs - resumeMs) / 1000).toInt().coerceAtLeast(0))}"
        resumeMs > 0 && !finished -> "Pokračovať od ${formatClock(resumeMs)}"
        else -> null
    }

    val titleText: @Composable () -> Unit = {
        Text(
            title, fontSize = TitleSize, lineHeight = TitleLine, maxLines = 3, overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.Bold,
            color = if (playing) accent else MaterialTheme.colorScheme.onBackground
        )
    }
    // one line whatever there is to say, so that the card keeps its height as it starts playing or has been watched:
    // how it stands (playing / watched / time left) takes the place of the length, then the date
    val facts: @Composable () -> Unit = {
        val say: @Composable (String, Color, Modifier) -> Unit = { text, color, modifier ->
            Text(text, modifier, fontSize = MetaSize, lineHeight = MetaLine, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val first = if (playing) "Prehráva sa" else if (finished) "Pozreté" else leftText ?: lengthText
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (finished && !playing) {
                Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(3.dp))
            }
            if (first != null) say(first, if (playing) accent else if (finished) MaterialTheme.colorScheme.secondary else muted, Modifier)
            say(if (first != null && whenText.isNotBlank()) " · $whenText" else whenText.ifBlank { "\u200B" }, muted, Modifier.weight(1f, fill = false))
        }
    }
    // a card says it on its picture; a row without one, here, if it opens as sound alone
    val soundFile = remember(file) { file != null && !file.isVideo() }
    val kind = if (cards == null && soundFile && (com.ta3.downloader.player.isPodcast(episode) || !com.ta3.downloader.player.OnlineVideo.allowed)) "zvuk" else null
    val video = cards?.let { com.ta3.downloader.player.rememberCardVideo(it, episode, file) }
    val picture = cards?.let { com.ta3.downloader.player.rememberCardPicture(it, episode, file, pictureAgain) }
    val groundOf = remember(episode.url, picture == null) { picture?.address }   // its colour stays while the page is open
    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val rowModifier = Modifier.fillMaxWidth()
        .combinedClickable(interactionSource = touch, indication = if (video != null) null else androidx.compose.foundation.LocalIndication.current, onClick = { if (video != null && picture != null) com.ta3.downloader.player.openCard(context, video, episode, file, picture, onPlay) else onPlay(null, null) }, onLongClick = onLongPress)
        .background(if (playing && video == null) accent.copy(alpha = 0.10f) else Color.Transparent)

    if (cards != null && video != null && picture != null) {
        // Prime's episode card: the picture full width, then title, "length · date" and the download button beside them
        val touched by remember(cards, episode.url) { derivedStateOf { cards.touched == episode.url } }
        val chosen = touched || playing || com.ta3.downloader.player.CardPreview.takeover?.ids == ids
        Column(Modifier.cardGround(video, groundOf, chosen).then(rowModifier).underFinger(cards, episode.url).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).cardPicture(cards, video, ids).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface)) {
                Picture(picture.address, Modifier.fillMaxSize(), loaderAtOnce = loaderAtOnce && picture.before == null, standIn = picture.before)
                com.ta3.downloader.player.CardVideoView(video)
                // news pictures carry captions, so only the playing one gets a mark on it
                if (playing) Icon(
                    Icons.Filled.GraphicEq, null, tint = Color.White,
                    modifier = Modifier.align(Alignment.Center).size(44.dp).clip(CircleShape).background(accent).padding(6.dp)
                )
                if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomStart).fillMaxWidth(), onPicture = true)
                CardSigns(cards, video)
            }
            Spacer(Modifier.height(10.dp))
            Row {
                Column(Modifier.weight(1f).padding(top = 2.dp)) {
                    titleText()
                    Spacer(Modifier.height(4.dp))
                    facts()
                }
                Box(Modifier.offset(x = 10.dp)) { DownloadState(file != null, active, onDownload, onCancel, kind = kind) }
            }
        }
    } else {
        Row(rowModifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)) {
            Column(Modifier.weight(1f).padding(top = 2.dp)) {
                titleText()
                Spacer(Modifier.height(4.dp))
                facts()
                if (progress != null) {
                    Spacer(Modifier.height(6.dp))
                    ProgressLine(progress, Modifier.fillMaxWidth(0.5f))
                }
            }
            DownloadState(file != null, active, onDownload, onCancel, kind = kind)
        }
    }
}

/** Thin watched-so-far bar. */
@Composable
internal fun ProgressLine(fraction: Float, modifier: Modifier, onPicture: Boolean = false, white: Boolean = false) {
    Box(modifier.height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (onPicture) Color.Black.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(if (white) Color.White else MaterialTheme.colorScheme.primary))
    }
}

/**
 * Right edge of a row: download, its progress (tap to cancel), or a quiet mark that it is downloaded. The player
 * uses it too, drawn in white over the picture ([onPicture]).
 */
@Composable
internal fun DownloadState(
    downloaded: Boolean, active: ActiveDownload?, onDownload: (() -> Unit)?, onCancel: () -> Unit,
    onPicture: Boolean = false,
    /** Said under the tick. */
    kind: String? = null
) {
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        when {
            active != null && active.status != DownloadStatus.DONE && active.status != DownloadStatus.FAILED ->
                IconButton(onClick = onCancel) {
                    if (active.status == DownloadStatus.DOWNLOADING) {
                        CircularProgressIndicator(progress = { active.progress }, modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp,
                            trackColor = if (onPicture) Color.White.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surfaceVariant)
                    } else {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    }
                    Icon(Icons.Default.Close, "Zrušiť sťahovanie", modifier = Modifier.size(12.dp),
                        tint = if (onPicture) Color.White else LocalContentColor.current)
                }
            downloaded || active?.status == DownloadStatus.DONE ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.DownloadDone, "Stiahnuté", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))  // a tick over a line: done, not a button
                    if (kind != null) Text(kind, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.primary)
                }
            onDownload != null ->
                IconButton(onClick = onDownload) {
                    Icon(Icons.Outlined.Download, "Stiahnuť", modifier = Modifier.size(22.dp),
                        tint = if (active?.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else if (onPicture) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                }
        }
    }
}

/** "12:34" / "1:02:03" */
private fun formatClock(ms: Long): String {
    val s = (ms / 1000).toInt()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** The back arrow of a page with a picture on top: round on the picture, and once that is [scrolled] away in [ScrolledTopBar]. */
@Composable
fun BoxScope.BackOnPicture(scrolled: Boolean, title: String, onBack: () -> Unit) {
    if (!scrolled) IconButton(
        onClick = onBack,
        modifier = Modifier.statusBarsPadding().padding(8.dp).overPagePicture().clip(CircleShape).background(Color(0x99000000))
    ) { Icon(Icons.Default.ArrowBack, "Späť", tint = Color.White) }
    ScrolledTopBar(scrolled, title, onBack)
}

/** Solid bar with back and the show's name, shown once the hero has scrolled away (Prime's detail page does this). */
@Composable
fun ScrolledTopBar(visible: Boolean, title: String, onBack: () -> Unit) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = Motion.fadeIn, exit = Motion.fadeOut
    ) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding()
                .padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 4.dp),   // the arrow where LibraryTitle has it
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Späť", tint = MaterialTheme.colorScheme.onBackground) }
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground)
        }
    }
}
