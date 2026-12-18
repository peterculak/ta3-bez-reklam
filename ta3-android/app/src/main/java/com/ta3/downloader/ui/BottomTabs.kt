package com.ta3.downloader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The bottom tabs get out of the way as YouTube's do (measured, docs/spec-youtube-ui.md): a quick flick up the list
 * slides them down behind the strip of the gesture line, a quick flick back brings them up. A slow drag does neither.
 */
internal object BottomTabs {
    val HEIGHT = 48.dp
    /** YouTube's moved them at 2000 px/s and not at 1500, on a screen with 2.875 px to the dp. */
    val FLICK = 600.dp
    private const val SLIDE_MS = 225

    /** 0 = in their place, 1 = gone. */
    val down = Animatable(0f)
    /** The page reaches down to where they were: from when they start to leave until they are all back. */
    var roomy by mutableStateOf(false)
        private set

    suspend fun hide() {
        roomy = true
        down.animateTo(1f, tween(SLIDE_MS, easing = Motion.Blend))
    }

    suspend fun show() {
        down.animateTo(0f, tween(SLIDE_MS, easing = Motion.Blend))
        roomy = false
    }
}

/** Tells [BottomTabs] of the flicks in what is under it; [flick] in px/s. */
internal class FlickHidesTabs(private val scope: CoroutineScope, private val flick: Float, private val allowed: () -> Boolean) : NestedScrollConnection {
    /** The list went up under this finger: one with nothing more to show doesn't send the tabs away. */
    private var wentUp = false

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && consumed.y != 0f) wentUp = consumed.y < 0f
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (available.y < -flick && wentUp && allowed()) scope.launch { BottomTabs.hide() }
        else if (available.y > flick) scope.launch { BottomTabs.show() }
        wentUp = false
        return Velocity.Zero
    }
}
