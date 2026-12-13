package com.ta3.downloader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex

/** A row of pills of which one is chosen: its white slides from one to the next. */
class Pills {
    /** Where the white is now, on the screen; null while the chosen pill isn't there. */
    internal var white: () -> Rect? = { null }
}

@Composable
fun rememberPills(): Pills = remember { Pills() }

/** Prime-style pill: the chosen one white with dark text, the others outlined. [row]: the pills it is one of. */
@Composable
fun Pill(label: String, selected: Boolean, onClick: () -> Unit, row: Pills, modifier: Modifier = Modifier) {
    val place = remember { PillPlace() }
    val light = MaterialTheme.colorScheme.onBackground
    // just chosen: the white sets out from where it is; a pill that comes into view chosen has it already
    val slide = remember(selected) {
        val me = place.at?.takeIf { it.isAttached }
        val from = if (selected && me != null) row.white()?.translate(-me.positionInRoot()) else null
        Slide(from, Animatable(if (selected && me != null) 0f else 1f))
    }
    if (selected) SideEffect {
        row.white = { place.at?.takeIf { it.isAttached }?.let { slide.now(Rect(Offset.Zero, it.size.toSize())).translate(it.positionInRoot()) } }
    }
    LaunchedEffect(slide) { slide.way.animateTo(1f, Motion.move()) }
    val text = animateColorAsState(if (selected) MaterialTheme.colorScheme.background else light, Motion.change(), label = "pill")
    val line = animateColorAsState(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (selected) 0f else 0.45f), Motion.change(), label = "pill's line")
    Text(
        label, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        fontWeight = FontWeight.SemiBold,   // one weight, so that choosing it doesn't make it wider
        color = text.value,
        modifier = modifier
            .zIndex(if (selected) -1f else 0f)   // the white passes under the names between
            .onPlaced { place.at = it }
            .heightIn(min = 34.dp)
            .drawBehind {
                if (!selected) return@drawBehind
                val r = slide.now(Rect(Offset.Zero, size))
                drawRoundRect(light, r.topLeft, r.size, CornerRadius(17.dp.toPx()), alpha = if (slide.from == null) slide.way.value else 1f)
            }
            .clip(RoundedCornerShape(17.dp))
            .border(1.dp, line.value, RoundedCornerShape(17.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .wrapContentHeight()
    )
}

private class PillPlace { var at: LayoutCoordinates? = null }

/** The white's way into a pill, [from] a place measured from that pill's corner; without one it comes in place. */
private class Slide(val from: Rect?, val way: Animatable<Float, *>) {
    fun now(own: Rect) = if (from == null) own else lerp(from, own, way.value)
}
