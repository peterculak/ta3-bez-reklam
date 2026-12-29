package com.ta3.downloader.ui

import android.os.Build
import com.ta3.downloader.Dest
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/*
 * YouTube's look on Android, read pixel by pixel from its app on the phone on 2026-12-18
 * (docs/spec-youtube-ui.md has the measurements).
 */
object Yt {
    val Page = Color(0xFF0F0F0F)
    /** Under a video's picture: its title and buttons. */
    val Panel = Color(0xFF212121)
    /** Pills, fields and quiet buttons. */
    val Glass = Color(0xFF272727)
    val Menu = Color(0xFF282828)
    val Divider = Color(0xFF2B2B2B)
    val Light = Color(0xFFF1F1F1)
    val Grey = Color(0xFFAAAAAA)
    val Red = Color(0xFFFF0033)
    /** The glow at the chosen pill's left end and along its edge. */
    val PillGlow = Color(0xFF3A2328)
    val PillEdge = Color(0xFF4A2C32)
}

/**
 * What a touched button does: a light ground fills in 100 ms; let go, it drains in about 400 ms while a thin edge, as of
 * glass, stays a little longer. A quick tap shows all of it.
 */
class GlassPressOf(private val tint: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = GlassPressNode(interactionSource, tint)
    override fun equals(other: Any?) = other is GlassPressOf && other.tint == tint
    override fun hashCode() = tint.hashCode()
}

/** The touch on anything dark. */
val GlassPress = GlassPressOf(Color.White)

/** The touch on a white button, where a lighter ground wouldn't show: the ground goes grey instead. */
val GlassPressDark = GlassPressOf(Color.Black)

private const val PRESS_IN_MS = 100
private const val PRESS_OUT_MS = 400
private const val EDGE_OUT_MS = 480
private const val PRESS_FILL = 0.19f
private const val PRESS_EDGE = 0.22f

private class GlassPressNode(private val source: InteractionSource, private val tint: Color) : Modifier.Node(), DrawModifierNode {
    private val fill = Animatable(0f)
    private val edge = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            var coming: Job? = null
            var going: Job? = null
            source.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> {
                        going?.cancel()
                        coming = launch { fill.animateTo(1f, tween(PRESS_IN_MS, easing = LinearOutSlowInEasing)) }
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        val before = coming
                        going = launch {
                            before?.join()
                            edge.snapTo(1f)
                            launch { edge.animateTo(0f, tween(EDGE_OUT_MS, easing = LinearEasing)) }
                            fill.animateTo(0f, tween(PRESS_OUT_MS, easing = LinearOutSlowInEasing))
                        }
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val f = fill.value; val e = edge.value
        if (f == 0f && e == 0f) return
        val round = CornerRadius(minOf(size.minDimension / 2f, 20.dp.toPx()))
        if (f > 0f) drawRoundRect(tint, cornerRadius = round, alpha = f * PRESS_FILL)
        if (e > 0f) {
            val w = 1.dp.toPx()
            drawRoundRect(tint, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), round, Stroke(w), alpha = e * PRESS_EDGE)
        }
    }
}

/** An icon that answers a finger as YouTube's do. */
@Composable
fun GlassIcon(icon: ImageVector, said: String?, modifier: Modifier = Modifier, size: Dp = 40.dp, tint: Color = Yt.Light, glyph: Dp = 24.dp, onClick: () -> Unit) {
    Box(
        modifier.size(size).clip(CircleShape).clickable(remember { MutableInteractionSource() }, GlassPress, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, said, tint = tint, modifier = Modifier.size(glyph)) }
}

/** Naživo and Kanály buttons: the open page's own one is filled (selected), the tap on it does nothing. */
@Composable
fun PageButtons(current: Dest, onGo: (Dest) -> Unit) {
    val live = current == Dest.NAZIVO
    val tv = current == Dest.CHANNELS
    GlassIcon(if (live) YtIcons.LiveOn else YtIcons.Live, "Naživo", size = 48.dp) { if (!live) onGo(Dest.NAZIVO) }
    GlassIcon(if (tv) YtIcons.TvOn else YtIcons.Tv, "Kanály", size = 48.dp) { if (!tv) onGo(Dest.CHANNELS) }
}

/** One line of a ⋯ menu. */
class MenuAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/** YouTube's ⋯ menu: 48 dp rows on a dark rounded card, over the page without dimming it. */
@Composable
fun GlassMenu(open: Boolean, onClose: () -> Unit, actions: List<MenuAction>) {
    if (FlowingMenu(open, onClose, actions)) return
    DropdownMenu(open, onClose, containerColor = Yt.Menu, shape = RoundedCornerShape(12.dp)) {
        // as Material's rows, without their 280 dp cap: YouTube's menu is as wide as its longest line ("Uložiť do Pozrieť neskôr")
        for (a in actions) androidx.compose.foundation.layout.Row(
            Modifier.clickable { onClose(); a.onClick() }.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(a.icon, null, tint = Yt.Light, modifier = Modifier.size(24.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.size(12.dp))
            Text(a.label, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 1)
        }
    }
}

/** What lies under a glass bar: the page keeps a copy of itself, which the bar draws out of focus. */
class Backdrop internal constructor(internal val page: GraphicsLayer, internal val blurred: GraphicsLayer) {
    /** Where on the screen the copied page begins. */
    internal var origin by androidx.compose.runtime.mutableStateOf(Offset.Zero)
}

/** Phones before Android 12 can't blur: the bar is nearly solid there. */
private val blurs = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
fun rememberBackdrop(): Backdrop {
    val page = rememberGraphicsLayer()
    val blurred = rememberGraphicsLayer()
    return remember(page, blurred) {
        if (blurs) blurred.renderEffect = BlurEffect(70f, 70f, TileMode.Clamp)
        Backdrop(page, blurred)
    }
}

/** On the page itself. */
fun Modifier.underGlass(b: Backdrop) = if (!blurs) this else onGloballyPositioned { b.origin = it.positionInRoot() }.drawWithContent {
    b.page.record { this@drawWithContent.drawContent() }
    drawLayer(b.page)
}

/** On the bar over it; [top]: how far from the page's top the bar is now, px. */
fun Modifier.glass(b: Backdrop, top: () -> Float) = drawBehind {
    drawRect(Yt.Page)   // the page itself must not show through, only its blurred copy
    if (blurs) {
        val y = top()
        b.blurred.record(size = IntSize(size.width.toInt(), size.height.toInt())) { translate(0f, -y) { drawLayer(b.page) } }
        drawLayer(b.blurred)
    }
    if (blurs) drawRect(Yt.Page, alpha = 0.8f)
}


/** YouTube's white pill button (Subscribe's shape): 40 dp high, answering a finger as the rest of the app does. */
@Composable
fun PillButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: @Composable () -> Unit = {}, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(alpha = if (enabled) 1f else 0.7f))
            .clickable(remember { MutableInteractionSource() }, GlassPressDark, enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon()
        Text(label, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Color.Black, maxLines = 1)
    }
}

/** A round 40 dp tap target that answers a finger as YouTube's icons do; [content] is drawn in it. */
@Composable
fun TapTarget(onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 40.dp, enabled: Boolean = true, content: @Composable () -> Unit) {
    Box(
        modifier.size(size).clip(CircleShape).clickable(remember { MutableInteractionSource() }, GlassPress, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

/** No tap effect at all: what rows and buttons get that don't choose one (the bottom tabs, Stiahnuté). */
object NoTapEffect : androidx.compose.foundation.IndicationNodeFactory {
    override fun create(interactionSource: androidx.compose.foundation.interaction.InteractionSource): androidx.compose.ui.node.DelegatableNode =
        object : androidx.compose.ui.Modifier.Node(), androidx.compose.ui.node.DrawModifierNode {
            override fun androidx.compose.ui.graphics.drawscope.ContentDrawScope.draw() = drawContent()
        }
    override fun hashCode() = -1
    override fun equals(other: Any?) = other === this
}
