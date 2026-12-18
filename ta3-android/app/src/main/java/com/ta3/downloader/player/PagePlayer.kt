package com.ta3.downloader.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.ta3.downloader.DownloadedFile
import java.io.File

/**
 * Stiahnuté's player: [PagePlayer] playing [files]. [coming] is the picture of the file it is about to load. On show, the player gets the list loaded paused on its first
 * file, unless it already has one of them (it then stays on that one, as left); what is playing is never replaced or started over.
 */
@Composable
internal fun PagePlayer(
    files: List<DownloadedFile>, shown: Boolean, bottomInset: Dp, coming: String?, onSmall: () -> Unit,
    /** Asked as the list is loaded: whether it plays at once. */
    plays: () -> Boolean,
    content: @Composable (focused: Boolean, bottomPadding: Dp) -> Unit
) {
    val context = LocalContext.current
    val listed = remember(files) { files.map { File(it.localPath).absolutePath }.filter { File(it).exists() } }
    PagePlayer(shown, bottomInset, loadKey = listed.takeIf { it.isNotEmpty() }, load = { c ->
        val queue = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }
        val currentId = c.currentMediaItem?.mediaId
        val play = plays() && Tv.device == null
        when {
            queue == listed && c.playbackState != Player.STATE_IDLE -> if (play) c.play()
            Tv.device != null && c.mediaItemCount > 0 -> {}   // a look at the list doesn't stop the TV
            // playing one of them: carry on, past any that were deleted
            currentId in listed && c.isPlaying ->
                for (i in queue.indices.reversed()) if (gone(queue[i])) c.removeMediaItem(i)
            // something else is playing (an episode from a channel page, say): it plays on until another is chosen
            c.currentMediaItem != null && c.playWhenReady && c.playbackState != Player.STATE_IDLE && c.playbackState != Player.STATE_ENDED && !gone(currentId.orEmpty()) -> {}
            // the current one was deleted: the one after it takes its place (after the last, the one before)
            currentId != null && gone(currentId) -> {
                val i = c.currentMediaItemIndex
                val next = queue.drop(i + 1).firstOrNull { it in listed } ?: queue.take(i).lastOrNull { it in listed }
                Playback.loadFiles(context, files, at = next, play = play)
            }
            else -> Playback.loadFiles(context, files, at = currentId, play = play)
        }
    }, onSmall = onSmall, coming = coming) { _, _ -> content(focused, bottomPadding) }
}

/**
 * Puts the app's player ([PlayerStage]) at the top of a page of the app (Stiahnuté, a Prehraj.to film or series, the
 * player over a tab): the page's own contents go in its sheet. It draws nothing here itself. On show, and whenever
 * [loadKey] changes, [load] gets the page's queue into the player (paused, as the page decides); a null key loads
 * nothing yet. [tabs]: the page keeps the app's bottom tabs, which fade with the sheet. [onLeave]: Back and the close
 * button leave the page (playing on, small); [acts]: the sheet has the buttons for download and the like itself; without it there is no close button. [onSmall]: the picture was swiped
 * small. [coming]: the picture of what is about to be loaded, shown at once, as loading takes the player a moment.
 * [isCurrent]: whether the player already has what the page is for: a small picture then grows into the page.
 */
@Composable
internal fun PagePlayer(
    shown: Boolean, bottomInset: Dp, loadKey: Any?, load: (MediaController) -> Unit,
    tabs: Boolean = true, acts: Boolean = false, onLeave: (() -> Unit)? = null, onSmall: () -> Unit = { onLeave?.invoke() },
    emptyPicture: String? = null, coming: String? = null, isCurrent: (MediaController) -> Boolean = { true },
    content: @Composable PortraitSheetScope.(c: MediaController, s: PlayerSnapshot) -> Unit
) {
    val context = LocalContext.current
    val currentLoad by rememberUpdatedState(load)
    LaunchedEffect(shown, loadKey) {
        if (shown && loadKey != null) Playback.withController(context) { currentLoad(it) }
    }
    val page = remember { StagePage() }
    // here and not below with the rest: [content] reaches the stage in this very frame, and the picture has to come with it
    page.coming = coming
    SideEffect {
        page.content = content
        page.bottomInset = bottomInset
        page.tabs = tabs
        page.acts = acts
        page.emptyPicture = emptyPicture
        page.onLeave = onLeave
        page.onSmall = onSmall
    }
    DisposableEffect(shown) {
        if (shown) {
            page.forCurrent = Playback.controllerOrNull()?.let(isCurrent) ?: true
            PlayerStage.show(page)
        }
        onDispose { PlayerStage.hide(page) }
    }
}

/** A download whose file is no longer there (online items' ids are no paths). */
internal fun gone(id: String) = id.startsWith("/") && !File(id).exists()
