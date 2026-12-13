package com.ta3.downloader.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The same things laid out as a grid or as a list: from one to the other every picture and name goes from its old place to
 * its new one. Compose's own shared elements, which fit here as both layouts stand in one AnimatedContent.
 */

@OptIn(ExperimentalSharedTransitionApi::class)
private class Morph(val shared: SharedTransitionScope, val layout: AnimatedVisibilityScope)

private val LocalMorph = compositionLocalOf<Morph?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
private val way = BoundsTransform { _, _ -> tween(Motion.MORPH, easing = Motion.Standard) }

/** [content] as a grid or not; what is in both says so with [morphPicture], [morphText] and [morphSame]. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun GridOrList(grid: Boolean, modifier: Modifier = Modifier, content: @Composable (Boolean) -> Unit) {
    SharedTransitionLayout(modifier.clipToBounds()) {
        AnimatedContent(
            grid, label = "grid or list",
            transitionSpec = { fadeIn(tween(Motion.MORPH, easing = Motion.Blend)) togetherWith fadeOut(tween(Motion.SHORT3)) using null }
        ) { asGrid ->
            // the pictures of the layout that leaves are no places to grow from or shrink into
            val flying = LocalFlyingPictures.current.takeIf { transition.targetState == EnterExitState.Visible }
            CompositionLocalProvider(LocalMorph provides Morph(this@SharedTransitionLayout, this), LocalFlyingPictures provides flying) { content(asGrid) }
        }
    }
}

/** The picture of [key] in both layouts. The new one comes over the old one, which stays whole under it. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.morphPicture(key: Any?, corner: Dp = 8.dp): Modifier {
    val m = LocalMorph.current ?: return this
    if (key == null) return this
    return with(m.shared) {
        sharedBounds(
            rememberSharedContentState("picture:$key"), m.layout,
            enter = fadeIn(tween(Motion.MORPH, easing = Motion.Blend)), exit = fadeOut(snap(Motion.MORPH)),
            boundsTransform = way, zIndexInOverlay = if (m.layout.transition.targetState == EnterExitState.Visible) 1f else 0f,
            clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(corner))
        )
    }
}

/** A name or line of [key] in both, of nearly the same size. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.morphText(key: Any?): Modifier {
    val m = LocalMorph.current ?: return this
    if (key == null) return this
    return with(m.shared) {
        sharedBounds(
            rememberSharedContentState("text:$key"), m.layout,
            enter = fadeIn(tween(Motion.MORPH / 2)), exit = fadeOut(tween(Motion.MORPH / 2)), boundsTransform = way, zIndexInOverlay = 2f
        )
    }
}

/** What is the same in both and in the same place: it isn't seen to blend. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.morphSame(key: Any): Modifier {
    val m = LocalMorph.current ?: return this
    return with(m.shared) { sharedElement(rememberSharedContentState("same:$key"), m.layout, boundsTransform = way, zIndexInOverlay = 3f) }
}

/** Scrolled, the other layout begins at the same thing, so that there is something to move over. */
@Composable
fun KeepPlace(grid: Boolean, asGrid: LazyGridState, asList: LazyListState) {
    val before = remember { booleanArrayOf(grid) }
    if (before[0] != grid) {
        before[0] = grid
        if (grid) asGrid.requestScrollToItem(asList.firstVisibleItemIndex) else asList.requestScrollToItem(asGrid.firstVisibleItemIndex)
    }
}
