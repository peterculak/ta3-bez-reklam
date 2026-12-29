package com.ta3.downloader.ui.glass

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import kotlin.math.abs

/** How far a page is scrolled away from its top, and whether the bar is folded for it. */
internal class Scrolled {
    var away by mutableFloatStateOf(0f)
    var inside by mutableStateOf(false)
}

/**
 * When the bar folds, by Fotky's rules: past [foldAt] px from the top, and open again only within [unfoldAt] of it, so that it
 * never flickers round one point. The folded icon opens it where the page is, until that is scrolled on by 120 px.
 *
 * Not Fotky's: folded, it goes away ([hide] with true) once the page is scrolled on by [hideAfter] px, and comes back when it is
 * scrolled the other way by [backAfter], or is near its top.
 */
internal class FoldRule(
    private val foldAt: Float, private val unfoldAt: Float, private val hideAfter: Float, private val backAfter: Float, private val hide: (Boolean) -> Unit
) : NestedScrollConnection {
    /** How far the page has gone one way: down it above 0, back below 0. */
    private var run = 0f
    /** When the bar folded: a fast scroll lets it be seen doing so before it goes. */
    private var foldedAt = 0L

    private val pages = HashMap<Any, Scrolled>()
    private var page by mutableStateOf(Scrolled())
    private var kept by mutableStateOf(false)
    private var since = 0f

    val folded get() = page.inside && !kept
    /** 0 to 1: how far scrolling has squeezed the open bar. */
    val tight get() = (page.away / foldAt).coerceIn(0f, 1f)

    fun show(key: Any) { page = pages.getOrPut(key) { Scrolled() }; kept = false; stay() }
    /** It has been brought back by something else: it goes only after another [hideAfter]. */
    fun stay() { run = 0f }
    fun keepOpen() { kept = true; since = 0f }
    /** The page has been run to its top. */
    fun atTop() { moved(0f); hide(false) }

    private fun moved(to: Float) {
        page.away = to
        if (to > foldAt) page.inside = true else if (to < unfoldAt) page.inside = false
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) {
            moved((page.away - consumed.y).coerceAtLeast(0f))
            since += consumed.y
            if (kept && abs(since) > 120f) kept = false
            val by = -consumed.y
            run = if (run * by < 0f) by else run + by
            val now = android.os.SystemClock.uptimeMillis()
            if (!folded) { foldedAt = now; run = run.coerceAtMost(0f); hide(false) }
            else if (run > hideAfter && now - foldedAt > 300) hide(true)
            else if (run < -backAfter) hide(false)
        }
        if (available.y > .5f) moved(0f)   // pulled at the very top
        return Offset.Zero
    }
}

/** What the folded bar offers in its middle: some of the choices the page in sight has on its header. */
internal class Middle(val labels: List<String>, val chosen: Int, val onChoose: (Int) -> Unit) {
    companion object { var ofHome by mutableStateOf<Middle?>(null) }
}
