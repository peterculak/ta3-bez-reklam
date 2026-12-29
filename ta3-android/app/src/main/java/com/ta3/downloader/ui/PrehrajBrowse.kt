package com.ta3.downloader.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.*

class BrowseActions(
    val onLoad: () -> Unit,
    val onType: (String) -> Unit,
    val onGenre: (TmdbGenre?) -> Unit,
    val onSort: (TmdbSort) -> Unit,
    val onLoadMoreGenre: () -> Unit,
    val onOpenItem: (TmdbItem) -> Unit,
    val onHoldItem: (TmdbItem) -> Unit,
    val scroll: BrowseScroll
)

private val rowTitles = listOf(
    TmdbApi.Category.TRENDING to "Trendy tento týždeň",
    TmdbApi.Category.POPULAR to "Populárne",
    TmdbApi.Category.TOP_RATED to "Najlepšie hodnotené"
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PrehrajBrowse(state: UiState, actions: BrowseActions, modifier: Modifier = Modifier) {
    LaunchedEffect(state.browseType) { actions.onLoad() }

    val type = state.browseType
    Column(modifier = modifier.fillMaxSize()) {
        // Films / series switch, then the genres, in one row
        val genres = state.browseGenres[type].orEmpty()
        val types = rememberPills()
        val pills = rememberPills()
        LazyRow(
            state = actions.scroll.list("chips"),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
        ) {
            item { Pill("Filmy", type == "movie", { actions.onType("movie") }, types) }
            item { Pill("Seriály", type == "tv", { actions.onType("tv") }, types) }
            // these are the same for both and always there; the genres join them at the end once loaded
            item { Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 20.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f))) }
            item { Pill("Všetko", state.browseGenre == null, { actions.onGenre(null) }, pills) }
            items(TmdbGenre.LISTS, key = { it.id }) { l -> Pill(l.name, state.browseGenre == l, { actions.onGenre(l) }, pills) }
            items(genres, key = { it.id }) { g -> Pill(g.name, state.browseGenre?.id == g.id, { actions.onGenre(g) }, pills) }
        }

        state.browseError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
        }

        if (state.browseGenre != null) {
            // Genre grid with infinite scroll
            val gridState = actions.scroll.grid("grid:$type:${state.browseGenre.id}:${state.browseSort}")
            val gridFar by remember(gridState) { derivedStateOf { gridState.firstVisibleItemIndex > 4 } }
            ScrollToTopHost(showButton = gridFar, onTop = { gridState.animateScrollToItem(0) }) {
            Box(Modifier.fillMaxSize()) {
            // Lists (Trendy/Populárne/...) come from fixed-order endpoints, so they are ordered on the device
            val shown = remember(state.browseGenreItems, state.browseSort, state.browseGenre) {
                if (state.browseGenre?.let { TmdbGenre.category(it) } != null) state.browseGenreItems.sortedFor(state.browseSort) else state.browseGenreItems
            }
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(110.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (shown.isEmpty() && state.browseGenrePage == 0 && state.browseError == null) items(6) { GhostPoster(2f / 3f, year = true) }
                itemsIndexed(shown, key = { _, i -> i.id }) { index, item ->
                    if (index >= shown.size - 6) {
                        LaunchedEffect(state.browseGenreItems.size) { actions.onLoadMoreGenre() }
                    }
                    PosterCard(item, Modifier.fillMaxWidth(), onHold = { actions.onHoldItem(item) }) { actions.onOpenItem(item) }
                }
            }
            SortFab(state.browseSort, actions.onSort, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 24.dp))
            }
            }
        } else {
            val loading = state.browseError == null && state.browseRows.keys.none { it.startsWith("$type:") }
            val rowsState = actions.scroll.list("rows:$type")
            val rowsFar by remember(rowsState) { derivedStateOf { rowsState.firstVisibleItemIndex > 0 } }
            ScrollToTopHost(showButton = rowsFar, onTop = { rowsState.animateScrollToItem(0) }) {
            LazyColumn(
                state = rowsState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(rowTitles, key = { it.first.name }) { (cat, title) ->
                    val rowItems = state.browseRows["$type:${cat.path}"].orEmpty()
                    if (rowItems.isNotEmpty() || loading) {
                        Column {
                            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                            LazyRow(
                                state = actions.scroll.list("row:$type:${cat.path}"),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (loading) items(3) { GhostPoster(2f / 3f, Modifier.width(120.dp), year = true) }
                                items(rowItems, key = { it.id }) { item ->
                                    PosterCard(item, Modifier.width(120.dp), onHold = { actions.onHoldItem(item) }) { actions.onOpenItem(item) }
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(item: TmdbItem, modifier: Modifier = Modifier, onHold: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(modifier = modifier.combinedClickable(onClick = onClick, onLongClick = onHold)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (item.posterUrl != null) {
                Picture(item.posterUrl, Modifier.fillMaxSize(), item.title)
            } else {
                Icon(Icons.Outlined.Movie, null, modifier = Modifier.align(Alignment.Center).size(32.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
            }
            if (item.rating > 0) {
                Row(
                    Modifier.align(Alignment.TopEnd).padding(4.dp)
                        .clip(RoundedCornerShape(6.dp)).background(Color_scrim)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Star, null, tint = androidx.compose.ui.graphics.Color(0xFFFFC107), modifier = Modifier.size(11.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("%.1f".format(item.rating), color = androidx.compose.ui.graphics.Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        CardText(item.title, item.year.ifEmpty { "\u200B" }, 12.sp, 16.sp)   // one height for all, and for [GhostPoster]
    }
}

private val Color_scrim = androidx.compose.ui.graphics.Color(0xAA000000)

private fun List<TmdbItem>.sortedFor(sort: TmdbSort): List<TmdbItem> = when (sort) {
    TmdbSort.RECOMMENDED -> this
    TmdbSort.NAME -> sortedWith(compareBy(java.text.Collator.getInstance(java.util.Locale("sk"))) { it.title })
    TmdbSort.YEAR -> sortedByDescending { it.year }
    TmdbSort.RATING -> sortedByDescending { it.rating }
}

@Composable
private fun SortFab(sort: TmdbSort, onSort: (TmdbSort) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        SmallFloatingActionButton(
            onClick = { open = true },
            containerColor = if (sort == TmdbSort.RECOMMENDED) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primary,
            contentColor = if (sort == TmdbSort.RECOMMENDED) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimary
        ) { Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Zoradiť") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            TmdbSort.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.label, fontWeight = if (s == sort) FontWeight.Bold else FontWeight.Normal) },
                    onClick = { open = false; onSort(s) }
                )
            }
        }
    }
}
