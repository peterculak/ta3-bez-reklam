package com.ta3.downloader.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.ChannelLogos
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.ShowRef
import com.ta3.downloader.Tab
import com.ta3.downloader.UiState

/*
 * The library: channels (the sources, in the user's order from Settings) → a channel's shows → a show's page.
 * Nothing here lists channels or shows by hand: they come from UiState.mainTabs and MainViewModel.showsOf.
 */

/** Channels shown in the library: every browsing source the user has, in their order. */
fun channelsOf(state: UiState): List<Tab> = state.mainTabs.filter { it != Tab.DOWNLOADS && it != Tab.SETTINGS }

fun channelName(tab: Tab): String = when (tab) {
    Tab.EPISODES -> "TA3"
    Tab.STVR -> "STVR"
    Tab.TYZDEN -> ".týždeň"
    Tab.YOUTUBE -> "YouTube"
    Tab.JOJ24 -> "JOJ24"
    Tab.JOJ -> "JOJ archív"
    Tab.PREHRAJ -> "Prehraj.to"
    Tab.DOWNLOADS -> "Stiahnuté"
    Tab.SETTINGS -> "Nastavenia"
}

/** The channel's logo, taken from its first show (so a new show source brings its own), or null. */
fun channelLogo(tab: Tab, vm: MainViewModel): Any? = when (tab) {
    Tab.PREHRAJ -> ChannelLogos.fixedLogo("prehraj")
    else -> vm.showsOf(tab).firstOrNull()?.let { ChannelLogos.fixedLogo(it.name) }
}

/** What's under a channel's name: "6 relácií", or what the channel is when it isn't a list of shows. */
fun channelSubtitle(tab: Tab, vm: MainViewModel, state: UiState): String = when (tab) {
    Tab.JOJ -> if (state.jojShows.isNotEmpty()) showCount(state.jojShows.size) else "Archív relácií"
    Tab.PREHRAJ -> "Filmy a seriály"
    else -> showCount(vm.showsOf(tab, state).size)
}

fun showCount(n: Int): String = "$n " + when (n) { 1 -> "relácia"; in 2..4 -> "relácie"; else -> "relácií" }

/** Title row of a library screen: big title, optional back arrow and grid/list switch. */
@Composable
fun LibraryTitle(title: String, onBack: (() -> Unit)? = null, grid: Boolean? = null, onGrid: ((Boolean) -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = if (onBack != null) 4.dp else 16.dp, end = 4.dp, top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Späť", tint = MaterialTheme.colorScheme.onBackground) }
        Text(
            title, fontSize = if (onBack != null) 20.sp else 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f).padding(vertical = 8.dp)
        )
        if (grid != null && onGrid != null) GridToggle(grid, onGrid)
    }
}

@Composable
fun GridToggle(grid: Boolean, onGrid: (Boolean) -> Unit) {
    IconButton(onClick = { onGrid(!grid) }) {
        Icon(
            if (grid) Icons.Outlined.ViewAgenda else Icons.Outlined.GridView,
            if (grid) "Zobraziť ako zoznam" else "Zobraziť ako mriežku",
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
 * a tile never looks broken. [show]: the show it opens ([showKey]), into whose page the picture grows.
 */
@Composable
fun PictureTile(picture: String?, logo: Any?, modifier: Modifier = Modifier, badge: Boolean = true, show: String? = null) {
    Box(modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).tilePicture(show, 8.dp).background(MaterialTheme.colorScheme.surface)) {
        if (picture != null) {
            Picture(picture, Modifier.fillMaxSize())
            if (badge && logo != null) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))))
                Logo(logo, 22.dp, Modifier.align(Alignment.BottomStart).padding(8.dp))
            }
        } else {
            Logo(logo, 40.dp, Modifier.align(Alignment.Center))
        }
    }
}

/** The Channels page: every channel as a picture tile (grid) or a row (list). */
@Composable
fun ChannelsScreen(state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val channels = channelsOf(state)
    Column(modifier.fillMaxSize()) {
        LibraryTitle("Kanály", grid = state.gridView, onGrid = vm::setGridView)
        if (state.gridView) {
            LazyVerticalGrid(
                state = LocalScroll.current.grid("channels"),
                columns = GridCells.Adaptive(160.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(channels, key = { it.name }) { tab ->
                    TileWithText(
                        picture = channelPicture(tab, vm, state), logo = channelLogo(tab, vm), badge = true,
                        title = channelName(tab), subtitle = channelSubtitle(tab, vm, state)
                    ) { vm.openChannel(tab) }
                }
            }
        } else {
            LazyColumn(state = LocalScroll.current.list("channels:list"), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(channels, key = { it.name }) { tab ->
                    ListRow(
                        picture = null, logo = channelLogo(tab, vm),
                        title = channelName(tab), subtitle = channelSubtitle(tab, vm, state), logoOnly = true
                    ) { vm.openChannel(tab) }
                }
            }
        }
    }
}

/** A channel's picture: the newest picture of one of its shows, else none (the tile shows the logo). */
fun channelPicture(tab: Tab, vm: MainViewModel, state: UiState): String? = when (tab) {
    Tab.JOJ -> state.jojShows.firstOrNull { it.posterUrl != null }?.posterUrl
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

/** A tile with its name and one grey line under it. */
@Composable
fun TileWithText(picture: String?, logo: Any?, title: String, subtitle: String?, badge: Boolean = false, reserve: Boolean = false, modifier: Modifier = Modifier, show: String? = null, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)) {
        PictureTile(picture, logo, Modifier.fillMaxWidth(), badge = badge, show = show)
        Spacer(Modifier.height(6.dp))
        CardText(title, subtitle, 15.sp, 19.sp, reserve)
    }
}

/** A video's length, in the corner of its picture. */
@Composable
internal fun LengthBadge(length: String, modifier: Modifier = Modifier) = Text(
    length, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1,
    modifier = modifier.padding(5.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.75f)).padding(horizontal = 5.dp, vertical = 1.dp)
)

/** A list row: small picture (or logo), name, grey line, arrow. */
@Composable
fun ListRow(
    picture: String?, logo: Any?, title: String, subtitle: String?, logoOnly: Boolean = false,
    /** For a video: a second grey line, and its length on the picture; it plays, so it has no arrow. */
    detail: String? = null, length: String? = null, arrow: Boolean = true, show: String? = null, onClick: () -> Unit
) {
    // a channel without a logo of its own shows its first word in the logo's place
    val noLogo: @Composable () -> Unit = {
        Text(title.split(" ").first(), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, color = MaterialTheme.colorScheme.onBackground)
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = if (arrow) Alignment.CenterVertically else Alignment.Top
    ) {
        if (logoOnly) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                if (logo != null) Logo(logo, 36.dp) else noLogo()
            }
        } else {
            Box {
                PictureTile(picture, logo, Modifier.width(if (arrow) 112.dp else 128.dp), badge = false, show = show)
                if (length != null) LengthBadge(length, Modifier.align(Alignment.BottomEnd))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, maxLines = if (arrow) 2 else 3, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground)
            if (!subtitle.isNullOrBlank()) Text(subtitle, fontSize = 13.sp, lineHeight = 17.sp, maxLines = if (arrow || detail != null) 1 else 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!detail.isNullOrBlank()) Text(detail, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (arrow) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The white full-width "Prehrať všetko" of a channel page and of Stiahnuté. */
@Composable
fun PlayAllButton(loading: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = !loading,
        modifier = modifier.fillMaxWidth().heightIn(min = 50.dp),
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.White, contentColor = Color.Black,
            disabledContainerColor = Color.White.copy(alpha = 0.7f), disabledContentColor = Color.Black
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = Color.Black, strokeWidth = 2.dp)
        else Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (loading) "Načítavam…" else "Prehrať všetko", fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * The channel's logo with a name and one grey line beside it: on the channel's page and on its shows' pages, so that
 * going from one to the other nothing moves, only the words change. A long name goes on below, the logo staying put.
 */
@Composable
fun LogoHeading(logo: Any?, title: String, meta: String) {
    val titleLine = 28.sp
    val metaLine = 24.sp
    Row(Modifier.padding(top = 4.dp, bottom = 14.dp)) {
        if (logo != null) {
            val lines = with(androidx.compose.ui.platform.LocalDensity.current) { titleLine.toDp() + metaLine.toDp() }
            Box(
                Modifier.padding(top = ((lines - 52.dp) / 2).coerceAtLeast(0.dp)).size(52.dp).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) { Logo(logo, 34.dp) }
            Spacer(Modifier.width(14.dp))
        }
        Column {
            Text(title, fontSize = 24.sp, lineHeight = titleLine, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            Text(meta, fontSize = 13.sp, lineHeight = metaLine, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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

/** A channel made of shows: name and logo, "Prehrať všetko", then its shows as a grid or list. */
@Composable
fun ChannelPage(tab: Tab, state: UiState, vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val shows = vm.showsOf(tab, state)
    val logo = channelLogo(tab, vm)
    val header: @Composable (Dp) -> Unit = { pad ->
        Column(Modifier.fillMaxWidth().padding(horizontal = pad)) {
            LogoHeading(logo, channelName(tab), showCount(shows.size))
            PlayAllButton(loading = state.playAllLoading == tab) { vm.playChannel(context, tab) }
            UnderPlay { Text("Všetky relácie spolu, od najnovšej", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            ListHeading("Relácie") { GridToggle(state.gridView, vm::setGridView) }
        }
    }
    Column(modifier.fillMaxSize()) {
        LibraryTitle("", onBack = { vm.back() })
        if (state.gridView) {
            LazyVerticalGrid(
                state = LocalScroll.current.grid("channel:${tab.name}"),
                columns = GridCells.Adaptive(160.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(UnderListHeading)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { header(0.dp) }
                items(shows, key = { it.name }) { ref ->
                    TileWithText(picture = showPicture(ref, state), logo = logo, title = ref.title, subtitle = null, show = showKey(ref.channel, ref.name)) { vm.openShow(ref) }
                }
            }
        } else {
            LazyColumn(state = LocalScroll.current.list("channel:${tab.name}:list"), contentPadding = PaddingValues(bottom = 24.dp)) {
                item { header(16.dp) }
                items(shows, key = { it.name }) { ref ->
                    ListRow(picture = showPicture(ref, state), logo = logo, title = ref.title, subtitle = null, show = showKey(ref.channel, ref.name)) { vm.openShow(ref) }
                }
            }
        }
    }
}
