package com.ta3.downloader.ui.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The menus of Fotky's flowing glass (my-cloud/fotky-android, Liquid.kt), which well up out of what was touched. Different
 * here: they open upwards near the lower edge, are as wide as their longest line, and come out of icons without glass of their own.
 */
private val Opening = spring<Float>(dampingRatio = .868f, stiffness = 642f, visibilityThreshold = .001f)
private val Closing = spring<Float>(dampingRatio = 1f, stiffness = 540f, visibilityThreshold = .002f)
/** A menu first drops a little below its place, still round, then rises into it as its corners form. */
private val Drop = keyframes<Float> { durationMillis = 280; 0f at 0; .35f at 20; .9f at 55; 1f at 75; .95f at 105; .73f at 140; .5f at 165; .37f at 182; .24f at 207; .1f at 235; 0f at 280 }
private val Room = 24.dp
private val MenuWidth = 254.dp
private val MenuRadius = 34.dp
private val RowHeight = 43.dp
private val Words = TextStyle(fontSize = 17.sp)

private class Piece(val rect: Rect, val radius: Float) {
    companion object { val None = Piece(Rect.Zero, 0f) }
}

/** One sheet of glass in up to two rounded pieces, which run together within [melt] dp of each other. */
@Composable
private fun Sheet(a: () -> Piece, b: () -> Piece, melt: Float, blur: () -> Float, glow: () -> Float, finger: () -> Offset) {
    val paper = MaterialTheme.colorScheme.background
    val dark = paper.luminance() < .5f
    val layer = if (Build.VERSION.SDK_INT >= 33) {
        val shader = remember { Flowing() }
        Modifier.graphicsLayer { clip = true; renderEffect = shader.effect(a(), b(), melt, density, dark, glow(), finger()) }
    } else Modifier.graphicsLayer { clip = true; shape = Pieces(a(), b()) }
    if (Build.VERSION.SDK_INT >= 33) Box(Modifier.fillMaxSize().then(layer).pageBehind(LocalGlass.current, 6.dp, blur))
    else Box(Modifier.fillMaxSize().then(layer).pageBehind(LocalGlass.current, 14.dp).background(Color(0xFF3A3A3A).copy(alpha = if (Build.VERSION.SDK_INT >= 31) .62f else .96f)))
}

private class Pieces(val a: Piece, val b: Piece) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Generic(Path().apply {
        for (p in listOf(a, b)) if (!p.rect.isEmpty) addRoundRect(RoundRect(p.rect, CornerRadius(min(p.radius, p.rect.minDimension / 2f))))
    })
}

@RequiresApi(33)
private class Flowing {
    private val shader = RuntimeShader(FLOWING)

    fun effect(a: Piece, b: Piece, melt: Float, density: Float, dark: Boolean, glow: Float, finger: Offset): androidx.compose.ui.graphics.RenderEffect {
        fun put(name: String, p: Piece) {
            shader.setFloatUniform(name, p.rect.center.x, p.rect.center.y, p.rect.width / 2f, p.rect.height / 2f)
            shader.setFloatUniform("${name}r", p.radius)
        }
        put("a", a); put("b", b)
        shader.setFloatUniform("melt", melt * density)
        shader.setFloatUniform("dp", density)
        shader.setFloatUniform("dark", if (dark) 1f else 0f)
        shader.setFloatUniform("glow", glow)
        shader.setFloatUniform("finger", finger.x, finger.y)
        return RenderEffect.createRuntimeShaderEffect(shader, "behind").asComposeRenderEffect()
    }
}

/** One line of a menu. */
class Choice(val label: String, val icon: ImageVector?, val onPick: () -> Unit)

private fun GraphicsLayerScope.soften(dp: Float) {
    val blur = dp * density
    renderEffect = if (blur > .5f && Build.VERSION.SDK_INT >= 31) BlurEffect(blur, blur, TileMode.Decal) else null
}

val LocalMenus = staticCompositionLocalOf<Menus?> { null }

/** The one menu that can be open, drawn by [MenuLayer] above everything else. */
class Menus(private val scope: CoroutineScope) {
    /** Where on the screen the open menu came out of; null once it has gone back in. */
    var spot by mutableStateOf<Rect?>(null)
        private set
    var open by mutableStateOf(false)
        private set
    var choices by mutableStateOf<List<Choice>>(emptyList())
        private set
    val size = Animatable(0f)
    val drop = Animatable(0f)
    private var closed: () -> Unit = {}
    private var motion: Job? = null

    fun show(from: Rect, list: List<Choice>, onClosed: () -> Unit) {
        if (open) closed()
        spot = from; choices = list; closed = onClosed; open = true
        motion?.cancel()
        motion = scope.launch {
            size.snapTo(0f); drop.snapTo(0f)
            launch { size.animateTo(1f, Opening) }
            launch { drop.animateTo(0f, Drop) }
        }
    }

    fun close() {
        if (!open) return
        open = false
        closed()
        motion?.cancel()
        motion = scope.launch {
            joinAll(
                launch { size.animateTo(0f, Closing) },
                launch { drop.animateTo(.55f, tween(80)); drop.animateTo(0f, tween(160)) },
            )
            spot = null
        }
    }
}

@Composable
fun MenuLayer(menus: Menus) {
    val spot = menus.spot ?: return
    val density = LocalDensity.current
    val text = density.fontScale.coerceAtMost(1.2f)
    BackHandler(menus.open) { menus.close() }
    if (menus.open) Box(Modifier.fillMaxSize().semantics { contentDescription = "Zavrieť ponuku"; onClick { menus.close(); true } }.pointerInput(Unit) { detectTapGestures(onPress = { menus.close() }) })
    val measurer = rememberTextMeasurer()
    val scaled = Density(density.density, text)
    val longest = remember(menus.choices, scaled) { menus.choices.maxOfOrNull { measurer.measure(it.label, Words, density = scaled).size.width } ?: 0 }
    // no wider than the screen, whose size this is measured in
    BoxWithConstraints(Modifier.fillMaxSize()) { with(density) {
        val room = Room.toPx()
        val row = (RowHeight * text).toPx()
        val pad = 10.dp.toPx()
        val edge = 8.dp.toPx()
        val full = Size(maxOf(MenuWidth.toPx(), longest + 92.dp.toPx()).coerceAtMost(constraints.maxWidth - 2 * edge), menus.choices.size * row + 2 * pad)
        val left = (spot.right - full.width).coerceIn(edge, maxOf(edge, constraints.maxWidth - edge - full.width))
        val lowest = constraints.maxHeight - WindowInsets.navigationBars.getBottom(density) - edge
        val top = (spot.top - 4.dp.toPx()).let { if (it + full.height <= lowest) it else (spot.bottom + 4.dp.toPx() - full.height) }.coerceIn(edge, maxOf(edge, lowest - full.height))
        val origin = Offset(left - room, top - room)
        val fall = 50.dp.toPx()

        fun menu(): Piece {
            val s = menus.size.value
            val start = 44.dp.toPx() * if (menus.open) .9f else .7f
            val w = lerp(start, full.width, s); val h = lerp(start, full.height, s)
            val right = lerp(spot.center.x + start / 2f, left + full.width, s)
            val y = lerp(spot.center.y - start / 2f, top, s) + fall * menus.drop.value
            val round = if (menus.open) { if (s < .8f) 1f else (menus.drop.value * menus.drop.value).coerceIn(0f, 1f) } else ((1f - s) / .3f).coerceIn(0f, 1f)
            if (!menus.open && s < .03f) return Piece.None
            return Piece(Rect(Offset(right - w, y) - origin, Size(w, h)), lerp(MenuRadius.toPx(), min(w, h) / 2f, round))
        }
        Box(Modifier.offset { IntOffset(origin.x.roundToInt(), origin.y.roundToInt()) }.size((full.width + 2 * room).toDp(), (full.height + fall + 2 * room).toDp())) {
            Sheet(::menu, { Piece.None }, 26f, { lerp(3f, 16f, ((menus.size.value - .4f) / .6f).coerceIn(0f, 1f)) }, { 0f }, { Offset.Zero })
            // Opening, the choices come into focus in place; closing, they shrink away with the glass.
            Box(Modifier.offset { IntOffset(room.roundToInt(), room.roundToInt()) }.size(full.width.toDp(), full.height.toDp()).graphicsLayer {
                val now = menu().rect.translate(-room, -room)
                val s = menus.size.value
                val there = if (menus.open) ((s - .6f) / .36f).coerceIn(0f, 1f) else ((s - .2f) / .7f).coerceIn(0f, 1f)
                val scale = if (menus.open) 1f + .12f * (1f - there) else (now.width / size.width).coerceAtLeast(.01f)
                transformOrigin = TransformOrigin.Center
                scaleX = scale; scaleY = scale
                translationX = now.center.x - size.width / 2f; translationY = now.center.y - size.height / 2f
                alpha = there
                soften(if (menus.open) (1f - there) * 9f else 0f)
            }) {
                CompositionLocalProvider(LocalDensity provides Density(density.density, text)) {
                    Column(Modifier.padding(vertical = 10.dp)) {
                        menus.choices.forEach { Line(it, RowHeight * text, menus) } }
                }
            }
        }
    } }
}

@Composable
private fun Line(choice: Choice, tall: androidx.compose.ui.unit.Dp, menus: Menus) {
    val ink = MaterialTheme.colorScheme.onBackground
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    Box(Modifier.fillMaxWidth().height(tall).padding(horizontal = 10.dp).background(if (pressed) ink.copy(alpha = .12f) else Color.Transparent, RoundedCornerShape(50))) {
        Row(
            Modifier.fillMaxSize().clickable(touch, null, menus.open, role = Role.Button) { menus.close(); choice.onPick() }
                .padding(start = 20.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            choice.icon?.let { Icon(it, null, Modifier.padding(end = 14.dp).size(22.dp), ink) }
            Text(choice.label, Modifier, ink, style = Words, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/** The same glass as the bottom menu's, but shaped by two rounded boxes that melt together. */
private const val FLOWING = """
uniform shader behind;
uniform float4 a;
uniform float ar;
uniform float4 b;
uniform float br;
uniform float melt;
uniform float dp;
uniform float dark;
uniform float glow;
uniform float2 finger;

float box(float2 p, float4 at, float r) {
    r = min(r, min(at.z, at.w));
    float2 q = abs(p - at.xy) - at.zw + r;
    return min(max(q.x, q.y), 0.) + length(max(q, 0.)) - r;
}
// How far outside the glass this is; negative inside.
float sheet(float2 p) {
    float d = a.z > 0. ? box(p, a, ar) : 1e4;
    float e = b.z > 0. ? box(p, b, br) : 1e4;
    float h = max(melt - abs(d - e), 0.) / melt;
    // Only where both edges are near: pieces that lie on top of each other should not puff up.
    h *= smoothstep(-melt, 0., max(d, e));
    return min(d, e) - h * h * melt * .25;
}
half4 main(float2 p) {
    float inside = -sheet(p);
    if (inside < -1.) return half4(0.);
    float2 slope = float2(sheet(p + float2(1., 0.)) - sheet(p - float2(1., 0.)), sheet(p + float2(0., 1.)) - sheet(p - float2(0., 1.)));
    float2 n = slope / max(length(slope), .001);

    float t = clamp(1. - inside / (13. * dp), 0., 1.);
    float bend = 20. * dp * (1. - sqrt(max(1. - t * t, 0.)));
    half3 light = behind.eval(p - n * bend).rgb;
    half grey = dot(light, half3(.2126, .7152, .0722));
    light = mix(half3(grey), light, 1.15);
    half3 tone = mix(light * .42 + .56, light * .5 + .114, dark);

    float2 away = (p - finger) / (60. * dp);
    tone += glow * exp(-dot(away, away)) * (1. + tone);

    float line = smoothstep(1.5 * dp, .3 * dp, inside);
    float facing = n.y * n.y;
    float rim = line * mix(.03, n.y < 0. ? .32 : .2, facing) + t * t * facing * .03;
    tone += mix(rim * .8, rim, dark);
    return half4(clamp(tone, 0., 1.), 1.) * clamp(inside + .5, 0., 1.);
}
"""
