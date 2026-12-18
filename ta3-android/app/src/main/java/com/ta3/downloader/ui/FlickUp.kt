package com.ta3.downloader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** How far above its row a flicked card may travel before the row cuts it off (see [headroom]). */
internal val FlickHeadroom = 150.dp

/** Whether a card let go of after moving [offset] px up, at [speed] px/s up, goes away: a fast flick, or a third of its [height]. */
internal fun flicksAway(offset: Float, speed: Float, height: Float, flickSpeed: Float): Boolean =
    offset > 0f && (speed > flickSpeed || offset > height / 3f)

/**
 * The card follows the finger up and fades; let go fast or far enough and it flies off, then [onRemove] is called
 * (once, even if [enabled] ends meanwhile). Otherwise it springs back. Sideways and downward movement is left to the lists.
 */
internal fun Modifier.flickUpToRemove(enabled: Boolean, onRemove: () -> Unit): Modifier = composed {
    val offset = remember { Animatable(0f) }  // px up from its place
    var height by remember { mutableIntStateOf(0) }
    var flying by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val remove by rememberUpdatedState(onRemove)
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val flickSpeed = with(density) { 300.dp.toPx() }
    val headroom = with(density) { FlickHeadroom.toPx() }
    val fadeOver = (height * 0.6f).coerceIn(1f, headroom)

    // edit mode ended with the card half way: it goes back
    LaunchedEffect(enabled) {
        if (!enabled && !flying && offset.value != 0f) offset.animateTo(0f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow))
    }

    // the finger's input sits outside the layer that moves, so that the card moving doesn't move the finger's coordinates
    Modifier.pointerInput(enabled) {
        // a hold that was already down when edit mode began has no new "down": the finger must lift first
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (flying) return@awaitEachGesture
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            var up = 0f
            val first = awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                // only upward is taken; downward is left to the page
                if (over < 0f) { change.consume(); up = -over }
            } ?: return@awaitEachGesture
            if (!first.isConsumed) return@awaitEachGesture
            tracker.addPointerInputChange(first)
            scope.launch(start = CoroutineStart.UNDISPATCHED) { offset.snapTo(up) }
            verticalDrag(first.id) { change ->
                up = (up - change.positionChange().y).coerceAtLeast(0f)
                tracker.addPointerInputChange(change)
                change.consume()
                scope.launch(start = CoroutineStart.UNDISPATCHED) { offset.snapTo(up) }
            }
            val speed = -tracker.calculateVelocity().y
            if (flicksAway(up, speed, height.toFloat(), flickSpeed)) {
                flying = true
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch {
                    offset.animateTo(fadeOver, Motion.leave())
                    remove()
                }
            } else {
                scope.launch { offset.animateTo(0f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) }
            }
        }
    }.onSizeChanged { height = it.height }.graphicsLayer {
        translationY = -offset.value
        alpha = (1f - offset.value / fadeOver).coerceIn(0f, 1f)
    }
}

/**
 * Lets what is drawn inside rise [headroom] above the row without being cut, while the row still takes the room it did:
 * pair with the same amount of top content padding in the lazy row.
 */
internal fun Modifier.headroom(headroom: Dp): Modifier = layout { measurable, constraints ->
    val h = headroom.roundToPx()
    val placeable = measurable.measure(constraints)
    layout(placeable.width, (placeable.height - h).coerceAtLeast(0)) { placeable.place(0, -h) }
}
