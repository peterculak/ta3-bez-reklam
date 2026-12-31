package com.ta3.downloader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** YouTube's header: the name and its buttons (48 dp), and the pills (48 dp) under them. */
internal val HEADER = 96.dp

/** How far a [GlassHeader] has gone up with its list, px (0 .. -its height); it comes back with the first pull down. */
internal class HeaderLift(private val at: Animatable<Float, *>, val moves: NestedScrollConnection) {
    val value get() = at.value
    suspend fun back() { at.animateTo(0f, Motion.move()) }
}

/** The lift of the header over [list]; a new [choice] on the header brings it back. */
@Composable
internal fun rememberHeaderLift(list: LazyListState, choice: Any?): HeaderLift {
    val headerPx = with(LocalDensity.current) { HEADER.toPx() }
    val at = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val lift = remember(headerPx, list) {
        HeaderLift(at, object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y != 0f) scope.launch(start = CoroutineStart.UNDISPATCHED) { at.snapTo((at.value + consumed.y).coerceIn(-headerPx, 0f)) }
                return Offset.Zero
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val to = if (at.value < -headerPx / 2 && (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > headerPx)) -headerPx else 0f
                scope.launch { at.animateTo(to, Motion.move()) }
                return Velocity.Zero
            }
        })
    }
    LaunchedEffect(choice) { at.animateTo(0f, Motion.move()) }
    // back from a video's page the header slides in once the picture has landed in its corner (YouTube's: after 450 ms, in 170)
    val page = com.ta3.downloader.player.PlayerStage.pageShown
    LaunchedEffect(page) {
        if (page || at.value == 0f) return@LaunchedEffect
        kotlinx.coroutines.delay(450)
        at.animateTo(0f, tween(170))
    }
    return lift
}

/** The glass on top of Home and of YouTube: [top] is its first row, [pills] the second. */
@Composable
internal fun GlassHeader(backdrop: Backdrop, lift: () -> Float, statusTop: Int, top: @Composable RowScope.() -> Unit, at: LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(), pills: LazyListScope.(Pills) -> Unit) {
    val status = with(LocalDensity.current) { statusTop.toDp() }
    // the glass stays behind the clock when the rest has gone up
    Box(
        Modifier.fillMaxWidth()
            .layout { m, c ->
                val h = (status + HEADER).roundToPx() + lift().toInt()
                val p = m.measure(c.copy(minHeight = h, maxHeight = h))
                layout(p.width, h) { p.place(0, 0) }
            }
            .clipToBounds().then(if (Look.glass) Modifier.glassBand(backdrop) else Modifier.glass(backdrop) { 0f })
            .pointerInput(Unit) { detectTapGestures { } }   // what is under the glass takes no taps through it
    ) {
        CompositionLocalProvider(LocalPageGlass provides backdrop) {
        Column(Modifier.requiredHeight(status + HEADER).wrapContentHeight(Alignment.Top, unbounded = true).align(Alignment.BottomStart).graphicsLayer { alpha = 1f + lift() / (size.height / 2f).coerceAtLeast(1f) }.padding(top = status)) {
            val rise = LocalTabRise.current
            Row(Modifier.fillMaxWidth().graphicsLayer { translationY = -rise() }.height(48.dp), verticalAlignment = Alignment.CenterVertically, content = top)
            val row = rememberPills()
            HeaderPills { m, sides -> LazyRow(m, state = at, contentPadding = sides, verticalAlignment = Alignment.CenterVertically) { pills(row) } }
        }
        }
    }
}
