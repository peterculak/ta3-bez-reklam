package com.ta3.downloader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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

/** Beside the pills on top of Home, as high as they are: it opens something instead of choosing a list. */
@Composable
fun PillLink(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) = androidx.compose.foundation.layout.Box(
    modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp), contentAlignment = androidx.compose.ui.Alignment.Center
) { Text(label, fontSize = 16.sp, lineHeight = 20.sp, maxLines = 1, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary) }

/**
 * The chosen pill is white with dark text, the others quiet grey. [row]: the pills it is one of.
 * [glass]: the pills on top of Home, where the chosen one is a piece of glass with a red glow and the others are only names.
 */
@Composable
fun Pill(label: String, selected: Boolean, onClick: () -> Unit, row: Pills, modifier: Modifier = Modifier, glass: Boolean = false) {
    if (!glass && LocalInStrip.current) { Pill(label, selected, onClick, row, modifier, glass = true); return }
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
    val text = animateColorAsState(if (selected && !glass && !Look.glass) MaterialTheme.colorScheme.background else light, Motion.change(), label = "pill")
    val glassChip = LocalGlassChip.current
    val round = if (glass) 18.dp else if (Look.glass) 16.dp else 8.dp
    Text(
        label, fontSize = if (glass) 16.sp else 14.sp, lineHeight = if (glass) 20.sp else 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        fontWeight = FontWeight.Medium,   // one weight, so that choosing it doesn't make it wider
        color = text.value,
        modifier = modifier
            .zIndex(if (selected) -1f else 0f)   // the white passes under the names between
            .onPlaced { place.at = it }
            .heightIn(min = if (glass) 36.dp else 32.dp)
            .drawBehind {
                val corner = CornerRadius(round.toPx())
                if (!glass) { if (Look.glass) drawRoundRect(Color.White, cornerRadius = corner, alpha = 0.12f) else drawRoundRect(Yt.Glass, cornerRadius = corner) }
                if (!selected) return@drawBehind
                val r = slide.now(Rect(Offset.Zero, size))
                val there = if (slide.from == null) slide.way.value else 1f
                if (!glass) { drawRoundRect(light, r.topLeft, r.size, corner, alpha = if (Look.glass) 0.24f * there else there); return@drawBehind }
                if (Look.glass) {
                    drawRoundRect(Color.White, r.topLeft, r.size, corner, alpha = (if (glassChip) 0.12f else 0.2f) * there)
                    if (glassChip) {
                        val w = 1.dp.toPx()
                        drawRoundRect(
                            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.38f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.22f)), r.top, r.bottom),
                            r.topLeft + Offset(w / 2, w / 2), Size(r.width - w, r.height - w), corner, alpha = there, style = Stroke(w)
                        )
                    }
                    return@drawBehind
                }
                drawRoundRect(Brush.horizontalGradient(0f to Yt.PillGlow, 0.35f to Yt.Glass, startX = r.left, endX = r.right), r.topLeft, r.size, corner, alpha = there)
                val w = 1.dp.toPx()
                drawRoundRect(
                    Brush.verticalGradient(listOf(Yt.PillEdge, Yt.PillGlow), r.top, r.bottom),
                    r.topLeft + Offset(w / 2, w / 2), Size(r.width - w, r.height - w), corner, alpha = there, style = Stroke(w)
                )
            }
            .clip(RoundedCornerShape(round))
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, if (selected && !glass && !Look.glass) GlassPressDark else GlassPress, onClick = onClick)
            .padding(horizontal = if (glass) 10.dp else 12.dp, vertical = if (glass) 3.dp else 2.dp)   // 32 dp, also with large letters
            .wrapContentHeight()
    )
}

private class PillPlace { var at: LayoutCoordinates? = null }

/** The white's way into a pill, [from] a place measured from that pill's corner; without one it comes in place. */
private class Slide(val from: Rect?, val way: Animatable<Float, *>) {
    fun now(own: Rect) = if (from == null) own else lerp(from, own, way.value)
}
