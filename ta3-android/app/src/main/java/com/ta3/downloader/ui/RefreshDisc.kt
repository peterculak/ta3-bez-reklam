package com.ta3.downloader.ui

import android.graphics.drawable.Drawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.swiperefreshlayout.widget.CircularProgressDrawable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.pow

/** Where the disc is and what its arc shows for a finger that has pulled [Pull.of]'s way. */
internal data class Pull(val y: Float, val arc: Float, val arrow: Float, val turn: Float, val enough: Boolean) {
    companion object {
        /** Android's own pull to refresh (SwipeRefreshLayout.moveSpinner): [over] is the finger's way, all in px. */
        fun of(over: Float, trigger: Float, rest: Float): Pull {
            val share = (over / trigger).coerceIn(0f, 1f)
            val shown = (share - 0.4f).coerceAtLeast(0f) * 5 / 3
            val beyond = (over - trigger).coerceIn(0f, rest * 2) / rest
            val tension = (beyond / 4 - (beyond / 4).pow(2)) * 2
            return Pull(rest * share + rest * tension * 2, (shown * 0.8f).coerceAtMost(0.8f), shown.coerceAtMost(1f), (-0.25f + 0.4f * shown + tension * 2) * 0.5f, over > trigger)
        }
    }
}

/**
 * YouTube's refresh disc, measured on it 2026-12-18 (docs/spec-youtube-ui.md): Android's SwipeRefreshLayout with its own
 * distances. It comes from under the header with the finger, settles and turns until the new list is here, and shrinks away.
 */
internal class RefreshDisc(private val scope: CoroutineScope, private val px: Float, val arc: CircularProgressDrawable) {
    private companion object {
        const val TRIGGER = 64f
        const val REST = 107f
        const val FAINT = 76
        /** DecelerateInterpolator(2). */
        val Settle = Easing { 1 - (1 - it).pow(4) }
        /** AccelerateDecelerateInterpolator, what a view animation without a curve has. */
        val Usual = Easing { (kotlin.math.cos((it + 1) * Math.PI) / 2 + 0.5).toFloat() }
    }

    /** How far it has come from its hiding place, px. */
    val y = Animatable(0f)
    val size = Animatable(1f)
    private val strength = Animatable(FAINT.toFloat())
    private var over = 0f
    private var enough = false
    private var busy by mutableStateOf(false)
    private var job: Job? = null
    val visible get() = busy || y.value > 0f

    /** What the page says: its list is being read again. */
    var refreshing = false
        private set
    var onRefresh: () -> Unit = {}
    var enabled = true

    fun tell(now: Boolean) {
        if (refreshing == now) return
        refreshing = now
        if (now && !busy) appear() else if (!now && busy) leave()
    }

    val pulls = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (over <= 0f || available.y >= 0f) return Offset.Zero
            val back = maxOf(available.y, -over)
            pull(over + back)
            return Offset(0f, back)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (!enabled || busy || source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
            pull(over + available.y)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity { if (over > 0f) letGo(); return Velocity.Zero }
    }

    private fun pull(to: Float) {
        if (over == 0f) { job?.cancel(); enough = false; arc.stop(); fade(FAINT, at = true) }
        over = to
        val p = Pull.of(to, TRIGGER * px, REST * px)
        if (p.enough != enough) { enough = p.enough; fade(if (enough) 255 else FAINT) }
        arc.setArrowEnabled(true)
        arc.setStartEndTrim(0f, p.arc)
        arc.arrowScale = p.arrow
        arc.progressRotation = p.turn
        job = scope.launch { size.snapTo(1f); y.snapTo(p.y) }
    }

    private fun fade(to: Int, at: Boolean = false) {
        scope.launch { if (at) { strength.snapTo(to.toFloat()); arc.alpha = to } else strength.animateTo(to.toFloat(), tween(300)) { arc.alpha = value.toInt() } }
    }

    private fun letGo() {
        over = 0f
        if (!enough) {
            arc.setStartEndTrim(0f, 0f)
            arc.setArrowEnabled(false)
            job = scope.launch { y.animateTo(0f, tween(200, easing = Settle)) }
            return
        }
        busy = true
        onRefresh()
        job = scope.launch {
            y.animateTo(REST * px, tween(200, easing = Settle))
            fade(255)
            arc.start()
            if (!refreshing) leave()   // there was nothing to ask for
        }
    }

    /** Refreshing without a finger: it grows in its place. */
    private fun appear() {
        busy = true
        job?.cancel()
        job = scope.launch {
            size.snapTo(0f); y.snapTo(REST * px)
            arc.setArrowEnabled(false); arc.setStartEndTrim(0f, 0f); fade(255, at = true)
            size.animateTo(1f, tween(400, easing = Usual))
            arc.start()
        }
    }

    private fun leave() {
        job?.cancel()
        job = scope.launch {
            size.animateTo(0f, tween(150, easing = Usual))
            arc.stop()
            y.snapTo(0f); size.snapTo(1f)
            busy = false
            if (refreshing) appear()   // asked again meanwhile
        }
    }
}

/** A page that is pulled down for a newer list. [top]: how far down its header reaches; the disc comes from under it. */
@Composable
internal fun RefreshBox(refreshing: Boolean, onRefresh: () -> Unit, top: Dp, modifier: Modifier = Modifier, enabled: Boolean = true, list: @Composable () -> Unit, header: @Composable BoxScope.() -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    var frame by remember { mutableIntStateOf(0) }
    val disc = remember(density) {
        RefreshDisc(scope, density, CircularProgressDrawable(context).apply {
            strokeWidth = 2.5f * density
            centerRadius = 8.7f * density
            setArrowDimensions(10f * density, 5f * density)
            setColorSchemeColors(Yt.Light.toArgb())
            callback = object : Drawable.Callback {
                override fun invalidateDrawable(who: Drawable) { frame++ }
                override fun scheduleDrawable(who: Drawable, what: Runnable, at: Long) {}
                override fun unscheduleDrawable(who: Drawable, what: Runnable) {}
            }
        })
    }
    DisposableEffect(disc) { onDispose { disc.arc.stop() } }
    SideEffect { disc.onRefresh = onRefresh; disc.enabled = enabled }
    LaunchedEffect(refreshing, disc) { disc.tell(refreshing) }
    Box(modifier.nestedScroll(disc.pulls)) {
        list()
        Box(Modifier.fillMaxSize().padding(top = top).clipToBounds().drawBehind {
            if (!disc.visible || disc.size.value <= 0f) return@drawBehind
            frame
            val r = 20.dp.toPx()
            val at = Offset(size.width / 2, disc.y.value - 25.dp.toPx())
            scale(disc.size.value, at) {
                drawCircle(Color(0xFF0D0D0D), r, at)
                disc.arc.setBounds((at.x - r).toInt(), (at.y - r).toInt(), (at.x + r).toInt(), (at.y + r).toInt())
                drawIntoCanvas { disc.arc.draw(it.nativeCanvas) }
            }
        })
        header()
    }
}
