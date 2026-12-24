package com.ta3.downloader.player

import android.animation.ValueAnimator
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowInsets
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player

/**
 * A screen of the app whose video floats over other apps (Android's picture-in-picture) when the app is left while it
 * plays: the app itself, and full screen. Android moves the window and does its buttons, from the media session; the
 * screen says when there is something to float and where its picture is ([float]).
 */
abstract class PipActivity : ComponentActivity() {
    /** In the floating window: only the picture is drawn. */
    var floating by mutableStateOf(false)
        private set
    /** Another screen of the app came up and shows the video now: this one goes without pausing it. */
    var replaced = false
        private set
    /** Where the picture is on the screen, without black bars, px. */
    var picture: Rect? = null
        private set
    /**
     * What Android is told to fly into the window. It takes nothing smaller than the window (it would show the app's icon
     * in a box instead, as YouTube's small player gets), so a small picture brings a little of what is around it.
     */
    internal val taken: Rect? get() = picture?.let { p ->
        val screen = window.decorView.width
        val k = screen * WINDOW_WIDTH / p.width()
        if (floating || k <= 1f || k > 1.2f) return@let p
        val w = p.width() * k
        rectOf((p.exactCenterX() - w / 2).coerceIn(0f, screen - w), p.exactCenterY() - w / ratio / 2, w, ratio)
    }
    private var ratio = 16f / 9f
    private var wanted = false
    internal var frame: PipFrame? = null
    /** Off to another screen of the app, which shows the video itself. */
    private var within = false
    private val able by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }

    /** [on]: leaving now makes the video float, out of [at]. */
    internal fun float(on: Boolean, at: Rect?, ratio: Float = this.ratio) {
        if (on == wanted && (at == null || at == picture)) return
        wanted = on
        this.ratio = ratio
        if (at != null && !at.isEmpty) { picture = at; if (floating) frame?.requestLayout() }
        tell()
    }

    /** Opening another screen of the app: no floating on the way there. */
    internal fun staysInApp() { within = true; tell() }

    private fun params(): PictureInPictureParams {
        val b = PictureInPictureParams.Builder()
        picture?.let {
            // Android takes 1:2.39 to 2.39:1
            b.setAspectRatio(Rational(ratio.coerceIn(0.42f, 2.38f).times(10_000).toInt(), 10_000))
            b.setSourceRectHint(taken)
        }
        if (Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(wanted && !within).setSeamlessResizeEnabled(true)
        return b.build()
    }

    private fun tell() {
        if (able) try { setPictureInPictureParams(params()) } catch (_: IllegalStateException) { }
    }

    // up to Android 11 there is no entering by itself
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (able && Build.VERSION.SDK_INT < 31 && wanted && !within) try { enterPictureInPictureMode(params()) } catch (_: IllegalStateException) { }
    }

    /**
     * Another screen has the video: this one keeps its hands off it, for now. The page under full screen wakes for a
     * moment when full screen leaves it for the window; only when it has the focus is it really back ([takeBack]).
     */
    var aside by mutableStateOf(false)
        private set
    /** Full screen: it lies over the app's page. */
    protected open val overPage = false

    private fun others() = alive.filter {
        it !== this && !it.isFinishing && (it.floating || it.overPage && it.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        alive += this
        super.onCreate(savedInstanceState)
    }

    override fun onStart() {
        aside = others().isNotEmpty()
        super.onStart()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && aside) takeBack()
    }

    /** One player, one picture: the app opened from its icon takes it from the full screen that floats. */
    private fun takeBack() {
        others().forEach { it.replaced = true; it.finish() }
        aside = false
    }

    override fun onResume() {
        super.onResume()
        if (within) { within = false; tell() }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        // closed with the window's X after it had stopped; enlarged, it is started
        val closed = floating && !isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        if (isInPictureInPictureMode) frame?.entered(taken)
        if (floating && !isInPictureInPictureMode && !closed && !replaced) onEnlarged()
        floating = isInPictureInPictureMode
        if (closed && !screenLocked(this) && !replaced) onWindowClosed()
    }

    /** The floating window became the app's screen again: by its own button, or the app was opened. */
    protected open fun onEnlarged() {}

    /** The floating window was closed. */
    protected open fun onWindowClosed() { Playback.controllerOrNull()?.pause() }

    override fun onDestroy() {
        alive -= this
        super.onDestroy()
    }

    private companion object {
        val alive = mutableListOf<PipActivity>()
        /** Android's window for a 16:9 video is 593 px wide on a 1080 px screen; a little to spare. */
        const val WINDOW_WIDTH = 0.556f
    }
}

/** What [c] plays (or the online picture over it) is worth floating: it plays, here, and has a picture. */
internal fun canFloat(c: Player, online: OnlinePicture) =
    Tv.device == null && !Playback.unasked && c.playWhenReady && (c.playbackState == Player.STATE_READY || c.playbackState == Player.STATE_BUFFERING) &&
        (c.videoSize.width > 0 || online.showing)

/** Width to height of the picture that shows. */
internal fun pictureRatio(c: Player, online: OnlinePicture): Float =
    (online.player?.videoSize?.takeIf { online.showing && it.width > 0 } ?: c.videoSize)
        .let { if (it.width > 0 && it.height > 0) it.width * it.pixelWidthHeightRatio / it.height else 16f / 9f }

/** The picture of [ratio] fitted in the middle of a [w] x [h] px box at [x], [y]. */
internal fun fitted(x: Float, y: Float, w: Float, h: Float, ratio: Float): Rect {
    val pw = minOf(w, h * ratio)
    return rectOf(x + (w - pw) / 2, y + (h - pw / ratio) / 2, pw, ratio)
}

/** In whole px, true to [ratio] as near as they allow: Android turns down a rectangle that is a px off. */
private fun rectOf(left: Float, top: Float, width: Float, ratio: Float): Rect {
    val w = Math.round(width)
    val l = Math.round(left); val t = Math.round(top)
    return Rect(l, t, l + w, t + Math.round(w / ratio))
}

/**
 * Holds the app's whole screen. While it floats everything in it stays laid out for the full screen, as it was left, and
 * the window only looks at the picture: the very rectangle Android animates from and to, and nothing is built again on
 * the way back.
 */
internal class PipFrame(context: Context, private val activity: PipActivity) : FrameLayout(context) {
    private var fullWidth = 0
    private var fullHeight = 0
    /** What the window looks at, on its way from what Android flew in to the picture alone; null: the picture. */
    private var look: RectF? = null
    private val inWindow get() = activity.isInPictureInPictureMode

    init { activity.frame = this }

    /** The window opened on [from]: it closes in on the picture. */
    fun entered(from: Rect?) {
        val to = activity.picture ?: return
        if (from == null || from == to) return
        look = RectF(from)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 200
            addUpdateListener {
                val f = it.animatedFraction
                look = if (f == 1f) null else RectF(
                    from.left + (to.left - from.left) * f, from.top + (to.top - from.top) * f,
                    from.right + (to.right - from.right) * f, from.bottom + (to.bottom - from.bottom) * f
                )
                place()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        if (!inWindow || fullWidth == 0) { fullWidth = w; fullHeight = h }
        // the page is the first child; anything laid over it (the start's splash) fills the same
        for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(fullWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(fullHeight, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        for (i in 0 until childCount) getChildAt(i).layout(0, 0, fullWidth, fullHeight)
        place()
    }

    private fun place() {
        val v = getChildAt(0) ?: return
        val at = look ?: activity.picture?.let(::RectF)
        val w = width
        val k = if (inWindow && w < fullWidth && at != null) w / at.width() else 1f
        v.pivotX = 0f; v.pivotY = 0f
        v.scaleX = k; v.scaleY = k
        if (inWindow && w < fullWidth && at != null) {
            v.translationX = -at.left * k
            v.translationY = -at.top * k + (height - at.height() * k) / 2
        } else { v.translationX = 0f; v.translationY = 0f }
    }

    // the window's own insets and size are nothing to the screen inside
    override fun dispatchApplyWindowInsets(insets: WindowInsets): WindowInsets = if (inWindow) insets else super.dispatchApplyWindowInsets(insets)
    override fun dispatchConfigurationChanged(newConfig: Configuration) { if (!inWindow) super.dispatchConfigurationChanged(newConfig) }
}
