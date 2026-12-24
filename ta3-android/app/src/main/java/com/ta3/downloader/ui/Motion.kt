package com.ta3.downloader.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut

/**
 * How everything outside the player moves: Material 3's durations and curves
 * (m3.material.io/styles/motion/easing-and-duration), and which of them each movement of the app uses.
 * The player keeps its own, measured from Prime and YouTube, next to its code (player/).
 */
object Motion {
    // Material 3's duration tokens, in ms
    const val SHORT2 = 100
    const val SHORT3 = 150
    const val SHORT4 = 200
    const val MEDIUM1 = 250
    const val MEDIUM2 = 300
    const val MEDIUM3 = 350

    // Material 3's easing tokens
    /** Begins and ends on the screen. Also what Material gives for "emphasized" where a curve in two parts can't be used. */
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    /** Material's older standard curve: more even, for fading a whole screen, where [Standard] does half of it in one frame. */
    val Blend: Easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
    /** Comes onto the screen. */
    val StandardDecelerate: Easing = CubicBezierEasing(0f, 0f, 0f, 1f)
    /** Leaves the screen. */
    val StandardAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f)

    /** YouTube's card-to-player slide, fitted to its measured way per frame (8 frames at 30 fps: .16 .29 .44 .60 .74 .86 .95 1).
     *  Fitted for frames that fall about half a frame into the movement (the first drawn frame has not moved yet). */
    val Open: Easing = CubicBezierEasing(0.1f, 0.3f, 0.75f, 1f)

    // The app's movements
    /** One screen blending into the next. */
    const val BLEND = SHORT3
    /** A change of bottom-bar tab (issue 18, measured on YouTube Home to You at 30 fps; issue 22c softened it: the old page is no
     *  longer dimmed, the rise is 12 dp and the header does not rise): the new page is opaque after 150 ms and its rise ends at
     *  200 ms; the Shorts tab's old page fades out in the same 200 ms. */
    const val TAB_FADE = 150
    const val TAB_RISE = 200
    /** What was tapped growing into its page, and shrinking back into its place. */
    const val GROW = MEDIUM3
    const val SHRINK = MEDIUM2
    /** A grid becoming a list, and back. */
    const val MORPH = MEDIUM2
    /** The page is all there at this part of the way, while its picture still grows: its text can be read early. */
    const val PAGE_IN_AT = 0.75f

    /** A small thing changing in its place: a picture that has loaded, a ring, a bar. */
    fun <T> change(): FiniteAnimationSpec<T> = tween(SHORT4, easing = Standard)
    fun <T> pictureLoaded(): FiniteAnimationSpec<T> = tween(SHORT3, easing = Standard)
    /** The ground under the card whose turn it is, coming and going: even, so that it is seen to grow rather than be there. */
    fun <T> ground(): FiniteAnimationSpec<T> = tween(MEDIUM3, easing = Blend)
    /** The answer to a finger: seen at once. */
    fun <T> touched(): FiniteAnimationSpec<T> = tween(SHORT3, easing = StandardDecelerate)
    /** Rows and notices moving to another place. */
    fun <T> move(): FiniteAnimationSpec<T> = tween(MEDIUM1, easing = Standard)
    fun <T> enter(): FiniteAnimationSpec<T> = tween(MEDIUM1, easing = StandardDecelerate)
    fun <T> leave(): FiniteAnimationSpec<T> = tween(SHORT4, easing = StandardAccelerate)

    /** A button or bar that comes over the page and goes again. */
    val fadeIn get() = fadeIn(tween(SHORT3))
    val fadeOut get() = fadeOut(tween(SHORT2))
    val buttonIn get() = fadeIn(tween(SHORT3)) + scaleIn(enter())
    val buttonOut get() = fadeOut(tween(SHORT2)) + scaleOut(leave())
}
