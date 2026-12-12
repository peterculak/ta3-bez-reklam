package com.ta3.downloader.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import coil.compose.AsyncImage
import com.ta3.downloader.*

class BrowseActions(
    val onLoad: () -> Unit,
    val onType: (String) -> Unit,
    val onGenre: (TmdbGenre?) -> Unit,
    val onSort: (TmdbSort) -> Unit,
    val onLoadMoreGenre: () -> Unit,
    val onOpenItem: (TmdbItem) -> Unit,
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
        LazyRow(
            state = actions.scroll.list("chips"),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
        ) {
            item { Pill("Filmy", type == "movie", { actions.onType("movie") }) }
            item { Pill("Seriály", type == "tv", { actions.onType("tv") }) }
            if (genres.isNotEmpty()) {
                item { Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 20.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f))) }
                item { Pill("Všetko", state.browseGenre == null, { actions.onGenre(null) }) }
                items(TmdbGenre.LISTS, key = { it.id }) { l -> Pill(l.name, state.browseGenre == l, { actions.onGenre(l) }) }
                items(genres, key = { it.id }) { g -> Pill(g.name, state.browseGenre?.id == g.id, { actions.onGenre(g) }) }
            }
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
                itemsIndexed(shown, key = { _, i -> i.id }) { index, item ->
                    if (index >= shown.size - 6) {
                        LaunchedEffect(state.browseGenreItems.size) { actions.onLoadMoreGenre() }
                    }
                    PosterCard(item, Modifier.fillMaxWidth()) { actions.onOpenItem(item) }
                }
            }
            SortFab(state.browseSort, actions.onSort, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 24.dp))
            }
            }
        } else if (state.browseLoading && state.browseRows.keys.none { it.startsWith("$type:") }) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else {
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
                    if (rowItems.isNotEmpty()) {
                        Column {
                            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                            LazyRow(
                                state = actions.scroll.list("row:$type:${cat.path}"),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(rowItems, key = { it.id }) { item ->
                                    PosterCard(item, Modifier.width(120.dp)) { actions.onOpenItem(item) }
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

@Composable
fun PosterCard(item: TmdbItem, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier = modifier.clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (item.posterUrl != null) {
                AsyncImage(
                    model = item.posterUrl, contentDescription = item.title,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                )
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
        Text(item.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
        if (item.year.isNotEmpty()) {
            Text(item.year, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
