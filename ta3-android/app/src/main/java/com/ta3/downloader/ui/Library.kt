package com.ta3.downloader.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.ChannelLogos
import com.ta3.downloader.Dest
import com.ta3.downloader.SearchScope
import com.ta3.downloader.liveChannelOf
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.R
import com.ta3.downloader.ShowsSort
import com.ta3.downloader.MarkizaChannel
import com.ta3.downloader.StvrChannel
import com.ta3.downloader.sortedFor
import com.ta3.downloader.ShowRef
import com.ta3.downloader.Tab
import com.ta3.downloader.UiState
import com.ta3.downloader.channelAt
import com.ta3.downloader.player.HeroVideo

/*
 * The library: channels (the sources, in the user's order from Settings) → a channel's shows → a show's page.
 * Nothing here lists channels or shows by hand: they come from UiState.mainTabs and MainViewModel.showsOf.
 */

/**
 * Channels shown in the library: every browsing source the user has, in their order. A feed-backed channel whose
 * feed loaded but brought no shows (e.g. Markíza's sister channels while episodes carry no channel yet) is hidden
 * rather than listed with "0 relácií"; it reappears by itself once its feed has shows.
 */
fun channelsOf(state: UiState): List<Tab> = state.mainTabs.filter { tab ->
    tab != Tab.DOWNLOADS && tab != Tab.SETTINGS &&
        (channelAt(tab)?.feed == null || tab !in state.newest || !state.shows[tab].isNullOrEmpty())
}

fun channelName(tab: Tab): String = when (tab) {
    Tab.YOUTUBE -> "YouTube"
    Tab.JOJ24 -> "JOJ24"
    Tab.JOJ -> "JOJ"
    Tab.TA3_ARCHIVE -> "TA3 archív"
    Tab.PREHRAJ -> "Prehraj.to"
    Tab.DOWNLOADS -> "Stiahnuté"
    Tab.SETTINGS -> "Nastavenia"
    else -> channelAt(tab)?.label.orEmpty()
}

/** The channel's logo, or null. */
fun channelLogo(tab: Tab, vm: MainViewModel): Any? = when (tab) {
    Tab.PREHRAJ -> ChannelLogos.fixedLogo("prehraj")
    Tab.JOJ -> R.drawable.logo_joj
    Tab.TA3_ARCHIVE -> R.drawable.logo_ta3
    else -> channelAt(tab)?.logo ?: vm.showsOf(tab).firstOrNull()?.let { ChannelLogos.fixedLogo(it.name) }
}

/** What's under a channel's name: "6 relácií", or what the channel is when it isn't a list of shows. */
fun channelSubtitle(tab: Tab, vm: MainViewModel, state: UiState): String = when (tab) {
    Tab.JOJ -> if (state.jojShows.isNotEmpty()) showCount(state.jojShows.size) else "Archív relácií"
    Tab.TA3_ARCHIVE -> if (state.ta3Shows.isNotEmpty()) showCount(state.ta3Shows.size) else "Archív relácií"
    Tab.PREHRAJ -> "Filmy a seriály"
    else -> showCount(vm.showsOf(tab, state).size)
}

fun showCount(n: Int): String = "$n " + when (n) { 1 -> "relácia"; in 2..4 -> "relácie"; else -> "relácií" }

/** Title row of a bottom-bar screen: big title and optional grid/list switch. */
@Composable
fun LibraryTitle(title: String, grid: Boolean? = null, onGrid: ((Boolean) -> Unit)? = null, onSearch: (() -> Unit)? = null, pages: Dest? = null, onPage: (Dest) -> Unit = {}) {
    val rise = LocalTabRise.current
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().graphicsLayer { translationY = -rise() }.height(48.dp).padding(end = if (Look.glass) 12.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f).padding(start = 16.dp)
        )
        if (pages != null || onSearch != null || grid != null) HeaderGroup {
        if (pages != null) PageButtons(pages, onPage)
        if (onSearch != null) GlassIcon(YtIcons.Search, "Hľadať", size = 48.dp, onClick = onSearch)
        if (grid != null && onGrid != null) GridToggle(grid, onGrid)
        }
    }
}

@Composable
fun GridToggle(grid: Boolean, onGrid: (Boolean) -> Unit) {
    IconButton(onClick = { onGrid(!grid) }) {
        androidx.compose.animation.Crossfade(grid, animationSpec = Motion.change(), label = "grid or list") { g ->
            Icon(
                if (g) Icons.Outlined.ViewAgenda else Icons.Outlined.GridView,
                if (g) "Zobraziť ako zoznam" else "Zobraziť ako mriežku",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** A logo (drawable id or address) inside a box of the given height. */
@Composable
fun Logo(logo: Any?, height: Dp, modifier: Modifier = Modifier) {
    val mod = modifier.height(height).clip(RoundedCornerShape(6.dp))
    when (logo) {
        is Int -> Image(painterResource(logo), null, contentScale = ContentScale.Fit, modifier = mod)
        is String -> Picture(logo, mod.aspectRatio(1f), contentScale = ContentScale.Fit)
    }
}

/**
 * 16:9 picture tile with a soft dark foot. [picture] null shows the [logo] centred on a quiet background instead, so
 * a tile never looks broken. [show]: what it opens ([showKey] or [channelKey]), into whose page the picture grows.
 */
@Composable
fun PictureTile(picture: String?, logo: Any?, modifier: Modifier = Modifier, badge: Boolean = true, show: String? = null, subscribed: Boolean = false, corner: Dp = 8.dp) {
    Box(modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(corner)).tilePicture(show, corner).background(MaterialTheme.colorScheme.surface)) {
        if (picture != null) {
            Picture(picture, Modifier.fillMaxSize())
            if (badge && logo != null) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))))
                Logo(logo, 22.dp, Modifier.align(Alignment.BottomStart).padding(8.dp))
            }
        } else {
            Logo(logo, 40.dp, Modifier.align(Alignment.Center))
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
}

/** The Channels page: every channel as a picture tile (grid) or a row (list). */
@Composable
fun ChannelsScreen(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val channels = channelsOf(state)
    HeadedPage(modifier, header = {
        LibraryTitle("Kanály", grid = state.gridView, onGrid = vm::setGridView, onSearch = { vm.goTo(Dest.SEARCH, SearchScope.CHANNELS) }, pages = Dest.CHANNELS, onPage = { vm.goTo(it) })
    }) { top ->
        val scroll = LocalScroll.current
        KeepPlace(state.gridView, scroll.grid("channels"), scroll.list("channels:list"))
        GridOrList(state.gridView, Modifier.fillMaxSize()) { grid -> if (grid) {
            LazyVerticalGrid(
                state = LocalScroll.current.grid("channels"),
                columns = GridCells.Adaptive(160.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 4.dp, bottom = 24.dp + LocalUnderTabs.current),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(channels, key = { it.name }) { tab ->
                    TileWithText(
                        picture = channelPicture(tab, vm, state), logo = channelLogo(tab, vm), badge = true,
                        title = channelName(tab), subtitle = channelSubtitle(tab, vm, state), show = channelKey(tab), morph = tab.name
                    ) { vm.openChannel(tab) }
                }
            }
        } else {
            LazyColumn(state = LocalScroll.current.list("channels:list"), contentPadding = PaddingValues(top = top, bottom = 24.dp + LocalUnderTabs.current)) {
                items(channels, key = { it.name }) { tab ->
                    ListRow(
                        picture = null, logo = channelLogo(tab, vm),
                        title = channelName(tab), subtitle = channelSubtitle(tab, vm, state), logoOnly = true, show = channelKey(tab), morph = tab.name
                    ) { vm.openChannel(tab) }
                }
            }
        } }
    }
}

/** A channel's picture: the newest picture of one of its shows (Prehraj.to: of its top film), else none (the tile shows the logo). */
fun channelPicture(tab: Tab, vm: MainViewModel, state: UiState): String? = when (tab) {
    Tab.JOJ -> state.jojShows.firstOrNull()?.let { state.showPictures["joj:${it.id}"] ?: it.posterUrl }
    Tab.TA3_ARCHIVE -> state.ta3Shows.firstOrNull { it.posterUrl != null }?.posterUrl
    Tab.PREHRAJ -> state.showPictures[MainViewModel.PREHRAJ_PICTURE]
    else -> vm.showsOf(tab, state).let { shows -> shows.firstNotNullOfOrNull { state.showPictures[it.name] } ?: shows.firstNotNullOfOrNull { showPicture(it, state) } }
}

/** A show's picture: the one kept from its last list, else its newest downloaded episode's. */
fun showPicture(ref: ShowRef, state: UiState): String? =
    state.showPictures[ref.name] ?: newestPictures(state.downloadedFiles)[ref.name]

/** Each show's newest downloaded picture, worked out once per downloads list (tiles ask for it on every draw). */
private fun newestPictures(files: List<com.ta3.downloader.DownloadedFile>): Map<String, String> {
    lastPictures?.let { (list, map) -> if (list === files) return map }
    val map = HashMap<String, String>()
    for (f in sortByBroadcast(files)) if (f.showName !in map) downloadedThumbnail(f)?.let { map[f.showName] = it }
    lastPictures = files to map
    return map
}
@Volatile private var lastPictures: Pair<List<com.ta3.downloader.DownloadedFile>, Map<String, String>>? = null

/** A tile with its name and one grey line under it. [morph]: what it is in a [GridOrList], for it and for [ListRow]. */
@Composable
fun TileWithText(picture: String?, logo: Any?, title: String, subtitle: String?, badge: Boolean = false, reserve: Boolean = false, modifier: Modifier = Modifier, show: String? = null, morph: Any? = null, subscribed: Boolean = false, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(8.dp)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, GlassPress, onClick = onClick)) {
        PictureTile(picture, logo, Modifier.fillMaxWidth().morphPicture(morph), badge = badge, show = show, subscribed = subscribed)
        Spacer(Modifier.height(6.dp))
        Box(Modifier.morphText(morph)) { CardText(title, subtitle, 15.sp, 19.sp, reserve) }
    }
}

/** A video's length, in the corner of its picture. */
@Composable
internal fun LengthBadge(length: String, modifier: Modifier = Modifier) = Text(
    length, fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1,
    modifier = modifier.padding(6.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 5.dp, vertical = 1.dp)
)

/** A list row: small picture (or logo), name, grey line, arrow. [wide]: YouTube's row, a 160 dp picture with 12 dp corners. */
@Composable
fun ListRow(
    picture: String?, logo: Any?, title: String, subtitle: String?, logoOnly: Boolean = false,
    /** For a video: a second grey line, and its length on the picture; it plays, so it has no arrow. */
    detail: String? = null, length: String? = null, arrow: Boolean = true, wide: Boolean = false, show: String? = null, morph: Any? = null, onClick: () -> Unit
) {
    // a channel without a logo of its own shows its first word in the logo's place
    val noLogo: @Composable () -> Unit = {
        Text(title.split(" ").first(), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, color = MaterialTheme.colorScheme.onBackground)
    }
    Row(
        Modifier.fillMaxWidth().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, GlassPress, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = if (arrow) Alignment.CenterVertically else Alignment.Top
    ) {
        if (logoOnly) {
            Box(Modifier.size(56.dp).morphPicture(morph).clip(RoundedCornerShape(8.dp)).tilePicture(show, 8.dp).background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                if (logo != null) Logo(logo, 36.dp) else noLogo()
            }
        } else {
            Box {
                PictureTile(picture, logo, Modifier.width(if (wide) 160.dp else if (arrow) 112.dp else 128.dp).morphPicture(morph, if (wide) 12.dp else 8.dp), badge = false, show = show, corner = if (wide) 12.dp else 8.dp)
                if (length != null) LengthBadge(length, Modifier.align(Alignment.BottomEnd))
            }
        }
        Spacer(Modifier.width(14.dp))
        Box(Modifier.weight(1f)) { Column(Modifier.morphText(morph)) {
            Text(title, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, maxLines = if (arrow) 2 else 3, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground)
            if (!subtitle.isNullOrBlank()) Text(subtitle, fontSize = 13.sp, lineHeight = 17.sp, maxLines = if (arrow || detail != null) 1 else 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!detail.isNullOrBlank()) Text(detail, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
        if (arrow) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The white full-width "Prehrať všetko" of a channel page and of Stiahnuté. */
@Composable
fun PlayAllButton(loading: Boolean = false, modifier: Modifier = Modifier, pill: Boolean = false, onClick: () -> Unit) {
    if (pill) {
        PillButton(if (loading) "Načítavam…" else "Prehrať všetko", modifier, enabled = !loading, icon = {
            if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = Color.Black, strokeWidth = 2.dp)
            else Icon(Icons.Default.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }, onClick = onClick)
        return
    }
    Button(
        onClick = onClick,
        enabled = !loading,
        modifier = modifier.fillMaxWidth().heightIn(min = if (pill) 40.dp else 50.dp),
        shape = RoundedCornerShape(if (pill) 20.dp else 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.White, contentColor = Color.Black,
            disabledContainerColor = Color.White.copy(alpha = 0.7f), disabledContentColor = Color.Black
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = if (pill) 0.dp else 10.dp)
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(if (pill) 18.dp else 22.dp), color = Color.Black, strokeWidth = 2.dp)
        else Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(if (pill) 20.dp else 26.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (loading) "Načítavam…" else "Prehrať všetko", fontSize = if (pill) 14.sp else 17.sp, lineHeight = if (pill) 20.sp else 22.sp, fontWeight = FontWeight.Medium)
    }
}

/** The Markíza channels' manual sync: re-reads the site (central list and show archive) now instead of waiting for the caches to age out. */
@Composable
fun SyncFeedButton(syncing: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = !syncing) {
        if (syncing) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else Icon(Icons.Filled.Refresh, "Synchronizovať", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** How a channel page orders its shows: alphabetical either way, or the newest episode first. */
@Composable
fun ShowsSortButton(sort: ShowsSort, onSort: (ShowsSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.AutoMirrored.Filled.Sort, "Zoradiť relácie", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ShowsSort.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.label, fontWeight = if (s == sort) FontWeight.Bold else FontWeight.Normal) },
                    onClick = { open = false; onSort(s) }
                )
            }
        }
    }
}

/**
 * The channel's logo with a name and one grey line beside it: on the channel's page and on its shows' pages, so that
 * going from one to the other nothing moves, only the words change. A long name goes on below, the logo staying put.
 * [word]: stands in the logo's place when there is none.
 */
@Composable
fun LogoHeading(logo: Any?, title: String, meta: String, word: String? = null, trailing: @Composable () -> Unit = {}) {
    val titleLine = 28.sp
    val metaLine = 24.sp
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 14.dp)) {
        if (logo != null || word != null) {
            val lines = with(androidx.compose.ui.platform.LocalDensity.current) { titleLine.toDp() + metaLine.toDp() }
            Box(
                Modifier.padding(top = ((lines - 52.dp) / 2).coerceAtLeast(0.dp)).size(52.dp).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                if (logo != null) Logo(logo, 34.dp)
                else Text(word.orEmpty(), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, color = MaterialTheme.colorScheme.onBackground)
            }
            Spacer(Modifier.width(14.dp))
        }
        // the title column takes whatever the trailing keeps: unweighted, a long two-line
        // title ate the whole row and squeezed the trailing (the subscribe bell) to nothing
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 24.sp, lineHeight = titleLine, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            Text(meta, fontSize = 13.sp, lineHeight = metaLine, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

/**
 * What stands between the white button and the list on a channel's page and on its shows' pages: one small line, then
 * the list's heading with a button at its end. The same on both, so that nothing moves from one to the other.
 */
@Composable
fun UnderPlay(content: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().padding(top = 6.dp).height(with(androidx.compose.ui.platform.LocalDensity.current) { 24.sp.toDp() }),
    verticalAlignment = Alignment.CenterVertically, content = content
)

@Composable
fun ListHeading(title: String, modifier: Modifier = Modifier, button: @Composable () -> Unit) = Row(
    modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically
) {
    Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
    Box(Modifier.offset(x = 12.dp)) { button() }   // its icon ends where the pictures do
}

/** Between [ListHeading] and the first picture. */
val UnderListHeading = 16.dp

/**
 * A channel made of shows, in YouTube's channel layout: a top bar (back, the name once it has scrolled up, ⋮), the banner
 * the channel's tile grew into, round logo with the name, "Prehrať všetko" as a pill, sort chips, then its shows as rows
 * or a grid.
 */
@Composable
fun ChannelPage(tab: Tab, state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val shows = vm.showsOf(tab, state).sortedFor(state.showsSort)
    val logo = channelLogo(tab, vm)
    // on an STVR or Markíza channel page, a tick marks the shows subscribed to (auto-downloaded), as on TA3 archív
    val stvr = channelAt(tab) as? StvrChannel
    val markiza = channelAt(tab) as? MarkizaChannel
    fun subscribedTo(ref: ShowRef): Boolean {
        val legacy = stvr?.legacyFor(ref.title)
        return when {
            stvr != null && legacy != null -> state.showEnabledMap[legacy.name] ?: true
            stvr != null -> ref.name in state.stvrSubscribed
            markiza != null -> ref.name in state.markizaSubscribed
            else -> false
        }
    }
    // a newer one that comes while the page is open waits for the next visit
    val kept = remember(tab) { mutableStateOf<String?>(null) }
    val picture = kept.value ?: channelPicture(tab, vm, state)?.also { kept.value = it }
    val name = channelName(tab)
    val banner: @Composable () -> Unit = { Box(Modifier.morphSame("hero").padding(bottom = 16.dp)) { ChannelBanner(picture, logo) } }
    val chips = rememberPills()
    val header: @Composable (Dp) -> Unit = { pad ->
        Column(Modifier.fillMaxWidth().morphSame("header")) {
            PageHeader(logo, name, showCount(shows.size), Modifier.padding(horizontal = pad))
            Row(Modifier.padding(horizontal = pad).padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayAllButton(loading = state.playAllLoading == tab, pill = true, modifier = Modifier.weight(1f)) { vm.playChannel(context, tab) }
                liveChannelOf(tab)?.let { LiveButton(it) }
            }
            Row(
                Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()).padding(horizontal = pad),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(ShowsSort.NEWEST to "Najnovšie", ShowsSort.NAME_ASC to "A–Z", ShowsSort.NAME_DESC to "Z–A").forEach { (s, label) ->
                    Pill(label, s == state.showsSort, { vm.setShowsSort(s) }, chips)
                }
            }
        }
    }
    val asGrid = LocalScroll.current.grid("channel:${tab.name}")
    val asList = LocalScroll.current.list("channel:${tab.name}:list")
    KeepPlace(state.gridView, asGrid, asList)
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + TOP_BAR
    // the name comes into the top bar as the one under the banner goes up under it
    val density = androidx.compose.ui.platform.LocalDensity.current
    val nameAt = with(density) { 96.dp.toPx() }
    val nameFade by remember(state.gridView, asGrid, asList) {
        derivedStateOf {
            val (i, offset) = if (state.gridView) asGrid.firstVisibleItemIndex to asGrid.firstVisibleItemScrollOffset
                else asList.firstVisibleItemIndex to asList.firstVisibleItemScrollOffset
            nameFade(i, offset, nameAt)
        }
    }
    var menu by remember { mutableStateOf(false) }
    val under = rememberBackdrop()
    Box(modifier.fillMaxSize()) {
        GridOrList(state.gridView, Modifier.fillMaxSize().seenByGlass(under)) { grid -> if (grid) {
            LazyVerticalGrid(
                state = asGrid,
                columns = GridCells.Adaptive(160.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = bar + 8.dp, bottom = 24.dp + LocalUnderTabs.current),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "hero", span = { GridItemSpan(maxLineSpan) }) { banner() }
                item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header(0.dp) }
                items(shows, key = { it.name }) { ref ->
                    TileWithText(
                        picture = showPicture(ref, state), logo = logo, title = ref.title, subtitle = null, modifier = Modifier.padding(top = 16.dp),
                        show = showKey(ref.channel, ref.name), morph = ref.name, subscribed = subscribedTo(ref)
                    ) { vm.openShow(ref) }
                }
            }
        } else {
            LazyColumn(state = asList, contentPadding = PaddingValues(top = bar + 8.dp, bottom = 24.dp + LocalUnderTabs.current)) {
                item(key = "hero") { Box(Modifier.padding(horizontal = 16.dp)) { banner() } }
                item(key = "header") { header(16.dp) }
                items(shows, key = { it.name }) { ref ->
                    ListRow(
                        picture = showPicture(ref, state), logo = logo, title = ref.title, subtitle = if (subscribedTo(ref)) "Odoberané" else null,
                        arrow = false, wide = true, show = showKey(ref.channel, ref.name), morph = ref.name
                    ) { vm.openShow(ref) }
                }
            }
        } }
        ChannelTopBar(under, name, { nameFade }, onBack = { vm.back() }) {
            Box {
                GlassIcon(Icons.Filled.MoreVert, "Ďalšie možnosti") { menu = true }
                GlassMenu(menu, { menu = false }, listOfNotNull(
                    channelAt(tab)?.feed?.let { feed ->
                        if (state.feedSyncing == feed.key) null else MenuAction(Icons.Filled.Refresh, "Synchronizovať") { vm.syncFeed(tab) }
                    },
                    if (state.gridView) MenuAction(Icons.Outlined.ViewAgenda, "Zobraziť ako zoznam") { vm.setGridView(false) }
                    else MenuAction(Icons.Outlined.GridView, "Zobraziť ako mriežku") { vm.setGridView(true) }
                ))
            }
        }
    }
}

/** Under the status bar: back, the page's name (once [nameShown] is up) and what [actions] puts at the end. */
internal val TOP_BAR = 48.dp

@Composable
internal fun BoxScope.ChannelTopBar(under: Backdrop, title: String, nameShown: () -> Float, onBack: () -> Unit, actions: (@Composable () -> Unit)? = null) {
    val status = WindowInsets.statusBars.getTop(androidx.compose.ui.platform.LocalDensity.current)
    val tall = with(androidx.compose.ui.platform.LocalDensity.current) { TOP_BAR.roundToPx() }
    HeaderBand(under, { status + tall })
    val side = if (Look.glass) 12.dp else 4.dp
    CompositionLocalProvider(LocalPageGlass provides under) {
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().then(if (Look.glass) Modifier else Modifier.background(Yt.Page)).statusBarsPadding().height(TOP_BAR).padding(horizontal = side),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeaderGroup { GlassIcon(Icons.AutoMirrored.Filled.ArrowBack, "Späť", size = if (Look.glass) 44.dp else 40.dp, onClick = onBack) }
            Text(
                title, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp).graphicsLayer { alpha = nameShown() }
            )
            if (actions != null) HeaderGroup { actions() }
        }
    }
}

/**
 * A banner in YouTube's shape (344 x 95 dp): the picture its tile grew into, or the logo where there is none. [pending]: the
 * picture is still being looked up (a loader keeps its place); [standIn]: the tile's picture, kept until this one is there.
 */
@Composable
internal fun ChannelBanner(picture: String?, logo: Any?, pending: Boolean = false, standIn: String? = null) {
    val waited = remember { pending && picture == null }
    Box(
        Modifier.fillMaxWidth().aspectRatio(344f / 95f).clip(RoundedCornerShape(12.dp)).pagePicture(12.dp).background(Yt.Glass),
        contentAlignment = Alignment.Center
    ) {
        key(picture) {
            when {
                picture != null -> Picture(picture, Modifier.fillMaxSize(), loaderAtOnce = waited, standIn = standIn)
                standIn != null && (pending || waited) -> Picture(standIn, Modifier.fillMaxSize())
                pending -> PictureLoader(Modifier.fillMaxSize())
                else -> Logo(logo, 40.dp)
            }
        }
    }
}

/** How far the name has come into the top bar: the header (item 1) has gone up under it, [at] px of it. */
internal fun nameFade(index: Int, offset: Int, at: Float) = when {
    index >= 2 -> 1f
    index == 1 -> ((offset - at * 0.5f) / (at * 0.5f)).coerceIn(0f, 1f)
    else -> 0f
}

/** The round logo with the name and one grey line beside it, as at the top of a channel's page. [trailing] ends the row. */
@Composable
internal fun PageHeader(logo: Any?, title: String, meta: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ChannelCircle(logo, title, null, 72.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, color = Yt.Light, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(meta, fontSize = 14.sp, lineHeight = 20.sp, color = Yt.Grey, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

/**
 * The page of a channel with something of its own under the name (a search field, pills), which stays in sight: the
 * picture and the name above it slide away as the list under it is scrolled, and come back when it is pulled down at its top.
 */
@Composable
fun ChannelWithBar(tab: Tab, state: UiState, vm: MainViewModel, modifier: Modifier = Modifier, word: String? = null, video: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val collapse = androidx.compose.runtime.saveable.rememberSaveable(saver = HeaderCollapse.Saver) { HeaderCollapse() }
    collapse.enabled = true
    val kept = remember(tab) { mutableStateOf<String?>(null) }
    val picture = kept.value ?: channelPicture(tab, vm, state)?.also { kept.value = it }
    val density = androidx.compose.ui.platform.LocalDensity.current
    @OptIn(ExperimentalLayoutApi::class)
    val bar = WindowInsets.statusBarsIgnoringVisibility.getTop(density) + with(density) { 58.dp.roundToPx() }   // [ScrolledTopBar]
    var hero by remember { mutableIntStateOf(0) }
    val under = rememberBackdrop()
    Box(modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalHeaderCollapse provides collapse) {
            Column(Modifier.fillMaxSize().seenByGlass(under).nestedScroll(collapse)) {
                Column(Modifier.collapsibleHeader(collapse, keep = bar)) {
                    Box(Modifier.onSizeChanged { hero = it.height }) { ShowHero(picture, logoFor = if (tab == Tab.PREHRAJ) "prehraj" else "", video = video) }
                    Box(Modifier.padding(horizontal = 16.dp)) { LogoHeading(channelLogo(tab, vm), channelName(tab), channelSubtitle(tab, vm, state), word, trailing = { liveChannelOf(tab)?.let { LiveButton(it) } }) }
                }
                content()
            }
        }
        val scrolled by remember(bar) { derivedStateOf { hero > 0 && collapse.offset <= bar - hero } }
        CompositionLocalProvider(LocalPageGlass provides under) {
        BackOnPicture(scrolled, channelName(tab)) { vm.back() }
        // across from the arrow, and as it: on the picture and on the bar that takes its place
        if (tab == Tab.PREHRAJ) SearchOnPicture(scrolled, "Hľadať na Prehraj.to") { vm.goTo(Dest.SEARCH, SearchScope.PREHRAJ) }
        }
    }
}

/** In a list whose sides are [pad] in: as wide as the list itself. */
private fun Modifier.edgeToEdge(pad: Dp) = layout { m, c ->
    val side = pad.roundToPx()
    val p = m.measure(c.copy(minWidth = c.maxWidth + 2 * side, maxWidth = c.maxWidth + 2 * side))
    layout(c.maxWidth, p.height) { p.place(-side, 0) }
}
