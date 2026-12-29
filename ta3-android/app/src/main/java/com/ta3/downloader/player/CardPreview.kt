package com.ta3.downloader.player

import com.ta3.downloader.ui.YtIcons
import android.content.Context
import android.net.Uri
import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.ta3.downloader.AppLogger
import com.ta3.downloader.AppSettings
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.Episode
import com.ta3.downloader.PlayResolver
import com.ta3.downloader.ScrollDownload
import com.ta3.downloader.channelOf
import com.ta3.downloader.ui.LocalScreenShown
import com.ta3.downloader.ui.Motion
import com.ta3.downloader.ui.Picture
import com.ta3.downloader.ui.PictureTint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.abs

/*
 * An episode's card on its show's page: the one properly in view plays silently in its place, and a tap on any of them makes its
 * picture grow into the player on top ([PlayerStage]), which carries on from the same moment, with sound.
 *
 * The card whose turn it is has a coloured ground and a speaker, which turns the sound on for it and the ones after it.
 *
 * The video has a player of its own, so whatever the app plays is left alone and no place is remembered for an
 * episode nobody opened. After a tap its last frame flies up and stays until the app's player shows its own first one.
 */

/** A card's picture on its way to the top of the player's page, and lying there until the player has a picture. */
internal class Takeover(
    val ids: List<String>, val frame: ImageBitmap?, val picture: String?, val from: Rect,
    /** The card's player, let go when the movement is over (doing it costs a frame). */
    val spare: ExoPlayer?,
    /** [picture] is from inside the video, not the one the player shows until it has a video. */
    val fromVideo: Boolean = false,
    /** It doesn't go to the page: it rises into the large card over the list ([CardPreview.lift]). */
    val lifts: Boolean = false
) {
    val way = Animatable(0f)
    val alpha = Animatable(1f)
    /** It is drawn over the page, so the card's own is hidden. */
    var flying by mutableStateOf(false)
    var landed by mutableStateOf(lifts)
    /** The large card lies exactly over the one it rises from. */
    var placed by mutableStateOf(false)
    /** The player's page is built under it. */
    var page by mutableStateOf(false)
    /** The player shows its video. */
    var playing by mutableStateOf(false)
    /** ... or a download's online picture. */
    var online by mutableStateOf(false)

    /** Where the picture is now, [to] being its place on the page. */
    fun now(to: Rect) = lerp(from, to, way.value)
    /** How far under its place the page's sheet is, which hangs on the picture all the way. */
    fun below(to: Rect) = if (landed) 0f else now(to).bottom - to.bottom
}

/** As the player's own way between the corner and its page (YouTube's, measured: [PlayerStage]). */
private const val TAKEOVER_MS = 250
/** The page is there, over the one left, well before the picture arrives. */
internal const val TAKEOVER_PAGE_MS = 160

internal object CardPreview {
    var takeover by mutableStateOf<Takeover?>(null)
        private set

    /** The video that rose off its card, which leaves the list for as long as it plays. */
    var lifted by mutableStateOf<Lifted?>(null)

    /** The cards of the page on the screen. */
    val pages = mutableSetOf<PageCards>()

    /** The small player is closed: the page stays quiet, until another card is scrolled to or the page is opened again. */
    fun close() = pages.forEach { it.hush() }

    /** Starts the movement; before the player's page opens, which then comes with it. */
    fun begin(context: Context, t: Takeover) {
        takeover?.let(::end)
        takeover = t
        Playback.withController(context) { c ->
            c.addListener(object : Player.Listener {
                // its first picture may stand a moment before the sound is ready: taken over once both go
                private var drawn = false
                override fun onRenderedFirstFrame() { drawn = c.currentMediaItem?.mediaId in t.ids; check() }
                override fun onIsPlayingChanged(isPlaying: Boolean) = check()
                private fun check() {
                    if (drawn && c.isPlaying) t.playing = true
                    if (t.playing || takeover !== t) c.removeListener(this)
                }
            })
        }
    }

    fun end(t: Takeover) {
        t.spare?.release()
        VideoSwap.dropHanded()
        if (takeover === t) takeover = null
    }
}

/** An episode out of its list, by its address and the [ids] it can play under. */
internal data class Lifted(val url: String, val ids: List<String>)

private const val TAG = "CardPreview"
/** A preview left alone this long rises into the large card by itself (YouTube's: 11 s of playing). */
private const val LIFT_AFTER_MS = 11_000L
/** The page has come to rest before its card starts. */
private const val START_AFTER_MS = 450L
/** The still picture is back over a video that stopped. */
private const val FADE_MS = 300L

/** What a card knows of its picture and of the video in it. */
internal class CardVideo {
    var player by mutableStateOf<ExoPlayer?>(null)
    var showing by mutableStateOf(false)
    var view: TextureView? = null
    var at: LayoutCoordinates? = null
    var address: String? = null
    /** Where it was when another card took over, this one was scrolled away or the app left. */
    var heldAt: Long? = null
    /** When its recording was last cut, as this card knows it: [heldAt] is of that file. */
    var cutAt: Long? = null
    /** It can't be played here, or it has played to its end. */
    var over by mutableStateOf(false)
    /** [player] has a picture. */
    var drawn = false
    /** It is this card's turn; else [player] only stands ready. */
    var plays = false
    /** There is no picture in it: a podcast. */
    var soundOnly by mutableStateOf(false)
    /** It starts, or has started, by itself; else a card whose turn it is waits for a tap. */
    var goes by mutableStateOf(false)
    /** The page shows that it is this card's turn. */
    var marked by mutableStateOf(false)
    /** A tap gives only the sound: there is nothing else, or the video isn't wanted on this network ([OnlineVideo]). */
    var opensSound by mutableStateOf(false)
    /** A finger is on its line. */
    var scrubbed by mutableStateOf(false)
    /** Its stream was asked for again after it failed (a Short's often fails cold and plays a moment later). */
    var tries by mutableStateOf(0)

    fun letGo() {
        player?.let { heldAt = if (over) 0 else it.currentPosition; it.release() }
        player = null; showing = false; drawn = false; plays = false; view = null
    }
}

/**
 * The picture cards of one page's [list], of which one plays at a time: the one properly in view. They are kept while
 * the page is open, so a card scrolled away and back goes on from where it was.
 */
internal class PageCards(private val list: LazyListState) {
    private val videos = mutableMapOf<String, CardVideo>()
    /** The card properly in view, by its episode's address. It is the one that may play. */
    var front by mutableStateOf<String?>(null)
        private set
    /** The ones above and below it, which come next. */
    var beside by mutableStateOf<Set<String>>(emptySet())
        private set
    /** What plays here counts towards a download by watching; not Odporúčané and search results, whose videos nobody follows. */
    var counts = true
    /** Those of the page that don't, on one that has both: recommended videos on Home. */
    var passing by mutableStateOf<Set<String>>(emptySet())
    internal fun counts(url: String) = counts && url !in passing
    /** The picture on top of the page. */
    var topPicture by mutableStateOf<String?>(null)
    /** It is in view and has a video to play ([HeroVideo]): the cards stay still. */
    var topSeen by mutableStateOf(false)
    /** Its video goes, or is over. */
    var topGoes by mutableStateOf(false)
    /** When the page was opened. */
    var since = 0L
    /** The card that was in view as the small player was closed: whoever closed it wants quiet, until they scroll to another. */
    var quiet by mutableStateOf<String?>(null)
        private set
    var page: LayoutCoordinates? = null
    /** What lies over the top of the list once it is scrolled, px. */
    var covered = 0f
    /** The gap between a block of Shorts' two rows, px. */
    var shortsGap = 0f

    fun video(url: String) = videos.getOrPut(url) { CardVideo() }

    fun hush() { quiet = front }

    /** The card in view was touched on purpose: it may play again. */
    fun wake() { quiet = null }

    /** The card a finger landed on, until it lifts and the list it may have pushed stands. */
    var touched by mutableStateOf<String?>(null)
    var finger by mutableStateOf(false)

    /** The speaker was tapped: cards play with sound until it is tapped again, or the page or the app is left. */
    var sound by mutableStateOf(false)

    /** The list stands: whoever scrolls is looking for something, not at a card. */
    suspend fun settled() {
        do {
            snapshotFlow { list.isScrollInProgress }.first { !it }
            delay(SETTLED_MS)
        } while (list.isScrollInProgress)
    }

    /** Blocks of Shorts: one candidate each, whose [front] is one of its tiles ([shortsTileAt]). */
    private class Block(val at: LayoutCoordinates, val tiles: List<String>)
    private val blocks = mutableMapOf<String, Block>()

    /** A block of Shorts is on the page: [id] is its first tile's address, [tiles] are in reading order (TL, TR, BL, BR). */
    fun block(id: String, at: LayoutCoordinates, tiles: List<String>) { blocks[id] = Block(at, tiles); choose() }

    fun dropBlock(id: String) { blocks.remove(id) }

    /** After anything moved: the card nearest to where one looks, or at either end of the list the one at that end. */
    fun choose() {
        val area = page?.takeIf { it.isAttached }?.boundsInRoot() ?: return
        val top = maxOf(area.top, covered)
        // (id, middle, height, the block it is of)
        class Candidate(val id: String, val middle: Float, val height: Float, val block: Block?)
        val inView = videos.mapNotNull { (url, v) ->
            val at = v.at?.takeIf { it.isAttached } ?: return@mapNotNull null
            val y = at.positionInRoot().y
            val h = at.size.height.toFloat()
            val seen = minOf(y + h, area.bottom) - maxOf(y, top)
            if (h > 0 && seen >= IN_VIEW * minOf(h, area.bottom - top)) Candidate(url, y + h / 2, h, null) else null
        }.toMutableList()
        for ((id, b) in blocks) {
            val at = b.at.takeIf { it.isAttached } ?: continue
            val y = at.positionInRoot().y
            val h = at.size.height.toFloat()
            val seen = minOf(y + h, area.bottom) - maxOf(y, top)
            if (h > 0 && seen >= BLOCK_IN_VIEW * h) inView.add(Candidate(id, y + h / 2, h, b))
        }
        val current = front?.let { f -> blocks.entries.firstOrNull { f in it.value.tiles }?.key ?: f }
        val chosen = when {
            !list.canScrollBackward -> inView.minByOrNull { it.middle }
            !list.canScrollForward -> inView.maxByOrNull { it.middle }
            // two equally near don't take turns under a finger that trembles
            else -> inView.minByOrNull { abs(it.middle - (top + (area.bottom - top) * LOOKED_AT)) - if (it.id == current) it.height * 0.1f else 0f }
        }
        front = chosen?.let { c ->
            val b = c.block ?: return@let c.id
            val rows = if (b.tiles.size > 2) 2 else 1
            val row = (c.height - (rows - 1) * shortsGap) / rows
            val middle = top + (area.bottom - top) / 2
            val held = b.tiles.indexOf(front).takeIf { it >= 0 }
            b.tiles[shortsTileAt((c.middle - middle) / row, held, b.tiles.size)]
        }
        if (front != null && front != quiet) quiet = null
        val inOrder = videos.entries.filter { it.value.at?.isAttached == true }.sortedBy { it.value.at!!.positionInRoot().y }.map { it.key }
        val i = inOrder.indexOf(front)
        // none yet, under a top picture: the first one comes next
        beside = if (i >= 0) setOfNotNull(inOrder.getOrNull(i - 1), inOrder.getOrNull(i + 1)) else setOfNotNull(inOrder.firstOrNull())
    }
}

/** A block of Shorts is in view when so much of its height is seen. */
private const val BLOCK_IN_VIEW = 0.5f

/**
 * Which tile of a block of [count] Shorts (reading order) plays, measured on YouTube: [d] is the distance of the gap between
 * the block's rows from the middle of the list, in rows' heights. The one that plays [current] keeps its turn until [d] is
 * 0.03 past a border. A block with fewer tiles takes the nearest one before.
 */
internal fun shortsTileAt(d: Float, current: Int?, count: Int): Int {
    val last = count - 1
    // each tile's span of d: from [lo, hi); the last existing one takes what belongs to the tiles that are missing
    fun lo(i: Int) = if (i >= last) Float.NEGATIVE_INFINITY else SHORTS_BORDERS[i]
    fun hi(i: Int) = if (i == 0) Float.POSITIVE_INFINITY else SHORTS_BORDERS[i - 1]
    if (current != null && current in 0..last && d >= lo(current) - SHORTS_HOLD && d < hi(current) + SHORTS_HOLD) return current
    val raw = SHORTS_BORDERS.indexOfFirst { d >= it }.let { if (it < 0) SHORTS_BORDERS.size else it }
    return minOf(raw, last)
}

/** Where d changes tile: top-left from −0.10 up, top-right from −0.40, bottom-left from −1.08, below it bottom-right. */
private val SHORTS_BORDERS = floatArrayOf(-0.10f, -0.40f, -1.08f)
private const val SHORTS_HOLD = 0.03f

/** So much of a card's picture is seen when it is properly in view. */
private const val IN_VIEW = 0.9f
/** Where one looks, from the top of the list to its bottom: the next card's turn comes when it is well up the screen. */
private const val LOOKED_AT = 0.35f
/** A card that only flies by isn't looked up. */
private const val PASSING_MS = 150L
/** The list has come to a stop, not only to a turn of the finger. */
private const val SETTLED_MS = 120L

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun rememberPageCards(list: LazyListState): PageCards {
    val cards = remember(list) { PageCards(list) }
    val density = LocalDensity.current
    cards.shortsGap = with(density) { 3.dp.toPx() }
    cards.covered = WindowInsets.statusBarsIgnoringVisibility.getTop(density) + with(density) { 56.dp.toPx() }
    val shown = LocalScreenShown.current
    DisposableEffect(cards, shown) {
        if (shown) { CardPreview.pages.add(cards); cards.since = System.currentTimeMillis() }
        onDispose { CardPreview.pages.remove(cards); cards.sound = false }
    }
    androidx.lifecycle.compose.LifecycleEventEffect(Lifecycle.Event.ON_STOP) { cards.sound = false }
    LaunchedEffect(cards, cards.touched, cards.finger) { if (!cards.finger && cards.touched != null) { cards.settled(); cards.touched = null } }
    return cards
}

/** On the list itself: where its cards can be seen. */
internal fun Modifier.cardsPage(cards: PageCards) = onGloballyPositioned { cards.page = it; cards.choose() }

/**
 * The card's video. It starts by itself, silently, once it is the one properly in view ([PageCards]) and the page is
 * scrolled past the picture on top, which plays first ([HeroVideo]), unless something
 * floats in the corner already (one moving picture is enough), a TV is on, or the network is paid for by the megabyte.
 * Once the one in the corner is closed, the page stays quiet ([PageCards.quiet]).
 */
@Composable
internal fun rememberCardVideo(
    cards: PageCards, episode: Episode, file: DownloadedFile?, tile: Boolean = false,
    /** Where a film on the Raspberry Pi plays from. Those beside it aren't loaded ahead: the Pi is slow. */
    onPi: (suspend () -> String)? = null,
    /** It has something to play. */
    enabled: Boolean = true
): CardVideo {
    val video = remember(cards, episode.url) { cards.video(episode.url) }
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val now by Playback.nowPlaying.collectAsState()
    // a TV channel's card of Naživo: its stand-in episode is named by the channel's player id ([com.ta3.downloader.LiveTv.idOf])
    val tv = remember(episode.url) { com.ta3.downloader.LiveTv.channelOf(episode.url) }
    val ids = remember(episode, file) { Playback.idsOf(episode, file) }
    val inFront by remember(cards, episode.url) { derivedStateOf { cards.front == episode.url } }
    val beside by remember(cards, episode.url) { derivedStateOf { episode.url in cards.beside } }
    val calm = LocalScreenShown.current && lifecycle.isAtLeast(Lifecycle.State.STARTED) &&
        !PlayerStage.pageShown && !PlayerPage.covers && CardPreview.takeover == null && Tv.device == null &&
        !PlayerStage.floats && now?.id !in ids
    if (tv == null && !video.soundOnly && isPodcast(episode)) video.soundOnly = true
    // online only on the networks the user lets it, and for a download of the sound only if its video is wanted at all
    val local = remember(file) { file?.takeIf { it.isVideo() } }
    val may = enabled && calm && OnlineVideo.mayShow(file) && !video.over && !video.soundOnly
    // while the top picture is the one that plays, the first card only gets ready, and not before that one goes
    val on = may && inFront && !cards.topSeen && cards.quiet != episode.url
    val ready = on || onPi == null && may && (if (cards.topSeen) cards.topGoes && (inFront || cards.front == null && beside) else beside)
    val turn = calm && inFront && !cards.topSeen
    DisposableEffect(video) { onDispose { video.letGo(); video.at = null; video.marked = false } }
    val player = video.player
    LaunchedEffect(video, on, player) {
        val p = player ?: return@LaunchedEffect
        if (on) {
            rest(cards)
            cards.settled()
            video.plays = true
            video.showing = video.drawn
            p.play()
        } else {
            video.plays = false
            try { if (p.volume > 0f) p.fadeVolume(0f) } finally { if (video.player === p) { p.silence(); p.pause() } }
            if (inFront) delay(Motion.GROW + 150L)   // the last frame stays while the page moves away
            video.showing = false
        }
    }
    LaunchedEffect(video, turn) {
        if (turn) { rest(cards); cards.settled() }
        video.marked = turn
    }
    androidx.compose.runtime.SideEffect {
        if (turn) video.goes = on   // as it was, while it fades
        video.opensSound = video.soundOnly || file != null && local == null && !OnlineVideo.allowed
    }
    // a Shorts tile is always silent, whatever the page's speaker says
    val sound = cards.sound && !tile
    LaunchedEffect(video, on, player, sound, video.showing) {
        video.view?.keepScreenOn = on && sound
        val p = player ?: return@LaunchedEffect
        if (!on) return@LaunchedEffect   // above
        if (sound) {
            p.setAudioAttributes(CARD_SOUND, true)
            p.setHandleAudioBecomingNoisy(true)
            p.fadeVolume(1f)
        } else if (p.volume > 0f) {
            p.fadeVolume(0f)
            p.silence()
        }
    }
    // watched for a while, it is downloaded: counted here while the card's own player plays, then by [ScrollWatcher]
    LaunchedEffect(episode.url, cards.counts(episode.url)) { if (cards.counts(episode.url) && tv == null && !tile) ScrollDownload.name(episode) }
    val watching = cards.counts(episode.url) && !tile && tv == null && file == null && on && video.showing
    LaunchedEffect(video, watching, player) {
        val p = player ?: return@LaunchedEffect
        if (!watching) return@LaunchedEffect
        while (true) {
            delay(WATCH_TICK_MS)
            if (p.isPlaying && !p.isCurrentMediaItemLive) ScrollDownload.watched(context, episode, WATCH_TICK_MS)
        }
    }
    // the cards beside the one that plays have theirs loaded, standing at its first picture, so that it goes at once
    LaunchedEffect(video, ready, video.tries) {
        if (!ready) {
            if (video.player == null) return@LaunchedEffect
            delay((if (inFront) Motion.GROW + 150L else 0L) + FADE_MS)
            video.letGo()
            return@LaunchedEffect
        }
        if (video.player != null) return@LaunchedEffect
        delay(PASSING_MS)
        val address = local?.let { Uri.fromFile(File(it.localPath)).toString() }
            ?: try {
                if (onPi != null) onPi() else if (tv != null) com.ta3.downloader.LiveTv.address(tv) else withContext(Dispatchers.IO) { PlayResolver.resolveShared(episode) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "No video for ${episode.url}: ${e.message}")
                video.over = true
                return@LaunchedEffect
            }
        video.address = address
        com.ta3.downloader.Cuts.of(episode.url)?.doneAt.let { if (it != video.cutAt) { video.cutAt = it; video.heldAt = null } }
        // live: at its edge, not at the start of what is kept
        val from = if (tv != null) androidx.media3.common.C.TIME_UNSET else maxOf(video.heldAt ?: 0, ids.maxOf { PlaybackPositions.resumeAt(context, it) })
        val p = silentPlayer(context, address, from, card = true)
        if (tile) p.repeatMode = Player.REPEAT_MODE_ONE
        p.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { if (video.player === p) { video.drawn = true; if (video.plays) video.showing = true } }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                // a podcast: nothing to show, so nothing to load
                if (video.player === p && !tracks.isEmpty && !tracks.containsType(androidx.media3.common.C.TRACK_TYPE_VIDEO)) video.soundOnly = true
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // a call, another app's sound, or the headphones pulled out: it goes on in silence
                if (!playWhenReady && video.plays && video.player === p && !tile && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)) { cards.sound = false; p.silence(); p.play() }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && video.player === p) { video.heldAt = 0; video.showing = false; video.over = true }
            }
            override fun onPlayerError(error: PlaybackException) {
                AppLogger.e(TAG, "Card's video failed: ${error.message}")
                if (tv != null) com.ta3.downloader.LiveTv.forget(tv) else PlayResolver.forget(episode)
                if (video.player !== p) return
                // a tile's Short is asked for once more, with a fresh address; then it stays a picture
                if (tile && video.tries == 0) { video.letGo(); video.tries = 1; return }
                video.showing = false; video.over = true
            }
        })
        video.player = p
    }
    return video
}

/** The page opening is over. */
internal suspend fun rest(cards: PageCards) = delay((START_AFTER_MS - (System.currentTimeMillis() - cards.since)).coerceAtLeast(0))

private suspend fun ExoPlayer.fadeVolume(to: Float) =
    androidx.compose.animation.core.animate(volume, to, animationSpec = tween(Motion.SHORT3)) { v, _ -> volume = v }

/** No sound, and other apps may have theirs. */
internal fun ExoPlayer.silence() { volume = 0f; setAudioAttributes(CARD_SOUND, false); setHandleAudioBecomingNoisy(false) }

/**
 * Tells [cards] of a finger on the card of [url] from the moment it lands, also one that lands to stop the list. (A click's
 * own pressed state waits 100 ms in a list, to see if it is a scroll.) Not for the buttons on the card. Goes inside the
 * card's clickable.
 */
internal fun Modifier.underFinger(cards: PageCards, url: String): Modifier = pointerInput(cards, url) {
    awaitEachGesture {
        // the list takes the touch that stops it before it gets here, a button on the card after
        val stopsList = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).isConsumed
        if (awaitPointerEvent(PointerEventPass.Main).changes.any { it.isConsumed } && !stopsList) return@awaitEachGesture
        cards.touched = url
        cards.finger = true
        try {
            do { val e = awaitPointerEvent(PointerEventPass.Final) } while (e.changes.any { it.pressed })
        } finally { cards.finger = false }
    }
}

/** How strong the ground is; the same for every reason to be there. */
private const val FAINT = 0.4f

/**
 * Lies under a whole card, in a colour of its [picture] ([PictureTint]), and spreads from it a little as it comes, as on
 * YouTube's website: under the card whose turn it is and the one that was [chosen], from the moment a finger touches it
 * and for as long as it plays. One look for all of them.
 */
@Composable
internal fun Modifier.cardGround(video: CardVideo, picture: String?, chosen: Boolean): Modifier {
    val context = LocalContext.current
    var tint by remember(picture) { mutableStateOf(PictureTint.known(picture)) }
    LaunchedEffect(picture) { if (picture != null && tint == null) tint = PictureTint.of(context, picture) }
    val there = animateFloatAsState(if (chosen || video.marked) 1f else 0f, if (chosen) Motion.touched() else Motion.ground(), label = "ground")
    val color = androidx.compose.animation.animateColorAsState(tint ?: PictureTint.plain, Motion.change(), label = "tint")
    return drawBehind {
        val a = there.value
        if (a == 0f) return@drawBehind
        val x = (16.dp - 10.dp * a).toPx()
        val y = (10.dp - 8.dp * a).toPx()
        drawRoundRect(color.value, Offset(x, y), Size(size.width - 2 * x, size.height - 2 * y), CornerRadius((8.dp + 8.dp * a).toPx()), alpha = a * FAINT)
    }
}

/**
 * What the card whose turn it is does: a speaker while its video plays by itself, a play sign when it waits for a tap
 * (the small player was just closed, played to its end, or not let play on this network). One that opens as sound alone says so always.
 */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.CardSigns(cards: PageCards, video: CardVideo) {
    if (video.opensSound) PictureLabel(YtIcons.Sound, "Iba zvuk", Modifier.align(Alignment.BottomStart))
    val waits by animateFloatAsState(if (video.marked && !video.goes) 1f else 0f, Motion.ground(), label = "waits")
    if (waits > 0f) androidx.compose.material3.Icon(
        Icons.Filled.PlayArrow, null, tint = Color.White,
        modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = waits }.size(52.dp)
            .background(Color.Black.copy(alpha = 0.5f), androidx.compose.foundation.shape.CircleShape).padding(10.dp)
    )
    CardSpeaker(cards, video)
}

/** The speaker of the card that plays by itself; a live channel's has only this. */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.CardSpeaker(cards: PageCards, video: CardVideo) {
    val there by animateFloatAsState(if (video.marked && video.goes) 1f else 0f, Motion.ground(), label = "speaker")
    if (there > 0f) MiniButton(
        if (cards.sound) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff, if (cards.sound) "Vypnúť zvuk" else "Zapnúť zvuk",
        Modifier.align(Alignment.TopEnd), { there }, { there }
    ) { cards.sound = !cards.sound }
}

/**
 * The card's line was let go at [to] of [total] ms. A video that plays goes on from there. One that doesn't (the small player
 * was just closed, it had played to its end, or it only plays after a tap) keeps the place for the tap, and plays if it may.
 */
internal fun seekCard(context: Context, cards: PageCards, video: CardVideo, ids: List<String>, to: Long, total: Long) {
    if (!video.showing) ids.forEach { PlaybackPositions.save(context, it, to, total) }
    video.heldAt = to
    video.player?.let { if (it.playerError != null) it.prepare(); it.seekTo(to) }
    video.over = false
    cards.wake()
}

/** Tells [cards] where the picture of [video]'s card is, and hides the picture while it flies. */
internal fun Modifier.cardPicture(cards: PageCards, video: CardVideo, ids: List<String>): Modifier =
    onGloballyPositioned { video.at = it; cards.choose() }
        .graphicsLayer { alpha = if (CardPreview.takeover?.let { it.flying && !it.landed && it.ids == ids } == true) 0f else 1f }

/** The video over the card's still picture. */
@Composable
internal fun CardVideoView(video: CardVideo, fillUpTo: Float = 0f) {
    OnlinePictureView(OnlinePicture(video.player, video.showing, loading = false, available = true), fillUpTo = fillUpTo, onView = { video.view = it })
}

/**
 * The card was tapped: its picture sets off, and [play] gets the moment its video had got to and the address it
 * plays from (nulls: it wasn't playing yet).
 */
internal fun openCard(context: Context, video: CardVideo, episode: Episode, file: DownloadedFile?, picture: CardPicture, play: (at: Long?, address: String?) -> Unit) {
    val ids = Playback.idsOf(episode, file)
    val at = video.at?.takeIf { it.isAttached }
    if (PlayerStage.floats) {
        // it plays in the corner, or is there already and grows into its page by itself
        play(null, null)
        return
    }
    if (Tv.device != null || at == null || Playback.nowPlaying.value?.id in ids) { play(null, null); return }
    val from = Rect(at.positionInRoot(), at.size.toSize())
    val p = video.player?.takeIf { video.showing }
    val frame = if (p != null) video.view?.takeIf { it.isAvailable }?.bitmap?.asImageBitmap() else null
    if (p == null || frame == null) {
        CardPreview.begin(context, Takeover(ids, null, picture.address, from, null, fromVideo = picture.fromVideo && !video.opensSound))
        play(null, null)
        return
    }
    p.pause()
    p.silence()
    val position = p.currentPosition
    val address = video.address
    // a download's sound comes from its file, and the card's player goes on as its picture
    val sound = file != null && File(file.localPath).exists() && !file.isVideo()
    video.player = null
    video.showing = false
    video.heldAt = null
    CardPreview.begin(context, Takeover(ids, frame, null, from, spare = p.takeUnless { sound }))
    if (sound) VideoSwap.hand(episode.url, address!!, p)
    play(position, address)
    if (sound) Playback.withController(context) { VideoSwap.wanted = true }   // once the queue is in
}

/**
 * YouTube's, only when switched on in Nastavenia ([AppSettings.previewsRise]): a preview that has played for a while rises off its card into the large card over the list, and plays on there
 * while one scrolls. [play] gets the moment, the address and whether the sound is on. Not while a finger is on the list, nor
 * [held] (its menu is open); and a download of the sound alone stays, its picture being only online.
 */
@Composable
internal fun LiftsAfterAWhile(cards: PageCards, video: CardVideo, episode: Episode, file: DownloadedFile?, held: Boolean, play: (at: Long, address: String, sound: Boolean) -> Unit) {
    val context = LocalContext.current
    val act by androidx.compose.runtime.rememberUpdatedState(play)
    val goes = video.showing && video.marked && video.goes && !held && !video.scrubbed && (file == null || file.isVideo())
    LaunchedEffect(video, goes) {
        if (!goes || !AppSettings(context).previewsRise) return@LaunchedEffect
        delay(LIFT_AFTER_MS)
        snapshotFlow { cards.finger }.first { !it }
        cards.settled()
        val at = video.at?.takeIf { it.isAttached } ?: return@LaunchedEffect
        val p = video.player ?: return@LaunchedEffect
        val address = video.address ?: return@LaunchedEffect
        val frame = video.view?.takeIf { it.isAvailable }?.bitmap?.asImageBitmap() ?: return@LaunchedEffect
        val sound = cards.sound
        val ids = Playback.idsOf(episode, file)
        // the card's player stays, paused at this frame, until the large card lies over it
        p.pause()
        p.silence()
        CardPreview.begin(context, Takeover(ids, frame, null, Rect(at.positionInRoot(), at.size.toSize()), spare = null, lifts = true))
        CardPreview.lifted = Lifted(episode.url, ids)
        act(p.currentPosition, address, sound)
    }
}

private const val WATCH_TICK_MS = 1000L

/**
 * Counts what the app's own player plays on the screen (the large card a preview rises into, and the player) towards a download by
 * watching. Paused, or with the app out of sight, it doesn't count.
 */
@Composable
internal fun ScrollWatcher() {
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val started = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        while (true) {
            delay(WATCH_TICK_MS)
            val c = Playback.controllerOrNull()?.takeIf { it.isPlaying } ?: continue
            val item = c.currentMediaItem ?: continue
            if (Playback.isLive(item) || c.isCurrentMediaItemLive) continue
            val episode = ScrollDownload.episodeAt(Playback.onlineEpisodeOf(item)?.url ?: Playback.addressOf(item)) ?: continue
            ScrollDownload.watched(context, episode, WATCH_TICK_MS)
        }
    }
}

/** There is no video of it anywhere. */
internal fun isPodcast(episode: Episode) = channelOf(episode.showName)?.soundOnly == true

/** Takes the picture up and lets go of it when the player shows its own. Goes over everything, the player's page too. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun TakeoverHost() {
    val t = CardPreview.takeover ?: return
    val statusTop = WindowInsets.statusBarsIgnoringVisibility.getTop(LocalDensity.current)
    key(t) { TakeoverFlight(t, statusTop, LocalContext.current.resources.displayMetrics.widthPixels) }
}

@Composable
private fun TakeoverFlight(t: Takeover, statusTop: Int, width: Int) {
    LaunchedEffect(t) {
        if (t.lifts) {
            // the stage moves it ([MiniPicture.lift]); here its frame only waits for the player's own picture
            try {
                withTimeoutOrNull(12_000) { snapshotFlow { t.placed && t.playing }.first { it } }
                t.alpha.animateTo(0f, tween(Motion.SHORT3))
            } finally { CardPreview.end(t) }
            return@LaunchedEffect
        }
        try {
            t.flying = true
            val flight = launch {
                // building the page takes some frames: it sets off when they are over, and then doesn't halt
                withTimeoutOrNull(600) { snapshotFlow { t.page }.first { it } }
                withFrameNanos { }
                withFrameNanos { }
                t.way.animateTo(1f, tween(TAKEOVER_MS, easing = Motion.Open))
                t.landed = true
            }
            // a still picture is the one the player shows itself until it has a video
            if (t.frame != null || t.fromVideo) withTimeoutOrNull(12_000) {
                // (a stream brings its own picture)
                snapshotFlow { t.playing && (!VideoSwap.on || Playback.onlineEpisodeOf(Playback.controllerOrNull()?.currentMediaItem) == null) || t.online }.first { it }
                if (t.online) delay(300)   // it fades in
            }
            flight.join()
            t.alpha.animateTo(0f, tween(Motion.SHORT3))
        } finally { CardPreview.end(t) }
    }
    if (t.landed) return
    val density = LocalDensity.current
    val to = pagePlace(statusTop, width)
    val round = with(density) { 8.dp.toPx() }
    Box(
        Modifier.size(with(density) { to.width.toDp() }, with(density) { to.height.toDp() }).graphicsLayer {
            val at = t.now(to)
            val k = at.width / to.width
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = k; scaleY = k
            translationX = at.left; translationY = at.top
            shape = androidx.compose.foundation.shape.RoundedCornerShape(round * (1f - t.way.value) / k)
            clip = true
        }
    ) { TakeoverPicture(t) }
}

/** The picture's place on the player's page. */
internal fun pagePlace(statusTop: Int, width: Int) = Rect(Offset(0f, statusTop.toFloat()), Size(width.toFloat(), width * 9f / 16f))

@Composable
internal fun TakeoverPicture(t: Takeover) {
    val modifier = Modifier.fillMaxSize().graphicsLayer { alpha = t.alpha.value }
    if (t.frame != null) Image(t.frame, null, modifier, contentScale = ContentScale.Fit)
    else Picture(t.picture, modifier, loader = false)
}
