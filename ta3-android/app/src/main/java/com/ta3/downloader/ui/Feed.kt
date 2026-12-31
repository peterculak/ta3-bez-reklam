package com.ta3.downloader.ui

import com.ta3.downloader.isCached
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.zIndex
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.ActiveDownload
import com.ta3.downloader.DownloadStatus
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.Episode
import com.ta3.downloader.Subscriptions
import com.ta3.downloader.inOrder
import com.ta3.downloader.player.CardPreview
import com.ta3.downloader.player.CardSigns
import com.ta3.downloader.player.CardCaptions
import com.ta3.downloader.player.CardVideoView
import com.ta3.downloader.player.PageCards
import com.ta3.downloader.player.Playback
import com.ta3.downloader.player.PlaybackPositions
import com.ta3.downloader.player.cardPicture
import com.ta3.downloader.player.formatTime
import com.ta3.downloader.player.openCard
import com.ta3.downloader.player.rememberCardPicture
import com.ta3.downloader.player.rememberCardVideo
import com.ta3.downloader.player.underFinger

/** Between two cards (58 px on the phone YouTube was measured on). */
internal val FEED_GAP = 20.dp
private val PANEL_ROUND = 12.dp

/** Home's one list: the episodes of all [lists] (a channel's each), newest first, each video once. */
internal fun homeFeed(lists: Collection<List<Episode>>): List<Episode> = inOrder(lists.flatten().distinctBy { it.url })

/** A card's title: the show, and what the episode says that the show and its day don't ("Televízne noviny 12. 12. 2026" says no more). */
internal fun feedTitle(show: String, title: String): String = when {
    show.isBlank() -> title
    // "Štúdio 24: Srbsko si volí prezidenta": the show is said already, and what it is about too
    title.startsWith("$show: ") -> title
    title.isBlank() || title.startsWith(show) -> show
    else -> "$show: $title"
}

/** A channel of YouTube the app follows, by the name its videos are stored under. */
internal fun youTubeChannel(showName: String): com.ta3.downloader.YouTubeChannel? =
    com.ta3.downloader.CustomChannelManager.known().find { it.name == showName && !com.ta3.downloader.Joj24Scraper.handles(it) }

/** What a card says: [title], and the [channel] with its [logo] for the circle. */
internal class CardFace(val title: String, val channel: String, val logo: Any?)

/** A YouTube channel's videos are named as there: the video's own title, and the channel under it; ours say the show first. */
internal fun cardFace(showName: String, title: String, label: String = channelLabel(showName)): CardFace {
    youTubeChannel(showName)?.let { return CardFace(title.ifBlank { it.displayName }, it.displayName, ChannelPicture(it.channelUrl)) }
    val channel = com.ta3.downloader.channelOf(showName)
    if (channel == null && label.startsWith("YouTube • ")) return CardFace(title, label.substringAfter(" • "), null)
    return CardFace(
        feedTitle(channel?.show(showName)?.displayName ?: label.substringAfter(" • ", ""), title), channel?.label ?: label.substringBefore(" • "),
        channel?.logo ?: com.ta3.downloader.ChannelLogos.fixedLogo(showName)
    )
}

/** What the card of an episode on Home says: a video of a followed YouTube channel has that channel's name and picture. */
internal fun homeFace(e: Episode): CardFace = com.ta3.downloader.YtSubsFeed.foundOf(e)?.let { v ->
    CardFace(
        e.title, v.channel, Playback.avatarOf(v)?.let { Avatar(com.ta3.downloader.YouTubeLists.larger(it)) }
            ?: v.from?.id?.takeIf { it.isNotBlank() }?.let { ChannelPicture("https://www.youtube.com/channel/$it") }
    )
} ?: cardFace(e.showName, if (isDayNumber(e.title, e.date)) "" else e.title)

private val NUMBERED = Regex("""Epizóda (\d{1,2})(\d{2})""")
/** JOJ numbers its daily shows by the day: "Epizóda 1226" on 26 December says no more than the date does. */
internal fun isDayNumber(title: String, date: String): Boolean =
    NUMBERED.matchEntire(title)?.destructured?.let { (month, day) -> date.endsWith("-${month.padStart(2, '0')}-$day") } == true

/** What a [FeedCard] can do besides play. */
class FeedActions(
    val onDownload: (Episode) -> Unit, val onCancel: (Episode) -> Unit, val onShare: (Episode) -> Unit,
    val onShow: ((Episode) -> Unit)?, val onChannel: ((Episode) -> Unit)?,
    /** What else is in the card's ⋯ menu. */
    val more: (Episode) -> List<MenuAction> = { emptyList() }
)

/** What a [FeedCard] has of its own when its video is neither an episode from the net nor a file here: a film on the Raspberry Pi. */
internal class OwnSource(
    /** It can be played by now. */
    val plays: Boolean, val stored: Boolean, val failed: Boolean,
    /** Where it plays from in the card. */
    val address: suspend () -> String,
    val menu: List<MenuAction>,
    val onTap: (com.ta3.downloader.player.CardVideo, com.ta3.downloader.player.CardPicture) -> Unit,
    /** As [com.ta3.downloader.player.rememberCardTv]'s. */
    val toTv: (send: (begin: () -> Unit) -> Unit) -> Unit
)

/** A channel's own round picture on YouTube: it fills its circle, where a logo is drawn smaller inside it. */
data class Avatar(val address: String)

/** The same for a channel known by its address on YouTube alone: its picture is looked up once and remembered. */
data class ChannelPicture(val channelUrl: String)

/** The usual actions of a card for an episode of the app's own channels (Home, Stiahnuté, Hľadať). */
internal fun feedActions(vm: com.ta3.downloader.MainViewModel, context: android.content.Context) = FeedActions(
    onDownload = { vm.startDownload(it) }, onCancel = { vm.cancelDownload(it.url) }, onShare = { vm.shareEpisode(context, it) },
    onShow = { e -> com.ta3.downloader.channelOf(e.showName)?.let { c -> vm.openShow(com.ta3.downloader.ShowRef(c.tab, e.showName, c.show(e.showName)?.displayName.orEmpty())) } },
    onChannel = { e ->
        val c = com.ta3.downloader.channelOf(e.showName)
        if (c != null) vm.openChannel(c.tab) else youTubeChannel(e.showName)?.let { y ->
            vm.openYtPage(com.ta3.downloader.YtChannelRef(Regex("""/channel/([\w-]+)""").find(y.channelUrl)?.groupValues?.get(1).orEmpty(), y.displayName, y.channelUrl))
        }
    }
)

/**
 * A video as on YouTube's Home: the picture from edge to edge, playing silently when its turn comes, and under it a panel
 * in a breath of the picture's colour with the title, the channel and the buttons. A tap makes the picture grow into the player.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun FeedCard(
    episode: Episode, title: String, channel: String, logo: Any?, file: DownloadedFile?, active: ActiveDownload?,
    cards: PageCards, actions: FeedActions, modifier: Modifier = Modifier, meta: String? = null,
    /** As in the list under a playing video: no panel, the channel's circle beside the title; a tap only says so. */
    plain: Boolean = false,
    /** False where a tap wouldn't play it (still downloading in Stiahnuté). */
    casts: Boolean = true,
    own: OwnSource? = null,
    onLift: ((at: Long, address: String, sound: Boolean) -> Unit)?, onPlay: (at: Long?, address: String?) -> Unit
) {
    val context = LocalContext.current
    val changes by PlaybackPositions.changes.collectAsState()
    val now by Playback.nowPlaying.collectAsState()
    val ids = remember(episode, file) { Playback.idsOf(episode, file) }
    val playing = now?.id in ids && CardPreview.takeover?.ids != ids
    val watched = remember(changes, ids, episode.durationSeconds) {
        val total = episode.durationSeconds.takeIf { it > 0 }?.let { it * 1000L } ?: ids.maxOf { PlaybackPositions.lengthOf(context, it) }
        when {
            ids.any { PlaybackPositions.isFinished(context, it) } -> 1f
            total > 0 -> (ids.maxOf { PlaybackPositions.resumeAt(context, it) }.toFloat() / total).coerceIn(0f, 1f)
            else -> 0f
        }
    }
    val video = rememberCardVideo(cards, episode, file, onPi = own?.address, enabled = own?.plays != false)
    val picture = if (own == null) rememberCardPicture(cards, episode, file, again = false)
        else remember(episode.thumbnailUrl) { com.ta3.downloader.player.CardPicture(episode.thumbnailUrl, null, false) }
    val haptics = LocalHapticFeedback.current
    val tv = com.ta3.downloader.player.rememberCardTv(ids, own?.toTv ?: { send -> send { onPlay(null, null) } })
    val toTv = casts && own?.plays != false
    var menu by remember { mutableStateOf(false) }
    // [onLift] null: this page's cards don't rise into the large card (only Home's do)
    if (onLift != null) com.ta3.downloader.player.LiftsAfterAWhile(cards, video, episode, file, held = menu, onLift)
    Column(
        modifier.fillMaxWidth().then(if (plain) Modifier else Modifier.padding(bottom = FEED_GAP))
            .combinedClickable(
                remember { MutableInteractionSource() }, null,   // the panel answers the finger
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
                onClick = { if (own != null) own.onTap(video, picture) else if (plain) onPlay(null, null) else openCard(context, video, episode, file, picture, onPlay) }
            )
            .underFinger(cards, episode.url)
    ) {
        // over the panel: the dot of its line hangs over the picture's edge
        Box(Modifier.zIndex(1f).fillMaxWidth().aspectRatio(16f / 9f).cardPicture(cards, video, ids).background(Yt.Panel)) {
            Picture(picture.address, Modifier.fillMaxSize(), standIn = picture.before)
            if (own != null && picture.address == null) Icon(Icons.Outlined.Tv, null, Modifier.align(Alignment.Center).size(48.dp), tint = Yt.Grey)
            CardVideoView(video)
            CardLine(cards, video, episode, file, ids, watched)
            CardCaptions(cards, video, episode.url)
            CardSigns(cards, video)
        }
        // its ring stands still meanwhile: say why
        val waits = active?.takeIf { it.status == com.ta3.downloader.DownloadStatus.WAITING }?.let(::progressText)
        val whenSaid = if (playing) "Prehráva sa" else waits ?: meta ?: formatWhen(episode.date, episode.time)
        val download = @Composable { glyph: androidx.compose.ui.unit.Dp ->
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                DownloadState(own?.stored ?: (file != null && !file.isCached()), active, { actions.onDownload(episode) }, { actions.onCancel(episode) }, glyph = glyph)
            }
        }
        val more = @Composable { glyph: androidx.compose.ui.unit.Dp ->
            Box {
                GlassIcon(Icons.Filled.MoreHoriz, "Ďalšie možnosti", glyph = glyph) { menu = true }
                // the small cards have no room for the button: there it is in the menu
                val inMenu = if (plain && toTv && tv.there) listOf(MenuAction(Icons.Outlined.Cast, "Prehrať na TV", tv.act)) else emptyList()
                if (menu) GlassMenu(true, { menu = false }, inMenu + (own?.menu ?: menuOf(episode, file, active, actions)))
            }
        }
        // to the pixel as YouTube's two cards of a video (the same one measured in both apps, 2026-12-20)
        if (plain) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 12.2.dp, bottom = 32.dp)) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            Box(Modifier.padding(top = 0.3.dp)) { ChannelCircle(logo, channel, actions.onChannel?.let { { it(episode) } }) }
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(title, fontSize = 16.sp, lineHeight = 17.7.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Yt.Light)
                Text(listOf(channel, whenSaid).filter { it.isNotBlank() }.joinToString("  "), Modifier.padding(top = 3.7.dp), fontSize = 12.sp, lineHeight = 15.1.sp, color = Yt.Grey, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            // side by side, level with the title's first line whether it has one or two
            Row(Modifier.offset(y = with(density) { 17.7.sp.toDp() } / 2 - 19.6.dp)) { download(24.dp); more(24.dp) }
        } else CardText(
            title, logo, channel, actions.onChannel?.let { { it(episode) } }, channel, whenSaid, Modifier.feedPanel(episode.thumbnailUrl ?: picture.address),
            secondColor = if (playing) Yt.Light else if (own?.failed == true) MaterialTheme.colorScheme.error else Yt.Grey
        ) {
            if (toTv) com.ta3.downloader.player.CardCastButton(tv)
            download(20.dp)
            more(20.dp)
        }
    }
}

internal val CARD_FOOT = 15.3.dp

/** What a card says under its picture: the title, the channel's circle with two lines beside it, and the card's [buttons]. One for videos, live TV and films on the Pi. */
@Composable
internal fun CardText(
    title: String, logo: Any?, channel: String, onChannel: (() -> Unit)?, first: String, second: String?, modifier: Modifier = Modifier,
    secondColor: Color = Yt.Grey, foot: androidx.compose.ui.unit.Dp = CARD_FOOT, buttons: @Composable RowScope.() -> Unit
) = Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 11.7.dp, bottom = foot)) {
    Text(title, fontSize = 18.sp, lineHeight = 19.8.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Yt.Light)
    Spacer(Modifier.height(6.2.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChannelCircle(logo, channel, onChannel)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            MetaLine(first)
            if (second != null) MetaLine(second, secondColor)
        }
        buttons()
    }
}

/** YouTube's block of Shorts between the videos: four upright pictures, two by two, from edge to edge (measured 2026-12-18). */
@Composable
internal fun ShortsBlock(shorts: List<com.ta3.downloader.FoundVideo>, state: com.ta3.downloader.UiState, actions: FeedActions, cards: PageCards, onPlay: (com.ta3.downloader.FoundVideo) -> Unit) {
    // looked up while they are in view, so that a tap doesn't wait for it; not those that only fly by
    val ahead = com.ta3.downloader.player.OnlineVideo.previews
    LaunchedEffect(shorts, ahead) {
        if (!ahead) return@LaunchedEffect
        kotlinx.coroutines.delay(300)
        for (v in shorts.take(4)) try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.ta3.downloader.PlayResolver.resolveShared(v.episode) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }   // said when it is opened
    }
    // the page's cards choose which tile plays, by where the block stands ([PageCards.block])
    val tiles = remember(shorts) { shorts.take(4).map { it.episode.url } }
    androidx.compose.runtime.DisposableEffect(cards, tiles) { onDispose { cards.dropBlock(tiles.first()) } }
    Column(
        Modifier.fillMaxWidth().padding(bottom = FEED_GAP).clip(RoundedCornerShape(12.dp))
            .onGloballyPositioned { cards.block(tiles.first(), it, tiles) }, verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        for (pair in shorts.take(4).chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (v in pair) ShortTile(v, state, actions, cards, Modifier.weight(1f)) { onPlay(v) }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ShortTile(v: com.ta3.downloader.FoundVideo, state: com.ta3.downloader.UiState, actions: FeedActions, cards: PageCards, modifier: Modifier, onPlay: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val video = rememberCardVideo(cards, v.episode, null, tile = true)
    Box(modifier.aspectRatio(2f / 3f).background(Yt.Panel).combinedClickable(onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true }, onClick = onPlay)) {
        Picture(v.tall, Modifier.fillMaxSize())
        // over the picture until its first frame, filling the tile cropped in the middle
        Box(Modifier.fillMaxSize().clip(androidx.compose.ui.graphics.RectangleShape)) { CardVideoView(video, fillUpTo = 100f) }
        Text(
            v.episode.title, fontSize = 14.sp, lineHeight = 16.5.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.6f), androidx.compose.ui.geometry.Offset(0f, 2f), 8f)),
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f))))
                .padding(start = 8.dp, end = 8.dp, top = 24.dp, bottom = 9.dp)
        )
        Box(Modifier.align(Alignment.TopEnd)) {
            Box(Modifier.size(40.dp).clickable(onClickLabel = "Ďalšie možnosti") { menu = true }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.MoreHoriz, "Ďalšie možnosti", tint = Color.White, modifier = Modifier.offset(x = 4.dp, y = (-4).dp).size(18.dp))
            }
            if (menu) GlassMenu(true, { menu = false }, menuOf(v.episode, state.downloadedFiles.firstOrNull { it.episodeUrl == v.episode.url }, state.activeDownloads[v.episode.url], actions))
        }
    }
}

@Composable
internal fun MetaLine(text: String, color: Color = Yt.Grey) =
    Text(text, fontSize = 13.5.sp, lineHeight = 16.7.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** A channel's logo in YouTube's 36 dp circle. */
@Composable
internal fun ChannelCircle(logo: Any?, name: String, onClick: (() -> Unit)?, size: androidx.compose.ui.unit.Dp = 36.dp) = Box(
    Modifier.size(size).clip(CircleShape).background(Yt.Glass)
        .then(if (onClick != null) Modifier.clickable(onClickLabel = name, onClick = onClick) else Modifier),
    contentAlignment = Alignment.Center
) {
    // a channel whose picture isn't known yet stays an empty grey circle, as on YouTube while it loads (never a letter)
    when (logo) {
        is Avatar -> Picture(logo.address, Modifier.fillMaxSize())
        is String -> Picture(logo, Modifier.fillMaxSize())
        is Int -> {
            val look = logoLook(logo)
            Box(Modifier.fillMaxSize().background(look.ground), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(logo), null, Modifier.fillMaxSize(if (look.bare) 0.64f else 1f))
            }
        }
        else -> {
            val context = LocalContext.current
            val known = (logo as? ChannelPicture)?.channelUrl
            val address by androidx.compose.runtime.produceState(known?.let(com.ta3.downloader.MusicLibrary::knownAvatar), known) {
                if (known != null) value = com.ta3.downloader.MusicLibrary.channelAvatar(context.applicationContext, known)
            }
            address?.let { Picture(it.replace(Regex("=s\\d+$"), "=s240"), Modifier.fillMaxSize()) }
        }
    }
}

/** How a logo fills a circle, as channels' pictures do on YouTube: on its own ground, a [bare] one (nothing behind its shape) smaller on white. */
private class LogoLook(val ground: Color, val bare: Boolean)
private val logoLooks = HashMap<Int, LogoLook>()

@Composable
private fun logoLook(logo: Int): LogoLook {
    val context = LocalContext.current
    return remember(logo) {
        logoLooks.getOrPut(logo) {
            val b = android.graphics.BitmapFactory.decodeResource(context.resources, logo) ?: return@getOrPut LogoLook(Yt.Glass, false)
            val bare = (0 until 24).any { i ->
                val turn = i * Math.PI / 12
                android.graphics.Color.alpha(b.getPixel((b.width * (0.5 + 0.35 * Math.cos(turn))).toInt(), (b.height * (0.5 + 0.35 * Math.sin(turn))).toInt())) < 128
            }
            LogoLook(if (bare) Color.White else Color(b.getPixel((b.width * 0.03f).toInt(), b.height / 2)).copy(alpha = 1f), bare)
        }
    }
}

@Composable
internal fun menuOf(episode: Episode, file: DownloadedFile?, active: ActiveDownload?, actions: FeedActions): List<MenuAction> {
    val context = LocalContext.current
    val changed by Subscriptions.changes.collectAsState()
    val sub = remember(episode.showName) { Subscriptions.of(episode.showName) }
    val subscribed = remember(sub, changed) { sub != null && Subscriptions.isSubscribed(context, sub) }
    val running = active != null && active.status != DownloadStatus.DONE && active.status != DownloadStatus.FAILED
    // a YouTube video can be saved to the user's playlists, as YouTube's menu does before Download
    val save = ytSaveActions(remember(episode.url) { com.ta3.downloader.youTubeVideoId(episode.url) }, episode.title)
    return save + listOfNotNull(
        when {
            running -> MenuAction(if (active?.note != null) YtIcons.Stop else YtIcons.Close, if (active?.note != null) "Zastaviť a uložiť" else "Zrušiť sťahovanie") { actions.onCancel(episode) }
            file == null || file.isCached() -> MenuAction(YtIcons.Download, "Stiahnuť") { actions.onDownload(episode) }
            else -> null
        },
        file?.takeIf { com.ta3.downloader.Recordings.isRecording(it.episodeUrl) && active == null }?.let { f ->
            MenuAction(YtIcons.Scissors, "Orezať") { CutActivity.open(context, f.episodeUrl) }
        },
        // a recording is nowhere but on this phone: it has no address to share
        MenuAction(YtIcons.Share, "Zdieľať") { actions.onShare(episode) }.takeUnless { com.ta3.downloader.Recordings.isRecording(episode.url) },
        sub?.let {
            if (subscribed) MenuAction(YtIcons.BellOn, "Zrušiť odber relácie") { Subscriptions.set(context, it, false) }
            else MenuAction(YtIcons.Bell, "Odoberať reláciu") { Subscriptions.set(context, it, true) }
        },
        actions.onShow?.let { MenuAction(Icons.Outlined.VideoLibrary, "Otvoriť reláciu") { it(episode) } }
    ) + actions.more(episode)
}

/** The ground under a card's text: YouTube's grey, going over into a little of the picture's colour towards its foot. [picture] is the card's own one, not the frame that replaces it when its turn comes: the ground must not change then. */
@Composable
internal fun Modifier.feedPanel(picture: String?): Modifier {
    val tint = rememberTint(picture)
    val foot = androidx.compose.animation.animateColorAsState(lerp(Yt.Panel, tint ?: Yt.Panel, 0.4f), Motion.change(), label = "foot")
    return clip(RoundedCornerShape(bottomStart = PANEL_ROUND, bottomEnd = PANEL_ROUND)).drawBehind {
        drawRect(Brush.verticalGradient(0f to Yt.Panel, 0.4f to Yt.Panel, 1f to foot.value))
    }
}

/** Keeps a card's place while the list is loaded for the first time. */
@Composable
internal fun GhostCard() = Column(Modifier.fillMaxWidth().padding(bottom = FEED_GAP)) {
    PictureLoader(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Yt.Panel))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = PANEL_ROUND, bottomEnd = PANEL_ROUND)).background(Yt.Panel).padding(16.dp)
    ) {
        GhostLine(20.sp, 0.8f)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(Yt.Glass))
            Spacer(Modifier.width(8.dp))
            GhostLine(17.sp, 0.4f)
        }
    }
}


/** The touch strip of a card's line reaches this far into the picture, and this far below it (to the title). */
private val STRIP_ABOVE = 28.dp
private val STRIP_BELOW = 12.dp

/**
 * The line along the foot of a card's picture, as YouTube's, and the length in the corner above it. The card whose turn it is
 * has the dot on its line from the start, so it can be taken and drawn sideways at once, also before its video plays or when
 * it waits for a tap; the corner then counts down what is left, and under a finger says where it would go. Other cards only
 * show how far one got. A lighter stretch is what is already on the phone (buffered, saved while watching, or a download).
 * The touch strip is far taller than the line; a finger that moves up or down in it still scrolls the list.
 */
@Composable
private fun BoxScope.CardLine(cards: PageCards, video: com.ta3.downloader.player.CardVideo, episode: Episode, file: DownloadedFile?, ids: List<String>, watched: Float) {
    val context = LocalContext.current
    val tracker = com.ta3.downloader.DownloadStateTracker.activeDownloads.collectAsState()
    val saving by remember(episode.url) { derivedStateOf { tracker.value[episode.url]?.takeIf { it.source == com.ta3.downloader.SCROLL_SOURCE }?.progress ?: 0f } }
    val p = video.player?.takeIf { video.showing }
    var live by remember { mutableFloatStateOf(watched) }
    var ahead by remember { mutableFloatStateOf(0f) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val known = remember(episode, ids, watched) { episode.durationSeconds.takeIf { it > 0 }?.let { it * 1000L } ?: ids.maxOf { PlaybackPositions.lengthOf(context, it) } }
    var total by remember(known) { mutableLongStateOf(known) }
    var onAir by remember { mutableStateOf(false) }
    LaunchedEffect(p, known) {
        while (p != null) {
            onAir = p.isCurrentMediaItemLive
            p.duration.takeIf { it > 0 }?.let { total = it }
            if (total > 0) {
                live = (p.currentPosition.toFloat() / total).coerceIn(0f, 1f)
                ahead = (p.bufferedPosition.toFloat() / total).coerceIn(0f, 1f)
            }
            kotlinx.coroutines.delay(250)
        }
    }
    val takes = (p != null || video.marked) && total > 0 && !onAir
    val played = drag ?: if (p != null) live else watched
    val dot by animateFloatAsState(if (!takes) 0f else if (video.scrubbed) 9f else 6.25f, Motion.touched(), label = "dot")
    val badge = when {
        onAir -> null
        drag != null -> formatTime((played * total).toLong())
        p != null && total > 0 -> formatTime(((1f - played) * total).toLong())
        episode.durationSeconds > 0 -> formatTime(episode.durationSeconds * 1000L)
        else -> null
    }
    if (badge != null) LengthBadge(badge, Modifier.align(Alignment.BottomEnd))
    if (!takes && dot == 0f && watched <= 0f && !file.isCached() && saving <= 0f) return
    val seek by rememberUpdatedState { f: Float ->
        live = f
        com.ta3.downloader.player.seekCard(context, cards, video, ids, (f * total).toLong(), total)
    }
    val have = maxOf(if (p != null) ahead else 0f, if (file != null) 1f else 0f, saving).coerceIn(0f, 1f)
    Box(
        Modifier.align(Alignment.BottomStart).offset(y = STRIP_BELOW).fillMaxWidth().height(STRIP_ABOVE + STRIP_BELOW)
            // the dot starts at the screen's edge, where the system would take the finger for Back
            .then(if (!takes) Modifier else Modifier.systemGestureExclusion().pointerInput(video) {
                awaitEachGesture {
                    val down = awaitFirstDown()   // one that stops the list is the list's
                    down.consume()
                    video.scrubbed = true
                    try {
                        val at = { x: Float -> (x / size.width).coerceIn(0f, 1f) }
                        val drawn = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume(); drag = at(change.position.x) }
                        if (drawn != null) {
                            if (horizontalDrag(drawn.id) { it.consume(); drag = at(it.position.x) }) drag?.let { seek(it) }
                        } else currentEvent.changes.firstOrNull { it.id == down.id }?.takeIf { !it.pressed && !it.isConsumed }?.let { it.consume(); seek(at(it.position.x)) }
                    } finally { video.scrubbed = false; drag = null }
                }
            })
            .drawBehind { drawCardLine(if (video.scrubbed) 5.dp else 3.dp, size.height - STRIP_BELOW.toPx(), have, played, dot.dp) }
    )
}

/**
 * The line along the foot of a card's picture: dark all along, [have] lighter, [played] red with a dot of radius [dot] on its end
 * (none at 0). Its bottom edge is at [foot]. One drawing for the cards of videos and the live cards of Naživo.
 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCardLine(thickness: androidx.compose.ui.unit.Dp, foot: Float, have: Float, played: Float, dot: androidx.compose.ui.unit.Dp) {
    val thick = thickness.toPx()
    val line = { color: Color, part: Float -> drawRect(color, androidx.compose.ui.geometry.Offset(0f, foot - thick), androidx.compose.ui.geometry.Size(size.width * part, thick)) }
    line(Color.Black.copy(alpha = 0.55f), 1f)
    line(Color.White.copy(alpha = 0.45f), have)
    line(Yt.Red, played.coerceIn(0f, 1f))
    val r = dot.toPx()
    if (r > 0f) drawCircle(Yt.Red, r, androidx.compose.ui.geometry.Offset((size.width * played).coerceIn(r, size.width - r), foot - thick / 2))
}
