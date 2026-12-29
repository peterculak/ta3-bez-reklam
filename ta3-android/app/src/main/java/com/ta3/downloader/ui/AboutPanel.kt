package com.ta3.downloader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private val HEADER_HEIGHT = 56.dp

/**
 * The description opening over the page: the text that was tapped stays under the eye while its box grows up and down around
 * it into a panel under the trailer; closing folds it into its lines again. [place]: where those lines are now, top and
 * bottom, under the panel's top, in pixels.
 */
@Stable
internal class AboutPanel(private val scope: CoroutineScope, private val place: () -> ClosedFloatingPointRange<Float>) {
    var there by mutableStateOf(false)
        private set
    /** 0: the lines on the page, 1: the panel. */
    val way = Animatable(0f)
    /** How far a finger has pulled it down. */
    val pulled = Animatable(0f)
    var from by mutableStateOf(0f..0f)
        private set
    /** Where the text begins in the panel. */
    var textAt by mutableFloatStateOf(0f)
    var height = 0
    val scroll = ScrollState(0)
    private var moving: Job? = null

    private fun move(block: suspend CoroutineScope.() -> Unit) { moving?.cancel(); moving = scope.launch { coroutineScope(block) } }

    fun open() {
        from = place()
        there = true
        move { launch { pulled.animateTo(0f, Motion.move()) }; way.animateTo(1f, tween(Motion.MEDIUM3, easing = Motion.Standard)) }
    }

    fun close() {
        from = place()
        move {
            launch { scroll.animateScrollTo(0, tween(Motion.SHORT4, easing = Motion.Standard)) }
            launch { pulled.animateTo(0f, tween(Motion.MEDIUM2, easing = Motion.Standard)) }
            way.animateTo(0f, tween(Motion.MEDIUM2, easing = Motion.Standard))
            there = false
        }
    }

    internal fun pull(dy: Float) { scope.launch { pulled.snapTo((pulled.value + dy).coerceAtLeast(0f)) } }

    /** The finger is up: closed, or back in its place. */
    internal fun let(speed: Float) {
        if (pulled.value <= 0f) return
        if (speed > 1200f || (speed > -300f && pulled.value > height * 0.2f)) close() else move { pulled.animateTo(0f, Motion.move()) }
    }

    /** Its text scrolls first; at its top a swipe down pulls the panel. */
    internal val pulls = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (pulled.value <= 0f || available.y >= 0f) return Offset.Zero
            val up = maxOf(available.y, -pulled.value)
            pull(up)
            return Offset(0f, up)
        }
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            // only a finger pulls it; a throw of the text ends at its top
            if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
            pull(available.y)
            return Offset(0f, available.y)
        }
        override suspend fun onPreFling(available: Velocity): Velocity {
            if (pulled.value <= 0f) return Velocity.Zero
            let(available.y)
            return available
        }
    }
}

/** The box of the text on its way to the panel. */
private data class Growing(val t: Float, val from: ClosedFloatingPointRange<Float>) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val side = with(density) { 8.dp.toPx() } * (1f - t)
        val r = CornerRadius(with(density) { 12.dp.toPx() })
        return Outline.Rounded(RoundRect(Rect(side, lerp(from.start, 0f, t), size.width - side, lerp(from.endInclusive, size.height, t)), r, r,
            if (t < 1f) r else CornerRadius.Zero, if (t < 1f) r else CornerRadius.Zero))
    }
}

/** [panel] with the whole description; its [modifier] gives it its place under the trailer, which plays on. */
@Composable
internal fun AboutPanelView(panel: AboutPanel, title: String, tagline: String, text: String, modifier: Modifier = Modifier) {
    if (!panel.there) return
    androidx.activity.compose.BackHandler { panel.close() }
    val page = MaterialTheme.colorScheme.background
    val glass = LocalPageGlass.current?.takeIf { Look.glass }
    // the rest of it comes once the box has room for it
    val rest = Modifier.graphicsLayer { alpha = ((panel.way.value - 0.6f) / 0.35f).coerceIn(0f, 1f) }
    // what is around the text goes as soon as its box grows, and comes back as it is folded or pulled down
    Box(modifier.fillMaxSize().graphicsLayer {
        val down = if (panel.height > 0) panel.pulled.value / (panel.height * 0.4f) else 0f
        alpha = (panel.way.value * 2f).coerceAtMost(1f) * (1f - down).coerceAtLeast(0f)
    }.then(if (glass != null) Modifier.panelGlass(glass) else Modifier.drawBehind { drawRect(page) }))
    Box(
        modifier.fillMaxSize().onSizeChanged { panel.height = it.height }
            .graphicsLayer { translationY = panel.pulled.value; shape = Growing(panel.way.value, panel.from); clip = true }
            .drawBehind { if (glass != null) drawRect(androidx.compose.ui.graphics.Color.White, alpha = 0.07f * panel.way.value) else drawRect(lerp(page, Yt.Panel, panel.way.value)) }
            .nestedScroll(panel.pulls)
    ) {
        // the text sets out from where it is on the page
        Column(Modifier.fillMaxSize().padding(top = HEADER_HEIGHT).graphicsLayer {
            translationY = (1f - panel.way.value) * (panel.from.start - HEADER_HEIGHT.toPx() - panel.textAt)
        }.verticalScroll(panel.scroll).padding(horizontal = 16.dp).padding(bottom = LocalBottomBar.current + 24.dp)) {
            if (tagline.isNotBlank()) Text(tagline, rest.padding(bottom = 12.dp), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = Yt.Light)
            // to the letter as ShowDescription's, so that nothing jumps
            Text(text, Modifier.onPlaced { panel.textAt = it.positionInParent().y }, fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(
            Modifier.graphicsLayer { translationY = (1f - panel.way.value) * panel.from.start }.then(rest).fillMaxWidth().height(HEADER_HEIGHT).drawBehind { if (glass == null) drawRect(Yt.Panel) }
                .draggable(rememberDraggableState { panel.pull(it) }, Orientation.Vertical, onDragStopped = { panel.let(it) })
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Yt.Light)
            GlassIcon(YtIcons.Close, "Zavrieť") { panel.close() }
        }
    }
}
