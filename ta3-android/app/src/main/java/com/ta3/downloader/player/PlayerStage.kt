package com.ta3.downloader.player

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.ta3.downloader.ui.Motion
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** YouTube's way between the page and the corner when it is tapped, not dragged (measured: 350 ms on this curve). */
private const val TAP_MOVE_MS = 350

/** A page with the player on top ([PagePlayer] makes it): what the stage draws under the picture, and how it is left. */
internal class StagePage {
    var content: @Composable PortraitSheetScope.(MediaController, PlayerSnapshot) -> Unit by mutableStateOf({ _, _ -> })
    var bottomInset by mutableStateOf(0.dp)
    /** The page keeps the app's bottom tabs. */
    var tabs by mutableStateOf(true)
    /** Its sheet has the buttons for the video ([WatchHeader]), so they aren't on the picture. */
    var acts by mutableStateOf(false)
    var emptyPicture by mutableStateOf<String?>(null)
    /** The picture of what the page is about to load into the player. */
    var coming by mutableStateOf<String?>(null)
    /** Back and the close button; null: the page is a tab, left by going to another one. */
    var onLeave by mutableStateOf<(() -> Unit)?>(null)
    /** The picture was swiped small: the page gets out of its way. */
    var onSmall by mutableStateOf({})
    /** The page is for the video in the corner, which grows into it; otherwise the page fades in with its own. */
    var forCurrent = true
}

/**
 * The app's one player, above the tabs: one picture that is never handed over, only moved. With a page open
 * ([StagePage]) it lies on top of that page's sheet ([PortraitPlayer]); with none, what has been played floats in the
 * corner, like YouTube's: a video, or a sound-only item's thumbnail. Only a TV has a bar ([com.ta3.downloader.ui.MiniPlayer]).
 */
object PlayerStage {
    private val pages = mutableStateListOf<StagePage>()
    internal val page: StagePage? get() = pages.lastOrNull()
    internal fun show(p: StagePage) { if (p !in pages) pages.add(p) }
    internal fun hide(p: StagePage) { pages.remove(p) }

    /** What plays belongs in the corner, whether or not a page shows it now. */
    var floats by mutableStateOf(false)
        internal set
    val pageShown get() = page != null
    /** The next page is there at once, with no way from the corner: the window over other apps becomes it. */
    internal var atOnce = false

    /** 0 = on its page, 1 = in the corner. */
    internal val small = Animatable(1f)
    /** The whole stage: 0 = not there. */
    internal val alpha = Animatable(0f)
    /** The open page's sheet fades into cinema mode, and the app's tabs with it. */
    internal var sheetAlpha by mutableFloatStateOf(1f)
    internal var cinema by mutableStateOf(false)
    /** How far the small picture stands above its place at the bottom, for a notice under it ([com.ta3.downloader.ui.Notices]). */
    internal val raised = Animatable(0.dp, Dp.VectorConverter)
    /** The page last shown has the app's tabs; kept while the picture moves away from it. */
    internal var tabs by mutableStateOf(true)

    /** Where the app's bottom tabs are: their opacity, and how far below their place (1 = off the screen). */
    fun tabsAlpha(): Float = when {
        small.value > 0f -> 1f
        tabs -> if (pageShown) sheetAlpha else 1f
        else -> 1f - alpha.value   // they give way to a page without them, and come back, as it fades
    }
    fun tabsDown(): Float = if ((cinema || !tabs && small.value > 0f) && (pageShown || small.isRunning)) 1f - small.value else 0f
}

/** Whether the player holds something to float: anything that was started, sound-only too (its thumbnail), but not on a TV. */
@Composable
private fun rememberFloats(c: MediaController): Boolean {
    var loaded by remember(c) { mutableStateOf(c.mediaItemCount > 0) }
    DisposableEffect(c) {
        val l = object : Player.Listener { override fun onEvents(player: Player, events: Player.Events) { loaded = player.mediaItemCount > 0 } }
        c.addListener(l)
        onDispose { c.removeListener(l) }
    }
    return loaded && Playback.started && Tv.device == null
}

/** [bottomBar]: the height of the app's bottom tabs, which the stage draws under. [onOpen]: the small picture was tapped. */
@Composable
internal fun PlayerStageHost(bottomBar: Dp, onOpen: () -> Unit) {
    val context = LocalContext.current
    val page = PlayerStage.page
    val now by Playback.nowPlaying.collectAsState()
    var controller by remember { mutableStateOf(Playback.controllerOrNull()) }
    LaunchedEffect(page != null || now != null) {
        if (controller == null && (page != null || now != null)) Playback.withController(context) { controller = it }
    }
    // not connected yet (the app connects as it starts): the app stays as it is until there is a player to show
    val c = controller ?: Playback.controllerOrNull() ?: return
    val floats = rememberFloats(c)
    androidx.compose.runtime.SideEffect { PlayerStage.floats = floats }

    val m = PlayerStage.small
    val alpha = PlayerStage.alpha
    LaunchedEffect(Unit) { if (page == null && floats) alpha.snapTo(1f) }
    LaunchedEffect(page, floats) {
        when {
            page != null && PlayerStage.atOnce -> { PlayerStage.atOnce = false; page.forCurrent = true; m.snapTo(0f); alpha.snapTo(1f) }
            page != null -> {
                val grows = page.forCurrent && alpha.value > 0f
                page.forCurrent = true
                val card = CardPreview.takeover
                if (card != null && !card.lifts) {
                    // the page comes with the card's picture growing into it; another video in the corner makes way
                    if (alpha.value > 0f) alpha.animateTo(0f, tween(60))
                    m.snapTo(0f)
                    androidx.compose.runtime.snapshotFlow { card.way.value > 0f || CardPreview.takeover !== card }.first { it }
                    alpha.animateTo(1f, tween(TAKEOVER_PAGE_MS, easing = Motion.Blend))
                } else if (grows) {
                    launch { alpha.animateTo(1f, tween(100)) }
                    if (m.value > 0f) m.animateTo(0f, tween(TAP_MOVE_MS, easing = FastOutSlowInEasing))
                } else { alpha.snapTo(0f); m.snapTo(0f); alpha.animateTo(1f, tween(150)) }
            }
            floats ->
                if (CardPreview.takeover?.lifts == true) {
                    // it takes the place of the card in the list at once, with the same picture, and rises from there
                    val card = CardPreview.takeover
                    m.snapTo(1f)
                    androidx.compose.runtime.snapshotFlow { card?.placed == true || CardPreview.takeover !== card }.first { it }
                    alpha.snapTo(1f)
                } else if (alpha.value < 1f && m.value == 1f) alpha.animateTo(1f, tween(150))
                // a swipe already has it on its way, at its own speed
                else if (!(m.isRunning && m.targetValue == 1f)) {
                    launch { alpha.animateTo(1f, tween(100)) }
                    m.animateTo(1f, tween(TAP_MOVE_MS, easing = FastOutSlowInEasing))
                }
            else -> { alpha.animateTo(0f, tween(120)); m.snapTo(1f) }
        }
    }
    val drawn by remember { derivedStateOf { alpha.value > 0f } }
    if (page != null || floats || drawn) Stage(c, page, floats, { alpha.value }, bottomBar, onOpen)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Stage(c: MediaController, page: StagePage?, floats: Boolean, alpha: () -> Float, bottomBar: Dp, onOpen: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = rememberPlayerSnapshot(c)
    // the page left stays built under the small picture: it fades out with the move, and is there at once on the way back
    var last by remember { mutableStateOf(page) }
    if (page != null && last !== page) last = page
    val open = page != null
    LaunchedEffect(page) { if (page != null) androidx.compose.runtime.snapshotFlow { page.tabs }.collect { PlayerStage.tabs = it } }

    // Left while it plays, a video floats over the other apps ([PipActivity]). Once that window is closed, or where Android
    // gives it none, it pauses (not for its own full screen); with the phone locked its sound carries on
    val pip = context as? PipActivity
    var toFullscreen by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val o = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> toFullscreen = false
                Lifecycle.Event.ON_STOP -> if (Playback.unasked) c.pause() else if (!toFullscreen && pip?.replaced != true && pip?.aside != true && (c.videoSize.width > 0 || pip?.floating == true) && !screenLocked(context)) c.pause()
                else -> {}
            }
        }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o) }
    }

    // A page stays upright; turning the phone while something plays goes to full screen (with auto-rotate on). Leaving
    // full screen with the phone still on its side stays on the page: it has to be held upright once before it turns again.
    val fullScreen = { Playback.setSound(c, true); toFullscreen = true; pip?.staysInApp(); Playback.openFullScreen(context) }
    val activity = context as? ComponentActivity
    // So does the app with the small picture over it: else it would come back on its side from full screen.
    DisposableEffect(activity) {
        activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    DisposableEffect(activity, open) {
        if (activity == null || !open) return@DisposableEffect onDispose {}
        var ready = true
        val hold = SidewaysHold()
        val turns = object : android.view.OrientationEventListener(activity) {
            override fun onOrientationChanged(degrees: Int) {
                // every sample goes through the hold, so leaving the sideways band (or the phone going flat,
                // degrees unknown) restarts the wait: a passing tilt no longer opens full screen on its own
                val settled = hold.on(degrees)
                if (degrees != ORIENTATION_UNKNOWN && heldUpright(degrees)) ready = true
                else if (ready && settled && c.playWhenReady && c.mediaItemCount > 0 && autoRotates(activity) &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) { ready = false; fullScreen() }
            }
        }
        if (turns.canDetectOrientation()) turns.enable()
        onDispose { turns.disable() }
    }

    // on its page it has its sound, however it got there
    LaunchedEffect(open) { if (open) Playback.setSound(c, true) }

    // cinema mode hides the system bars, as the player screen has them hidden
    val bars = remember(activity) { activity?.window?.let { WindowInsetsControllerCompat(it, it.decorView) } }
    DisposableEffect(bars) { onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) } }

    // added when the page opens, so it comes before the Back of the screens under it
    val leave = page?.onLeave
    if (leave != null) key(page) { BackHandler { leave() } }

    val mini = remember(c) { MiniPicture(PlayerStage.small) }
    // the page and the large card have a TV button
    val card by remember(mini) { derivedStateOf { mini.panelOpen.value > 0f } }
    if (open || card) TvDiscovery()
    mini.open = open
    mini.allowed = floats
    mini.alpha = alpha
    mini.bottomBar = bottomBar
    mini.onSmall = { page?.onSmall?.invoke() }
    mini.onOpen = onOpen
    val ending = remember { Animatable(0f) }
    mini.ending = { ending.value }
    mini.onClose = {
        // gone within 170 ms (YouTube), its sound at once
        c.pause()
        scope.launch { ending.animateTo(1f, tween(170)); Playback.stop(context); PlayerStage.floats = false; kotlinx.coroutines.delay(150); mini.reset(); ending.snapTo(0f) }
    }

    PortraitPlayer(
        c, s,
        onClose = if (PlayerStage.cinema) ({ c.pause() }) else leave,
        onFullscreen = { fullScreen() },
        // the sheet already leaves room for the navigation bar: only the rest of the app's bottom bar
        embedded = true,
        bottomInset = ((last?.bottomInset ?: 0.dp) - with(LocalDensity.current) {
            WindowInsets.navigationBarsIgnoringVisibility.getBottom(this).toDp()
        }).coerceAtLeast(0.dp),
        onFocusedChange = { on ->
            PlayerStage.cinema = on
            bars?.apply {
                if (on) {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                } else show(WindowInsetsCompat.Type.systemBars())
            }
        },
        onSheetAlpha = { PlayerStage.sheetAlpha = it },
        emptyPicture = last?.emptyPicture, coming = page?.coming, acts = last?.acts == true,
        mini = mini
    ) { last?.let { p -> key(p) { with(p) { content(c, s) } } } }
    CardPreview.takeover?.let { t ->
        androidx.compose.runtime.SideEffect { if (open) t.page = true; t.online = s.picture.showing && c.currentMediaItem?.mediaId in t.ids }
    }
}
