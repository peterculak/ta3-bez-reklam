package com.ta3.downloader.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import androidx.core.graphics.PathParser

/** One moment of the start's second half, in px of the recording it was measured on (1080 x 2400, 2.875 px/dp), the middle of the screen at (540, 1200). */
internal data class SplashFrame(
    /** Where the shape begins: its left end as a box, the line's start once it is a line. */
    val begin: Float,
    val right: Float,
    val height: Float,
    val triLeft: Float,
    val triWidth: Float,
    val triHeight: Float,
    /** Of everything drawn. */
    val alpha: Float,
    /** The shape's colour as ARGB. */
    val color: Int,
    /** How far the blue filling of the line reaches; not past [begin] while there is none. */
    val fillEnd: Float
)

private const val BLUE = 0xFF3B82F6.toInt()
private const val LINE = 0xFFCACACA.toInt()
private const val END_MS = 700f
/** Heights in px: the least that is still drawn as the mark's box, and the line's. */
private const val BOX_FROM = 100f
private const val LINE_HEIGHT = 11f

// t, begin, right, height, triangle left, triangle width, triangle height, alpha, filling's end — measured frame by frame from YouTube's start
private val ROWS = arrayOf(
    floatArrayOf(0f, 402f, 679f, 189f, 494f, 67f, 78f, .36f, 402f),
    floatArrayOf(33f, 398f, 681f, 165f, 476f, 68f, 78f, .43f, 398f),
    floatArrayOf(67f, 390f, 689f, 100f, 442f, 66f, 76f, .53f, 390f),
    // the box has become the line: it begins at the triangle's right tip (380 + 44)
    floatArrayOf(100f, 424f, 722f, 11f, 380f, 44f, 54f, .71f, 424f),
    floatArrayOf(133f, 367f, 776f, 11f, 325f, 42f, 49f, .80f, 367f),
    floatArrayOf(167f, 344f, 798f, 11f, 294f, 42f, 49f, .90f, 345f),
    floatArrayOf(200f, 332f, 813f, 11f, 275f, 42f, 49f, 1f, 339f),
    floatArrayOf(233f, 324f, 824f, 11f, 261f, 42f, 49f, 1f, 337f),
    floatArrayOf(267f, 318f, 832f, 11f, 252f, 42f, 49f, 1f, 343f),
    floatArrayOf(300f, 314f, 838f, 11f, 245f, 42f, 49f, 1f, 351f),
    floatArrayOf(333f, 310f, 842f, 11f, 240f, 42f, 49f, 1f, 367f),
    floatArrayOf(367f, 308f, 846f, 11f, 237f, 42f, 49f, 1f, 387f),
    floatArrayOf(400f, 306f, 848f, 11f, 235f, 42f, 49f, 1f, 413f),
    floatArrayOf(433f, 306f, 849f, 11f, 234f, 42f, 49f, 1f, 447f),
    floatArrayOf(467f, 306f, 849f, 11f, 234f, 42f, 49f, 1f, 487f),
    floatArrayOf(500f, 306f, 849f, 11f, 234f, 42f, 49f, 1f, 533f),
    floatArrayOf(533f, 306f, 849f, 11f, 234f, 42f, 49f, 1f, 585f),
    floatArrayOf(567f, 306f, 849f, 11f, 234f, 42f, 49f, 1f, 645f),
    floatArrayOf(600f, 306f, 849f, 11f, 234f, 42f, 49f, 1f, 709f),
    floatArrayOf(633f, 306f, 849f, 11f, 234f, 42f, 49f, 1f, 775f),
    floatArrayOf(667f, 306f, 849f, 11f, 234f, 42f, 49f, 1f, 835f),
    floatArrayOf(700f, 306f, 849f, 11f, 234f, 42f, 49f, 1f, 849f)
)

private fun mixWithWhite(c: Int, f: Float): Int {
    fun ch(shift: Int) = ((c shr shift and 255) + (255 - (c shr shift and 255)) * f).toInt()
    return 0xFF shl 24 or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

private fun lerpColor(a: Int, b: Int, f: Float): Int {
    fun ch(shift: Int) = ((a shr shift and 255) + ((b shr shift and 255) - (a shr shift and 255)) * f).toInt()
    return 0xFF shl 24 or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

/** The shape's colour: blue turning pale while it is a box, then the line's grey from 100 ms on. */
private fun colorAt(t: Float): Int = when {
    t <= 33f -> lerpColor(BLUE, mixWithWhite(BLUE, .5f), t / 33f)
    t <= 67f -> lerpColor(mixWithWhite(BLUE, .5f), mixWithWhite(BLUE, .8f), (t - 33f) / 34f)
    t <= 100f -> lerpColor(mixWithWhite(BLUE, .8f), LINE, (t - 67f) / 33f)
    else -> LINE
}

/** The start's second half at [t] ms (0 to 700) after the mark has gone, straight between the measured rows. */
internal fun splashAt(t: Float): SplashFrame {
    val at = t.coerceIn(0f, END_MS)
    val i = ROWS.indexOfLast { it[0] <= at }.coerceAtMost(ROWS.size - 2)
    val a = ROWS[i]; val b = ROWS[i + 1]
    val f = (at - a[0]) / (b[0] - a[0])
    fun v(k: Int) = a[k] + (b[k] - a[k]) * f
    return SplashFrame(v(1), v(2), v(3), v(4), v(5), v(6), v(7), colorAt(at), v(8))
}

/**
 * YouTube's start in blue, after Android's own picture of the mark has faded: the mark shrinks and flattens into a line that
 * fills with blue, over the page while it composes underneath. A plain View, so it draws while the page is still being built.
 * [begin] starts it; at the end it takes itself out of its parent and the page is there at once.
 */
internal class SplashLine(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mark = PathParser.createPathFromPathData(
        "M69.5 0 C100 0 118 1 124 2.5 C131 4.5 134.5 8 136.5 15 C138.2 22 139 34 139 48 C139 62 138.2 74 136.5 81 C134.5 88 131 91.5 124 93.5 " +
            "C118 95 100 96 69.5 96 C39 96 21 95 15 93.5 C8 91.5 4.5 88 2.5 81 C0.8 74 0 62 0 48 C0 34 0.8 22 2.5 15 C4.5 8 8 4.5 15 2.5 C21 1 39 0 69.5 0 Z"
    )
    private val shape = Path()
    private val triangle = Path()
    private val fit = Matrix()
    private var animator: ValueAnimator? = null
    private var frame: SplashFrame? = null

    init { setBackgroundColor(0xFF0F0F0F.toInt()); isClickable = true }

    /** Starts the animation; a second call changes nothing. */
    fun begin() {
        if (animator != null) return
        animator = ValueAnimator.ofFloat(0f, END_MS).apply {
            duration = END_MS.toLong()
            interpolator = LinearInterpolator()
            addUpdateListener { frame = splashAt(it.animatedValue as Float); invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { (parent as? ViewGroup)?.removeView(this@SplashLine) }
            })
            start()
        }
    }

    // nothing under it is touched while it is there
    override fun onTouchEvent(event: MotionEvent): Boolean = true

    override fun onDetachedFromWindow() {
        animator?.removeAllListeners()
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val f = frame ?: return
        val s = resources.displayMetrics.density / 2.875f
        val cx = width / 2f; val cy = height / 2f
        fun x(px: Float) = cx + (px - 540f) * s
        fun h(px: Float) = px * s / 2f
        val layer = canvas.saveLayerAlpha(null, (f.alpha * 255).toInt())
        paint.style = Paint.Style.FILL
        val box = RectF(x(f.begin), cy - h(f.height), x(f.right), cy + h(f.height))
        paint.color = f.color
        if (f.height >= BOX_FROM) {
            // the mark's own outline stretched to the width and height of the moment
            fit.setRectToRect(RectF(0f, 0f, 139f, 96f), box, Matrix.ScaleToFit.FILL)
            mark.transform(fit, shape)
            canvas.drawPath(shape, paint)
        } else {
            // flatter than that, the outline would be drawn out to points: corners that shrink to the line's square ends
            val r = 28f * s * ((f.height - LINE_HEIGHT) / (BOX_FROM - LINE_HEIGHT)).coerceAtLeast(0f)
            canvas.drawRoundRect(box, r, r, paint)
        }
        if (f.fillEnd > f.begin) {
            paint.color = BLUE
            canvas.drawRect(x(f.begin), cy - h(f.height), x(f.fillEnd), cy + h(f.height), paint)
        }
        // the triangle on its own, in the mark's own proportions (34.5 x 42.3)
        triangle.rewind()
        triangle.moveTo(x(f.triLeft), cy - h(f.triHeight))
        triangle.lineTo(x(f.triLeft + f.triWidth), cy)
        triangle.lineTo(x(f.triLeft), cy + h(f.triHeight))
        triangle.close()
        paint.color = Color.WHITE
        canvas.drawPath(triangle, paint)
        canvas.restoreToCount(layer)
    }
}
