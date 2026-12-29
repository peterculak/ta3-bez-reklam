package com.ta3.downloader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.player.cardsPage
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.UiState
import kotlinx.coroutines.launch

/**
 * Full-screen JOJ show page, laid out like the other show pages: backdrop (nothing written on it), title and
 * description under it, season pills, then the play button and episode rows.
 */
@Composable
fun JojShowDetailScreen(state: UiState, viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val show = state.jojSelectedShow ?: return

    val context = LocalContext.current
    val bg = MaterialTheme.colorScheme.background
    val listState = rememberLazyListState()
    val cards = com.ta3.downloader.player.rememberPageCards(listState)
    val detail = state.jojShowDetail
    val sortedEpisodes = remember(state.jojEpisodes) { sortNewestFirst(state.jojEpisodes) }
    // Usually all of it is on the phone already ([com.ta3.downloader.JojPages]). What isn't has its place kept: the
    // description, and the episodes with their pictures; the seasons come with the episodes
    val listLoading = state.jojEpisodes.isEmpty() && (state.jojEpisodesPage == 0 || state.jojLoadingEpisodes)
    var waited by remember(show.id) { mutableStateOf(false) }
    if (listLoading && !waited) waited = true

    val picture = detail?.backdropUrl ?: state.showPictures["joj:${show.id}"]
    cards.topPicture = picture
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + TOP_BAR
    val nameAt = with(androidx.compose.ui.platform.LocalDensity.current) { 72.dp.toPx() }
    val nameShown by remember(listState) { derivedStateOf { nameFade(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, nameAt) } }
    val under = rememberBackdrop()
    Box(modifier.fillMaxSize().background(bg)) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().seenByGlass(under).cardsPage(cards), contentPadding = PaddingValues(top = bar + 8.dp, bottom = 120.dp)) {
            // keyed on the show so the previous show's picture never lingers while the next loads
            item(key = "hero:${show.id}") {
                Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    ChannelBanner(picture, com.ta3.downloader.R.drawable.logo_joj, pending = !state.jojDetailDone, standIn = show.posterUrl)
                }
            }
            item(key = "head") {
                Column {
                    PageHeader(com.ta3.downloader.R.drawable.logo_joj, show.title, "JOJ", Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        val changed by com.ta3.downloader.Subscriptions.changes.collectAsState()
                        val sub = remember(show) { com.ta3.downloader.Subscriptions.of(show.title) }
                        if (sub != null) {
                            val subscribed = remember(sub, changed) { com.ta3.downloader.Subscriptions.isSubscribed(context, sub) }
                            SubscribeIconButton(subscribed, { com.ta3.downloader.Subscriptions.set(context, sub, !subscribed) })
                        }
                    }
                    ShowDescription(detail?.description, pending = !state.jojDetailDone)
                }
            }
            if (state.jojSeasons.size > 1) {
                item(key = "seasons") {
                    val pills = rememberPills()
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.jojSeasons.indices.toList(), key = { it }) { index ->
                            Pill(state.jojSeasons[index].label, state.jojSeasonIndex == index, { viewModel.selectJojSeason(index) }, pills)
                        }
                    }
                }
            }

            when {
                state.jojEpisodeLoadError != null && state.jojEpisodes.isEmpty() -> item {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.jojEpisodeLoadError, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { viewModel.loadMoreJojEpisodes() }) { Text("Opakovať") }
                    }
                }
                listLoading -> episodesLoading()
                else -> {
                    showEpisodes(
                        sortedEpisodes, state, cards, showTitle = show.title, afterLoading = waited,
                        channel = "JOJ", logo = com.ta3.downloader.R.drawable.logo_joj,
                        onDownload = { viewModel.startDownload(it) },
                        onCancelDownload = { viewModel.cancelDownload(it) },
                        onShare = { viewModel.shareEpisode(context, it) }
                    )
                    if (state.jojHasMoreEpisodes && state.jojEpisodes.isNotEmpty()) {
                        item {
                            LaunchedEffect(state.jojEpisodes.size, state.jojEpisodesPage) { viewModel.loadMoreJojEpisodes() }
                            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                                if (state.jojLoadingEpisodes) CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp), strokeWidth = 2.dp
                                )
                            }
                        }
                    }
                }
            }
        }

        val far by remember { derivedStateOf { listState.firstVisibleItemIndex > 3 } }
        androidx.compose.animation.AnimatedVisibility(
            visible = far,
            enter = Motion.buttonIn,
            exit = Motion.buttonOut,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 24.dp)
        ) {
            val scope = rememberCoroutineScope()
            SmallFloatingActionButton(
                onClick = { scope.launch { listState.animateScrollToItem(0) } },
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onBackground
            ) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Hore") }
        }

        ChannelTopBar(under, show.title, { nameShown }, { viewModel.backToJojShows() })
    }
}
