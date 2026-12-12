package com.ta3.downloader.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp

/**
 * The player for what has no page of its own with one (a show's episodes, a loose video): it lies over the tab it was
 * opened from, whose bottom bar stays. Closing it shows that tab again, as it was.
 */
object PlayerPage {
    var open by mutableStateOf(false)

    /** Back or the close button: a video pauses (nobody watches it unseen), sound carries on in the bar. */
    fun close() {
        open = false
        Playback.controllerOrNull()?.let { if (it.videoSize.width > 0) it.pause() }
    }
}

/** [bottomBar]: the height of the app's bottom bar, which the page draws under. */
@Composable
internal fun PlayerPageHost(bottomBar: Dp) {
    AnimatedVisibility(PlayerPage.open, enter = fadeIn(tween(150)), exit = fadeOut(tween(120))) {
        BackHandler(enabled = PlayerPage.open) { PlayerPage.close() }
        // opened from a search, the keyboard may still be up
        val keyboard = LocalSoftwareKeyboardController.current
        val focus = LocalFocusManager.current
        LaunchedEffect(Unit) { focus.clearFocus(); keyboard?.hide() }
        // takes every touch, so none reaches the tab underneath
        Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {}) {
            PagePlayer(shown = PlayerPage.open, bottomInset = bottomBar, loadKey = null, load = {}, onLeave = { PlayerPage.close() }) { c, s ->
                EpisodesSheet(this, c, s, rememberShowPictures(s.queue))
            }
        }
    }
}
