package com.ta3.downloader.player

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.ta3.downloader.DownloadedFile
import java.io.File

/** What the app around a page's player needs to know: it is on show (no mini player), and how far its sheet shows. */
object PagePlayerChrome {
    /** The page on show; pages cross-fade, so one only clears what is still its own. */
    private var owner by mutableStateOf<Any?>(null)
    val shown get() = owner != null
    fun show(page: Any) { owner = page; sheetAlpha = 1f }
    fun hide(page: Any) { if (owner === page) { owner = null; sheetAlpha = 1f } }
    /** The sheet's opacity: the app's bottom bar fades with it, so cinema mode is as dark as the player screen's. */
    var sheetAlpha by mutableFloatStateOf(1f)
}

/**
 * Stiahnuté's player: [PagePlayer] playing [files]. On show, the player gets the list loaded paused on its first
 * file, unless it already has one of them (it then stays on that one, as left).
 */
@Composable
internal fun PagePlayer(
    files: List<DownloadedFile>, shown: Boolean, bottomInset: Dp,
    content: @Composable (focused: Boolean, bottomPadding: Dp) -> Unit
) {
    val context = LocalContext.current
    val listed = remember(files) { files.map { File(it.localPath).absolutePath }.filter { File(it).exists() } }
    PagePlayer(shown, bottomInset, loadKey = listed.takeIf { it.isNotEmpty() }, load = { c ->
        val queue = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }
        val currentId = c.currentMediaItem?.mediaId
        when {
            queue == listed && c.playbackState != Player.STATE_IDLE -> {}
            Tv.device != null && c.mediaItemCount > 0 -> {}   // a look at the list doesn't stop the TV
            currentId in listed && c.isPlaying -> {}   // playing one of them: carry on
            else -> Playback.loadFiles(context, files, at = currentId)
        }
    }) { _, _ -> content(focused, bottomPadding) }
}

/**
 * The player screen's upright player ([PortraitPlayer], the same one) at the top of a page of the app (Stiahnuté, a
 * Prehraj.to film or series), in the app's player: the page's own contents go in its sheet. On show, and whenever
 * [loadKey] changes, [load] gets the page's queue into the player (paused, as the page decides); a null key loads
 * nothing yet. [appChrome]: the page sits in the app's frame, whose bottom bar fades with the sheet and whose mini
 * player steps aside ([PagePlayerChrome]); a page drawn over everything leaves it alone. [onLeave]: the close button
 * outside cinema mode leaves the page (playing on); without it there is no close button there.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PagePlayer(
    shown: Boolean, bottomInset: Dp, loadKey: Any?, load: (MediaController) -> Unit,
    appChrome: Boolean = true, onLeave: (() -> Unit)? = null, emptyPicture: String? = null,
    content: @Composable PortraitSheetScope.(c: MediaController, s: PlayerSnapshot) -> Unit
) {
    val context = LocalContext.current
    val controller by produceState(Playback.controllerOrNull()) { Playback.withController(context) { value = it } }
    val c: MediaController = controller ?: run { Box(Modifier.fillMaxSize().background(Color.Black)); return }
    val s = rememberPlayerSnapshot(c)

    val currentLoad by androidx.compose.runtime.rememberUpdatedState(load)
    LaunchedEffect(shown, loadKey) {
        if (shown && loadKey != null) currentLoad(c)
    }

    if (appChrome) DisposableEffect(shown) {
        val page = Any()
        if (shown) PagePlayerChrome.show(page)
        onDispose { PagePlayerChrome.hide(page) }
    }
    var focused by remember { mutableStateOf(false) }

    // As on the player screen, a video pauses when the app is left (not for its own full screen)
    var toFullscreen by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, shown) {
        val o = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> toFullscreen = false
                Lifecycle.Event.ON_STOP -> if (shown && !toFullscreen && c.videoSize.width > 0) c.pause()
                else -> {}
            }
        }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o) }
    }

    // The page stays upright; turning the phone while something plays goes to full screen (with auto-rotate on). Leaving
    // full screen with the phone still on its side stays on the page: it has to be held upright once before it turns again.
    val fullScreen = { toFullscreen = true; Playback.openFullScreen(context) }
    val activity = context as? ComponentActivity
    DisposableEffect(activity, shown) {
        if (activity == null || !shown) return@DisposableEffect onDispose {}
        var ready = true
        val turns = object : android.view.OrientationEventListener(activity) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees == ORIENTATION_UNKNOWN) return
                if (heldUpright(degrees)) ready = true
                else if (ready && heldSideways(degrees) && c.playWhenReady && c.mediaItemCount > 0 && autoRotates(activity) &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) { ready = false; fullScreen() }
            }
        }
        activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        if (turns.canDetectOrientation()) turns.enable()
        onDispose {
            turns.disable()
            activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // cinema mode hides the system bars, as the player screen has them hidden
    val window = (context as? ComponentActivity)?.window
    val bars = remember(window) { window?.let { WindowInsetsControllerCompat(it, it.decorView) } }
    DisposableEffect(bars) { onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) } }

    PortraitPlayer(
        c, s,
        onClose = if (focused) ({ c.pause() }) else onLeave,
        onFullscreen = { fullScreen() },
        // the sheet already leaves room for the navigation bar: only the rest of the app's bottom bar
        embedded = true, bound = shown,
        bottomInset = (bottomInset - with(androidx.compose.ui.platform.LocalDensity.current) {
            WindowInsets.navigationBarsIgnoringVisibility.getBottom(this).toDp()
        }).coerceAtLeast(androidx.compose.ui.unit.Dp(0f)),
        onFocusedChange = { on ->
            focused = on
            bars?.apply {
                if (on) {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                } else show(WindowInsetsCompat.Type.systemBars())
            }
        },
        onSheetAlpha = { if (shown && appChrome) PagePlayerChrome.sheetAlpha = it },
        emptyPicture = emptyPicture
    ) { content(c, s) }
}
