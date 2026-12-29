package com.ta3.downloader.ui

import com.ta3.downloader.CACHED_LABEL
import com.ta3.downloader.isCached
import android.widget.Toast
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

import androidx.compose.animation.*
import androidx.compose.runtime.Immutable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.player.cardsPage
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.graphics.layer.drawLayer
import com.ta3.downloader.*

@Composable
fun DownloaderApp(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // YouTube's Home feed (signed out: the Short to start on) is read once in the background after the first screen is drawn, so the Shorts tab has a Short at once
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (YouTubeAccount.isSignedIn.value) viewModel.loadYtFeed(YtFeed.HOME) else viewModel.loadYtShortsStart()
        }
    }

    // The old collapsing header is gone (bottom bar instead); the helper stays off for screens that still use it
    val headerCollapse = remember { HeaderCollapse() }

    // back: show → channel → channels → Home (the film page handles its own back on top of this)
    androidx.activity.compose.BackHandler(enabled = viewModel.backOf(state) != null) { viewModel.back() }

    // the player service is connected before a page needs it, so its player is there from the page's first frame
    LaunchedEffect(Unit) { withFrameNanos { }; com.ta3.downloader.player.Playback.withController(context) { } }

    // rows and buttons that don't choose their own show no tap effect at all (no ripple, no grey ground)
    CompositionLocalProvider(LocalOpenFreeSpace provides viewModel::openFreeSpace, LocalYtSave provides viewModel, LocalScroll provides viewModel.browseScroll, LocalHeaderCollapse provides headerCollapse, androidx.compose.foundation.LocalIndication provides NoTapEffect) {
    val stage = com.ta3.downloader.player.PlayerStage
    val backdrop = rememberBackdrop()   // the pages, for the glass theme's tabs
    val folding = with(LocalDensity.current) { remember(density) { com.ta3.downloader.ui.glass.FoldRule(com.ta3.downloader.ui.glass.FoldAt.toPx(), com.ta3.downloader.ui.glass.UnfoldAt.toPx(), hideAfter = 140.dp.toPx(), backAfter = 24.dp.toPx()) { away ->
        if (Look.glass && !stage.pageShown && BottomTabs.down.targetValue != (if (away) 1f else 0f)) scope.launch { if (away) BottomTabs.hide() else BottomTabs.show() }
    } } }
    val screenNow = screenOf(state)
    LaunchedEffect(screenNow) { folding.show(screenNow) }
    val menus = remember { com.ta3.downloader.ui.glass.Menus(scope) }
    val whole = rememberBackdrop()   // everything, for the menus over it; kept only while one is there
    CompositionLocalProvider(com.ta3.downloader.ui.glass.LocalMenus provides menus, com.ta3.downloader.ui.glass.LocalGlass provides whole) {
    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().drawWithContent {
        if (menus.spot == null) drawContent()
        else { whole.page.record { this@drawWithContent.drawContent() }; drawLayer(whole.page) }
    }) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            // a page's player: the bar fades with its sheet into cinema mode, and is out of the way once gone; when the
            // video goes small from there, the bar rises from below with it
            Column(
                Modifier.layout { m, c -> val p = m.measure(c); layout(p.width, p.height) { if (stage.tabsAlpha() > 0f) p.place(0, 0) } }
                    .graphicsLayer { alpha = stage.tabsAlpha(); translationY = size.height * stage.tabsDown() }
                    .drawWithContent { drawContent(); if (!Look.glass) com.ta3.downloader.player.ShortsPage.run { dotOnTabs() } }
            ) {
                // on the phone what plays floats in the corner instead (PlayerStage)
                if (!stage.pageShown && com.ta3.downloader.player.Tv.device != null) Box(Modifier.graphicsLayer { translationY = BottomTabs.HEIGHT.toPx() * BottomTabs.down.value }) { MiniPlayer(viewModel::openPlayer) }
                BottomNav((state.vyFrom ?: state.dest).let { if (it == Dest.CHANNELS || it == Dest.NAZIVO || it == Dest.GUIDE) Dest.HOME else it }, state.activeDownloads.values, backdrop, folding, onHome = state.dest == Dest.HOME) { dest ->
                    if (dest == state.dest && !stage.pageShown && !com.ta3.downloader.player.PlayerPage.covers && state.movieDetail == null && TabAgain.press(dest)) { folding.atTop(); return@BottomNav }
                    viewModel.goTo(dest)
                }
            }
        }
    ) { innerPadding ->
        val scope = rememberCoroutineScope()
        val flick = with(androidx.compose.ui.platform.LocalDensity.current) { BottomTabs.FLICK.toPx() }
        val flicks = remember(flick) { FlickHidesTabs(scope, flick) { !stage.pageShown && !Look.glass } }   // glass: FoldRule
        // another page, or a player's, starts with the tabs there
        LaunchedEffect(screenOf(state), stage.pageShown) { BottomTabs.show() }
        // the page goes on under the tabs while they are away (read in layout, so sliding recomposes nothing)
        // a tap on the strip where they were, while they are away, brings them back instead of opening the card under it
        val reveal = Modifier.pointerInput(innerPadding, stage) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                val top = size.height - innerPadding.calculateBottomPadding().toPx()
                if (BottomTabs.down.value > 0.5f && !stage.pageShown && down.position.y in top..(top + BottomTabs.HEIGHT.toPx())) {
                    val up = waitForUpOrCancellation(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    if (up != null) { up.consume(); folding.stay(); scope.launch { BottomTabs.show() } }
                }
            }
        }
        val pad = Modifier.nestedScroll(flicks).nestedScroll(folding).then(reveal).layout { m, c ->
            val below = if (Look.glass) 0 else (innerPadding.calculateBottomPadding() - if (BottomTabs.roomy) BottomTabs.HEIGHT else 0.dp).roundToPx()
            val h = (c.maxHeight - below).coerceAtLeast(0)
            val page = m.measure(c.copy(minHeight = minOf(c.minHeight, h), maxHeight = h))
            layout(page.width, c.maxHeight) { page.place(0, 0) }
        }
        // all that can be under the tabs, for their glass
        Box(Modifier.fillMaxSize().seenByGlass(backdrop)) {
        CompositionLocalProvider(LocalBottomBar provides innerPadding.calculateBottomPadding()) {
            CompositionLocalProvider(LocalUnderTabs provides if (Look.glass) innerPadding.calculateBottomPadding() else 0.dp) {
                Screens(state, viewModel, pad)
            }
            // under the players' pages, which cover it as they open
            Notices(
                allowed = !stage.pageShown && !com.ta3.downloader.player.PlayerPage.covers && state.movieDetail == null &&
                    com.ta3.downloader.player.CardPreview.takeover == null && !LookNews.notice.due,
                updates = state.dest != Dest.SETTINGS,
                onHome = state.dest == Dest.HOME,
                onSettings = viewModel::openPreviewSettings, onHomeSettings = viewModel::openHomeSettings,
                downloading = state.activeDownloads.values.any { it.running && it.listed }, onLiveSettings = viewModel::openLiveSettings,
                onLookSettings = viewModel::openLookSettings
            )
        }

        CompositionLocalProvider(LocalBottomBar provides innerPadding.calculateBottomPadding()) {
            com.ta3.downloader.player.PlayerPageHost()
            MovieDetailScreen(state, viewModel)
            CompositionLocalProvider(com.ta3.downloader.player.LocalWatchFeed provides com.ta3.downloader.player.WatchFeed(state, viewModel)) {
                com.ta3.downloader.player.PlayerStageHost(LocalBottomBar.current, viewModel::openPlayer)
            }
            com.ta3.downloader.player.TakeoverHost()
            com.ta3.downloader.player.ScrollWatcher()
            com.ta3.downloader.player.ShortsHost(state, viewModel, LocalBottomBar.current)
        }
        }

        FilmMenuHost()
        LookNewsHost(
            allowed = state.dest == Dest.HOME && !stage.pageShown && !com.ta3.downloader.player.PlayerPage.covers && state.movieDetail == null &&
                com.ta3.downloader.player.CardPreview.takeover == null && state.pendingShareUrl == null
        )
        state.ytRule?.let { YouTubeRuleSheet(it, state, viewModel) }
        if (state.freeSpaceOpen) FreeSpaceSheet(state, viewModel)
        // Uložiť do playlistu: over the players' pages too
        YtSaveHost(state, viewModel, innerPadding.calculateBottomPadding())

        // Shared YouTube Video Prompt
        state.pendingShareUrl?.let { url ->
            AppAlert(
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
            AppAlert(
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

        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            DownloadsNotice(
                state.activeDownloads, allowed = state.dest != Dest.DOWNLOADED && !stage.pageShown && state.movieDetail == null,
                onOpen = { viewModel.goTo(Dest.DOWNLOADED) }
            )
        }
        // a failed one is marked on the tab until Stiahnuté shows it
        val unseen = state.activeDownloads.values.any { it.status == DownloadStatus.FAILED && !it.failureSeen }
        LaunchedEffect(state.dest, unseen) { if (unseen && state.dest == Dest.DOWNLOADED) DownloadStateTracker.failuresSeen() }
    }
    }
    com.ta3.downloader.ui.glass.MenuLayer(menus)
    }
    }
    }
}

/** Which screen is up: the bottom-bar place, the open channel, and whether a show page is open over it. */
private data class Screen(val dest: Dest, val channel: Tab?, val show: Boolean, val page: String?) {
    /** The show whose page this is, as its tiles know it. */
    val showKey get() = if (channel != null && page != null) showKey(channel, page) else null
    /** A channel's own page, not one of its shows'. */
    val ofChannel get() = channel != null && page == null && !show
    /** The tile this was opened from. */
    val tileKey get() = showKey ?: channel?.takeIf { ofChannel }?.let(::channelKey)
}

private fun screenOf(st: UiState): Screen {
    val inChannels = st.dest == Dest.CHANNELS
    val channel = if (inChannels) st.openChannel else null
    return Screen(
        st.dest, channel,
        show = channel != null && channel != Tab.JOJ && channel != Tab.TA3_ARCHIVE && st.showOpen,
        // which show is open, so opening another one is a new screen (not a switch back to the old page)
        page = when {
            st.dest == Dest.SEARCH -> st.searchScope.name
            st.dest == Dest.VY -> st.vyPage
            st.dest == Dest.GUIDE -> st.programme?.key
            channel == Tab.JOJ -> st.jojSelectedShow?.id?.toString()
            channel == Tab.TA3_ARCHIVE -> st.ta3SelectedShow?.slug
            !st.showOpen -> if (channel == Tab.YOUTUBE) st.ytPage?.key else null
            channel == Tab.YOUTUBE || channel == Tab.JOJ24 -> st.selectedYtChannel?.name
            else -> st.open[channel]?.show?.name
        }
    )
}

/**
 * A screen as last drawn. Compared by identity, so a hidden one handed the same [Frame] again is skipped instead of
 * recomposed on every state change.
 */
@Immutable
private class Frame(val state: UiState, val vm: MainViewModel)

/** A built screen: one per bottom-bar tab stays alive, and while a page opens or closes the one before it too. */
@Stable
private class Layer(val screen: Screen, var frame: Frame, shown: Float, z: Float) {
    /** How far in it is: 0 = not seen, 1 = all there. */
    var shown by mutableFloatStateOf(shown)
    var z by mutableFloatStateOf(z)
    /** Built in its place, still unseen, so that it is known where its picture is. */
    var placed by mutableStateOf(false)
    val pictures = FlyingPictures()
    /** It comes with a picture growing (or shrinking) into it from the screen below. */
    var flight by mutableStateOf<Flight?>(null)
    /** A channel opening or closing: its page has a white button, so it comes evenly instead of mostly in the first frames. */
    var evenly = false
    private var even by mutableFloatStateOf(0f)
    /** A tab change (issue 18): the page rises from [rise] dp below while it fades in on its own, quicker than it rises. */
    var rise by mutableFloatStateOf(0f)
    private var fade by mutableFloatStateOf(1f)
    private var fading by mutableStateOf(false)
    /** Still coming in with a tab change: faded out when another tab is tapped. */
    val coming get() = fading

    /** A page still coming in that another tap leaves: fades out to nothing in [Motion.TAB_FADE], keeping its rise. */
    suspend fun fadeOut() {
        if (!fading) return
        val scale = kotlin.coroutines.coroutineContext[androidx.compose.ui.MotionDurationScale]?.scaleFactor ?: 1f
        val from = fade
        val ms = Motion.TAB_FADE * from * scale
        var start = 0L
        do {
            val done = withFrameNanos { now ->
                if (start == 0L) start = now - FRAME_NS
                val t = if (ms <= 0f) 1f else ((now - start) / 1e6f / ms).coerceAtMost(1f)
                fade = if (t == 1f) 0f else from * (1f - Motion.Blend.transform(t))
                t == 1f
            }
        } while (!done)
        shown = 0f
        fading = false
    }

    val alpha get() = if (fading) fade else if (flight == null) shown else if (evenly) even else (shown / Motion.PAGE_IN_AT).coerceAtMost(1f)

    /** Neither dark nor low nor half faded. */
    fun reset() { fading = false; fade = 1f; rise = 0f }

    /** Starts a tab change for a page that is not seen yet: invisible, 12 dp low. */
    fun startTabIn() { fade = 0f; rise = TAB_RISE_DP; fading = true; shown = 0.001f }

    /** Takes a page coming in with a tab change on to all there, from wherever it is; [shown] is 1 only when both are done. */
    suspend fun tabIn() {
        if (!fading) return
        val scale = kotlin.coroutines.coroutineContext[androidx.compose.ui.MotionDurationScale]?.scaleFactor ?: 1f
        val fadeFrom = fade
        val riseFrom = rise
        val fadeMs = Motion.TAB_FADE * (1f - fadeFrom) * scale
        val riseMs = Motion.TAB_RISE * (riseFrom / TAB_RISE_DP) * scale
        var start = 0L
        do {
            val done = withFrameNanos { now ->
                if (start == 0L) start = now - FRAME_NS
                val ms = (now - start) / 1e6f
                val tf = if (fadeMs <= 0f) 1f else (ms / fadeMs).coerceAtMost(1f)
                val tr = if (riseMs <= 0f) 1f else (ms / riseMs).coerceAtMost(1f)
                fade = if (tf == 1f) 1f else fadeFrom + (1f - fadeFrom) * Motion.Blend.transform(tf)
                rise = if (tr == 1f) 0f else riseFrom * (1f - Motion.StandardDecelerate.transform(tr))
                shown = if (tf == 1f && tr == 1f) 1f else (1f - rise / TAB_RISE_DP).coerceIn(0.001f, 0.999f)
                tf == 1f && tr == 1f
            }
        } while (!done)
        fading = false
    }

    fun fly(f: Flight, evenly: Boolean) { even = shown; this.evenly = evenly; flight = f }

    /** Takes it to [to] from wherever it is, the first step in the very next frame. */
    suspend fun go(to: Float, opening: Boolean = true, takes: Int? = null) {
        if (fading) { shown = fade; fading = false }
        val from = shown
        if (from == to) return
        val evenFrom = even
        val full = takes ?: if (flight == null) Motion.BLEND else if (opening) Motion.GROW else Motion.SHRINK
        // turned round on the way: shorter, as there is less of it to go
        val ms = maxOf(full * kotlin.math.abs(to - from), minOf(full, Motion.BLEND).toFloat()) *
            (kotlin.coroutines.coroutineContext[androidx.compose.ui.MotionDurationScale]?.scaleFactor ?: 1f)
        val easing = if (flight == null) Motion.Blend else Motion.Standard
        var start = 0L
        do {
            val done = withFrameNanos { now ->
                if (start == 0L) start = now - FRAME_NS
                val t = if (ms <= 0f) 1f else ((now - start) / 1e6f / ms).coerceAtMost(1f)
                shown = if (t == 1f) to else from + (to - from) * easing.transform(t)
                even = if (t == 1f) to else evenFrom + (to - evenFrom) * Motion.Blend.transform(t)
                t == 1f
            }
        } while (!done)
    }
}

/** How far below its place a page starts when the bottom-bar tab changes (issue 18). */
private const val TAB_RISE_DP = 12f

/** A frame at 90 Hz: what a movement has already done in its first one. */
private const val FRAME_NS = 11_000_000L

/** Whether the screen around the caller is the one on show (tabs stay alive, hidden, after you leave them). */
val LocalScreenShown = compositionLocalOf { true }

/** How far (px) the page of the layer is still below its place with a tab change (issue 22c): its header row moves up by it, so it stays put. */
val LocalTabRise = compositionLocalOf<() -> Float> { { 0f } }

/** The height of the app's bottom bar (and mini player), for a page that draws under it (Stiahnuté's player). */
val LocalBottomBar = compositionLocalOf { 0.dp }

/**
 * The screens. Going anywhere blends the old screen straight into the new one: the new one fades in on top of the old,
 * which stays whole under it until it is covered, so there is never an empty moment between them.
 * - Each bottom-bar tab's screen stays alive once visited, so a tab switch blends two finished screens at once.
 * - Opening something or going back builds the new page first, unseen, while the old one stays on show.
 * - A show's page grows out of its tile and shrinks back into it ([Flight]) while the rest blends, when both can be seen.
 *   A channel's tile grows into its page's top picture in the same way.
 * - A page with the player on top is blended in and out by the player ([PlayerStage]), which covers it.
 */
@Composable
private fun Screens(state: UiState, viewModel: MainViewModel, pad: Modifier) {
    val screen = screenOf(state)
    val saveable = rememberSaveableStateHolder()
    val layers = remember { mutableStateListOf(Layer(screen, Frame(state, viewModel), 1f, 0f)) }
    var target by remember { mutableStateOf(layers.first()) }
    val latest by rememberUpdatedState(state)
    val stage = com.ta3.downloader.player.PlayerStage
    val bg = MaterialTheme.colorScheme.background

    val graphics = androidx.compose.ui.platform.LocalGraphicsContext.current
    LaunchedEffect(screen) {
        val covered = stage.alpha.value > 0.9f && stage.small.value < 0.1f   // only the player's page is seen
        val before = target
        var top = layers.lastOrNull { it.screen == screen }
        // [l] alone is left: the others are gone, or wait unseen for their tab
        fun settle(l: Layer) {
            for (o in layers.toList()) {
                o.flight?.end()
                o.flight = null
                o.placed = false
                o.reset()
                if (o === l) continue
                o.shown = 0f
                if (o.screen.dest == screen.dest || layers.any { it.screen.dest == o.screen.dest && it.z > o.z }) layers.remove(o)
            }
        }
        // a page left again before any of it was seen would lie there unseen and take the taps
        for (l in layers) if (l !== top && l.shown == 0f) l.placed = false
        if (top === target && layers.none { it !== top && it.shown > 0f } && top.shown == 1f) { settle(top); return@LaunchedEffect }
        // into a show from its tile, or back out of it; a tab is only blended, whatever is on it
        val sameTab = screen.dest == before.screen.dest
        val opensChannel = sameTab && screen.ofChannel && before.screen.channel == null
        val closesChannel = sameTab && screen.channel == null && before.screen.ofChannel
        val opens = screen.page != null && viewModel.intoShow || opensChannel
        val closes = screen.page == null && before.screen.page != null && sameTab && screen.channel == before.screen.channel || closesChannel
        val fresh = top == null
        // the Shorts tab shows its Short at once under the page it came from, which fades out over it
        val underOthers = screen.dest == Dest.SHORTS && !covered
        if (top == null) {
            top = Layer(screen, Frame(latest, viewModel), 0f, if (underOthers) layers.minOf { it.z } - 1f else layers.maxOf { it.z } + 1f)
            top.placed = !covered && (opens || closes)
            layers.add(top)
            withFrameNanos { }   // built and measured, unseen
        } else if (top.shown == 0f) { top.z = if (underOthers) layers.minOf { it.z } - 1f else layers.maxOf { it.z } + 1f; top.placed = !covered && opens }
        val blended = top
        if (blended.placed && blended.shown == 0f) withFrameNanos {
            if (!fresh && blended.pictures.page?.seen != true) return@withFrameNanos
            val (page, list) = if (opens) blended to before else before to blended
            val picture = page.pictures.page?.takeIf { it.seen }
            val tile = page.screen.tileKey?.let { list.pictures.tiles[it] }?.takeIf { it.seen }
            if (picture != null && tile != null) {
                val air = before.flight?.takeIf { it.flying && before.shown < 1f }?.box?.takeIf { closes }
                blended.fly(
                    if (opens) Flight(graphics, tile, picture, page.pictures.over, true)
                    else Flight(graphics, picture, tile, page.pictures.over, false, air),
                    evenly = opensChannel || closesChannel
                )
            }
        }
        target = blended
        if (underOthers) blended.shown = 1f
        // left again before they were done: what is above goes away from where it is
        val above = layers.filter { it.z > blended.z && it.shown > 0f }
        fun snap() { blended.reset(); blended.shown = 1f; above.forEach { it.shown = 0f } }
        if (covered) snap()
        else {
            if (screen.dest == Dest.DOWNLOADED) {
                withFrameNanos { }   // the page has said whether it comes with the player
                withFrameNanos { }
                if (stage.pageShown) kotlinx.coroutines.withTimeoutOrNull(1500) {
                    androidx.compose.runtime.snapshotFlow { !stage.pageShown || stage.alpha.value == 1f && stage.small.value == 0f }.first { it }
                }
                if (stage.pageShown && stage.alpha.value == 1f) snap()
            }
            // a change of bottom-bar tab: the old page stays as it is under the new one, which fades in and rises a little
            val tabChange = !sameTab && !underOthers && blended.shown < 1f
            if (tabChange) {
                blended.startTabIn()
            }
            kotlinx.coroutines.coroutineScope {
                // the Short is there at once, the page it came from fades out over it
                above.forEach {
                    launch {
                        if (underOthers) it.go(0f, opening = false, takes = Motion.TAB_RISE)
                        else if (it.coming) it.fadeOut()
                        else it.go(0f, opening = false)
                    }
                }
                if (tabChange) layers.filter { it !== blended && it.z < blended.z && it.coming }.forEach { launch { it.fadeOut() } }
                // a picture still in the air under the new page lands where it was going
                layers.filter { it !== blended && it.z < blended.z && it.flight?.flying == true && it.shown > 0f && it.shown < 1f }
                    .forEach { launch { it.go(if (it === before) 1f else 0f) } }
                if (tabChange) blended.tabIn() else blended.go(1f, opening = opens)
            }
        }
        settle(blended)
    }

    // the live state goes to the screen it describes; the others keep their last frame
    layers.lastOrNull { it.screen == screen }?.let { it.frame = Frame(state, viewModel) }

    Box(Modifier.fillMaxSize()) {
        for (layer in layers) key(layer) {
            val active = layer === target
            val dpPx = LocalDensity.current.density
            val riseOf = remember(layer, dpPx) { { layer.rise * dpPx } }
            Box(
                Modifier.fillMaxSize().zIndex(layer.z)
                    // a screen not seen isn't placed: not drawn, not touchable, but still alive
                    .layout { m, c -> val p = m.measure(c); layout(p.width, p.height) { if (active || layer.placed || layer.shown > 0f) p.place(0, 0) } }
                    .graphicsLayer { alpha = layer.alpha; translationY = layer.rise * density }
                    .background(bg)
            ) {
                CompositionLocalProvider(LocalScreenShown provides active, LocalFlyingPictures provides layer.pictures, LocalTabRise provides riseOf) {
                    saveable.SaveableStateProvider(layer.screen.toString()) { TabScreen(layer.frame, pad) }
                }
                // dark band behind the status bar so scrolled content never runs under the clock (channels' and shows' pages have a picture there)
                // (glass has its own there)
                if (!Look.glass && layer.screen.channel == null && layer.screen.dest != Dest.HOME && !(layer.screen.dest == Dest.VY && layer.screen.page == null)) Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(bg.copy(alpha = 0.92f)))
            }
            layer.flight?.let { f -> key(f) { FlightHost(f, Modifier.zIndex(layer.z + 0.5f), way = { layer.shown }, fade = { layer.alpha }) } }
        }
    }
}

@Composable
private fun TabScreen(frame: Frame, pad: Modifier) = ScreenContent(frame.state, frame.vm, pad)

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
                tab == Tab.JOJ -> JojTab(state, viewModel, pad)
                tab == Tab.TA3_ARCHIVE && state.ta3SelectedShow != null -> Ta3ArchiveShowScreen(state = state, viewModel = viewModel, modifier = pad)
                tab == Tab.TA3_ARCHIVE -> Ta3ArchiveTab(state, viewModel, pad)
                tab == Tab.PREHRAJ -> ChannelWithBar(tab, state, viewModel, pad) {
                    PrehrajBrowse(
                        state,
                        BrowseActions(
                            onLoad = { viewModel.loadBrowse() },
                            onType = { viewModel.setBrowseType(it) },
                            onGenre = { viewModel.selectBrowseGenre(it) },
                            onSort = { viewModel.setBrowseSort(it) },
                            onLoadMoreGenre = { viewModel.loadMoreGenre() },
                            onOpenItem = { viewModel.openBrowseItem(it) },
                            onHoldItem = { FilmMenu.of(it, viewModel) },
                            scroll = viewModel.browseScroll
                        )
                    )
                }
                tab == Tab.YOUTUBE && !state.showOpen -> state.ytPage?.let { YouTubeChannelPage(it, state, viewModel, pad) } ?: YouTubeHome(state, viewModel, pad)
                !state.showOpen -> ChannelPage(tab, state, viewModel, pad)
                else -> {
                    val back = { viewModel.back(); Unit }
                    when (tab) {
                        Tab.YOUTUBE -> YouTubeTab(state, viewModel, pad, joj24 = false, onBack = back)
                        Tab.JOJ24 -> YouTubeTab(state, viewModel, pad, joj24 = true, onBack = back)
                        else -> channelAt(tab)?.let { ChannelShowPage(it, state, viewModel, pad, back) } ?: ChannelPage(tab, state, viewModel, pad)
                    }
                }
            }
        }
        // full height: its player's cinema mode covers the bottom bar (the page leaves room for it otherwise)
        Dest.DOWNLOADED -> Column(pad) {
            DownloadsTab(
                state = state,
                onDelete = { viewModel.deleteDownload(it.episodeUrl) },
                actions = remember(viewModel, context) { feedActions(viewModel, context) },
                onCancel = { viewModel.cancelDownload(it.episode.url) },
                onRetry = { viewModel.retryDownload(it) },
                onClearAll = { viewModel.clearAllDownloads() },
                onChannel = viewModel::setDownloadsChannel,
                onSwipeTipSeen = viewModel::swipeTipSeen,
                onSearch = { viewModel.goTo(Dest.SEARCH, SearchScope.DOWNLOADS) },
                onPage = { viewModel.goTo(it) }
            )
        }
        Dest.NAZIVO -> NazivoScreen(state, viewModel, pad)
        Dest.GUIDE -> state.programme?.let { ProgrammePage(it, state, viewModel, pad) } ?: GuideScreen(state, viewModel, pad)
        Dest.SHORTS -> com.ta3.downloader.player.ShortsTab(state, viewModel)
        Dest.VY -> VyScreen(state, viewModel, pad)
        Dest.SEARCH -> SearchScreen(state, viewModel, pad, scope = state.searchScope)
        Dest.SETTINGS -> HeadedPage(pad, header = { LibraryTitle("Nastavenia") }) { top ->
            SettingsTab(
            top = top,
            state = state,
            onIntervalChange = { viewModel.setSyncInterval(it) },
            onAutoDownloadToggle = { viewModel.setAutoDownloadEnabled(it) },
            onAutoDeleteToggle = { viewModel.setAutoDeleteEnabled(it) },
            onAutoDeleteDaysChange = { viewModel.setAutoDeleteDays(it) },
            onAutoDeleteVideoDaysChange = { viewModel.setAutoDeleteVideoDays(it) },
            onAutoVideoToggle = { viewModel.setAutoDownloadVideo(it) },
            onVideoOnMobileToggle = { viewModel.setVideoOnMobile(it) },
            onKeepYouTubeToggle = { viewModel.setKeepYoutubeDownloads(it) },
            onMinVideoDurationChange = { show, minutes -> viewModel.setShowMinDuration(show, minutes) },
            onManualCleanup = {
                scope.launch {
                    val count = viewModel.runManualCleanup()
                    if (count > 0) {
                        Toast.makeText(context, "Vymazaných epizód: $count", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Nie je čo vymazať", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onWifiOnlyToggle = { viewModel.setWifiOnly(it) },
            onShowToggle = { name, enabled -> viewModel.setShowEnabled(name, enabled) },
            onYtChannelToggle = { name, enabled -> viewModel.setYtChannelEnabled(name, enabled) },
            onPrehrajEmailChange = { viewModel.setPrehrajEmail(it) },
            onPrehrajPasswordChange = { viewModel.setPrehrajPassword(it) },
            onPrehrajLogin = { viewModel.loginPrehraj() },
            onAddCustomChannel = { url, name -> viewModel.addCustomYouTubeChannel(url, name) },
            onEditCustomChannel = { oldName, url, name -> viewModel.editCustomYouTubeChannel(oldName, url, name) },
            onRemoveCustomChannel = { name -> viewModel.removeCustomYouTubeChannel(name) },
            onCustomChannelUrlChange = viewModel::setCustomChannelUrlInput,
            onCustomChannelNameChange = viewModel::setCustomChannelNameInput,
            onMoveShow = viewModel::moveShow,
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

/** YouTube's bottom bar: 48 dp of icons alone, the current one filled. Hľadať is on top of Home. */
@Composable
private fun BottomNav(current: Dest, active: Collection<ActiveDownload>, backdrop: Backdrop, folding: com.ta3.downloader.ui.glass.FoldRule, onHome: Boolean, onGo: (Dest) -> Unit) {
    val items = listOf(
        Triple(Dest.HOME, "Domov", YtIcons.Home to YtIcons.HomeOn),
        Triple(Dest.SHORTS, "Shorts", YtIcons.Shorts to YtIcons.ShortsOn),
        Triple(Dest.DOWNLOADED, "Stiahnuté", YtIcons.Download to YtIcons.Download),
        Triple(Dest.VY, "Vy", YtIcons.Person to YtIcons.PersonOn)
    )
    val signedIn by YouTubeAccount.isSignedIn.collectAsState()
    val profile by YouTubeAccount.profile.collectAsState()
    val face = @Composable { i: Int ->
        val (dest, _, icons) = items[i]
        val selected = dest == current
        val picture = if (dest == Dest.VY) profile?.picture?.takeIf { signedIn }?.let { android.net.Uri.fromFile(it).toString() } else null
        val icon = @Composable { m: Modifier ->
            if (picture != null) AvatarTab(picture, selected, m)
            else androidx.compose.animation.Crossfade(selected, animationSpec = Motion.change(), label = "tab") { on -> Icon(if (on) icons.second else icons.first, null, tint = if (on || Look.glass) Yt.Light else Yt.Grey, modifier = m.size(27.dp)) }
        }
        if (dest == Dest.DOWNLOADED) DownloadsTabIcon(active, icon) else icon(Modifier)
    }
    if (Look.glass) {
        val tabs = items.map { (dest, label, icons) ->
            val picture = if (dest == Dest.VY) profile?.picture?.takeIf { signedIn }?.let { android.net.Uri.fromFile(it).toString() } else null
            com.ta3.downloader.ui.glass.GlassTab(
                label, icons.second, picture?.let { p -> { AvatarTab(p, dest == current) } },
                if (dest == Dest.DOWNLOADED) { icon -> DownloadsTabIcon(active, icon) } else null,
                lift = if (dest == Dest.HOME) 1.dp else 0.dp   // the house is heavier at the bottom
            )
        }
        // a page of none of them (Nastavenia) leaves the last one lit
        var last by remember { mutableIntStateOf(0) }
        val at = items.indexOfFirst { it.first == current }.let { if (it >= 0) it else last }
        SideEffect { last = at }
        val middle = com.ta3.downloader.ui.glass.Middle.ofHome.takeIf { onHome }
        val line = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
        CompositionLocalProvider(com.ta3.downloader.ui.glass.LocalGlass provides backdrop) {
            val room = com.ta3.downloader.ui.glass.BarHeight + (line + 4.dp).coerceAtLeast(BarGap)
            // scrolling on takes it all the way out (moved by placing it, so that the glass keeps to what is behind it)
            Box(Modifier.fillMaxWidth().height(room).offset { androidx.compose.ui.unit.IntOffset(0, (room.toPx() * BottomTabs.down.value).toInt()) }) {
                com.ta3.downloader.ui.glass.GlassBar(
                    tabs, at, middle?.labels.orEmpty(), middle?.chosen ?: 0, folding.folded, { folding.tight },
                    onTab = { if (folding.folded) folding.keepOpen() else onGo(items[it].first) },
                    onSpan = { middle?.onChoose?.invoke(it) }
                )
            }
        }
        return
    }
    val ground = MaterialTheme.colorScheme.background
    // one source per tab, shared by what is tapped (over the whole bar) and the pill behind the icon that shows it
    val sources = remember { items.map { androidx.compose.foundation.interaction.MutableInteractionSource() } }
    Box {
    Column {
        // they slide behind the strip of the gesture line, which stays
        Box(Modifier.fillMaxWidth().height(BottomTabs.HEIGHT).clipToBounds()) {
        Row(Modifier.fillMaxSize().graphicsLayer { translationY = size.height * BottomTabs.down.value }.background(ground)) {
            items.forEachIndexed { i, (dest, label, icons) ->
                val selected = dest == current
                val pressed by sources[i].collectIsPressedAsState()
                // no shape behind the icon (nothing to show it off-centre): the current tab is the filled white icon, the others
                // outlined grey, and a press shrinks the icon a little
                val grow by androidx.compose.animation.core.animateFloatAsState(
                    if (pressed) 0.84f else 1f, androidx.compose.animation.core.tween(if (pressed) 100 else 200), label = "tabPress"
                )
                Box(
                    Modifier.weight(1f).fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    // measured on YouTube's: icons 27 dp, their centre 31.6 dp under the bar's top line (not 24)
                    // as the bar goes down they go half as far, so they stay in the middle of what is left of it, and shrink
                    Box(Modifier.offset(y = 7.8.dp).graphicsLayer {
                        translationY = -BottomTabs.HEIGHT.toPx() * BottomTabs.down.value / 2
                        val s = grow * BottomTabs.iconScale(); scaleX = s; scaleY = s
                    }, contentAlignment = Alignment.Center) {
                        face(i)
                    }
                }
            }
        }
        HorizontalDivider(Modifier.graphicsLayer { translationY = BottomTabs.HEIGHT.toPx() * BottomTabs.down.value }, thickness = 0.5.dp, color = Yt.Divider)
        }
        Spacer(Modifier.fillMaxWidth().background(ground).navigationBarsPadding())
    }
    // each tab is tapped over the whole bar, down to the edge of the screen (not only on its 48 dp of icon), while they are there
    Row(Modifier.matchParentSize()) {
        items.forEach { (dest, label, _) ->
            Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = label; this.selected = dest == current }
                .clickable(enabled = BottomTabs.down.value < 0.5f, interactionSource = sources[items.indexOfFirst { it.first == dest }], indication = null) { onGo(dest) })
        }
    }
    }
}

/**
 * Vy as the signed-in user's round picture, as in YouTube's bar (measured on the phone 2026-12-20, 460 dpi): 24 dp across, the
 * picture alone when not current; current, a white ring of 2 dp, a 1 dp gap and the picture shrunk to 18 dp inside it.
 */
@Composable
private fun AvatarTab(picture: String, selected: Boolean, modifier: Modifier = Modifier) {
    val ring by androidx.compose.animation.core.animateFloatAsState(if (selected) 1f else 0f, Motion.change(), label = "avatarRing")
    Box(modifier.size(24.dp).drawBehind {
        if (ring > 0f) drawCircle(Yt.Light.copy(alpha = ring), radius = size.minDimension / 2 - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.size((24 - 6 * ring).dp).clip(CircleShape).background(Yt.Glass)) { Picture(picture, Modifier.fillMaxSize()) }
    }
}

/** The page of the show [channel] has open. */
@Composable
fun ChannelShowPage(channel: ShowChannel, state: UiState, viewModel: MainViewModel, modifier: Modifier = Modifier, onBack: () -> Unit = {}) {
    val open = state.open[channel.tab] ?: return
    // STVR and Markíza archive shows can be subscribed to (the bell, like TA3's); an STVR legacy pick under its
    // archive title reads its old switch instead (see StvrChannel.legacyFor)
    val stvr = channel as? StvrChannel
    val markiza = channel as? MarkizaChannel
    val subscribable = (stvr != null || markiza != null) && open.show.name.startsWith("${channel.key}:")
    val subscribed = if (!subscribable) null else if (stvr != null) {
        stvr.legacyFor(open.show.displayName)?.let { state.showEnabledMap[it.name] }
            ?: (open.show.name in state.stvrSubscribed)
    } else open.show.name in state.markizaSubscribed
    ShowPage(
        listKey = "${channel.key}:${open.show.name}", showName = open.show.name, title = open.show.displayName, channel = channel.label,
        episodes = remember(open.episodes, open.query) { open.found }, state = state,
        loading = open.loading, error = open.error, onRetry = { viewModel.fetchEpisodes(channel) },
        query = open.query, onQuery = { viewModel.setShowQuery(channel, it) },
        onDownload = { viewModel.startDownload(it) }, onCancelDownload = { viewModel.cancelDownload(it) },
        modifier = modifier,
        onBack = onBack, logo = channel.logo,
        subscribed = subscribed,
        onSubscribe = if (!subscribable) null else if (stvr != null) ({ viewModel.toggleStvrSubscription(stvr, open.show) }) else ({ viewModel.toggleMarkizaSubscription(open.show) })
    )
}

@Composable
fun YouTubeTab(state: UiState, viewModel: MainViewModel, modifier: Modifier = Modifier, joj24: Boolean = false, onBack: () -> Unit = {}) {
    // This tab shows either the JOJ24 channels or all the other YouTube channels (see MainViewModel.ensureYtGroupSelection)
    val channels = remember(state.allYtChannels, joj24) { state.allYtChannels.filter { Joj24Scraper.handles(it) == joj24 } }
    LaunchedEffect(joj24, state.allYtChannels) { viewModel.ensureYtGroupSelection(joj24) }
    val channel = state.selectedYtChannel
    val context = LocalContext.current
    ShowPage(
        listKey = "yt:${channel?.name}", showName = channel?.name ?: "", title = channel?.displayName ?: "",
        channel = if (joj24) "JOJ24" else "YouTube",
        episodes = viewModel.filteredYtEpisodes, state = state,
        loading = state.ytLoadingEpisodes, error = state.ytEpisodeLoadError, onRetry = { viewModel.fetchYtEpisodes() },
        query = state.ytSearchQuery, onQuery = viewModel::setYtSearchQuery,
        onDownload = { viewModel.startDownload(it) }, onCancelDownload = { viewModel.cancelDownload(it) },
        modifier = modifier,
        onBack = onBack, logo = channelLogo(if (joj24) Tab.JOJ24 else Tab.YOUTUBE, viewModel),
        // JOJ24's shows have the bell of the other channels' shows: it is their switch in Nastavenia
        subscribed = if (joj24 && channel != null) state.ytChannelEnabledMap[channel.name] ?: true else null,
        onSubscribe = if (joj24 && channel != null) ({ com.ta3.downloader.Subscriptions.of(channel.name)?.let { com.ta3.downloader.Subscriptions.set(context, it, !com.ta3.downloader.Subscriptions.isSubscribed(context, it)) } }) else null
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
                                    DownloadStatus.WAITING -> "Čaká na Wi-Fi"
                                    else -> "Sťahujem ${(activeDownload.progress * 100).toInt()}%"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Medium
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (activeDownload.status == DownloadStatus.DONE) {
                                    Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                                } else {
                                    IconButton(onClick = onCancelDownload, modifier = Modifier.size(24.dp)) {
                                        Icon(YtIcons.Close, contentDescription = "Zrušiť", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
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
                                    Icon(YtIcons.Share, contentDescription = "Zdieľať", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            PlayButtons(onPlay, onPlayLocal, downloaded = true)
                        }
                    }
                }
                else -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDownload, contentPadding = PaddingValues(start = 0.dp, end = 4.dp)) {
                            Icon(YtIcons.Download, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Stiahnuť", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (onShare != null) {
                                IconButton(onClick = onShare, modifier = Modifier.size(40.dp)) {
                                    Icon(YtIcons.Share, contentDescription = "Zdieľať", tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
            Icon(YtIcons.Video, contentDescription = "Prehrať video online", tint = MaterialTheme.colorScheme.primary)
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
    actions: FeedActions,
    onCancel: (ActiveDownload) -> Unit,
    onRetry: (ActiveDownload) -> Unit,
    onClearAll: () -> Unit,
    onChannel: (String?) -> Unit,
    onSwipeTipSeen: () -> Unit,
    onSearch: () -> Unit,
    onPage: (Dest) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showClearConfirm by remember { mutableStateOf(false) }
    // without all-files access, downloads finished under an earlier install can't be moved/deleted (see StorageAccessCard)
    var storageGranted by remember { mutableStateOf(hasAllFilesAccess()) }
    LaunchedEffect(Unit) {
        while (true) { storageGranted = hasAllFilesAccess(); kotlinx.coroutines.delay(1000) }
    }

    if (showClearConfirm) {
        AppAlert(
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

    val allSorted = remember(state.downloadedFiles) { sortByBroadcast(state.downloadedFiles.filter { !it.isCached() }) }
    // what watching saved is not a download: it has its own pill
    val cachedSorted = remember(state.downloadedFiles) { sortByBroadcast(state.downloadedFiles.filter { it.isCached() }) }
    val appContext = androidx.compose.ui.platform.LocalContext.current
    // channel filter: one pill per channel that has downloads, most downloads first
    val channelOf = { f: DownloadedFile -> channelLabel(f).substringBefore(" • ") }
    // each look at the page starts with everything in its place by date
    val shown = LocalScreenShown.current
    val look = remember { object { var shown = false; var count = 0 } }
    if (shown && !look.shown) look.count++
    look.shown = shown
    val order = remember(look.count) { DownloadRows() }
    val allRows = remember(allSorted, state.activeDownloads, order) { order.of(allSorted, state.activeDownloads) }
    remember { com.ta3.downloader.PiLink.load(appContext) }
    val hasPi = com.ta3.downloader.PiLink.paired.collectAsState().value != null
    val channels = remember(allSorted, allRows.size, cachedSorted.isNotEmpty(), hasPi) { listOfNotNull(RASPBERRY_LABEL.takeIf { hasPi }) + allRows.map { it.file }.groupingBy(channelOf).eachCount().entries.sortedByDescending { it.value }.map { it.key } + listOfNotNull(CACHED_LABEL.takeIf { cachedSorted.isNotEmpty() }) }
    val channel = state.downloadsChannel?.takeIf { it in channels }
    val sortedDownloads = remember(allSorted, cachedSorted, channel) { when (channel) { null -> allSorted; CACHED_LABEL -> cachedSorted; else -> allSorted.filter { channelOf(it) == channel } } }
    val rows = remember(allRows, cachedSorted, channel) { when (channel) { null -> allRows; CACHED_LABEL -> cachedSorted.map { DownloadRow(it, null) }; else -> allRows.filter { channelOf(it.file) == channel } } }
    val context = androidx.compose.ui.platform.LocalContext.current
    val bottomBar = LocalBottomBar.current
    if (allRows.isEmpty() && cachedSorted.isEmpty() && !hasPi) {
        LibraryTitle("Stiahnuté", onSearch = onSearch, pages = Dest.DOWNLOADED, onPage = onPage)
        if (!storageGranted) Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { StorageAccessCard() }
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

    val listState = LocalScroll.current.list("downloads")
    val chips: @Composable () -> Unit = {
        val pills = rememberPills()
        // Home's pills: the same row, the same glass
        if (channels.size > 1 || cachedSorted.isNotEmpty() || hasPi) PillStrip { m, sides -> LazyRow(m, contentPadding = sides, verticalAlignment = Alignment.CenterVertically) {
            item { Pill("Všetko", channel == null, { onChannel(null) }, pills, glass = true) }
            items(channels) { c -> Pill(c, channel == c, { onChannel(c) }, pills, glass = true) }
        } }
    }
    // the row swiped open, shared by the list; leaving the page or changing the pill closes it
    var openRow by remember(shown, channel) { mutableStateOf<String?>(null) }
    val onOpenRow = { url: String? -> openRow = url; if (url != null) onSwipeTipSeen() }
    val nowPlaying by com.ta3.downloader.player.Playback.nowPlaying.collectAsState()
    val inList = remember(sortedDownloads) { sortedDownloads.map { java.io.File(it.localPath).absolutePath } }
    val cards = com.ta3.downloader.player.rememberPageCards(listState)
    // as on Home: the title and pills lie over the list and go up with it (the page's own flick sends the bottom tabs away)
    val density = androidx.compose.ui.platform.LocalDensity.current
    var headerPx by remember { mutableIntStateOf(0) }
    val lift = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = rememberCoroutineScope()
    val headerMoves = remember(headerPx) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (consumed.y != 0f) scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { lift.snapTo((lift.value + consumed.y).coerceIn(-headerPx.toFloat(), 0f)) }
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                val to = if (lift.value < -headerPx / 2f && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > headerPx)) -headerPx.toFloat() else 0f
                scope.launch { lift.animateTo(to, Motion.move()) }
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    LaunchedEffect(channel) { lift.animateTo(0f, Motion.move()) }
    TabRunsToTop(Dest.DOWNLOADED, listState, { lift.animateTo(0f, Motion.move()) })
    val under = rememberBackdrop()
    Box(modifier.fillMaxSize().nestedScroll(headerMoves)) {
        Box(Modifier.fillMaxSize().seenByGlass(under)) {
        if (channel == RASPBERRY_LABEL) PiFilmsList(LocalScroll.current.list("downloads:raspberry"), PaddingValues(top = with(density) { headerPx.toDp() } + 4.dp, bottom = 32.dp))
        else DownloadsList(rows, nowPlaying?.id?.takeIf { it in inList }, sortedDownloads.size, channel, look.count, listState,
            PaddingValues(top = with(density) { headerPx.toDp() } + 4.dp, bottom = 32.dp),
            cards, actions, openRow, onOpenRow,
            tip = {
                androidx.compose.animation.AnimatedVisibility(state.swipeTip && state.downloadedFiles.isNotEmpty(), enter = EnterTransition.None, exit = Motion.fadeOut + shrinkVertically(Motion.move())) {
                    SwipeTip(onSwipeTipSeen, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp))
                }
            },
            onPlay = { f, at -> com.ta3.downloader.player.Playback.playFiles(context, sortedDownloads, from = f, open = true, at = at) },
            onDelete = onDelete, onCancel = onCancel, onRetry = onRetry, onClearAll = { showClearConfirm = true }, storageGranted = storageGranted)
        }
        HeaderBand(under, { headerPx }, { lift.value })
        CompositionLocalProvider(LocalPageGlass provides under) {
        Column(
            Modifier.fillMaxWidth().onSizeChanged { headerPx = it.height }
                .graphicsLayer { translationY = lift.value; alpha = 1f + lift.value / (size.height / 2f).coerceAtLeast(1f) }
                .then(if (Look.glass) Modifier else Modifier.background(MaterialTheme.colorScheme.background))
                .pointerInput(Unit) { detectTapGestures { } }
        ) {
            LibraryTitle("Stiahnuté", onSearch = onSearch, pages = Dest.DOWNLOADED, onPage = onPage)
            chips()
        }
        }
    }
}

/** Stiahnuté's list: the count of finished ones ([finished]) and Vymazať všetko, then the rows. [look]: see [DownloadRows]. */
@Composable
private fun DownloadsList(
    rows: List<DownloadRow>, marked: String?, finished: Int, channel: String?, look: Int, listState: androidx.compose.foundation.lazy.LazyListState,
    padding: PaddingValues, cards: com.ta3.downloader.player.PageCards, actions: FeedActions, openRow: String?, onOpenRow: (String?) -> Unit, tip: @Composable () -> Unit, onPlay: (DownloadedFile, Long?) -> Unit, onDelete: (DownloadedFile) -> Unit,
    onCancel: (ActiveDownload) -> Unit, onRetry: (ActiveDownload) -> Unit, onClearAll: () -> Unit, storageGranted: Boolean = true
) {
    LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) onOpenRow(null) }
    // rows close the gap a deleted one leaves and make room for a new one; changing the pill swaps the list at once
    val before = remember(channel, look) { rows.size }
    var moved by remember(channel, look) { mutableStateOf(false) }
    val moving = moved || rows.size != before
    if (rows.size != before) moved = true
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().cardsPage(cards),
        contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + LocalUnderTabs.current)
    ) {
        if (!storageGranted) {
            item(key = "storage-access") {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { StorageAccessCard() }
            }
        }
        if (rows.isNotEmpty()) {
            item(key = "tip") { tip() }
            item {
                Row(
                    // the button's height kept when it is hidden, so the list doesn't jump between pills
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(com.ta3.downloader.ui.episodeCount(finished), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp)
                    // clears every channel's downloads, so only offered when the list shows them all
                    val openFreeSpace = LocalOpenFreeSpace.current
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (finished > 0) TextButton(onClick = { openFreeSpace(channel?.takeIf { it != CACHED_LABEL }) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                            Text("Uvoľniť miesto", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    if (channel == null && finished > 0) IconButton(onClick = onClearAll) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Vymazať všetko", modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            itemsIndexed(rows, key = { _, r -> r.file.episodeUrl }) { i, row ->
                val file = row.file
                val active = row.active
                val open = openRow == file.episodeUrl
                Column(
                    Modifier.animateItem(
                        fadeInSpec = if (moving) Motion.move() else null,
                        placementSpec = if (moving) Motion.move() else null,
                        fadeOutSpec = if (moving) Motion.change() else null
                    )
                ) {
                    SwipeToDelete(
                        open, onOpen = { onOpenRow(if (it) file.episodeUrl else null) },
                        onDelete = { moved = true; if (active != null) { onOpenRow(null); onCancel(active) } else onDelete(file) },
                        label = if (active?.note != null) "Zastaviť" else if (active != null && active.status != DownloadStatus.FAILED) "Zrušiť" else "Vymazať",
                        icon = if (active != null && active.status != DownloadStatus.FAILED) YtIcons.Close else Icons.Outlined.Delete
                    ) {
                        // the same card as on Home; one still coming has no file yet
                        val episode = remember(file) { downloadedEpisode(file) }
                        val face = remember(file) { cardFace(file.showName, file.title, channelLabel(file)) }
                        FeedCard(
                            episode, face.title, face.channel, face.logo,
                            file.takeIf { active == null }, active, cards, actions, meta = active?.note, onLift = null
                        ) { at, _ ->
                            when {
                                open -> onOpenRow(null)
                                active == null -> onPlay(file, at)
                                active.status == DownloadStatus.FAILED -> onRetry(active)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ─── Settings Tab ──────────────────────────────────────────────────────────────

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
