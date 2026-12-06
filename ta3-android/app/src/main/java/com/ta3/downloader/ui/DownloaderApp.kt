package com.ta3.downloader.ui

import android.widget.Toast
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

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

    // The Prehraj and JOJ tabs collapse the title + main tab bar when their content scrolls up
    val headerCollapse = remember { HeaderCollapse() }
    val collapsesHeader = state.selectedTab == Tab.PREHRAJ || state.selectedTab == Tab.JOJ
    headerCollapse.enabled = collapsesHeader
    LaunchedEffect(state.selectedTab) { if (!collapsesHeader) headerCollapse.reset() }

    CompositionLocalProvider(LocalScroll provides viewModel.browseScroll, LocalHeaderCollapse provides headerCollapse) {
    Scaffold(
        modifier = Modifier.nestedScroll(headerCollapse),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
          Column(
              modifier = Modifier
                  .fillMaxWidth()
                  .background(MaterialTheme.colorScheme.background)
                  .statusBarsPadding()
          ) {
           Box(Modifier.collapsibleHeader(headerCollapse)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "TA3 Downloader",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                )
                Text(
                    text = "Slovenský TV archív",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )

                Spacer(Modifier.height(12.dp))

                // 5-tab bar: TA3 | STVR | Stiahnuté | Prehraj | Nastavenia
                // Horizontally scrollable so labels never get cut off
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    state.mainTabs.forEach { tab ->
                        when (tab) {
                            Tab.EPISODES -> TabItem(
                                icon = Icons.Outlined.PlayCircle,
                                label = "TA3",
                                selected = state.selectedTab == Tab.EPISODES,
                                onClick = { viewModel.selectTab(Tab.EPISODES) }
                            )
                            Tab.STVR -> TabItem(
                                icon = Icons.Outlined.Tv,
                                label = "STVR",
                                selected = state.selectedTab == Tab.STVR,
                                onClick = { viewModel.selectTab(Tab.STVR) }
                            )
                            Tab.TYZDEN -> TabItem(
                                icon = Icons.Outlined.Mic,
                                label = ".týždeň",
                                selected = state.selectedTab == Tab.TYZDEN,
                                onClick = { viewModel.selectTab(Tab.TYZDEN) }
                            )
                            Tab.YOUTUBE -> TabItem(
                                icon = Icons.Outlined.OndemandVideo,
                                label = "YouTube",
                                selected = state.selectedTab == Tab.YOUTUBE,
                                onClick = { viewModel.selectTab(Tab.YOUTUBE) }
                            )
                            Tab.JOJ24 -> TabItem(
                                icon = Icons.Outlined.Newspaper,
                                label = "JOJ24",
                                selected = state.selectedTab == Tab.JOJ24,
                                onClick = { viewModel.selectTab(Tab.JOJ24) }
                            )
                            Tab.JOJ -> TabItem(
                                icon = Icons.Outlined.Tv,
                                label = "JOJ archív",
                                selected = state.selectedTab == Tab.JOJ,
                                onClick = { viewModel.selectTab(Tab.JOJ) }
                            )
                            Tab.DOWNLOADS -> TabItem(
                                icon = Icons.Outlined.FolderOpen,
                                label = "Stiahnuté (${state.downloadedFiles.size})",
                                selected = state.selectedTab == Tab.DOWNLOADS,
                                onClick = { viewModel.selectTab(Tab.DOWNLOADS) }
                            )
                            Tab.PREHRAJ -> TabItem(
                                icon = Icons.Outlined.Movie,
                                label = "Prehraj",
                                selected = state.selectedTab == Tab.PREHRAJ,
                                onClick = { viewModel.selectTab(Tab.PREHRAJ) }
                            )
                            Tab.SETTINGS -> TabItem(
                                icon = Icons.Outlined.Settings,
                                label = "Nastavenia",
                                selected = state.selectedTab == Tab.SETTINGS,
                                onClick = { viewModel.selectTab(Tab.SETTINGS) }
                            )
                        }
                    }
                }
            }
           }
          }
        }
    ) { innerPadding ->
        when (state.selectedTab) {
            Tab.EPISODES -> EpisodesTab(
                state = state,
                viewModel = viewModel,
                modifier = Modifier.padding(innerPadding)
            )
            Tab.STVR -> StvrTab(
                state = state,
                viewModel = viewModel,
                modifier = Modifier.padding(innerPadding)
            )
            Tab.TYZDEN -> TyzdenTab(
                state = state,
                viewModel = viewModel,
                modifier = Modifier.padding(innerPadding)
            )
            Tab.YOUTUBE -> YouTubeTab(
                state = state,
                viewModel = viewModel,
                modifier = Modifier.padding(innerPadding)
            )
            Tab.JOJ24 -> YouTubeTab(
                state = state,
                viewModel = viewModel,
                joj24 = true,
                modifier = Modifier.padding(innerPadding)
            )
            Tab.JOJ -> JojTab(
                state = state,
                viewModel = viewModel,
                modifier = Modifier.padding(innerPadding)
            )
            Tab.DOWNLOADS -> DownloadsTab(
                state = state,
                onDelete = { viewModel.deleteDownload(it.episodeUrl) },
                onOpen = { openFileWithPlayer(context, it) },
                onClearAll = { viewModel.clearAllDownloads() },
                modifier = Modifier.padding(innerPadding)
            )
            Tab.PREHRAJ -> PrehrajTab(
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
                onBackToBrowse = { viewModel.backToPrehrajBrowse() },
                modifier = Modifier.padding(innerPadding)
            )
            Tab.SETTINGS -> SettingsTab(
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
                onClearLogs = viewModel::clearLogs,
                modifier = Modifier.padding(innerPadding)
            )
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
    // Full-screen JOJ show page, same idea
    if (state.jojSelectedShow != null) {
        JojShowDetailScreen(state = state, viewModel = viewModel)
    }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TabItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // keep the selected tab fully visible in the scrolling tab bar
    val bringIntoView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(selected) { if (selected) bringIntoView.bringIntoView() }
    Box(
        modifier = modifier
            .bringIntoViewRequester(bringIntoView)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ─── Episodes Tab ──────────────────────────────────────────────────────────────

@Composable
fun EpisodesTab(state: UiState, viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxSize()) {

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(LocalScroll.current.scrollState("ta3:chips"))
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            state.ta3Shows.forEach { show ->
                val selected = show.name == state.selectedShow.name
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.selectShow(show) },
                    label = { Text(show.displayName, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = Color.White
                    )
                )
            }
        }

        // Search bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::setSearchQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onBackground),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (state.searchQuery.isEmpty()) {
                            Text("Hľadať epizódy...", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                        }
                        inner()
                    }
                )
                if (state.searchQuery.isNotEmpty()) {
                    Icon(Icons.Default.Close, "Vymazať",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp).clickable { viewModel.setSearchQuery("") })
                }
            }
        }

        when {
            state.loadingEpisodes -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text("Načítavam epizódy...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            state.episodeLoadError != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.ErrorOutline, null,
                            tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(state.episodeLoadError, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { viewModel.fetchEpisodes() }) { Text("Opakovať") }
                    }
                }
            }
            else -> {
                val episodes = viewModel.filteredEpisodes
                LazyColumn(
                    state = LocalScroll.current.list("ta3:${state.selectedShow.name}"),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (episodes.isEmpty()) {
                        item {
                            Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                                Text("Žiadne epizódy", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        items(episodes, key = { it.url }) { episode ->
                            EpisodeCard(
                                episode = episode,
                                isDownloaded = state.downloadedFiles.any { it.episodeUrl == episode.url },
                                activeDownload = state.activeDownloads[episode.url],
                                onDownload = { viewModel.startDownload(episode) },
                                onPlay = { viewModel.playEpisode(context, episode) },
                                onPlayLocal = { state.downloadedFiles.firstOrNull { it.episodeUrl == episode.url }?.let { openFileWithPlayer(context, it) } },
                                onCancelDownload = { viewModel.cancelDownload(episode.url) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StvrTab(state: UiState, viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxSize()) {

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(LocalScroll.current.scrollState("stvr:chips"))
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            state.stvrShows.forEach { show ->
                val selected = show.name == state.selectedStvrShow.name
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.selectStvrShow(show) },
                    label = { Text(show.displayName, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = Color.White
                    )
                )
            }
        }

        // Search bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = state.stvrSearchQuery,
                    onValueChange = viewModel::setStvrSearchQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onBackground),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (state.stvrSearchQuery.isEmpty()) {
                            Text("Hľadať epizódy...", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                        }
                        inner()
                    }
                )
                if (state.stvrSearchQuery.isNotEmpty()) {
                    Icon(Icons.Default.Close, "Vymazať",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp).clickable { viewModel.setStvrSearchQuery("") })
                }
            }
        }

        when {
            state.stvrLoadingEpisodes -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text("Načítavam epizódy...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            state.stvrEpisodeLoadError != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.ErrorOutline, null,
                            tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(state.stvrEpisodeLoadError, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { viewModel.fetchStvrEpisodes() }) { Text("Opakovať") }
                    }
                }
            }
            else -> {
                val episodes = viewModel.filteredStvrEpisodes
                LazyColumn(
                    state = LocalScroll.current.list("stvr:${state.selectedStvrShow.name}"),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (episodes.isEmpty()) {
                        item {
                            Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                                Text("Žiadne epizódy", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        items(episodes, key = { it.url }) { episode ->
                            EpisodeCard(
                                episode = episode,
                                isDownloaded = state.downloadedFiles.any { it.episodeUrl == episode.url },
                                activeDownload = state.activeDownloads[episode.url],
                                onDownload = { viewModel.startStvrDownload(episode) },
                                onPlay = { viewModel.playEpisode(context, episode) },
                                onPlayLocal = { state.downloadedFiles.firstOrNull { it.episodeUrl == episode.url }?.let { openFileWithPlayer(context, it) } },
                                onCancelDownload = { viewModel.cancelDownload(episode.url) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TyzdenTab(state: UiState, viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxSize()) {

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(LocalScroll.current.scrollState("tyzden:chips"))
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            state.tyzdenShows.forEach { show ->
                val selected = show.name == state.selectedTyzdenShow.name
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.selectTyzdenShow(show) },
                    label = { Text(show.displayName, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = Color.White
                    )
                )
            }
        }

        // Search bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = state.tyzdenSearchQuery,
                    onValueChange = viewModel::setTyzdenSearchQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onBackground),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (state.tyzdenSearchQuery.isEmpty()) {
                            Text("Hľadať epizódy...", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                        }
                        inner()
                    }
                )
                if (state.tyzdenSearchQuery.isNotEmpty()) {
                    Icon(Icons.Default.Close, "Vymazať",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp).clickable { viewModel.setTyzdenSearchQuery("") })
                }
            }
        }

        when {
            state.tyzdenLoadingEpisodes -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text("Načítavam epizódy...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            state.tyzdenEpisodeLoadError != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.ErrorOutline, null,
                            tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(state.tyzdenEpisodeLoadError, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { viewModel.fetchTyzdenEpisodes() }) { Text("Opakovať") }
                    }
                }
            }
            else -> {
                val episodes = viewModel.filteredTyzdenEpisodes
                LazyColumn(
                    state = LocalScroll.current.list("tyzden:${state.selectedTyzdenShow.name}"),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (episodes.isEmpty()) {
                        item {
                            Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                                Text("Žiadne epizódy", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        items(episodes, key = { it.url }) { episode ->
                            EpisodeCard(
                                episode = episode,
                                isDownloaded = state.downloadedFiles.any { it.episodeUrl == episode.url },
                                activeDownload = state.activeDownloads[episode.url],
                                onDownload = { viewModel.startTyzdenDownload(episode) },
                                onPlay = { viewModel.playEpisode(context, episode) },
                                onPlayLocal = { state.downloadedFiles.firstOrNull { it.episodeUrl == episode.url }?.let { openFileWithPlayer(context, it) } },
                                onCancelDownload = { viewModel.cancelDownload(episode.url) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun YouTubeTab(state: UiState, viewModel: MainViewModel, modifier: Modifier = Modifier, joj24: Boolean = false) {
    val context = LocalContext.current
    // This tab shows either the JOJ24 channels or all the other YouTube channels (see MainViewModel.ensureYtGroupSelection)
    val channels = remember(state.allYtChannels, joj24) { state.allYtChannels.filter { Joj24Scraper.handles(it) == joj24 } }
    LaunchedEffect(joj24, state.allYtChannels) { viewModel.ensureYtGroupSelection(joj24) }
    Column(modifier = modifier.fillMaxSize()) {

        val lazyListState = LocalScroll.current.list(if (joj24) "yt24:channels" else "yt:channels")
        val selectedChannelName = state.selectedYtChannel?.name

        LaunchedEffect(selectedChannelName) {
            if (selectedChannelName == null) return@LaunchedEffect
            // Wait reactively until the channel appears in allYtChannels
            // (refreshYouTubeChannels runs async after the state update)
            snapshotFlow { channels.indexOfFirst { it.name == selectedChannelName } }
                .filter { it >= 0 }
                .collect { index ->
                    lazyListState.animateScrollToItem(index)
                }
        }

        val selectedIndex = channels.indexOfFirst { it.name == selectedChannelName }

        LazyRow(
            state = lazyListState,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(channels) { channel ->
                val selected = channel.name == state.selectedYtChannel?.name
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.selectYtChannel(channel) },
                    label = { Text(channel.displayName, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = Color.White
                    )
                )
            }
        }

        // Search bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = state.ytSearchQuery,
                    onValueChange = viewModel::setYtSearchQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onBackground),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (state.ytSearchQuery.isEmpty()) {
                            Text("Hľadať epizódy...", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                        }
                        inner()
                    }
                )
                if (state.ytSearchQuery.isNotEmpty()) {
                    Icon(Icons.Default.Close, "Vymazať",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp).clickable { viewModel.setYtSearchQuery("") })
                }
            }
        }

        when {
            state.ytLoadingEpisodes -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text("Načítavam epizódy...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            state.ytEpisodeLoadError != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.ErrorOutline, null,
                            tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(state.ytEpisodeLoadError, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { viewModel.fetchYtEpisodes() }) { Text("Opakovať") }
                    }
                }
            }
            else -> {
                val episodes = viewModel.filteredYtEpisodes
                LazyColumn(
                    state = LocalScroll.current.list("yt:${state.selectedYtChannel?.name}"),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (episodes.isEmpty()) {
                        item {
                            Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                                Text("Žiadne epizódy", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        items(episodes, key = { it.url }) { episode ->
                            EpisodeCard(
                                episode = episode,
                                isDownloaded = state.downloadedFiles.any { it.episodeUrl == episode.url },
                                activeDownload = state.activeDownloads[episode.url],
                                onDownload = { viewModel.startYtDownload(episode) },
                                onPlay = { viewModel.playEpisode(context, episode) },
                                onPlayLocal = { state.downloadedFiles.firstOrNull { it.episodeUrl == episode.url }?.let { openFileWithPlayer(context, it) } },
                                onCancelDownload = { viewModel.cancelDownload(episode.url) }
                            )
                        }
                    }
                }
            }
        }
    }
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
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (state.activeDownloads.isNotEmpty()) {
            item {
                Text("PREBIEHA", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                    modifier = Modifier.padding(bottom = 4.dp))
            }
            items(state.activeDownloads.values.toList(), key = { "active-${it.episodeUrl}" }) { dl ->
                ActiveDownloadCard(dl)
            }
            item { Spacer(Modifier.height(4.dp)) }
        }

        if (state.downloadedFiles.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("DOKONČENÉ", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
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
            items(sortedDownloads, key = { it.episodeUrl }) { file ->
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

    val channelInfo = when {
        file.showName == "prehraj" -> "Prehraj.to"
        TA3_SHOWS.any { it.name == file.showName } -> "TA3 • ${TA3_SHOWS.find { it.name == file.showName }?.displayName}"
        STVR_SHOWS.any { it.name == file.showName } -> "STVR • ${STVR_SHOWS.find { it.name == file.showName }?.displayName}"
        file.showName.startsWith("joj24") -> "JOJ24 • ${YOUTUBE_CHANNELS.find { it.name == file.showName }?.displayName ?: file.showName}"
        YOUTUBE_CHANNELS.any { it.name == file.showName } -> "YouTube • ${YOUTUBE_CHANNELS.find { it.name == file.showName }?.displayName}"
        else -> file.showName
    }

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

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column {
        val thumbnail = remember(file.thumbnailUrl, file.episodeUrl) { downloadedThumbnail(file) }
        if (thumbnail != null) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onOpen(file) }
            ) {
                coil.compose.AsyncImage(
                    model = thumbnail, contentDescription = file.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                val context = LocalContext.current
                val logo by produceState<Any?>(com.ta3.downloader.ChannelLogos.fixedLogo(file.showName), file.showName) {
                    value = com.ta3.downloader.ChannelLogos.logoFor(context, file.showName) ?: value
                }
                logo?.let {
                    val shape = RoundedCornerShape(8.dp)
                    val mod = Modifier.align(Alignment.TopStart).padding(9.dp).height(30.dp).clip(shape)
                    if (it is Int) {
                        androidx.compose.foundation.Image(
                            painter = androidx.compose.ui.res.painterResource(it), contentDescription = null,
                            contentScale = ContentScale.Fit, modifier = mod
                        )
                    } else {
                        coil.compose.AsyncImage(
                            model = it, contentDescription = null, contentScale = ContentScale.Fit,
                            modifier = mod.aspectRatio(1f).background(Color(0xFF1C1C1E))
                        )
                    }
                }
                PlayBadge("Otvoriť", Modifier.align(Alignment.Center))
            }
        }
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    if (file.date.isNotEmpty()) {
                        Text(file.date, color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(2.dp))
                    }
                    Text(file.title, color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(channelInfo, color = MaterialTheme.colorScheme.primary, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (isYouTube && file.source == "manual") {
                    Spacer(Modifier.width(8.dp))
                    Text("✋ Ručne", color = MaterialTheme.colorScheme.tertiary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            // length + size get their own line so they never compete with the channel/show name for space
            val durationSec by produceState<Int?>(null, file.localPath, file.fileSizeBytes) {
                value = MediaDuration.of(file.localPath, file.fileSizeBytes)
            }
            Spacer(Modifier.height(2.dp))
            Text(
                listOfNotNull(durationSec?.let { formatDuration(it) }, formatFileSize(file.fileSizeBytes)).joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp
            )
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onOpen(file) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Otvoriť", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = { showConfirm = true },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Outlined.Delete, null, modifier = Modifier.size(18.dp))
                }
            }
        }
        }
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
                            onPlay = { url -> playUrlInExternalPlayer(context, url, movie.title) },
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
