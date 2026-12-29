package com.ta3.downloader.ui

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.foundation.gestures.animateScrollBy
import com.ta3.downloader.Dest
import com.ta3.downloader.Episode
import com.ta3.downloader.FoundResults
import com.ta3.downloader.LIVE_CHANNELS
import com.ta3.downloader.LiveChannel
import com.ta3.downloader.LiveTv
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.OnAir
import com.ta3.downloader.SearchScope
import com.ta3.downloader.Programme
import com.ta3.downloader.TvGuide
import com.ta3.downloader.UiState
import com.ta3.downloader.YouTubeAccount
import com.ta3.downloader.YtFeed
import com.ta3.downloader.player.Playback
import com.ta3.downloader.player.CardSpeaker
import com.ta3.downloader.player.CardVideoView
import com.ta3.downloader.player.LiveSnapshots
import com.ta3.downloader.player.LiveStills
import com.ta3.downloader.player.STILL_EVERY_MS
import com.ta3.downloader.player.PageCards
import com.ta3.downloader.player.cardPicture
import com.ta3.downloader.player.cardsPage
import com.ta3.downloader.player.rememberCardVideo
import com.ta3.downloader.player.underFinger
import com.ta3.downloader.player.rememberPageCards
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val MINUTE_MS = 60_000L
/** The live videos of followed YouTube channels are looked at again when the page opens if the list is older than this. */
private const val FOLLOWED_FRESH_MS = 2 * MINUTE_MS

private val HM = DateTimeFormatter.ofPattern("H:mm")
private fun clock(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(HM)

/** "21:00 – 22:00", or only the start where the end isn't known ([Programme.end] not after its start). */
internal fun timesOf(p: Programme) = if (p.end > p.start) "${clock(p.start)} – ${clock(p.end)}" else clock(p.start)

/**
 * Naživo: a large card for each TV channel of [LIVE_CHANNELS] in their order, the followed YouTube channels that are live now
 * under them. It draws at once from what the phone kept ([TvGuide.cached]), reads the guide again where it is stale, moves the
 * progress lines every minute, and looks every channel's address up ahead ([LiveTv.warm]) so that a tap starts in about a second.
 */
@Composable
fun NazivoScreen(state: UiState, vm: MainViewModel, pad: Modifier) {
    val context = LocalContext.current
    val shown = LocalScreenShown.current
    val signedIn by YouTubeAccount.isSignedIn.collectAsState()
    val (onAir, now) = rememberOnAir(shown, warmAll = true)
    LaunchedEffect(shown) { if (shown) com.ta3.downloader.TvGuide.warm() }
    LaunchedEffect(shown, signedIn) { if (shown && signedIn) vm.loadYtFeed(YtFeed.SUBSCRIPTIONS, freshMs = FOLLOWED_FRESH_MS) }

    val list = LocalScroll.current.list("nazivo")
    val cards = rememberPageCards(list).also { it.counts = false }   // nothing live is downloaded by watching
    val live = remember(state.ytFeeds) { state.ytFeeds[YtFeed.SUBSCRIPTIONS]?.videos.orEmpty().filter { it.live } }
    val found = remember(live) { FoundResults(videos = live) }
    val actions = youTubeActions(vm, live)
    val stills = remember { androidx.compose.runtime.mutableStateMapOf<String, String>().apply { LIVE_CHANNELS.forEach { c -> LiveStills.of(context, c)?.let { put(c.key, it) } } } }
    // the channels that are not playing in a card get their frames from one muted player that goes round them
    if (shown) LiveSnapshots(stills) { key, address -> stills[key] = address }
    HeadedPage(pad, header = {
        LibraryTitle("Naživo", grid = state.gridView, onGrid = vm::setGridView, onSearch = { vm.goTo(Dest.SEARCH, SearchScope.LIVE) }, pages = Dest.NAZIVO, onPage = { vm.goTo(it) })
    }) { top ->
        LazyColumn(Modifier.fillMaxSize().cardsPage(cards), state = list, contentPadding = PaddingValues(top = top, bottom = 24.dp + LocalUnderTabs.current)) {
            val onStill = { key: String, address: String -> stills[key] = address }
            item(key = "guide") { MoreRow(YtIcons.Calendar, "TV program") { vm.goTo(Dest.GUIDE) } }
            if (state.gridView) items(onAir.chunked(2), key = { row -> row.first().channel.key }) { row ->
                Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in row) Box(Modifier.weight(1f)) { LiveCard(c, now, cards, stills, onStill, compact = true) { Playback.playLive(context, c.channel) } }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            } else items(onAir, key = { it.channel.key }) { LiveCard(it, now, cards, stills, onStill) { Playback.playLive(context, it.channel) } }
            if (signedIn && live.isNotEmpty()) {
                item(key = "followed") {
                    Text(
                        "Z odoberaných kanálov", Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                        fontSize = 18.sp, fontWeight = FontWeight.Medium, color = Yt.Light
                    )
                }
                foundList(found, cards, actions, state, "", "YouTube", nothing = "", onRetry = {}, onMore = {}) {
                    Playback.playFound(context, it, live, state.downloadedFiles)
                }
            }
        }
    }
}

/** What is on each channel now, and the time it was worked out for. */
internal data class OnAirNow(val onAir: List<OnAir>, val now: Long)

/**
 * What is on air, from the kept guide at once; while [shown], read again when a programme has run out, and rolled on every minute
 * without the network. [warmAll]: every channel's address is looked up ahead too.
 */
@Composable
internal fun rememberOnAir(shown: Boolean, warmAll: Boolean = false): OnAirNow {
    var onAir by remember { mutableStateOf(TvGuide.cached()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(shown) {
        if (!shown) return@LaunchedEffect
        coroutineScope {
            if (warmAll) for (channel in LIVE_CHANNELS) async { LiveTv.warm(channel) }
            while (true) {
                val read = TvGuide.onAir()
                onAir = read
                now = System.currentTimeMillis()
                val changes = TvGuide.changesAt(read)
                delay(((changes ?: (now + 5 * MINUTE_MS)) - now + 1_000).coerceIn(15_000L, 5 * MINUTE_MS))
            }
        }
    }
    // the lines move by the minute; a programme that ended rolls to the next one without the network
    LaunchedEffect(shown) {
        if (!shown) return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            onAir = TvGuide.cached(now)
            delay(MINUTE_MS - now % MINUTE_MS)
        }
    }
    return OnAirNow(onAir, now)
}

/** So many pages either way that the round of channels never ends under the finger. */
private const val ROUND = 1_000
/** How far Home's card slides over once, to show that the next channel lies beside it. */
private val NUDGE = 72.dp

/**
 * Home's Naživo card: Naživo's own card ([LiveCard]) at Home's full width, swiped left for the next of [LIVE_CHANNELS] and right for the
 * one before, round from the last to the first. Once after the app starts it slides a little to the left and back, showing the next
 * channel beside it, so that one sees it can be swiped. It starts on the channel last played live, and looks up the address of the
 * one shown and its neighbours ahead, so that a tap plays at once.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun HomeLiveCard(cards: PageCards, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val shown = LocalScreenShown.current
    val (onAir, now) = rememberOnAir(shown)
    if (onAir.isEmpty()) return
    val n = onAir.size
    val start = remember {
        val last = Playback.nowPlaying.value?.id?.let { LiveTv.channelOf(it) } ?: LastLive.channel
        onAir.indexOfFirst { it.channel === last }.coerceAtLeast(0)
    }
    val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = ROUND * n + start) { 2 * ROUND * n }
    val stills = remember { androidx.compose.runtime.mutableStateMapOf<String, String>().apply { LIVE_CHANNELS.forEach { c -> LiveStills.of(context, c)?.let { put(c.key, it) } } } }
    LaunchedEffect(pager.settledPage, shown) {
        if (!shown) return@LaunchedEffect
        val i = pager.settledPage % n
        coroutineScope { for (d in -1..1) async { LiveTv.warm(onAir[(i + d + n) % n].channel) } }
    }
    val nudge = with(androidx.compose.ui.platform.LocalDensity.current) { NUDGE.toPx() }
    LaunchedEffect(shown) {
        if (!shown || LastLive.nudged) return@LaunchedEffect
        delay(3_000)   // once the card shows its picture, not while it still loads
        if (pager.isScrollInProgress || pager.currentPageOffsetFraction != 0f) return@LaunchedEffect
        LastLive.nudged = true
        pager.animateScrollBy(nudge, androidx.compose.animation.core.tween(450, easing = Motion.Standard))
        delay(250)
        pager.animateScrollBy(-nudge, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 300f))
    }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { RowHeading("Naživo") }
        }
        androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxWidth(), key = { it }) { page ->
            val c = onAir[page % n]
            // a card's video view asks to be shown when it starts, and a pager answers that by moving a page on: not here
            Box(Modifier.bringIntoViewResponder(StayPut)) {
                LiveCard(c, now, cards, stills, { key, address -> stills[key] = address }, plays = page == pager.settledPage, even = true) {
                    Playback.playLive(context, c.channel)
                }
            }
        }
    }
}

/** Takes in a child's wish to be scrolled into view and passes nothing on. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private object StayPut : androidx.compose.foundation.relocation.BringIntoViewResponder {
    override fun calculateRectForParent(localRect: androidx.compose.ui.geometry.Rect) = androidx.compose.ui.geometry.Rect.Zero
    override suspend fun bringChildIntoView(localRect: () -> androidx.compose.ui.geometry.Rect?) {}
}

/** The live channel played last, so that Home's card shows it again. */
internal object LastLive {
    var channel: LiveChannel? = null
    /** Home's card has shown once that it slides. */
    var nudged = false
}

/** The live picture of the channel (a frame of its video, new every 30 s); until there is one the programme's; null: its logo. */
private fun pictureOf(onAir: OnAir, stills: Map<String, String>) = stills[onAir.channel.key] ?: (onAir.now ?: onAir.next)?.picture

/**
 * The card video of [channel], which plays by itself when its turn comes as Home's cards do (the stand-in episode is named by the
 * channel's player id), and gives its frame to [onStill] while it plays. Null where it isn't to play ([plays] false).
 */
@Composable
private fun rememberLiveVideo(channel: LiveChannel, cards: PageCards, plays: Boolean, onStill: (String, String) -> Unit): com.ta3.downloader.player.CardVideo? {
    val context = LocalContext.current
    val episode = remember(channel) { Episode(channel.label, "", url = LiveTv.idOf(channel), showName = channel.key) }
    val video = if (plays) rememberCardVideo(cards, episode, null) else null
    LaunchedEffect(video?.showing) {
        if (video?.showing != true) return@LaunchedEffect
        delay(2_500)
        while (true) {
            LiveStills.keep(context, channel, video.view)?.let { onStill(channel.key, it) }
            delay(STILL_EVERY_MS)
        }
    }
    return video
}

/**
 * A channel as a card of Home's make: the programme's picture (the channel's logo where it has none) with the line of how far
 * it has got along its foot, under it the title on the same panel, then the channel with the times and what comes next.
 */
@Composable
internal fun LiveCard(onAir: OnAir, nowMs: Long, cards: PageCards, stills: Map<String, String>, onStill: (String, String) -> Unit, compact: Boolean = false, plays: Boolean = true, even: Boolean = false, onPlay: () -> Unit) {
    // ([plays] false: a page of Home's card that is only passing by, which shows its picture)
    val video = rememberLiveVideo(onAir.channel, cards, plays, onStill)
    val picture = pictureOf(onAir, stills)
    val touch = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().padding(bottom = if (compact) 12.dp else FEED_GAP).clickable(touch, GlassPress, onClick = onPlay)
        .then(if (video != null) Modifier.underFinger(cards, LiveTv.idOf(onAir.channel)) else Modifier)) {
        LivePicture(onAir, nowMs, cards, video, picture, compact, Modifier.zIndex(1f).fillMaxWidth().aspectRatio(16f / 9f))
        LiveText(onAir, picture, compact, even = even)
    }
}

/** A live card's picture: [picture] or the logo, the card's [video] over it, the NAŽIVO tag and the line of how far the programme is. */
@Composable
private fun LivePicture(onAir: OnAir, nowMs: Long, cards: PageCards, video: com.ta3.downloader.player.CardVideo?, picture: String?, compact: Boolean, modifier: Modifier) {
    val channel = onAir.channel
    val now = onAir.now
    var before by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(picture) { delay(600); before = picture }
    val played by animateFloatAsState(now?.progress(nowMs) ?: 0f, Motion.change(), label = "progress")
    val ids = remember(channel) { listOf(LiveTv.idOf(channel)) }
    Box(modifier.then(if (video != null) Modifier.cardPicture(cards, video, ids) else Modifier).background(Yt.Panel)) {
        if (picture != null) Picture(picture, Modifier.fillMaxSize(), standIn = before)
        Crossfade(picture == null, Modifier.fillMaxSize(), Motion.change(), label = "logo") { bare ->
            if (bare) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ChannelCircle(channel.logo, channel.label, null, if (compact) 48.dp else 96.dp) }
        }
        if (video != null) CardVideoView(video)
        if (!compact || now == null) LiveTag(Modifier.align(Alignment.TopStart).padding(8.dp), on = now != null)
        if (now != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(12.dp).drawBehind {
            drawCardLine(3.dp, size.height, 0f, played, 0.dp)
        })
        if (video != null) CardSpeaker(cards, video)
    }
}

/** What a live card says under its picture: the programme, the channel with the times, what comes next. [panel]: on Home's coloured panel.
 * [even]: as tall as the most it can say, so that swiping from channel to channel moves nothing under the card. */
@Composable
private fun LiveText(onAir: OnAir, picture: String?, compact: Boolean, panel: Boolean = true, modifier: Modifier = Modifier, even: Boolean = false) {
    val now = onAir.now
    val next = onAir.next
    val channel = onAir.channel
    val face = Face(
        channel,
        title = now?.title ?: next?.title?.let { "Ďalej: $it" } ?: channel.label,
        meta = listOfNotNull(channel.label, now?.let(::timesOf) ?: next?.let { clock(it.start) }).joinToString("  "),
        after = if (now != null) next?.let { "Ďalej  ${clock(it.start)}  ${it.title}" } else null,
        off = now?.internetOff == true
    )
    Crossfade(face, modifier.fillMaxWidth().then(if (panel) Modifier.feedPanel(picture) else Modifier), Motion.change(), label = "programme") { f ->
        if (compact) Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp)) {
            Text(f.title, fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Yt.Light)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChannelCircle(f.channel.logo, f.channel.label, null, 24.dp)
                Text(
                    if (f.off) "Nevysielame na internete" else f.meta.removePrefix(f.channel.label).trim(), Modifier.padding(start = 8.dp),
                    fontSize = 12.sp, lineHeight = 15.sp, color = if (f.off) Yt.Light else Yt.Grey, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        } else Box(Modifier.fillMaxWidth()) {
            if (even) WideText(f.copy(title = "Ág\nÁg", after = "Ág"), panel, Modifier.alpha(0f).clearAndSetSemantics {})
            WideText(f, panel)
        }
    }
}

@Composable
private fun WideText(f: Face, panel: Boolean, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 11.7.dp, bottom = if (panel) 15.3.dp else 4.dp)) {
    Text(f.title, fontSize = 18.sp, lineHeight = 19.8.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Yt.Light)
    Spacer(Modifier.height(6.2.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChannelCircle(f.channel.logo, f.channel.label, null)
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            MetaLine(f.meta)
            if (f.off) MetaLine("Nevysielame na internete", Yt.Light)
            else if (f.after != null) MetaLine(f.after)
        }
    }
}

/** The red NAŽIVO tag of a live card and the live player ([on] false: the dark ČOSKORO one, nothing on yet). */
@Composable
fun LiveTag(modifier: Modifier = Modifier, on: Boolean = true) = Box(
    modifier.clip(RoundedCornerShape(3.dp)).background(if (on) Yt.Red else Color.Black.copy(alpha = 0.6f)).padding(horizontal = 4.dp, vertical = 1.dp)
) { Text(if (on) "NAŽIVO" else "ČOSKORO", fontSize = 9.sp, lineHeight = 11.sp, letterSpacing = 0.3.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1) }

/** What a live card says. */
private data class Face(val channel: LiveChannel, val title: String, val meta: String, val after: String?, val off: Boolean)

/** The white "Naživo" button of a TV channel's page in Kanály: plays that channel live. */
@Composable
fun LiveButton(channel: LiveChannel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // the address is looked up while the page is up, so that the tap starts at once
    LaunchedEffect(channel) { LiveTv.warm(channel) }
    Row(
        modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(Color.White)
            .clickable(remember { MutableInteractionSource() }, GlassPressDark) { Playback.playLive(context, channel) }
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(Yt.Red))
        Spacer(Modifier.width(8.dp))
        Text("Naživo", fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Color.Black, maxLines = 1)
    }
}
