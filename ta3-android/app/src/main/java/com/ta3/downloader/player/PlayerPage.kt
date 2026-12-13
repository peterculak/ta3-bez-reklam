package com.ta3.downloader.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp

/**
 * The player for what has no page of its own with one (a show's episodes, a loose video): it lies over the tab it was
 * opened from, whose bottom bar stays. Closing it shows that tab again, as it was.
 */
object PlayerPage {
    var open by mutableStateOf(false)

    /** Back, the close button or a swipe: it plays on in the corner. */
    fun close() { open = false }
}

/** [bottomBar]: the height of the app's bottom bar, which the page draws under. */
@Composable
internal fun PlayerPageHost(bottomBar: Dp) {
    // opened from a search, the keyboard may still be up
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    LaunchedEffect(PlayerPage.open) { if (PlayerPage.open) { focus.clearFocus(); keyboard?.hide() } }
    PagePlayer(shown = PlayerPage.open, bottomInset = bottomBar, loadKey = null, load = {}, onLeave = { PlayerPage.close() }) { c, s ->
        // the list comes once it is known how its rows look, not first one way and then the other
        val pictures = rememberShowPictures(s.queue)
        if (pictures != null || s.queue.size == 1) EpisodesSheet(this, c, s, pictures ?: false)
    }
}
