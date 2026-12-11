package com.ta3.downloader.ui

import android.widget.Toast
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.*

@Composable
fun DownloaderApp(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // The old collapsing header is gone (bottom bar instead); the helper stays off for screens that still use it
    val headerCollapse = remember { HeaderCollapse() }

    // Screen changes animate through one seekable transition, so the back swipe can drive it with the finger
    val screen = screenOf(state)
    val nav = remember { SeekableTransitionState(screen) }
    LaunchedEffect(screen) {
        if (nav.currentState == screen && nav.targetState == screen) return@LaunchedEffect
        if (nav.targetState != screen) {
            // Put the new screen up at its start position first and let that (slow) first frame pass; otherwise the
            // slide's clock runs while the page is being built and it pops in at the end instead of sliding.
            nav.seekTo(0f, screen)
            withFrameNanos { }
            withFrameNanos { }
        }
        nav.animateTo(screen)
    }

    // back: show → channel → channels → Home. While swiping, the page shrinks over the one back leads to (Prime does this);
    // let go to go back, swipe away to stay. The film page handles its own back on top of this.
    PredictiveBackHandler(enabled = viewModel.backOf(state) != null) { progress ->
        val target = viewModel.backOf(viewModel.state.value)?.let(::screenOf)
        try {
            progress.collect { e -> if (target != null && target != nav.currentState) nav.seekTo(e.progress, target) }
            viewModel.back()
        } catch (e: kotlinx.coroutines.CancellationException) {
            scope.launch { nav.animateTo(nav.currentState) }
            throw e
        }
    }

    CompositionLocalProvider(LocalScroll provides viewModel.browseScroll, LocalHeaderCollapse provides headerCollapse) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            Column {
                MiniPlayer()
                BottomNav(state.dest, viewModel::goTo)
            }
        }
    ) { innerPadding ->
        val pad = Modifier.padding(innerPadding)
        AnimatedScreens(state, viewModel, nav, pad)

        // dark band behind the status bar so scrolled content never runs under the clock (show pages draw their own)
        val pageWithPicture = state.dest == Dest.CHANNELS && (state.showOpen || (state.openChannel == Tab.JOJ && state.jojSelectedShow != null))
        if (!pageWithPicture) {
            Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(MaterialTheme.colorScheme.background.copy(alpha = 0.92f)))
        }

        // Shared YouTube Video Prompt
        state.pendingShareUrl?.let { url ->
            AlertDialog(
                onDismissRequest = { viewModel.dismissSharedShare() },
                title = { Text("Stiahnuť zdieľané video") },
                text = { Text("V akom formáte chcete stiahnuť toto YouTube video?") },
                confirmButton = {
                    TextButton(onClick = { 
                        viewModel.downloadSharedYouTubeVideo(url, isVideo = true)
                        viewModel.dismissSharedShare()
                    }) {
                        Text("Video + Zvuk", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { 
                            viewModel.downloadSharedYouTubeVideo(url, isVideo = false)
                            viewModel.dismissSharedShare()
                        }) {
                            Text("Iba zvuk", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { viewModel.dismissSharedShare() }) {
                            Text("Zrušiť", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            )
        }

        // Shared YouTube Channel Prompt
        state.pendingSharedChannel?.let { (url, name) ->
            var editUrl by remember(url) { mutableStateOf(url) }
            var editName by remember(name) { mutableStateOf(name) }
            var selectedMinDuration by remember { mutableStateOf(0) }
            AlertDialog(
                onDismissRequest = { viewModel.dismissSharedChannel() },
                title = { Text("Pridať zdieľaný kanál") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = editUrl,
                            onValueChange = { editUrl = it },
                            label = { Text("URL kanálu") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editName,
                            onValueChange = { editName = it },
                            label = { Text("Zobrazovaný názov") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "Minimálna dĺžka videa",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AppSettings.MIN_DURATION_OPTIONS.forEach { minutes ->
                                FilterChip(
                                    selected = minutes == selectedMinDuration,
                                    onClick = { selectedMinDuration = minutes },
                                    label = {
                                        Text(
                                            if (minutes == 0) "Všetky" else "$minutes min",
                                            fontSize = 12.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = Color.White
                                    )
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.addCustomYouTubeChannel(editUrl, editName, selectedMinDuration)
                            viewModel.dismissSharedChannel()
                            Toast.makeText(context, "Kanal \"$editName\" bol pridany!", Toast.LENGTH_SHORT).show()
                        },
                        enabled = editUrl.isNotBlank() && editName.isNotBlank()
                    ) {
                        Text("Pridať kanál", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.dismissSharedChannel() }) {
                        Text("Zrušiť", color = MaterialTheme.colorScheme.error)
                    }
                }
            )
        }

        // Active downloads floating banner
        if (state.activeDownloads.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                ActiveDownloadsBanner(
                    downloads = state.activeDownloads.values.toList(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }
        }
    }
    // Full-screen movie page covers everything (header included) while open
    MovieDetailScreen(
        state = state,
        onClose = { viewModel.closeMovieDetail() },
        onExtractUrl = { viewModel.extractPrehrajUrl(it) },
        onDownload = { movie, url -> viewModel.downloadPrehrajMovie(movie, url) },
        onCancelDownload = { viewModel.cancelDownload(it) },
        onSeason = { viewModel.selectBrowseSeason(it) },
        onEpisode = { season, ep -> viewModel.searchBrowseEpisode(season, ep) },
        onBackToEpisodes = { viewModel.backToEpisodes() }
    )
    }
}

/** Which screen is up: the bottom-bar place, the open channel, and whether a show page is open over it. */
private data class Screen(val dest: Dest, val channel: Tab?, val show: Boolean, val jojShow: String?) {
    val depth get() = when { show || jojShow != null -> 2; channel != null -> 1; else -> 0 }
}

private fun screenOf(st: UiState): Screen {
    val inChannels = st.dest == Dest.CHANNELS
    val channel = if (inChannels) st.openChannel else null
    return Screen(
        st.dest, channel,
        show = channel != null && channel != Tab.JOJ && st.showOpen,
        jojShow = if (channel == Tab.JOJ) st.jojSelectedShow?.id?.toString() else null
    )
}

/**
 * How one screen replaces another. Going deeper (channel → show) the new page slides in a little from the right;
 * going back the page shrinks away with rounded corners over the one under it, like Prime. Bottom-bar switches just fade.
 */
private fun AnimatedContentTransitionScope<Screen>.navTransform(): ContentTransform {
    val from = initialState
    val to = targetState
    return when {
        // a different bottom-bar place fades, unless something was opened from it (a show from Home or Search)
        from.depth == to.depth || (from.dest != to.dest && to.depth < from.depth) ->
            fadeIn(tween(160, delayMillis = 40)) togetherWith fadeOut(tween(110))
        to.depth > from.depth ->
            // the new page turns solid fast, so the two pages' text never shows through each other for long
            (slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it / 5 } + fadeIn(tween(100))) togetherWith
                (scaleOut(tween(280), targetScale = 0.96f) + fadeOut(tween(1, delayMillis = 279)))
        else ->
            ((scaleIn(tween(300), initialScale = 0.96f) + fadeIn(tween(300), initialAlpha = 0.35f)) togetherWith
                // the page stays solid while it shrinks (no see-through text over the page beneath); it fades only at the very end
                (scaleOut(tween(300, easing = LinearEasing), targetScale = 0.7f) + slideOutHorizontally(tween(300, easing = LinearEasing)) { it / 10 } +
                    fadeOut(tween(90, delayMillis = 210, easing = LinearEasing))))
                .apply { targetContentZIndex = -1f }   // the page we go back to sits under the one shrinking away
    }
}

/**
 * The screens with their transitions. A screen on its way out is drawn with the state it last had (so a show page
 * doesn't go blank while it shrinks away), and the one the back swipe reveals with the state back will lead to.
 * Each screen keeps its remembered UI state (saveable) while it's off screen.
 */
@Composable
private fun AnimatedScreens(state: UiState, viewModel: MainViewModel, nav: SeekableTransitionState<Screen>, pad: Modifier) {
    val screen = screenOf(state)
    val saveable = rememberSaveableStateHolder()
    val lastState = remember { mutableMapOf<Screen, UiState>() }
    lastState.keys.retainAll(setOf(screen, nav.currentState, nav.targetState))
    lastState[screen] = state
    val bg = MaterialTheme.colorScheme.background

    rememberTransition(nav, label = "screens").AnimatedContent(
        modifier = Modifier.fillMaxSize(),
        transitionSpec = { navTransform() }
    ) { key ->
        val shown = when (key) {
            screen -> state
            else -> viewModel.backOf(state)?.takeIf { screenOf(it) == key } ?: lastState[key] ?: state
        }
        // rounded corners only on a page shrinking away on back
        val goingBack = nav.targetState.dest == key.dest && nav.targetState.depth < key.depth
        val corner by transition.animateDp(transitionSpec = { tween(300, easing = LinearEasing) }, label = "corner") { if (goingBack && it == EnterExitState.PostExit) 40.dp else 0.dp }
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(corner)).background(bg)) {
            saveable.SaveableStateProvider(key.toString()) {
                ScreenContent(shown, viewModel, pad)
            }
        }
    }
}

/** The screen for [state] (one place of the bottom bar, a channel, or a show page). */
@Composable
private fun ScreenContent(state: UiState, viewModel: MainViewModel, pad: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    when (state.dest) {
        Dest.HOME -> HomeScreen(state, viewModel, pad)
        Dest.CHANNELS -> {
            val tab = state.openChannel
            when {
                tab == null -> ChannelsScreen(state, viewModel, pad)
                tab == Tab.JOJ && state.jojSelectedShow != null -> JojShowDetailScreen(state = state, viewModel = viewModel, modifier = pad)
                tab == Tab.JOJ -> Column(pad) { LibraryTitle(channelName(tab), onBack = { viewModel.back() }); JojTab(state, viewModel) }
                tab == Tab.PREHRAJ -> Column(pad) {
                    LibraryTitle(channelName(tab), onBack = { viewModel.back() })
                    PrehrajTab(
                        state = state,
                        onSearchQueryChange = { viewModel.setPrehrajSearchQuery(it) },
                        onSearch = { viewModel.searchPrehraj() },
                        onExtractUrl = { viewModel.extractPrehrajUrl(it) },
                        onDownload = { movie, url -> viewModel.downloadPrehrajMovie(movie, url) },
                        onCancelDownload = { viewModel.cancelDownload(it) },
                        browse = BrowseActions(
                            onLoad = { viewModel.loadBrowse() },
                            onType = { viewModel.setBrowseType(it) },
                            onGenre = { viewModel.selectBrowseGenre(it) },
                            onSort = { viewModel.setBrowseSort(it) },
                            onLoadMoreGenre = { viewModel.loadMoreGenre() },
                            onOpenItem = { viewModel.openBrowseItem(it) },
                            onSearchDirect = { viewModel.searchPrehrajDirect() },
                            onLoadMoreSearch = { viewModel.loadMoreTmdbResults() },
                            scroll = viewModel.browseScroll
                        ),
                        onBackToBrowse = { viewModel.backToPrehrajBrowse() }
                    )
                }
                !state.showOpen -> ChannelPage(tab, state, viewModel, pad)
                else -> {
                    val back = { viewModel.back(); Unit }
                    when (tab) {
                        Tab.EPISODES -> EpisodesTab(state, viewModel, pad, back)
                        Tab.STVR -> StvrTab(state, viewModel, pad, back)
                        Tab.TYZDEN -> TyzdenTab(state, viewModel, pad, back)
                        Tab.YOUTUBE -> YouTubeTab(state, viewModel, pad, joj24 = false, onBack = back)
                        Tab.JOJ24 -> YouTubeTab(state, viewModel, pad, joj24 = true, onBack = back)
                        else -> ChannelPage(tab, state, viewModel, pad)
                    }
                }
            }
        }
        Dest.DOWNLOADED -> Column(pad) {
            LibraryTitle("Stiahnuté")
            DownloadsTab(
                state = state,
                onDelete = { viewModel.deleteDownload(it.episodeUrl) },
                onOpen = { openFileWithPlayer(context, it, state.downloadedFiles) },
                onClearAll = { viewModel.clearAllDownloads() }
            )
        }
        Dest.SEARCH -> SearchScreen(state, viewModel, pad)
        Dest.SETTINGS -> Column(pad) {
            LibraryTitle("Nastavenia")
            SettingsTab(
            state = state,
            onIntervalChange = { viewModel.setSyncInterval(it) },
            onAutoDownloadToggle = { viewModel.setAutoDownloadEnabled(it) },
            onAutoDeleteToggle = { viewModel.setAutoDeleteEnabled(it) },
            onAutoDeleteDaysChange = { viewModel.setAutoDeleteDays(it) },
            onKeepYouTubeToggle = { viewModel.setKeepYoutubeDownloads(it) },
            onMinVideoDurationChange = { show, minutes -> viewModel.setShowMinDuration(show, minutes) },
            onManualCleanup = {
                scope.launch {
                    val count = viewModel.runManualCleanup()
                    if (count > 0) {
                        Toast.makeText(context, "Vymazaných epizód: $count", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Nenašli sa žiadne epizódy staršie ako ${state.autoDeleteDays} dní", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onWifiOnlyToggle = { viewModel.setWifiOnly(it) },
            onShowToggle = { name, enabled -> viewModel.setShowEnabled(name, enabled) },
            onStvrShowToggle = { name, enabled -> viewModel.setStvrShowEnabled(name, enabled) },
            onTyzdenShowToggle = { name, enabled -> viewModel.setTyzdenShowEnabled(name, enabled) },
            onYtChannelToggle = { name, enabled -> viewModel.setYtChannelEnabled(name, enabled) },
            onPrehrajEmailChange = { viewModel.setPrehrajEmail(it) },
            onPrehrajPasswordChange = { viewModel.setPrehrajPassword(it) },
            onPrehrajLogin = { viewModel.loginPrehraj() },
            onAddCustomChannel = { url, name -> viewModel.addCustomYouTubeChannel(url, name) },
            onEditCustomChannel = { oldName, url, name -> viewModel.editCustomYouTubeChannel(oldName, url, name) },
            onRemoveCustomChannel = { name -> viewModel.removeCustomYouTubeChannel(name) },
            onCustomChannelUrlChange = viewModel::setCustomChannelUrlInput,
            onCustomChannelNameChange = viewModel::setCustomChannelNameInput,
            onMoveTa3Show = viewModel::moveTa3Show,
            onMoveStvrShow = viewModel::moveStvrShow,
            onMoveTyzdenShow = viewModel::moveTyzdenShow,
            onMoveYtChannel = viewModel::moveYtChannel,
            onMoveSection = viewModel::moveSection,
            onToggleSection = viewModel::toggleSection,
            onToggleItem = viewModel::toggleItem,
            onToggleLogging = viewModel::toggleLogging,
            onClearLogs = viewModel::clearLogs
        )
        }
    }
}

/** Prime-style bottom bar: icons with short names, the current one white, no pill behind it. */
@Composable
private fun BottomNav(current: Dest, onGo: (Dest) -> Unit) {
    val items = listOf(
        Triple(Dest.HOME, "Domov", Icons.Outlined.Home to Icons.Filled.Home),
        Triple(Dest.CHANNELS, "Kanály", Icons.Outlined.LiveTv to Icons.Filled.LiveTv),
        Triple(Dest.DOWNLOADED, "Stiahnuté", Icons.Outlined.FileDownload to Icons.Filled.FileDownload),
        Triple(Dest.SEARCH, "Hľadať", Icons.Outlined.Search to Icons.Filled.Search),
        Triple(Dest.SETTINGS, "Nastavenia", Icons.Outlined.Settings to Icons.Filled.Settings)
    )
    // the labels keep their size at large system font scales so "Nastavenia" fits under its icon
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = minOf(density.fontScale, 1.15f))) {
    Column(Modifier.background(MaterialTheme.colorScheme.background)) {
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(IntrinsicSize.Min)) {
            items.forEach { (dest, label, icons) ->
                val selected = dest == current
                val color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable { onGo(dest) }.padding(top = 8.dp, bottom = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(if (selected) icons.second else icons.first, null, tint = color, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.height(2.dp))
                    Text(label, fontSize = 11.sp, lineHeight = 13.sp, color = color, maxLines = 1, overflow = TextOverflow.Clip,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
    }
}

// ─── Episodes Tab ──────────────────────────────────────────────────────────────

@Composable
fun EpisodesTab(state: UiState, viewModel: MainViewModel, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
    val show = state.selectedShow
    ShowPage(
        listKey = "ta3:${show.name}", showName = show.name, title = show.displayName, channel = "TA3",
        episodes = viewModel.filteredEpisodes, state = state,
        loading = state.loadingEpisodes, error = state.episodeLoadError, onRetry = { viewModel.fetchEpisodes() },
        query = state.searchQuery, onQuery = viewModel::setSearchQuery,
        onDownload = { viewModel.startDownload(it) }, onCancelDownload = { viewModel.cancelDownload(it) },
        modifier = modifier,
        onBack = onBack
    )
}

@Composable
fun StvrTab(state: UiState, viewModel: MainViewModel, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
    val show = state.selectedStvrShow
    ShowPage(
        listKey = "stvr:${show.name}", showName = show.name, title = show.displayName, channel = "STVR",
        episodes = viewModel.filteredStvrEpisodes, state = state,
        loading = state.stvrLoadingEpisodes, error = state.stvrEpisodeLoadError, onRetry = { viewModel.fetchStvrEpisodes() },
        query = state.stvrSearchQuery, onQuery = viewModel::setStvrSearchQuery,
        onDownload = { viewModel.startStvrDownload(it) }, onCancelDownload = { viewModel.cancelDownload(it) },
        modifier = modifier,
        onBack = onBack
    )
}

@Composable
fun TyzdenTab(state: UiState, viewModel: MainViewModel, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
    val show = state.selectedTyzdenShow
    ShowPage(
        listKey = "tyzden:${show.name}", showName = show.name, title = show.displayName, channel = ".týždeň",
        episodes = viewModel.filteredTyzdenEpisodes, state = state,
        loading = state.tyzdenLoadingEpisodes, error = state.tyzdenEpisodeLoadError, onRetry = { viewModel.fetchTyzdenEpisodes() },
        query = state.tyzdenSearchQuery, onQuery = viewModel::setTyzdenSearchQuery,
        onDownload = { viewModel.startTyzdenDownload(it) }, onCancelDownload = { viewModel.cancelDownload(it) },
        modifier = modifier,
        onBack = onBack
    )
}

@Composable
fun YouTubeTab(state: UiState, viewModel: MainViewModel, modifier: Modifier = Modifier, joj24: Boolean = false, onBack: (() -> Unit)? = null) {
    // This tab shows either the JOJ24 channels or all the other YouTube channels (see MainViewModel.ensureYtGroupSelection)
    val channels = remember(state.allYtChannels, joj24) { state.allYtChannels.filter { Joj24Scraper.handles(it) == joj24 } }
    LaunchedEffect(joj24, state.allYtChannels) { viewModel.ensureYtGroupSelection(joj24) }
    val channel = state.selectedYtChannel
    ShowPage(
        listKey = "yt:${channel?.name}", showName = channel?.name ?: "", title = channel?.displayName ?: "",
        channel = if (joj24) "JOJ24" else "YouTube",
        episodes = viewModel.filteredYtEpisodes, state = state,
        loading = state.ytLoadingEpisodes, error = state.ytEpisodeLoadError, onRetry = { viewModel.fetchYtEpisodes() },
        query = state.ytSearchQuery, onQuery = viewModel::setYtSearchQuery,
        onDownload = { viewModel.startYtDownload(it) }, onCancelDownload = { viewModel.cancelDownload(it) },
        modifier = modifier,
        onBack = onBack
    )
}

@Composable
fun EpisodeCard(
    episode: Episode,
    isDownloaded: Boolean,
    activeDownload: ActiveDownload?,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit = {},
    onPlay: (() -> Unit)? = null,
    onPlayLocal: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Column {
            if (episode.thumbnailUrl != null) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .then(if (onPlay != null) Modifier.clickable(onClick = onPlay) else Modifier)
                ) {
                    coil.compose.AsyncImage(
                        model = episode.thumbnailUrl, contentDescription = episode.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (onPlay != null) {
                        PlayBadge("Prehrať video online", Modifier.align(Alignment.Center))
                    }
                }
            }
            Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (episode.date.isNotEmpty()) {
                    Text(episode.date, color = MaterialTheme.colorScheme.primary,
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                }
                if (episode.durationSeconds > 0) {
                    if (episode.date.isNotEmpty()) {
                        Text(" • ", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                    }
                    val h = episode.durationSeconds / 3600
                    val m = (episode.durationSeconds % 3600) / 60
                    val s = episode.durationSeconds % 60
                    val durStr = if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
                    Text(durStr, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (episode.date.isNotEmpty() || episode.durationSeconds > 0) {
                Spacer(Modifier.height(4.dp))
            }
            Text(episode.title, color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Spacer(Modifier.height(10.dp))

            when {
                activeDownload != null -> {
                    Column {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(
                                when (activeDownload.status) {
                                    DownloadStatus.RESOLVING -> "Spracúvam stream..."
                                    DownloadStatus.DONE -> "Hotovo!"
                                    DownloadStatus.FAILED -> "Zlyhalo"
                                    else -> "Sťahujem ${(activeDownload.progress * 100).toInt()}%"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Medium
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (activeDownload.status == DownloadStatus.DONE) {
                                    Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                                } else {
                                    IconButton(onClick = onCancelDownload, modifier = Modifier.size(24.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = "Zrušiť", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { activeDownload.progress },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).height(4.dp),
                            color = when (activeDownload.status) {
                                DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                                DownloadStatus.DONE -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.primary
                            },
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
                isDownloaded -> {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(14.dp))
                            Text("Stiahnuté", color = MaterialTheme.colorScheme.secondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (onShare != null) {
                                IconButton(onClick = onShare, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Outlined.Share, contentDescription = "Zdieľať", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            PlayButtons(onPlay, onPlayLocal, downloaded = true)
                        }
                    }
                }
                else -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDownload, contentPadding = PaddingValues(start = 0.dp, end = 4.dp)) {
                            Icon(Icons.Outlined.Download, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Stiahnuť", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (onShare != null) {
                                IconButton(onClick = onShare, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Outlined.Share, contentDescription = "Zdieľať", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            PlayButtons(onPlay, onPlayLocal, downloaded = false)
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun PlayButtons(onPlay: (() -> Unit)?, onPlayLocal: (() -> Unit)?, downloaded: Boolean) {
    if (onPlay == null) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        // 1: stream the video online
        IconButton(onClick = onPlay, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Default.Videocam, contentDescription = "Prehrať video online", tint = MaterialTheme.colorScheme.primary)
        }
        // 2: the downloaded local file (only once it exists)
        IconButton(onClick = { onPlayLocal?.invoke() }, enabled = downloaded && onPlayLocal != null, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Default.PlayCircle, contentDescription = "Prehrať stiahnutý súbor",
                tint = if (downloaded) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f))
        }
    }
}

// ─── Downloads Tab ─────────────────────────────────────────────────────────────

@Composable
fun DownloadsTab(
    state: UiState,
    onDelete: (DownloadedFile) -> Unit,
    onOpen: (DownloadedFile) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showClearConfirm by remember { mutableStateOf(false) }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Vymazať všetky stiahnuté") },
            text = { Text("Vymazať všetkých ${state.downloadedFiles.size} stiahnutých súborov zo zariadenia? Táto akcia je nevratná.") },
            confirmButton = {
                TextButton(onClick = { onClearAll(); showClearConfirm = false }) {
                    Text("Vymazať všetko", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text("Zrušiť") } }
        )
    }

    val sortedDownloads = remember(state.downloadedFiles) { sortByBroadcast(state.downloadedFiles) }
    if (state.downloadedFiles.isEmpty() && state.activeDownloads.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.FolderOpen, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(64.dp))
                Spacer(Modifier.height(16.dp))
                Text("Zatiaľ žiadne stiahnuté", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("Epizódy sa tu objavia po synchronizácii na pozadí",
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), fontSize = 13.sp)
            }
        }
        return
    }

    LazyColumn(
        state = LocalScroll.current.list("downloads"),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp)
    ) {
        if (state.activeDownloads.isNotEmpty()) {
            item {
                Text("Prebieha", color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp))
            }
            items(state.activeDownloads.values.toList(), key = { "active-${it.episodeUrl}" }) { dl ->
                Box(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) { ActiveDownloadCard(dl) }
            }
            item { Spacer(Modifier.height(4.dp)) }
        }

        if (state.downloadedFiles.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(com.ta3.downloader.ui.episodeCount(state.downloadedFiles.size), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp)
                    TextButton(
                        onClick = { showClearConfirm = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = "Vymazať všetko",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "Vymazať všetko",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            itemsIndexed(sortedDownloads, key = { _, f -> f.episodeUrl }) { i, file ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
                DownloadedFileCard(file = file, onOpen = onOpen, onDelete = onDelete)
            }
        }
    }
}

@Composable
fun ActiveDownloadCard(download: ActiveDownload) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(download.showName, color = MaterialTheme.colorScheme.primary,
                fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
            Spacer(Modifier.height(4.dp))
            Text(download.title, color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(
                    when (download.status) {
                        DownloadStatus.RESOLVING -> "Spracúvam stream..."
                        DownloadStatus.DONE -> "Dokončené"
                        DownloadStatus.FAILED -> "Zlyhalo: ${download.errorMessage}"
                        else -> "${(download.progress * 100).toInt()}% stiahnuté"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp
                )
                CircularProgressIndicator(
                    progress = { download.progress },
                    modifier = Modifier.size(28.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeWidth = 3.dp
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { download.progress },
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).height(4.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@Composable
fun DownloadedFileCard(
    file: DownloadedFile,
    onOpen: (DownloadedFile) -> Unit,
    onDelete: (DownloadedFile) -> Unit
) {
    var showConfirm by remember { mutableStateOf(false) }

    val channelInfo = channelLabel(file.showName)

    val isYouTube = remember(file.showName) { com.ta3.downloader.CustomChannelManager.getAllYouTubeChannels().any { it.name == file.showName } }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("Vymazať epizódu") },
            text = { Text("Vymazať \"${file.title}\" zo zariadenia?") },
            confirmButton = {
                TextButton(onClick = { onDelete(file); showConfirm = false }) {
                    Text("Vymazať", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { showConfirm = false }) { Text("Zrušiť") } }
        )
    }

    // Prime-style row: picture with the facts beside it, the title at full width under both; tap plays
    val thumbnail = remember(file.thumbnailUrl, file.episodeUrl) { downloadedThumbnail(file) }
    val durationSec by produceState<Int?>(null, file.localPath, file.fileSizeBytes) {
        value = MediaDuration.of(file.localPath, file.fileSizeBytes)
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().clickable { onOpen(file) }.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)) {
        Row {
            PictureTile(thumbnail, com.ta3.downloader.ChannelLogos.fixedLogo(file.showName), Modifier.width(132.dp), badge = false)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(channelInfo.replace(" • ", " · "), fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val whenText = formatWhen(file.date, file.time ?: "")
                if (whenText.isNotBlank()) Text(whenText, fontSize = 12.sp, lineHeight = 16.sp, color = muted, maxLines = 1)
                Text(listOfNotNull(durationSec?.let { formatDuration(it) }, formatFileSize(file.fileSizeBytes)).joinToString(" · "),
                    fontSize = 12.sp, lineHeight = 16.sp, color = muted, maxLines = 2)
                if (isYouTube && file.source == "manual") Text("Stiahnuté ručne", fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.tertiary, maxLines = 1)
            }
            IconButton(onClick = { showConfirm = true }) {
                Icon(Icons.Outlined.Delete, "Vymazať", tint = muted, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(remember(file.title) { downloadTitle(file) }, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp,
            maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 12.dp))
    }
}

// ─── Settings Tab ──────────────────────────────────────────────────────────────

// ─── Active Downloads Banner ───────────────────────────────────────────────────

@Composable
fun ActiveDownloadsBanner(downloads: List<ActiveDownload>, modifier: Modifier = Modifier) {
    // Only real transfers count; "resolving" is just the page check and usually ends in a skip.
    val inProgress = downloads.filter { it.status == DownloadStatus.DOWNLOADING }
    // Debounce so a transfer that ends within a moment doesn't flash the banner.
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(inProgress.isNotEmpty()) {
        if (inProgress.isNotEmpty()) { kotlinx.coroutines.delay(800); visible = true } else visible = false
    }
    if (inProgress.isEmpty() || !visible) return

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary),
        elevation = CardDefaults.cardElevation(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text("${inProgress.size} stiahnutí prebieha",
                    color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(inProgress.first().title,
                    color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ─── Prehraj.to Tab ────────────────────────────────────────────────────────────

@Composable
fun PrehrajTab(
    state: UiState,
    onSearchQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onExtractUrl: (PrehrajMovie) -> Unit,
    onDownload: (PrehrajMovie, String) -> Unit,
    onCancelDownload: (String) -> Unit,
    browse: BrowseActions,
    onBackToBrowse: () -> Unit,
    modifier: Modifier = Modifier
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxSize()) {

        // Login status banner
        if (state.prehrajLoginStatus != PrehrajLoginStatus.LOGGED_IN) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (state.prehrajLoginStatus == PrehrajLoginStatus.FAILED)
                            MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (state.prehrajLoginStatus == PrehrajLoginStatus.LOGGING_IN)
                        Icons.Outlined.HourglassEmpty
                    else Icons.Outlined.Warning,
                    null,
                    tint = if (state.prehrajLoginStatus == PrehrajLoginStatus.FAILED)
                        MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    when (state.prehrajLoginStatus) {
                        PrehrajLoginStatus.LOGGING_IN -> "Prihlasujem na prehraj.to…"
                        PrehrajLoginStatus.FAILED -> state.prehrajLoginError ?: "Prihlásenie zlyhalo — prejdite do Nastavení"
                        else -> "Neprihlásený — pridajte údaje v Nastaveniach"
                    },
                    fontSize = 12.sp,
                    color = if (state.prehrajLoginStatus == PrehrajLoginStatus.FAILED)
                        MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Search bar — compact, single line, font scale capped so large system fonts don't wrap/grow it
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = minOf(density.fontScale, 1.0f))) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .revealHeaderOnDrag()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = state.prehrajSearchQuery,
                    onValueChange = onSearchQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onBackground),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        onSearch()
                    }),
                    decorationBox = { inner ->
                        if (state.prehrajSearchQuery.isEmpty()) {
                            Text("Hľadať filmy a seriály…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                        inner()
                    }
                )
                if (state.prehrajSearchQuery.isNotEmpty()) {
                    Icon(Icons.Default.Close, "Vymazať",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp).clickable { onSearchQueryChange("") })
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable { keyboard?.hide(); onSearch() }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("Hľadať", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, softWrap = false)
                }
            }
        }
        }

        if (state.prehrajSearchActive) {
            TextButton(onClick = onBackToBrowse, modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Default.ArrowBack, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Späť na prehliadanie", fontSize = 13.sp)
            }
        }

        // Content
        when {
            !state.prehrajSearchActive -> PrehrajBrowse(state, browse, Modifier.weight(1f))
            !state.prehrajDirect -> TmdbSearchResults(state, browse, Modifier.weight(1f))
            state.prehrajSearching -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text("Prehľadávam prehraj.to…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            state.prehrajSearchError != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.ErrorOutline, null,
                            tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(state.prehrajSearchError, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp)
                    }
                }
            }
            state.prehrajSearchResults.isEmpty() && state.prehrajSearchQuery.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.Movie, null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.size(72.dp))
                        Spacer(Modifier.height(16.dp))
                        Text("Vyhľadať film", color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("Tu sa zobrazia výsledky z prehraj.to",
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            fontSize = 13.sp)
                    }
                }
            }
            state.prehrajSearchResults.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Žiadne výsledky", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            else -> {
                val resultsState = LocalScroll.current.list("prehraj:results")
                val resultsFar by remember(resultsState) { derivedStateOf { resultsState.firstVisibleItemIndex > 3 } }
                ScrollToTopHost(showButton = resultsFar, onTop = { resultsState.animateScrollToItem(0) }) {
                LazyColumn(
                    state = resultsState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(state.prehrajSearchResults, key = { it.pageUrl }) { movie ->
                        val resolvedUrl = state.prehrajResolvedUrls[movie.pageUrl]
                        PrehrajMovieCard(
                            movie = movie,
                            activeDownload = state.activeDownloads[movie.pageUrl],
                            isDownloaded = state.downloadedFiles.any { it.episodeUrl == movie.pageUrl },
                            resolvedUrl = resolvedUrl,
                            onExtractUrl = { onExtractUrl(movie) },
                            onDownload = { url -> onDownload(movie, url) },
                            onPlay = { url -> playUrl(context, url, movie.title) },
                            onShare = { url ->
                                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_SUBJECT, movie.title)
                                    putExtra(android.content.Intent.EXTRA_TEXT, url)
                                }
                                context.startActivity(android.content.Intent.createChooser(intent, "Zdieľať URL videa"))
                            },
                            onCancel = { onCancelDownload(movie.pageUrl) }
                        )
                    }
                }
                }
            }
        }
    }
}

@Composable
fun PrehrajMovieCard(
    movie: PrehrajMovie,
    activeDownload: ActiveDownload?,
    isDownloaded: Boolean,
    resolvedUrl: String?,
    onExtractUrl: () -> Unit,
    onDownload: (String) -> Unit,
    onPlay: (String) -> Unit,
    onShare: (String) -> Unit,
    onCancel: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    if (movie.year.isNotEmpty()) {
                        Text(movie.year, color = MaterialTheme.colorScheme.primary,
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                        Spacer(Modifier.height(2.dp))
                    }
                    Text(movie.title, color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Outlined.Movie, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                    modifier = Modifier.size(24.dp))
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Spacer(Modifier.height(10.dp))

            when {
                activeDownload != null -> {
                    Column {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(
                                when (activeDownload.status) {
                                    DownloadStatus.RESOLVING -> "Získavam URL videa…"
                                    DownloadStatus.DONE -> "Hotovo!"
                                    DownloadStatus.FAILED -> "Zlyhalo: ${activeDownload.errorMessage}"
                                    else -> "Sťahujem ${(activeDownload.progress * 100).toInt()}%"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp, fontWeight = FontWeight.Medium
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (activeDownload.status == DownloadStatus.DONE) {
                                    Icon(Icons.Default.CheckCircle, null,
                                        tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                                } else if (activeDownload.status == DownloadStatus.DOWNLOADING || activeDownload.status == DownloadStatus.RESOLVING) {
                                    IconButton(onClick = onCancel, modifier = Modifier.size(24.dp)) {
                                        Icon(Icons.Default.Close, "Zrušiť", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { activeDownload.progress },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).height(4.dp),
                            color = when (activeDownload.status) {
                                DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                                DownloadStatus.DONE -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.primary
                            },
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
                isDownloaded -> {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, null,
                                tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(14.dp))
                            Text("Stiahnuté", color = MaterialTheme.colorScheme.secondary,
                                fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Text("Pozrieť stiahnuté →", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                    }
                }
                resolvedUrl != null -> {
                    // Three equal-width, single-line actions (respects the user's font size)
                    run {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            @Composable
                            fun Action(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
                                TextButton(onClick = onClick, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
                                    Icon(icon, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(label, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, softWrap = false)
                                }
                            }
                            Action(Icons.Outlined.PlayArrow, "Prehrať") { onPlay(resolvedUrl) }
                            Action(Icons.Outlined.Share, "Zdieľať") { onShare(resolvedUrl) }
                            Action(Icons.Outlined.Download, "Stiahnuť") { onDownload(resolvedUrl) }
                        }
                    }
                }
                else -> {
                    TextButton(onClick = onExtractUrl, contentPadding = PaddingValues(start = 0.dp, end = 4.dp)) {
                        Icon(Icons.Outlined.Link, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Získať URL", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}


/** The play button laid over episode pictures: the same dark circle everywhere, readable on any picture. */
@Composable
private fun PlayBadge(description: String, modifier: Modifier = Modifier) {
    Box(
        modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Default.PlayArrow, contentDescription = description, tint = Color.White, modifier = Modifier.size(32.dp))
    }
}
