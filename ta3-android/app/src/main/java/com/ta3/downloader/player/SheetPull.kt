package com.ta3.downloader.player

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.abs

/** The cinema-mode swipe of the player whose sheet this is in; null outside a sheet. */
internal val LocalSheetPull = staticCompositionLocalOf<(() -> FocusDrag)?> { null }

/**
 * For a list in the player's sheet: a swipe down that starts with the list at its top pulls the player down, just as
 * one on the picture does. A swipe that scrolls the list up to its top ends there; the next one pulls.
 */
@Composable
internal fun Modifier.pullsPlayer(list: ScrollableState): Modifier {
    val pull = LocalSheetPull.current ?: return this
    // ahead of the list, which would otherwise take every vertical swipe, at its top too
    return pointerInput(list, pull) { trackPullDown(PointerEventPass.Initial, { !list.canScrollBackward }, pull) }
}

/** Feeds swipes that start downwards to the current [FocusDrag]; all others are left to what is under the finger. */
internal suspend fun PointerInputScope.trackPullDown(pass: PointerEventPass, canPull: () -> Boolean, current: () -> FocusDrag) {
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = pass)
        if (!canPull()) return@awaitEachGesture
        var moved = Offset.Zero
        while (moved.y <= slop) {
            val change = awaitPointerEvent(pass).changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (change.isConsumed || !change.pressed) return@awaitEachGesture
            moved += change.positionChange()
            if (moved.y < -slop || (abs(moved.x) > slop && abs(moved.x) > abs(moved.y))) return@awaitEachGesture
            if (moved.y > slop) change.consume()
        }
        // the speed comes from the finger's total travel: the sheet itself moves under it
        val tracker = VelocityTracker()
        var pulled = moved.y - slop
        var speed = 0f
        try {
            current().move(pulled)
            while (true) {
                val change = awaitPointerEvent(pass).changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) { change.consume(); speed = tracker.calculateVelocity().y; break }
                val dy = change.positionChange().y
                change.consume()
                pulled += dy
                tracker.addPosition(change.uptimeMillis, Offset(0f, pulled))
                current().move(dy)
            }
        } finally {
            current().end(speed)
        }
    }
}
