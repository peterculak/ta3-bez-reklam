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
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
    title.isBlank() || title.startsWith(show) -> show
    else -> "$show: $title"
}

/** What a [FeedCard] can do besides play. */
class FeedActions(
    val onDownload: (Episode) -> Unit, val onCancel: (Episode) -> Unit, val onShare: (Episode) -> Unit,
    val onShow: ((Episode) -> Unit)?, val onChannel: ((Episode) -> Unit)?,
    /** What else is in the card's ⋯ menu. */
    val more: (Episode) -> List<MenuAction> = { emptyList() }
)

/** A channel's own round picture on YouTube: it fills its circle, where a logo is drawn smaller inside it. */
data class Avatar(val address: String)

/** The usual actions of a card for an episode of the app's own channels (Home, Stiahnuté, Hľadať). */
internal fun feedActions(vm: com.ta3.downloader.MainViewModel, context: android.content.Context) = FeedActions(
    onDownload = { vm.startDownload(it) }, onCancel = { vm.cancelDownload(it.url) }, onShare = { vm.shareEpisode(context, it) },
    onShow = { e -> com.ta3.downloader.channelOf(e.showName)?.let { c -> vm.openShow(com.ta3.downloader.ShowRef(c.tab, e.showName, c.show(e.showName)?.displayName.orEmpty())) } },
    onChannel = { e -> com.ta3.downloader.channelOf(e.showName)?.let { vm.openChannel(it.tab) } }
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
    val video = rememberCardVideo(cards, episode, file)
    val picture = rememberCardPicture(cards, episode, file, again = false)
    val haptics = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    // [onLift] null: this page's cards don't rise into the large card (only Home's do)
    if (onLift != null) com.ta3.downloader.player.LiftsAfterAWhile(cards, video, episode, file, held = menu, onLift)
    Column(
        modifier.fillMaxWidth().padding(bottom = FEED_GAP)
            .combinedClickable(
                remember { MutableInteractionSource() }, null,   // the panel answers the finger
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
                onClick = { openCard(context, video, episode, file, picture, onPlay) }
            )
            .underFinger(cards, episode.url)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).cardPicture(cards, video, ids).background(Yt.Panel)) {
            Picture(picture.address, Modifier.fillMaxSize(), standIn = picture.before)
            CardVideoView(video)
            if (episode.durationSeconds > 0) LengthBadge(formatTime(episode.durationSeconds * 1000L), Modifier.align(Alignment.BottomEnd))
            CardLine(video, episode, file, watched)
            CardSigns(cards, video)
        }
        Column(Modifier.fillMaxWidth().feedPanel(episode.thumbnailUrl ?: picture.address).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 14.dp)) {
            Text(
                title, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = Yt.Light, modifier = Modifier.padding(end = 8.dp)
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChannelCircle(logo, channel, actions.onChannel?.let { { it(episode) } })
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    MetaLine(channel)
                    // its ring stands still meanwhile: say why
                    val waits = active?.takeIf { it.status == com.ta3.downloader.DownloadStatus.WAITING }?.let(::progressText)
                    MetaLine(if (playing) "Prehráva sa" else waits ?: meta ?: formatWhen(episode.date, episode.time), if (playing) Yt.Light else Yt.Grey)
                }
                DownloadState(file != null && !file.isCached(), active, { actions.onDownload(episode) }, { actions.onCancel(episode) }, cached = file.isCached())
                Box {
                    GlassIcon(Icons.Filled.MoreHoriz, "Ďalšie možnosti") { menu = true }
                    if (menu) GlassMenu(true, { menu = false }, menuOf(episode, file, active, actions))
                }
            }
        }
    }
}

/** YouTube's block of Shorts between the videos: four upright pictures, two by two, from edge to edge (measured 2026-12-18). */
@Composable
internal fun ShortsBlock(shorts: List<com.ta3.downloader.FoundVideo>, state: com.ta3.downloader.UiState, actions: FeedActions, onPlay: (com.ta3.downloader.FoundVideo) -> Unit) {
    // looked up while they are in view, so that a tap doesn't wait for it; not those that only fly by
    val ahead = com.ta3.downloader.player.OnlineVideo.previews
    LaunchedEffect(shorts, ahead) {
        if (!ahead) return@LaunchedEffect
        kotlinx.coroutines.delay(300)
        for (v in shorts.take(4)) try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.ta3.downloader.PlayResolver.resolveShared(v.episode) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }   // said when it is opened
    }
    Column(
        Modifier.fillMaxWidth().padding(bottom = FEED_GAP).clip(RoundedCornerShape(12.dp)), verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        for (pair in shorts.take(4).chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (v in pair) ShortTile(v, state, actions, Modifier.weight(1f)) { onPlay(v) }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ShortTile(v: com.ta3.downloader.FoundVideo, state: com.ta3.downloader.UiState, actions: FeedActions, modifier: Modifier, onPlay: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    Box(modifier.aspectRatio(2f / 3f).background(Yt.Panel).combinedClickable(onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true }, onClick = onPlay)) {
        Picture(v.tall, Modifier.fillMaxSize())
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
private fun MetaLine(text: String, color: Color = Yt.Grey) =
    Text(text, fontSize = 13.sp, lineHeight = 17.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** A channel's logo in YouTube's 36 dp circle. */
@Composable
internal fun ChannelCircle(logo: Any?, name: String, onClick: (() -> Unit)?, size: androidx.compose.ui.unit.Dp = 36.dp) = Box(
    Modifier.size(size).clip(CircleShape).background(Yt.Glass)
        .then(if (onClick != null) Modifier.clickable(onClickLabel = name, onClick = onClick) else Modifier),
    contentAlignment = Alignment.Center
) {
    // a channel without a logo here (a video found on YouTube) shows its first letter
    if (logo is Avatar) Picture(logo.address, Modifier.fillMaxSize())
    else if (logo == null) Text(name.trim().take(1).uppercase(), fontSize = (size.value * 0.45f).sp, fontWeight = FontWeight.Medium, color = Yt.Light)
    else Logo(logo, size * 0.7f, Modifier.padding(horizontal = 4.dp))
}

@Composable
private fun menuOf(episode: Episode, file: DownloadedFile?, active: ActiveDownload?, actions: FeedActions): List<MenuAction> {
    val context = LocalContext.current
    val changed by Subscriptions.changes.collectAsState()
    val sub = remember(episode.showName) { Subscriptions.of(episode.showName) }
    val subscribed = remember(sub, changed) { sub != null && Subscriptions.isSubscribed(context, sub) }
    val running = active != null && active.status != DownloadStatus.DONE && active.status != DownloadStatus.FAILED
    return listOfNotNull(
        when {
            running -> MenuAction(Icons.Outlined.Close, "Zrušiť sťahovanie") { actions.onCancel(episode) }
            file == null || file.isCached() -> MenuAction(Icons.Outlined.Download, "Stiahnuť") { actions.onDownload(episode) }
            else -> null
        },
        MenuAction(Icons.Outlined.Share, "Zdieľať") { actions.onShare(episode) },
        sub?.let {
            if (subscribed) MenuAction(Icons.Filled.NotificationsActive, "Zrušiť odber relácie") { Subscriptions.set(context, it, false) }
            else MenuAction(Icons.Outlined.NotificationsNone, "Odoberať reláciu") { Subscriptions.set(context, it, true) }
        },
        actions.onShow?.let { MenuAction(Icons.Outlined.VideoLibrary, "Otvoriť reláciu") { it(episode) } }
    ) + actions.more(episode)
}

/** The ground under a card's text: YouTube's grey, going over into a little of the picture's colour towards its foot. [picture] is the card's own one, not the frame that replaces it when its turn comes: the ground must not change then. */
@Composable
private fun Modifier.feedPanel(picture: String?): Modifier {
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


/**
 * The line along the foot of a card's picture, as YouTube's: it follows the preview while it plays and else shows how far one
 * got; a lighter stretch is what is already on the phone (buffered, saved while watching, or a download). With a preview
 * playing it can be dragged to seek it; the touch strip is far taller than the line, and takes the finger from the list.
 */
@Composable
private fun BoxScope.CardLine(video: com.ta3.downloader.player.CardVideo, episode: Episode, file: DownloadedFile?, watched: Float) {
    val tracker = com.ta3.downloader.DownloadStateTracker.activeDownloads.collectAsState()
    val saving by remember(episode.url) { derivedStateOf { tracker.value[episode.url]?.takeIf { it.source == com.ta3.downloader.SCROLL_SOURCE }?.progress ?: 0f } }
    val p = video.player?.takeIf { video.showing }
    var live by remember { mutableFloatStateOf(0f) }
    var ahead by remember { mutableFloatStateOf(0f) }
    var drag by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(p) {
        while (p != null) {
            val total = p.duration.takeIf { it > 0 } ?: (episode.durationSeconds * 1000L)
            if (total > 0) {
                live = (p.currentPosition.toFloat() / total).coerceIn(0f, 1f)
                ahead = (p.bufferedPosition.toFloat() / total).coerceIn(0f, 1f)
            }
            kotlinx.coroutines.delay(250)
        }
    }
    val kept = file != null
    if (p == null && watched <= 0f && !file.isCached() && saving <= 0f) return
    val played = drag ?: if (p != null) live else watched
    val grown = drag != null
    Box(
        Modifier.align(Alignment.BottomStart).fillMaxWidth().height(36.dp)
            .then(if (p == null) Modifier else Modifier.pointerInput(p) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    drag = (down.position.x / size.width).coerceIn(0f, 1f)
                    do {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.pressed) { drag = (change.position.x / size.width).coerceIn(0f, 1f); change.consume() }
                    } while (change.pressed)
                    drag?.let { f -> p.duration.takeIf { it > 0 }?.let { total -> p.seekTo((f * total).toLong()); live = f } }
                    drag = null
                }
            })
    ) {
        androidx.compose.foundation.Canvas(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(if (grown) 5.dp else 3.dp)) {
            val have = maxOf(ahead.takeIf { p != null } ?: 0f, if (kept) 1f else 0f, saving)
            drawRect(Color.Black.copy(alpha = 0.55f))
            drawRect(Color.White.copy(alpha = 0.45f), size = androidx.compose.ui.geometry.Size(size.width * have.coerceIn(0f, 1f), size.height))
            drawRect(Yt.Red, size = androidx.compose.ui.geometry.Size(size.width * played.coerceIn(0f, 1f), size.height))
            if (grown) drawCircle(Yt.Red, radius = 8.dp.toPx(), center = androidx.compose.ui.geometry.Offset(size.width * played, size.height / 2))
        }
    }
}
