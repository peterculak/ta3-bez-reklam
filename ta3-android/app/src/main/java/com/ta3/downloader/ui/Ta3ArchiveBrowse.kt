package com.ta3.downloader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.R
import com.ta3.downloader.Tab
import com.ta3.downloader.Ta3ArchiveShow
import com.ta3.downloader.UiState
import kotlinx.coroutines.launch

/** The TA3 archive tab: a searchable grid of ta3.com/archiv's wide show banners; tapping one opens its page.
 *  A tick marks the shows subscribed to (auto-downloaded). */
@Composable
fun Ta3ArchiveTab(state: UiState, viewModel: MainViewModel, modifier: Modifier = Modifier) {
    ChannelWithBar(Tab.TA3_ARCHIVE, state, viewModel, modifier) { Ta3ArchiveShowsGrid(state, viewModel) }
}

@Composable
private fun Ta3ArchiveShowsGrid(state: UiState, viewModel: MainViewModel) {
    val header = LocalHeaderCollapse.current
    val scope = rememberCoroutineScope()
    val subscribed = remember(state.shows) { state.shows[Tab.EPISODES].orEmpty().map { it.name }.toSet() }
    Column(modifier = Modifier.fillMaxSize()) {
        // Search bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .revealHeaderOnDrag()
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
                    value = state.ta3ShowSearchQuery,
                    onValueChange = viewModel::setTa3ShowSearchQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onBackground),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f).onFocusChanged { if (it.isFocused) scope.launch { header.hide() } },
                    decorationBox = { inner ->
                        if (state.ta3ShowSearchQuery.isEmpty()) {
                            Text("Hľadať relácie...", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                        }
                        inner()
                    }
                )
                if (state.ta3ShowSearchQuery.isNotEmpty()) {
                    Icon(Icons.Default.Close, "Vymazať",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp).clickable { viewModel.setTa3ShowSearchQuery("") })
                }
            }
        }

        when {
            state.ta3ShowsLoading && state.ta3Shows.isEmpty() -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(160.dp), modifier = Modifier.fillMaxSize(), userScrollEnabled = false,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                ) { items(6) { GhostPoster(1080f / 486f) } }
            }
            state.ta3ShowsError != null && state.ta3Shows.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(state.ta3ShowsError, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { viewModel.loadTa3Shows() }) { Text("Opakovať") }
                    }
                }
            }
            else -> {
                val shown = viewModel.filteredTa3Shows
                val gridState = LocalScroll.current.grid("ta3archiv:shows")
                val gridFar by remember(gridState) { derivedStateOf { gridState.firstVisibleItemIndex > 4 } }
                ScrollToTopHost(showButton = gridFar, onTop = { gridState.animateScrollToItem(0) }) {
                    if (shown.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Žiadne relácie", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Adaptive(160.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(shown, key = { it.slug }) { show ->
                                Ta3ArchiveShowCard(show, subscribed = show.slug in subscribed, Modifier.fillMaxWidth()) { viewModel.selectTa3Show(show) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Ta3ArchiveShowCard(show: Ta3ArchiveShow, subscribed: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1080f / 486f)
                .clip(RoundedCornerShape(10.dp))
                .tilePicture(showKey(Tab.TA3_ARCHIVE, show.slug), 10.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (show.posterUrl != null) {
                Picture(show.posterUrl, Modifier.fillMaxSize(), show.title, contentScale = ContentScale.Crop)
            } else {
                Icon(Icons.Outlined.Tv, null, modifier = Modifier.align(Alignment.Center).size(32.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
            }
            if (subscribed) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Check, "Odobraté", tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(show.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
    }
}

/** The archive show's page: the shared show page over TA3's poster, with the subscribe bell on its title line. */
@Composable
fun Ta3ArchiveShowScreen(state: UiState, viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val show = state.ta3SelectedShow ?: return
    val subscribed = remember(state.shows) { state.shows[Tab.EPISODES].orEmpty().any { it.name == show.slug } }
    val filtered = remember(state.ta3Episodes, state.ta3EpisodeQuery) {
        val q = state.ta3EpisodeQuery.trim().lowercase()
        if (q.isEmpty()) state.ta3Episodes else state.ta3Episodes.filter { q in it.title.lowercase() || q in it.date }
    }
    ShowPage(
        listKey = "ta3archiv:${show.slug}", showName = show.slug, title = show.title, channel = "TA3 archív",
        episodes = filtered, state = state,
        loading = state.ta3LoadingEpisodes && state.ta3EpisodesPage == 0,
        error = if (state.ta3Episodes.isEmpty()) state.ta3EpisodeLoadError else null,
        onRetry = { viewModel.loadMoreTa3Episodes() },
        query = state.ta3EpisodeQuery, onQuery = viewModel::setTa3EpisodeQuery,
        onDownload = { viewModel.startDownload(it) }, onCancelDownload = { viewModel.cancelDownload(it) },
        modifier = modifier,
        onBack = { viewModel.backToTa3Shows() }, logo = R.drawable.logo_ta3,
        subscribed = subscribed, onSubscribe = { viewModel.toggleTa3Subscription(show) },
        hasMoreEpisodes = state.ta3HasMoreEpisodes && state.ta3EpisodeQuery.isBlank(),
        loadingMoreEpisodes = state.ta3LoadingEpisodes && state.ta3EpisodesPage > 0,
        onLoadMoreEpisodes = { viewModel.loadMoreTa3Episodes() }
    )
}
