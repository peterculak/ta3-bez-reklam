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
    val pictures = rememberPicturesDiffer("joj:${show.id}", sortedEpisodes.mapNotNull { it.thumbnailUrl }, some = sortedEpisodes.isNotEmpty(), assume = true)
    val showPictures = pictures ?: true
    // Usually all of it is on the phone already ([com.ta3.downloader.JojPages]). What isn't has its place kept: the
    // description, and the episodes with their pictures; the seasons come with the episodes
    val listLoading = state.jojEpisodes.isEmpty() && (state.jojEpisodesPage == 0 || state.jojLoadingEpisodes)
    var waited by remember(show.id) { mutableStateOf(false) }
    if (listLoading && !waited) waited = true

    Box(modifier.fillMaxSize().background(bg)) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().cardsPage(cards), contentPadding = PaddingValues(bottom = 120.dp)) {
            // keyed on the show so the previous show's picture never lingers while the next loads
            item(key = "hero:${show.id}") {
                ShowHero(picture = detail?.backdropUrl ?: state.showPictures["joj:${show.id}"], logoFor = "joj", pending = !state.jojDetailDone, standIn = show.posterUrl)
            }
            item(key = "head") {
                ShowHeading(show.title, "JOJ", detail?.description, pending = !state.jojDetailDone)
            }
            if (state.jojSeasons.size > 1) {
                item(key = "seasons") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.jojSeasons.indices.toList(), key = { it }) { index ->
                            Pill(state.jojSeasons[index].label, state.jojSeasonIndex == index, { viewModel.selectJojSeason(index) })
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
                listLoading -> episodesLoading(showPictures)
                else -> {
                    showEpisodes(
                        sortedEpisodes, state, showPictures, cards, showTitle = show.title, afterLoading = waited,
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

        // back stays put; once the picture is gone it sits in a solid bar with the show's name
        val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
        if (!scrolled) IconButton(
            onClick = { viewModel.backToJojShows() },
            modifier = Modifier.statusBarsPadding().padding(8.dp).overPagePicture().clip(CircleShape).background(Color(0x99000000))
        ) { Icon(Icons.Default.ArrowBack, "Späť", tint = Color.White) }
        ScrolledTopBar(scrolled, show.title) { viewModel.backToJojShows() }
    }
}
