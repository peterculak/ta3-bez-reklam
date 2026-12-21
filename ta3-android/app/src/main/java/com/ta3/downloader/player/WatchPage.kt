package com.ta3.downloader.player

import com.ta3.downloader.ui.YtIcons
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import com.ta3.downloader.grey
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import com.ta3.downloader.MainViewModel
import com.ta3.downloader.UiState
import com.ta3.downloader.YtChannelRef
import com.ta3.downloader.isOf
import com.ta3.downloader.ui.GlassPress
import com.ta3.downloader.ui.GlassPressDark
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import com.ta3.downloader.ChannelLogos
import com.ta3.downloader.Subscriptions
import com.ta3.downloader.channelOf
import com.ta3.downloader.ui.ChannelCircle
import com.ta3.downloader.ui.GlassIcon
import com.ta3.downloader.ui.Motion
import com.ta3.downloader.ui.Yt
import com.ta3.downloader.ui.shareVideo
import kotlinx.coroutines.launch

/** The narrow bold face of YouTube's titles; the phone's own. */
internal val TitleFace = FontFamily(Font(DeviceFontFamilyName("sans-serif-condensed"), weight = FontWeight.Bold))

/** A line too long for its room fades out at the end instead of being cut. */
private fun Modifier.fadesOut() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = size.width - 40.dp.toPx(), endX = size.width), blendMode = BlendMode.DstIn)
}

/** [about] with its first line left out when that is the channel's [name] again, which the title's row already says. */
internal fun lineAbout(about: String?, name: String): String? {
    if (about == null) return null
    val lines = about.split("\n")
    val rest = if (lines.first().trim().equals(name.trim(), ignoreCase = true)) lines.drop(1) else lines
    return rest.joinToString("  ").takeIf { it.isNotBlank() }
}

/** What is said about the video that plays. */
internal class WatchFacts(val item: MediaItem) {
    private val extras = item.mediaMetadata.extras
    val show = extras?.getString(Playback.EXTRA_SHOW).orEmpty()
    val channel = channelOf(show)
    private val onYouTube = com.ta3.downloader.ui.youTubeChannel(show)
    private val liveTv = com.ta3.downloader.LiveTv.channelOf(item.mediaId)
    val logo: Any? get() = liveTv?.logo ?: channel?.logo ?: onYouTube?.let { com.ta3.downloader.ui.ChannelPicture(it.channelUrl) } ?: pictureOfVideo() ?: ChannelLogos.fixedLogo(show)
    /** The picture of the video's own channel when it isn't one followed: what the list said, else what the look-up saw. */
    private fun pictureOfVideo(): Any? {
        extras?.getString(Playback.EXTRA_AVATAR)?.let { return com.ta3.downloader.ui.Avatar(com.ta3.downloader.YouTubeLists.larger(it)) }
        extras?.getString(Playback.EXTRA_CHANNEL_ID)?.let { return com.ta3.downloader.ui.ChannelPicture("https://www.youtube.com/channel/$it") }
        val up = com.ta3.downloader.YouTubeScraper.uploaderOf(Playback.addressOf(item)) ?: return null
        return up.avatar?.let { com.ta3.downloader.ui.Avatar(com.ta3.downloader.YouTubeLists.larger(it)) }
            ?: com.ta3.downloader.ui.ChannelPicture("https://www.youtube.com/channel/${up.id}")
    }
    /** A YouTube video: its channel can be followed on YouTube. */
    val onYouTubeVideo = com.ta3.downloader.youTubeVideoId(Playback.addressOf(item)) != null
    /** The video's channel on YouTube: what the list said, the rule it came by, or what the look-up saw, which lands later. */
    fun channelId(): String? = extras?.getString(Playback.EXTRA_CHANNEL_ID)?.takeIf { it.isNotBlank() }
        ?: onYouTube?.channelId?.takeIf { it.isNotBlank() }
        ?: com.ta3.downloader.YouTubeScraper.uploaderOf(Playback.addressOf(item))?.id
    fun channelAvatar(): String? = extras?.getString(Playback.EXTRA_AVATAR) ?: com.ta3.downloader.YouTubeScraper.uploaderOf(Playback.addressOf(item))?.avatar
    val title = item.mediaMetadata.title?.toString().orEmpty()
    val about = extras?.getString(Playback.EXTRA_ABOUT)?.takeIf { it.isNotBlank() }
    val date = extras?.getString(Playback.EXTRA_WHEN).orEmpty().substringBefore(" ")
    val time = extras?.getString(Playback.EXTRA_WHEN).orEmpty().substringAfter(" ", "")
    val seconds = extras?.getInt(Playback.EXTRA_SECONDS) ?: 0
    val size = extras?.getLong(Playback.EXTRA_SIZE) ?: 0L
    val name = liveTv?.label ?: channel?.label ?: onYouTube?.displayName ?: item.mediaMetadata.subtitle?.toString()?.let(::readable)?.substringBefore(" · ").orEmpty()
    val showTitle = channel?.show(show)?.displayName?.takeIf { it != name }
    /** The grey rest of the line under the title. */
    val line = listOfNotNull(lineAbout(about, name) ?: com.ta3.downloader.ui.formatWhen(date, time).takeIf { date.isNotBlank() }, showTitle).joinToString("  ")
}

/**
 * What stands right under the picture, as on YouTube: the title, one line about the video (a tap on either opens [onAbout]),
 * and the channel with what can be done: subscribe, download, share, play on a TV, picture or sound alone.
 */
@Composable
internal fun WatchHeader(c: MediaController, s: PlayerSnapshot, onAbout: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val item = s.queue.getOrNull(s.current) ?: return
    val facts = remember(item) { WatchFacts(item) }
    val show = facts.show; val name = facts.name
    // what youtube.com says of this video, its own state for each one so that the next doesn't start from this one's
    val web = remember(item) { mutableStateOf<com.ta3.downloader.YtWatchFacts?>(null) }.also { state ->
        LaunchedEffect(item) { com.ta3.downloader.youTubeVideoId(Playback.addressOf(item))?.let { state.value = com.ta3.downloader.YouTubeLists.watchFacts(it) } }
    }.value
    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 14.dp)) {
        Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Podrobnosti", onClick = onAbout).padding(horizontal = 12.dp)) {
            Text(
                facts.title, fontFamily = TitleFace, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp, color = Yt.Light,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Clip, modifier = Modifier.fillMaxWidth().fadesOut()
            )
            // YouTube's line: the handle, then views, likes and when; what the page knew before is there until youtube.com's answer lands
            Crossfade(web?.let { (it.handle ?: name) to it.grey() } ?: (name to facts.line), Modifier.padding(top = 4.dp, bottom = 6.dp), animationSpec = Motion.change(), label = "line") { (white, grey) ->
                var over by remember { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(white, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 1)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        grey, fontSize = 13.sp, lineHeight = 18.sp, color = Yt.Grey, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                        onTextLayout = { if (it.hasVisualOverflow) over = true }, modifier = Modifier.weight(1f).fadesOut()
                    )
                    // a line too long for its room says so; the tap is the title's
                    if (over) { Spacer(Modifier.width(8.dp)); Text("viac", fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 1) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 1.dp, top = 6.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            // a video played from outside YouTube's lists learns its channel from the look-up, which lands a moment later
            // its own state for each video: produceState's would start the next one from this one's channel
            val found = remember(item) { mutableStateOf(facts.logo to facts.channelId()) }
            LaunchedEffect(item) {
                var tries = 0
                while ((found.value.first == null || facts.onYouTubeVideo && found.value.second == null) && tries++ < 60) {
                    kotlinx.coroutines.delay(250); found.value = facts.logo to facts.channelId()
                }
            }
            // the picture and channel the page knew first, then youtube.com's
            val seen = (found.value.first ?: web?.avatar?.let { com.ta3.downloader.ui.Avatar(com.ta3.downloader.YouTubeLists.larger(it)) }) to (found.value.second ?: web?.channelId)
            ChannelCircle(seen.first, name, null, 32.dp)
            Spacer(Modifier.width(8.dp))
            val changed by Subscriptions.changes.collectAsState()
            val sub = remember(show) { Subscriptions.of(show) }
            val subscribed = remember(sub, changed) { sub != null && Subscriptions.isSubscribed(context, sub) }
            val feed = LocalWatchFeed.current
            if (sub != null) SubscribePill(subscribed) { Subscriptions.set(context, sub, !subscribed) }
            // the player outside the app has no account's lists: no pill there
            else if (facts.onYouTubeVideo && feed != null) YtFollow(facts, seen.second, feed, web?.avatar)
            // 41 dp from one to the next, up to the right edge
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                VideoAudioButton(s.picture, {}, small = true)
                PlayerDownloadButton(c, item, {})
                val online = remember(item.mediaId, item.localConfiguration?.uri?.scheme) { Playback.downloadOf(item) }
                if (online != null) GlassIcon(YtIcons.Share, "Zdieľať", size = 41.dp) { scope.launch { shareVideo(context, Playback.episodeOf(item)) } }
                TvButton(item, {}, 41.dp)
            }
        }
    }
}

/** YouTube's: white until subscribed, then quiet glass. */
@Composable
internal fun SubscribePill(on: Boolean, onClick: () -> Unit) {
    val ground by androidx.compose.animation.animateColorAsState(if (on) Yt.Glass else Yt.Light, Motion.change(), label = "subscribe")
    val ink by androidx.compose.animation.animateColorAsState(if (on) Yt.Light else Yt.Page, Motion.change(), label = "subscribe text")
    Box(Modifier.height(34.dp).clip(RoundedCornerShape(50)).background(ground).clickable(onClick = onClick).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Text(if (on) "Odoberané" else "Odoberať", color = ink, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Odoberať of a YouTube channel: white until followed, then glass with what the app does for the channel, which a tap opens. */
@Composable
private fun RowScope.YtFollow(facts: WatchFacts, id: String?, feed: WatchFeed, avatar: String?) {
    val context = LocalContext.current
    val state = feed.state
    val vm = feed.vm
    val signedIn by com.ta3.downloader.YouTubeAccount.isSignedIn.collectAsState()
    // the channels followed are known once read; an empty list may be one not read yet
    var read by remember { mutableStateOf(false) }
    LaunchedEffect(signedIn, state.ytFollowedLoading, state.ytFollowedError) {
        if (!signedIn) return@LaunchedEffect
        if (state.ytFollowedLoading) read = true
        else if (state.ytFollowed.isEmpty() && state.ytFollowedError == null && !read) vm.loadYtSubscriptions()
    }
    val known = !signedIn || state.ytFollowed.isNotEmpty() || read && !state.ytFollowedLoading && state.ytFollowedError == null
    var sheet by remember(id) { mutableStateOf(false) }
    AnimatedVisibility(id != null && known, enter = Motion.fadeIn, exit = ExitTransition.None) {
        val ref = remember(id, facts, avatar) { YtChannelRef(id.orEmpty(), facts.name, avatar = facts.channelAvatar() ?: avatar) }
        val downloads = state.allYtChannels.any { it.isOf(ref) && state.ytChannelEnabledMap[it.name] != false }
        YtSubscribePill(
            subscribed = signedIn && state.ytFollowed.any { it.id == ref.id }, downloads = downloads,
            onSubscribe = { vm.setYtSubscribed(ref, true) }, onOpen = { sheet = true },
            signIn = if (signedIn) null else ({ context.startActivity(android.content.Intent(context, com.ta3.downloader.YouTubeLoginActivity::class.java)) })
        )
        if (sheet) YtChannelSheet(ref, state, vm) { sheet = false }
    }
}

private const val TAP_MS = 1000f
/** YouTube's subscribe tap, measured 2026-12-21 (tracker, issue 6): ms from the tap. */
private const val PRESSED_UNTIL = 33f
private const val RED_FROM = 67f
private const val RED_FULL = 233f
private const val RED_UNTIL = 433f
private const val WHITE_AGAIN = 633f
private const val GLASS_AT = 700f
private const val ICONS_AT = 733f
private val Pressed = Color(0xFFDBE1E0)
private val Flash = Color(0xFFFE1058)
private val PillGlass = Color.White.copy(alpha = 0.10f)
/** 22 px wider on YouTube's 2.875 px/dp phone: room for the word it turns into. */
private val WIDER = 7.65.dp
private val FOLLOWED_WIDTH = 56.dp
// measured: YouTube's "Subscribe" stands 36 px high on the phone where 14 sp gave 44
private val PillText = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)

/**
 * YouTube's Subscribe for a YouTube channel. A tap on the white pill follows the channel: it flashes red and turns to glass
 * as YouTube's does, while the app asks YouTube. Followed, it shows a bell, or the download arrow when the app downloads
 * the channel, and a tap opens what can be done ([onOpen]). Stopped following, it is white again at once. With [signIn]
 * nobody is signed in: the tap only leads there.
 */
@Composable
internal fun YtSubscribePill(subscribed: Boolean, downloads: Boolean, onSubscribe: () -> Unit, onOpen: () -> Unit, signIn: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    val tap = remember { Animatable(TAP_MS) }
    val t = tap.value
    val running = t < TAP_MS
    // opened, the next "not followed" is the user's own from the sheet: white at once, as YouTube's
    var opened by remember { mutableStateOf(false) }
    // YouTube didn't take it: the pill goes back from wherever its flash was
    LaunchedEffect(subscribed) { if (!subscribed && tap.isRunning) tap.snapTo(TAP_MS) }
    val white = with(LocalDensity.current) { rememberTextMeasurer().measure("Odoberať", PillText).size.width.toDp() } + 26.dp
    val groundTo = when {
        running -> when {
            t < PRESSED_UNTIL -> Pressed
            t < RED_FROM -> Yt.Light
            t < RED_FULL -> lerp(Yt.Light, Flash, (t - RED_FROM) / (RED_FULL - RED_FROM))
            t < RED_UNTIL -> Flash
            t < WHITE_AGAIN -> lerp(Flash, Yt.Light, (t - RED_UNTIL) / (WHITE_AGAIN - RED_UNTIL))
            t < GLASS_AT -> Yt.Light
            else -> PillGlass
        }
        subscribed -> PillGlass
        else -> Yt.Light
    }
    val widthTo = when {
        running -> when {
            t < PRESSED_UNTIL -> white
            t < GLASS_AT -> white + WIDER
            else -> androidx.compose.ui.unit.lerp(white + WIDER, FOLLOWED_WIDTH, Motion.Blend.transform((t - GLASS_AT) / (TAP_MS - GLASS_AT)))
        }
        subscribed -> FOLLOWED_WIDTH
        else -> white
    }
    val instant = running || !subscribed && opened
    val ground by animateColorAsState(groundTo, if (instant) snap() else Motion.change(), label = "pill ground")
    val width by animateDpAsState(widthTo, if (instant) snap() else Motion.change(), label = "pill width")
    val glass = if (running) t >= GLASS_AT else subscribed
    Box(
        Modifier.width(width).height(32.dp).clip(RoundedCornerShape(50)).background(ground)
            .clickable(
                interactionSource = null, indication = if (glass) GlassPress else if (signIn != null) GlassPressDark else null,
                onClickLabel = if (glass) "Odber" else "Odoberať"
            ) {
                when {
                    running -> {}
                    glass -> { opened = true; onOpen() }
                    signIn != null -> signIn()
                    else -> {
                        opened = false
                        onSubscribe()
                        scope.launch { tap.snapTo(0f); tap.animateTo(TAP_MS, tween(TAP_MS.toInt(), easing = LinearEasing)) }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            running && t >= GLASS_AT && t < ICONS_AT -> {}
            glass -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (downloads) YtIcons.Download else YtIcons.Bell, null, Modifier.size(24.dp), tint = Yt.Light)
                Icon(YtIcons.Down, null, Modifier.size(16.dp), tint = Yt.Light)
            }
            // YouTube's word is "Subscribed" from the moment the pill widens, cut where the pill ends
            else -> Text(
                if (running && t >= PRESSED_UNTIL) "Odoberané" else "Odoberať", style = PillText, color = Yt.Page, maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 13.dp)
            )
        }
    }
}

private val Handle = Color(0xFF4D4D4D)

/**
 * What can be done for a followed YouTube channel, from its glass pill: YouTube's sheet (measured 2026-12-21), where the
 * app's download rule takes the place of YouTube's notifications, then "Zrušiť odber", which asks nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun YtChannelSheet(ref: YtChannelRef, state: UiState, vm: MainViewModel, onClose: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // the sheet goes first, then what was picked
    fun then(go: () -> Unit) { scope.launch { sheet.hide() }.invokeOnCompletion { onClose(); go() } }
    val rules = state.allYtChannels.filter { it.isOf(ref) }
    ModalBottomSheet(
        onDismissRequest = onClose, sheetState = sheet,
        // a card floating 8 dp from the screen's sides and above the navigation bar
        modifier = Modifier.navigationBarsPadding().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
        shape = RoundedCornerShape(12.dp), containerColor = Yt.Panel, contentColor = Yt.Light, scrimColor = Color.Black.copy(alpha = 0.6f),
        dragHandle = { Box(Modifier.padding(top = 8.dp).size(40.dp, 4.dp).clip(RoundedCornerShape(50)).background(Handle)) },
        contentWindowInsets = { WindowInsets(0) }
    ) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp)) {
            if (rules.isEmpty()) SheetRow(YtIcons.Download, "Sťahovať nové videá", "Nové videá kanála sa stiahnu samy") { then { vm.editYtRule(ref) } }
            else rules.forEach { rule -> SheetRow(YtIcons.Download, "Sťahuje sa", com.ta3.downloader.ui.ruleText(rule, state)) { then { vm.editYtRule(rule) } } }
            SheetRow(YtIcons.PersonOff, "Zrušiť odber", null) { then { vm.setYtSubscribed(ref, false) } }
        }
    }
}

/** A row of YouTube's sheets: 48 dp, the icon 17 dp in, the words at 65 dp. */
@Composable
private fun SheetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, second: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(start = 17.dp, end = 16.dp, top = if (second != null) 8.dp else 0.dp, bottom = if (second != null) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = Yt.Light)
        Spacer(Modifier.width(24.dp))
        Column {
            Text(title, fontSize = 16.sp, lineHeight = 22.sp, color = Yt.Light)
            // YouTube's grey line is smaller: the same word 38 px high against the title's 49 (2026-12-21)
            if (second != null) Text(second, fontSize = 12.sp, lineHeight = 15.sp, color = Yt.Grey)
        }
    }
}
