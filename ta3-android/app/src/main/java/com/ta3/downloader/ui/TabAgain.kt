package com.ta3.downloader.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.ta3.downloader.Dest
import kotlinx.coroutines.launch

/** The bottom tab of the page in sight, pressed once more. */
internal object TabAgain {
    /** Of each page that is there: its tab, and what runs it to its top (false when it is out of sight or at its top already). */
    val pages = mutableListOf<Pair<Dest, () -> Boolean>>()
    /** False when the press has nothing to run to the top. */
    fun press(tab: Dest): Boolean = pages.any { (its, run) -> its == tab && run() }
}

/** [tab] pressed again runs [list] to its top, its header ([headerBack]) with it. */
@Composable
internal fun TabRunsToTop(tab: Dest, list: LazyListState, headerBack: suspend () -> Unit) {
    val shown by rememberUpdatedState(LocalScreenShown.current)
    val back by rememberUpdatedState(headerBack)
    val scope = rememberCoroutineScope()
    DisposableEffect(tab, list) {
        val page = tab to {
            (shown && list.canScrollBackward).also { if (it) { scope.launch { back() }; scope.launch { list.runToTop() } } }
        }
        TabAgain.pages += page
        onDispose { TabAgain.pages -= page }
    }
}

// measured on YouTube: 300 ms from however far, even, and slower only in its last 55 ms
private const val RUN_MS = 300
private val Run = CubicBezierEasing(0.25f, 0.3f, 0.75f, 1f)
/** The cards passed on the way; a longer way starts this near, which can't be told at that speed. */
private const val PASSED = 14

internal suspend fun LazyListState.runToTop() {
    if (firstVisibleItemIndex > PASSED) scrollToItem(PASSED)
    scroll {
        var done = 0f
        animate(0f, 1f, animationSpec = tween(RUN_MS, easing = Run)) { now, _ ->
            val seen = layoutInfo.visibleItemsInfo
            // how far is left is only guessed from the cards in sight, so it is worked out anew in each frame
            val left = firstVisibleItemScrollOffset + firstVisibleItemIndex * (if (seen.isEmpty()) 0f else seen.sumOf { it.size }.toFloat() / seen.size)
            if (done < 1f) scrollBy(-left * ((now - done) / (1 - done)).coerceIn(0f, 1f))
            done = now
        }
    }
    if (canScrollBackward) scrollToItem(0)
}
