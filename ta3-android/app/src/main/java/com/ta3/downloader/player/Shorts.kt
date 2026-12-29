package com.ta3.downloader.player

import com.ta3.downloader.ui.YtIcons
import com.ta3.downloader.isCached
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.compose.runtime.collectAsState
import com.ta3.downloader.AppLogger
import com.ta3.downloader.FoundVideo
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.PlayResolver
import com.ta3.downloader.UiState
import com.ta3.downloader.YouTubeScraper
import com.ta3.downloader.YouTubeAccount
import com.ta3.downloader.YouTubeLists
import com.ta3.downloader.YouTubeWatch
import com.ta3.downloader.youTubeVideoId
import com.ta3.downloader.YtChannelRef
import com.ta3.downloader.YtFeed
import com.ta3.downloader.ui.Avatar
import com.ta3.downloader.ui.ChannelCircle
import com.ta3.downloader.ui.DownloadState
import com.ta3.downloader.ui.GlassIcon
import com.ta3.downloader.ui.Motion
import com.ta3.downloader.ui.Picture
import com.ta3.downloader.ui.Yt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/*
 * YouTube's Shorts, upright one under the other, as in its own app (measured: docs/spec-youtube-ui.md, "Shorts player").
 *
 * Each has a player of its own, as the cards' previews do ([silentPlayer]): the one on the screen plays, those beside it
 * stand at their first frame, so a swipe shows them at once. [PlaybackService] isn't asked, so no Short is remembered, nor
 * ever in "Pokračovať"; what it played is paused.
 */
object ShortsPage {
    /** The Shorts of [feed], from [first] on. */
    class Opened(val first: FoundVideo, val feed: YtFeed, val list: List<FoundVideo>? = null)

    var opened by mutableStateOf<Opened?>(null)
        private set
    /** It is shrinking away. */
    var leaving by mutableStateOf(false)
        private set
    val open get() = opened != null && !leaving
    /** The Shorts tab is on show. */
    var inTab by mutableStateOf(false)
    /** A Short plays: over a page, or in the tab. */
    val playing get() = open || inTab

    /** The dot on the line of the Short that plays: where it is across the screen and how large, both in px; 0 = none. */
    internal var dotAt: () -> Float = { 0f }
    internal var dotSize by mutableStateOf<() -> Float>({ 0f })
    /** The line lies on the tabs' upper edge, so the lower half of its dot is drawn by them. */
    fun DrawScope.dotOnTabs() {
        val r = if (playing) dotSize() else 0f
        if (r > 0f) drawCircle(Yt.Red, r, Offset(dotAt(), -1.dp.toPx()))
    }

    fun show(first: FoundVideo, feed: YtFeed, list: List<FoundVideo>? = null) { leaving = false; opened = Opened(first, feed, list) }
    fun close() { if (opened != null) leaving = true }
    fun gone() { opened = null; leaving = false }
}

/** All Shorts of a feed in its order, after those [before] which are being looked through: they keep their places. */
internal fun shortsIn(videos: List<FoundVideo>, before: List<FoundVideo> = emptyList()): List<FoundVideo> =
    (before + videos.flatMap { it.shorts }).distinctBy { it.episode.url }

/** A Short of the endless list that came without a title, with what the player's look-up found out about it. */
private fun FoundVideo.named(): FoundVideo {
    if (episode.title.isNotBlank()) return this
    val url = episode.url
    val title = YouTubeScraper.nameOf(url) ?: return this
    val by = YouTubeScraper.uploaderOf(url)
    return copy(
        episode = episode.copy(title = title, showName = by?.name ?: episode.showName, durationSeconds = YouTubeScraper.lengthOf(url) ?: episode.durationSeconds),
        channel = by?.name ?: channel, from = by ?: from
    )
}

/** The page to settle on when let go at [here] (3.2: a fifth of the way from page 3 to 4) with [speed], forward above zero. */
internal fun pageAfter(here: Float, speed: Float, flick: Float, last: Int): Int = when {
    speed > flick -> floor(here + 0.001f).toInt() + 1
    speed < -flick -> ceil(here - 0.001f).toInt() - 1
    else -> here.roundToInt()
}.coerceIn(0, last.coerceAtLeast(0))

private const val TAG = "Shorts"
private const val OPEN_MS = 300
private const val CLOSE_MS = 370
/** The page's size as it comes and as it goes. */
private const val SMALL = 0.4f
private val PAGE_GAP = 3.5.dp
/** A page settles in this long for each dp still to go. */
private const val SETTLE_MS_PER_DP = 0.31f
private val Settles = Easing { 1 - (1 - it) * (1 - it) }
/** Slower than this it is a drag that was let go of, not a swipe. */
private val FLICK = 50.dp
/** So many before the end the feed is read on. */
private const val READ_ON_BEFORE = 4
/** YouTube's endless list comes eight at a time: always about one such part ahead, for quick swipes. */
private const val ENDLESS_BEFORE = 8
/** A failed read is tried again after this long, each time twice as long, up to the most. */
private const val RETRY_MS = 1_000L
private const val RETRY_MOST_MS = 30_000L
/** Parts of the feed read for one swipe: some have no Shorts. */
private const val READ_ON_PARTS = 4
/** Wider than this (a square, a film) it isn't cut to fill the height. */
private const val UPRIGHT = 0.62f

/** Over the pages and the small player, under the tabs. [bottomBar]: their height. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShortsHost(state: UiState, vm: MainViewModel, bottomBar: Dp) {
    val opened = ShortsPage.opened ?: return
    val context = LocalContext.current
    key(opened) {
        val way = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            Playback.controllerOrNull()?.pause()
            launch { com.ta3.downloader.ui.BottomTabs.show() }
            withFrameNanos { }   // building it takes a frame or two, which would be missing from the movement
            way.animateTo(1f, tween(OPEN_MS, easing = Motion.Blend))
        }
        val away = remember { Animatable(0f) }
        // turned back while it was still coming: the list has been getting dark and lightens again
        var dark by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(ShortsPage.leaving) {
            if (!ShortsPage.leaving) return@LaunchedEffect
            dark = if (way.value < 1f) way.value else 0f
            away.animateTo(1f, tween(CLOSE_MS, easing = LinearEasing))
            ShortsPage.gone()
        }
        BackHandler(enabled = !ShortsPage.leaving) { ShortsPage.close() }
        val top = with(LocalDensity.current) { WindowInsets.statusBarsIgnoringVisibility.getTop(this).toDp() }
        Box(Modifier.fillMaxSize().padding(bottom = if (com.ta3.downloader.ui.Look.glass) 0.dp else bottomBar).drawBehind { drawRect(Color.Black, alpha = if (away.value == 0f) way.value else dark * (1 - away.value)) }) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val gone = away.value * away.value
                    val k = (SMALL + (1 - SMALL) * way.value) * (1 - (1 - SMALL) * gone)
                    scaleX = k; scaleY = k
                    alpha = 1 - away.value * kotlin.math.sqrt(away.value)
                }.background(Color.Black)
                    // nothing of the page under it is to be touched
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(top = top).clipToBounds()
            ) {
                Pages(opened, state, vm)
                // the arrow is to be seen on a white picture too
                Box(Modifier.fillMaxWidth().height(88.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent))))
                GlassIcon(Icons.AutoMirrored.Filled.ArrowBack, "Späť", Modifier.padding(start = 4.dp), size = 48.dp) { ShortsPage.close() }
            }
        }
    }
}

/**
 * The Shorts tab of the bottom bar: the same pages as [ShortsHost] gives, but as a screen of their own above the bar (nothing opens
 * or closes them). It starts on the first Short of YouTube Home's Shorts block, then goes on with YouTube's endless list. A hidden tab
 * pauses its Short and finds it again where it was.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShortsTab(state: UiState, vm: MainViewModel) {
    val shown = com.ta3.downloader.ui.LocalScreenShown.current
    val signedIn by YouTubeAccount.isSignedIn.collectAsState()
    // signed out there is no Home feed: the tab starts on the one Short YouTube gives anybody
    val feed = if (signedIn) state.ytFeeds[YtFeed.HOME] else state.ytShortsStart
    LaunchedEffect(shown, signedIn) {
        if (!shown) return@LaunchedEffect
        Playback.controllerOrNull()?.pause()
        if (signedIn) vm.loadYtFeed(YtFeed.HOME) else vm.loadYtShortsStart()
    }
    DisposableEffect(shown) {
        if (shown) ShortsPage.inTab = true
        onDispose { if (shown) ShortsPage.inTab = false }
    }
    // the Home feed has its Shorts in blocks under videos; the one for anybody is the Short itself
    val found = feed?.videos.orEmpty().let { if (signedIn) shortsIn(it) else it }
    // the first one is chosen once: a feed read again doesn't change which Short the tab is on
    val first = remember(found.isEmpty(), signedIn) { found.firstOrNull { it.sequence != null } ?: found.firstOrNull() }
    val top = with(LocalDensity.current) { WindowInsets.statusBarsIgnoringVisibility.getTop(this).toDp() }
    Box(Modifier.fillMaxSize().padding(bottom = if (com.ta3.downloader.ui.Look.glass) 0.dp else com.ta3.downloader.ui.LocalBottomBar.current).background(Color.Black).padding(top = top).clipToBounds()) {
        when {
            first != null -> key(first.episode.url) { Pages(ShortsPage.Opened(first, YtFeed.HOME), state, vm) }
            feed == null || feed.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(40.dp), color = Color.White, strokeWidth = 3.dp)
            else -> Box(Modifier.align(Alignment.Center)) {
                com.ta3.downloader.ui.Empty("Shorts sa nepodarilo načítať", feed.error ?: "YouTube teraz nedal žiadne Shorts.") { if (signedIn) vm.loadYtFeed(YtFeed.HOME, again = true) else vm.loadYtShortsStart(again = true) }
            }
        }
        // top right over the Short, white as its other buttons are
        GlassIcon(com.ta3.downloader.ui.YtIcons.Search, "Hľadať Shorts", Modifier.align(Alignment.TopEnd).padding(end = 4.dp), size = 48.dp, tint = Color.White) {
            vm.goTo(com.ta3.downloader.Dest.SEARCH, com.ta3.downloader.SearchScope.SHORTS)
        }
    }
}

@Composable
private fun Pages(opened: ShortsPage.Opened, state: UiState, vm: MainViewModel) {
    val feed = state.ytFeeds[opened.feed]
    // YouTube's endless list when the Short says where it goes on; otherwise the feed's Shorts
    // (a list given, such as a search's Shorts, is all there is: it is neither YouTube's endless list nor the feed)
    val given = opened.list
    val endless = given == null && opened.first.sequence != null
    var shorts by remember {
        mutableStateOf(if (given != null) given else if (endless) listOf(opened.first) else shortsIn(feed?.videos.orEmpty()).let { all -> if (all.any { it.episode.url == opened.first.episode.url }) all else listOf(opened.first) + all })
    }
    if (!endless && given == null) LaunchedEffect(feed?.videos) { feed?.videos?.let { shorts = shortsIn(it, before = shorts) } }
    var nextPage by remember { mutableStateOf(opened.first.sequence) }
    val pager = rememberPagerState(shorts.indexOfFirst { it.episode.url == opened.first.episode.url }) { shorts.size }
    // the one that plays: the next one goes as soon as the finger lets go
    var front by remember { mutableIntStateOf(pager.currentPage) }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(pager) {
        snapshotFlow { if (dragged) null else pager.targetPage }.filterNotNull().collect { front = it }
    }
    // the next ones are looked up ahead, for quick swipes; those of the endless list without a title get it from the look-up
    LaunchedEffect(front) {
        val ahead = if (endless) shorts.drop(front + 1).take(3) else shorts.drop(front + 2).take(2)
        for (v in (if (endless) listOfNotNull(shorts.getOrNull(front)?.takeIf { it.episode.title.isBlank() }) else emptyList()) + ahead) try {
            withContext(Dispatchers.IO) { PlayResolver.resolveShared(v.episode) }
            if (endless) shorts = shorts.map { it.named() }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }   // said once it is its turn
    }
    // the endless list is read on well before the last one. Not by an effect of [front]: a swipe would throw away the answer
    // on its way, and on the last Short there is no next swipe to ask again. For the same reason a failed read is repeated.
    if (endless) LaunchedEffect(Unit) {
        var wait = RETRY_MS
        while (true) {
            snapshotFlow { nextPage?.takeIf { shorts.size - 1 - front < ENDLESS_BEFORE } }.filterNotNull().first()
            try {
                val page = withContext(Dispatchers.IO) { YouTubeLists.shortsAfter(nextPage!!) }
                val have = shorts.map { it.episode.url }.toSet()
                val fresh = page.shorts.filter { it.episode.url !in have }.distinctBy { it.episode.url }
                shorts = shorts + fresh
                nextPage = page.next
                if (page.next == null) AppLogger.i(TAG, "YouTube's list ended after ${shorts.size} Shorts")
                if (fresh.isEmpty()) delay(RETRY_MS) else wait = RETRY_MS
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                AppLogger.w(TAG, "Shorts read on, again in $wait ms: ${e.message}")
                delay(wait)
                wait = (wait * 2).coerceAtMost(RETRY_MOST_MS)
            }
        }
    }
    // the feed is read on before the last one
    val now by rememberUpdatedState(feed)
    if (!endless && given == null) LaunchedEffect(front) {
        repeat(READ_ON_PARTS) {
            val f = now ?: return@LaunchedEffect
            if (shortsIn(f.videos, before = shorts).size - front > READ_ON_BEFORE || !f.more) return@LaunchedEffect
            vm.moreYtFeed(opened.feed)
            snapshotFlow { now }.first { it !== f && (it == null || it.error != null || it.videos.size != f.videos.size || !it.more) }
            if (now?.error != null) return@LaunchedEffect
        }
    }
    val density = LocalDensity.current
    val settle = remember(pager, density) { SettlesOnPage(pager, density.density) }
    VerticalPager(
        pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, pageSpacing = PAGE_GAP, flingBehavior = settle,
        key = { shorts[it].episode.url }
    ) { i -> ShortPage(shorts[i], i - front, { pager.currentPage == i && pager.currentPageOffsetFraction == 0f }, state, vm) }
}

/** One page at a time, however quick the swipe. */
private class SettlesOnPage(private val pager: PagerState, private val density: Float) : TargetedFlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float, onRemainingDistanceUpdated: (Float) -> Unit): Float {
        val here = pager.currentPage + pager.currentPageOffsetFraction
        val to = (pageAfter(here, initialVelocity, FLICK.value * density, pager.pageCount - 1) - here) * (pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing)
        onRemainingDistanceUpdated(to)
        var last = 0f
        AnimationState(0f).animateTo(to, tween((abs(to) / density * SETTLE_MS_PER_DP).roundToInt(), easing = Settles)) {
            scrollBy(value - last)
            last = value
            onRemainingDistanceUpdated(to - value)
        }
        return 0f
    }
}

/** [from]: how many pages after the one that plays. [still]: it lies exactly in its place. */
@Composable
private fun ShortPage(v: FoundVideo, from: Int, still: () -> Boolean, state: UiState, vm: MainViewModel) {
    val context = LocalContext.current
    val url = v.episode.url
    val scope = rememberCoroutineScope()
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var drawn by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    var channel by remember { mutableStateOf(v.from ?: YouTubeScraper.uploaderOf(url)) }
    var view by remember { mutableStateOf<android.view.TextureView?>(null) }
    val front = from == 0
    val isFront by rememberUpdatedState(front)
    val near = abs(from) <= 1
    val file = state.downloadedFiles.firstOrNull { it.episodeUrl == url }

    DisposableEffect(Unit) { onDispose { player?.release(); player = null } }
    LaunchedEffect(near, attempt) {
        if (!near) { player?.release(); player = null; drawn = false; return@LaunchedEffect }
        if (player != null) return@LaunchedEffect
        error = null
        try {
            val address = file?.takeIf { it.isVideo() }?.let { Uri.fromFile(File(it.localPath)).toString() }
                ?: withContext(Dispatchers.IO) { PlayResolver.resolveShared(v.episode) }
            if (channel == null) channel = YouTubeScraper.uploaderOf(url)
            val p = silentPlayer(context, address, card = true)
            p.repeatMode = Player.REPEAT_MODE_ONE
            p.addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() { if (player === p) drawn = true }
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    // a call, another app's sound, or the headphones pulled out
                    if (isFront && !playWhenReady && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) paused = true
                }
                override fun onPlayerError(e: PlaybackException) {
                    AppLogger.e(TAG, "$url failed: ${e.message}")
                    PlayResolver.forget(v.episode)
                    if (player === p) { p.release(); player = null; drawn = false; error = "Video sa nedá prehrať" }
                }
            })
            player = p
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "No video for $url: ${e.message}")
            error = YouTubeScraper.reasonOf(e) ?: "Video sa nedá prehrať"
        }
    }

    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val plays = front && !paused && ShortsPage.playing && lifecycle.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(player, plays, front) {
        val p = player ?: return@LaunchedEffect
        if (plays) {
            p.setAudioAttributes(CARD_SOUND, true)
            p.setHandleAudioBecomingNoisy(true)
            p.volume = 1f
            p.play()
        } else {
            p.pause()
            if (!front) {
                p.silence()
                paused = false
                delay(400)   // out of sight; it begins anew when it is come back to
                p.seekTo(0)
            }
        }
    }
    LaunchedEffect(view, plays) { view?.keepScreenOn = plays }

    // tells the YouTube account it was watched, while it is the Short on show (the report of what was left goes out when it leaves)
    LaunchedEffect(player, front) {
        val p = player ?: return@LaunchedEffect
        if (!front || !YouTubeAccount.isSignedIn.value) return@LaunchedEffect
        val id = youTubeVideoId(url) ?: return@LaunchedEffect
        val watch = YouTubeWatch.Watch(id)
        try {
            while (true) { watch.tick(p.isPlaying, p.currentPosition); delay(1000) }
        } finally { watch.stop() }
    }

    // the pause sign, for a moment
    val sign = remember { Animatable(0f) }
    val signAlpha = remember { Animatable(0f) }
    LaunchedEffect(paused, front) {
        if (!paused || !front) { sign.snapTo(0f); signAlpha.snapTo(0f); return@LaunchedEffect }
        signAlpha.snapTo(1f)
        sign.animateTo(1.15f, tween(100, easing = LinearEasing))
        sign.animateTo(1f, tween(90))
        delay(660)
        launch { sign.animateTo(0.6f, tween(130, easing = LinearEasing)) }
        signAlpha.animateTo(0f, tween(130, easing = LinearEasing))
    }

    var scrubs by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxSize().background(Color.Black).clipToBounds()
            .pointerInput(Unit) { detectTapGestures { if (player != null) paused = !paused } }
    ) {
        Picture(v.tall, Modifier.fillMaxSize(), loader = false)
        OnlinePictureView(OnlinePicture(player, drawn, loading = false, available = true), onView = { view = it }, fillUpTo = UPRIGHT)
        if (front) Waits(!drawn && error == null)
        error?.let { why ->
            Column(Modifier.align(Alignment.Center).padding(horizontal = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(why, fontSize = 16.sp, lineHeight = 22.sp, color = Color.White, textAlign = TextAlign.Center, style = OnPicture)
                Text("Skúsiť znova", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White, style = OnPicture,
                    modifier = Modifier.clickable { attempt++ }.padding(16.dp))
            }
        }
        if (signAlpha.value > 0f) Box(
            Modifier.align(Alignment.Center).size(73.dp).graphicsLayer { scaleX = sign.value; scaleY = sign.value; alpha = signAlpha.value }
                .background(Color.Black.copy(alpha = 0.6f), CircleShape), contentAlignment = Alignment.Center
        ) { Icon(Icons.Filled.Pause, "Pozastavené", tint = Color.White, modifier = Modifier.size(32.dp)) }

        val shown by animateFloatAsState(if (scrubs) 0f else 1f, tween(Motion.SHORT2), label = "words")
        // glass tabs float over the video: what is written on it ends above them
        val over = if (com.ta3.downloader.ui.Look.glass) com.ta3.downloader.ui.LocalBottomBar.current + 6.dp else 0.dp
        if (over > 0.dp) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(over).graphicsLayer { alpha = shown }.background(Color.Black.copy(alpha = 0.55f)))
        Box(Modifier.fillMaxSize().padding(bottom = over)) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown }) { Words(v, channel, file != null && !file.isCached(), state, vm, scope) }
        player?.let { ShortLine(it, front, paused, still) { on -> scrubs = on } }
        }
    }
}

private val OnPicture = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 2f), 8f))

/** Nothing to see yet but the tile's picture: said only when it takes long. */
@Composable
private fun BoxScope.Waits(waits: Boolean) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(waits) { late = false; if (waits) { delay(700); late = true } }
    if (late) CircularProgressIndicator(Modifier.align(Alignment.Center).size(40.dp), color = Color.White, strokeWidth = 3.dp)
}

/** The channel, the title and the buttons, at YouTube's places. */
@Composable
private fun BoxScope.Words(v: FoundVideo, channel: YtChannelRef?, downloaded: Boolean, state: UiState, vm: MainViewModel, scope: kotlinx.coroutines.CoroutineScope) {
    val context = LocalContext.current
    // the channel isn't known from the list: a download is to be filed under it as from any card
    val episode = if (channel != null && channel.name.isNotBlank()) v.episode.copy(showName = channel.name) else v.episode
    val toChannel: () -> Unit = { channel?.let { ShortsPage.gone(); vm.openYtPage(it) } }
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(200.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))))
    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 15.dp, end = 76.dp, bottom = 16.dp)) {
        val known by animateFloatAsState(if (channel != null) 1f else 0f, Motion.change(), label = "channel")
        Row(Modifier.height(31.dp).graphicsLayer { alpha = known }.clickable(enabled = channel != null, onClick = toChannel), verticalAlignment = Alignment.CenterVertically) {
            ChannelCircle(channel?.avatar?.let(::Avatar), channel?.name.orEmpty(), null, 31.dp)
            Spacer(Modifier.width(9.dp))
            Text(channel?.name.orEmpty(), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = OnPicture)
        }
        Spacer(Modifier.height(9.dp))
        Text(v.episode.title, fontSize = 14.sp, lineHeight = 16.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = OnPicture)
    }
    Column(Modifier.align(Alignment.BottomEnd).padding(bottom = 16.dp).width(64.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Action("Stiahnuť".takeUnless { downloaded } ?: "Stiahnuté") {
            DownloadState(downloaded, state.activeDownloads[v.episode.url], { vm.startDownload(episode) }, { vm.cancelDownload(v.episode.url) }, onPicture = true)
        }
        Action("Zdieľať") { GlassIcon(YtIcons.Share, "Zdieľať", size = 44.dp, tint = Color.White) { vm.shareEpisode(context, v.episode) } }
        Action("Kanál") { GlassIcon(Icons.Outlined.VideoLibrary, "Otvoriť kanál", size = 44.dp, tint = Color.White.copy(alpha = if (channel != null) 1f else 0.5f), onClick = toChannel) }
    }
}

/** 60 dp high, the word 29 dp under the icon's middle. */
@Composable
private fun Action(word: String, icon: @Composable () -> Unit) = Box(Modifier.fillMaxWidth().height(60.dp)) {
    Box(Modifier.align(Alignment.TopCenter).padding(top = 1.dp)) { icon() }
    Text(word, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, softWrap = false, style = OnPicture,
        modifier = Modifier.align(Alignment.BottomCenter))
}

/** How far it is, on the page's lower edge. Put a finger down near it and draw sideways: it goes there when let go. */
@Composable
private fun BoxScope.ShortLine(p: ExoPlayer, front: Boolean, paused: Boolean, still: () -> Boolean, onScrub: (Boolean) -> Unit) {
    var at by remember(p) { mutableFloatStateOf(0f) }
    var finger by remember(p) { mutableStateOf<Float?>(null) }
    var after by remember(p) { mutableStateOf(false) }
    LaunchedEffect(p, front) {
        while (front) withFrameNanos { if (p.duration > 0) at = (p.currentPosition.toFloat() / p.duration).coerceIn(0f, 1f) }
        at = 0f
    }
    LaunchedEffect(finger) { if (finger == null && after) { delay(400); after = false } }
    val red = paused || after || finger != null
    val dot by animateFloatAsState(if (finger != null) 10f else if (red) 5.5f else 0f, tween(Motion.SHORT2), label = "dot")
    val tell by rememberUpdatedState(onScrub)
    val density = LocalDensity.current
    var wide by remember { mutableIntStateOf(0) }
    DisposableEffect(p, front, ShortsPage.inTab) {
        val size = { if (still()) dot * density.density else 0f }
        if (front) { ShortsPage.dotAt = { wide * (finger ?: at) }; ShortsPage.dotSize = size }
        onDispose { if (ShortsPage.dotSize === size) ShortsPage.dotSize = { 0f } }
    }
    Box(
        Modifier.align(Alignment.BottomStart).fillMaxWidth().height(28.dp).onSizeChanged { wide = it.width }.pointerInput(p) {
            detectHorizontalDragGestures(
                onDragStart = { finger = (it.x / size.width).coerceIn(0f, 1f); after = true; tell(true) },
                onDragEnd = { finger?.let { if (p.duration > 0) { at = it; p.seekTo((p.duration * it).toLong()) } }; finger = null; tell(false) },
                onDragCancel = { finger = null; tell(false) }
            ) { change, _ -> finger = (change.position.x / size.width).coerceIn(0f, 1f) }
        }.drawBehind {
            val h = 2.dp.toPx()
            val y = size.height - h
            val x = size.width * (finger ?: at)
            drawRect(Color.White.copy(alpha = 0.3f), Offset(0f, y), Size(size.width, h))
            drawRect(if (red) Yt.Red else Color.White.copy(alpha = 0.85f), Offset(0f, y), Size(x, h))
            if (dot > 0f) drawCircle(Yt.Red, dot.dp.toPx(), Offset(x, size.height - h / 2))
        }
    )
}
