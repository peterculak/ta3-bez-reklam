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
    var shown by mutableStateOf(false)
    /** The sheet's opacity: the app's bottom bar fades with it, so cinema mode is as dark as the player screen's. */
    var sheetAlpha by mutableFloatStateOf(1f)
}

/**
 * The player screen's upright player ([PortraitPlayer], the same one) at the top of a page of the app, playing
 * [files] in the app's player: the page's own contents go in its sheet. On show, the player gets the list loaded
 * paused on its first file, unless it already has one of them (it then stays on that one, as left).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PagePlayer(
    files: List<DownloadedFile>, shown: Boolean, bottomInset: Dp,
    content: @Composable (focused: Boolean, bottomPadding: Dp) -> Unit
) {
    val context = LocalContext.current
    val controller by produceState(Playback.controllerOrNull()) { Playback.withController(context) { value = it } }
    val c: MediaController = controller ?: run { Box(Modifier.fillMaxSize().background(Color.Black)); return }
    val s = rememberPlayerSnapshot(c)

    val listed = remember(files) { files.map { File(it.localPath).absolutePath }.filter { File(it).exists() } }
    LaunchedEffect(shown, listed) {
        if (!shown || listed.isEmpty()) return@LaunchedEffect
        val queue = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }
        val currentId = c.currentMediaItem?.mediaId
        if (queue == listed && c.playbackState != Player.STATE_IDLE) return@LaunchedEffect
        if (currentId in listed && c.isPlaying) return@LaunchedEffect   // playing one of them: carry on
        Playback.loadFiles(context, files, at = currentId)
    }

    DisposableEffect(shown) {
        PagePlayerChrome.shown = shown
        onDispose { PagePlayerChrome.shown = false; PagePlayerChrome.sheetAlpha = 1f }
    }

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

    // cinema mode hides the system bars, as the player screen has them hidden
    val window = (context as? ComponentActivity)?.window
    val bars = remember(window) { window?.let { WindowInsetsControllerCompat(it, it.decorView) } }
    DisposableEffect(bars) { onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) } }

    PortraitPlayer(
        c, s,
        onClose = { c.pause() },
        onFullscreen = { toFullscreen = true; Playback.openPlayer(context, fromPage = true) },
        // the sheet already leaves room for the navigation bar: only the rest of the app's bottom bar
        embedded = true, bound = shown,
        bottomInset = (bottomInset - with(androidx.compose.ui.platform.LocalDensity.current) {
            WindowInsets.navigationBarsIgnoringVisibility.getBottom(this).toDp()
        }).coerceAtLeast(androidx.compose.ui.unit.Dp(0f)),
        onFocusedChange = { on ->
            bars?.apply {
                if (on) {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                } else show(WindowInsetsCompat.Type.systemBars())
            }
        },
        onSheetAlpha = { if (shown) PagePlayerChrome.sheetAlpha = it }
    ) { content(focused, bottomPadding) }
}
