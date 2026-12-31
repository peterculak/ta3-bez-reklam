package com.ta3.downloader.ui.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.ta3.downloader.ui.BottomTabs
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/*
 * Fotky's bottom menu (my-cloud/fotky-android, GlassBar.kt), kept as close to it as it can be so that the two can be compared.
 * Different here: no search button, four tabs; it never folds, but goes and comes back as the classic bar does ([BottomTabs]), so that every tab is
 * one tap away; icons that are pictures or have a ring; the page behind comes from [pageBehind] instead of Haze. Every size, spring and curve
 * here was measured frame by frame from a 60 fps recording.
 */
val BarHeight = 62.dp

private val Margin = 21.dp
private val Inset = 4.dp

// The highlight as a lens: how it travels, how it lifts off and how it sinks back.
private val Travel = spring<Float>(dampingRatio = .9f, stiffness = 419f, visibilityThreshold = .0005f)
private val Lifting = spring<Float>(dampingRatio = .9f, stiffness = 680f, visibilityThreshold = .001f)
private val Sinking = spring<Float>(dampingRatio = .95f, stiffness = 650f, visibilityThreshold = .001f)
internal val CircleSwell = spring<Float>(dampingRatio = .62f, stiffness = 559f, visibilityThreshold = .001f)
internal val PillSwell = spring<Float>(dampingRatio = .69f, stiffness = 380f, visibilityThreshold = .001f)
/** Whatever is touched grows by this much across, so small things grow visibly and wide ones barely. */
private val Swell = 16.dp
private val LensRoom = 34.dp

/** [icon] turns into [on] as the highlight comes over it; [picture]: drawn as it is instead of the icon; [around]: what goes round the icon */
class GlassTab(val label: String, val icon: ImageVector, val on: ImageVector, val picture: (@Composable () -> Unit)? = null, val around: (@Composable (@Composable (Modifier) -> Unit) -> Unit)? = null)

internal class Inks(val dark: Boolean) {
    val plain = if (dark) Color.White else Color(0xFF15181B)
    // On dark glass the blue is added to what is behind it, so it brightens over bright photos.
    val accent = if (dark) Color(0xFF0285FF) else Color(0xFF0088FF)
    val lensed = if (dark) Color(0xFF058EFF) else accent
    val blend = if (dark) BlendMode.Plus else BlendMode.SrcOver
}

@Composable
fun GlassBar(tabs: List<GlassTab>, tab: Int, onTab: (Int) -> Unit, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val inks = remember(dark) { Inks(dark) }

    // The bar keeps its proportions whatever the text size, as its icons carry the meaning.
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
        Box(modifier.fillMaxWidth().padding(horizontal = Margin).height(BarHeight)) { Tabs(tabs, tab, inks, onTab) }
    }
}

/** A finger on one piece of glass: where it is, and how far the glass has swollen towards it. */
internal class Touch(private val scope: CoroutineScope, private val spec: AnimationSpec<Float>) {
    var at by mutableStateOf(Offset.Zero)
    var down by mutableStateOf(false)
        private set
    private val swelling = Animatable(0f)
    val swell get() = swelling.value
    private var since = 0L

    fun press(p: Offset) { at = p; down = true; since = System.nanoTime(); scope.launch { swelling.animateTo(1f, spec) } }

    /** Even the quickest tap is allowed to swell before it lets go. */
    fun release() {
        down = false
        scope.launch { delay(110 - (System.nanoTime() - since) / 1_000_000); if (!down) swelling.animateTo(0f, spec) }
    }

    fun grow(layer: GraphicsLayerScope) = with(layer) { if (size.width > 0f) { scaleX = 1f + Swell.toPx() / size.width * swell; scaleY = scaleX } }
}

@Composable
internal fun rememberTouch(spec: AnimationSpec<Float>): Touch { val scope = rememberCoroutineScope(); return remember { Touch(scope, spec) } }

/**
 * The highlight within a row of [count] choices: where it is, and how far it has lifted off as a lens.
 * Touches drive it directly rather than through recomposition, so it answers in the very next frame.
 */
internal class Highlight(private val scope: CoroutineScope, private val count: Int, start: Int, private val wider: Float, private val taller: Float) {
    val spot = Animatable(start.toFloat())
    val lift = Animatable(0f)
    private var goal by mutableFloatStateOf(start.toFloat())
    var held by mutableStateOf(false)
        private set
    /** The choice it is at or on its way to. */
    val towards get() = goal.roundToInt()
    /** Lifted while held, and until it has all but arrived. */
    val airborne get() = held || abs(spot.value - goal) > .12f

    fun head(to: Float) { goal = to; scope.launch { spot.animateTo(to, Travel) } }

    fun pickUp(to: Float) {
        held = true
        head(to)
        scope.launch { if (lift.value < .15f) lift.snapTo(.15f); lift.animateTo(1f, Lifting) }
    }

    fun letGo(at: Float) { held = false; head(at) }

    /** Its resting shape at the current spot. */
    fun rest(size: Size, density: Float): Rect {
        val inset = Inset.value * density
        val first = size.width / count + inset
        val x = inset + spot.value / (count - 1) * (size.width - 2 * inset - first)
        return Rect(x, inset, x + first, size.height - inset)
    }

    /** Where the middle of choice [i] is, as a part of the row's width. */
    fun at(i: Int, size: Size, density: Float): Float {
        val rest = rest(size, density)
        val inset = Inset.value * density
        return (inset + rest.width / 2f + i / (count - 1f) * (size.width - 2 * inset - rest.width)) / size.width
    }

    /** Its shape now. However large it gets, it stays within the ends of the bar. */
    fun lens(size: Size, density: Float): Rect {
        val rest = rest(size, density)
        val up = lift.value
        val w = rest.width / 2f * (1f + (wider - 1f) * up)
        val h = rest.height / 2f * (1f + (taller - 1f) * up)
        val x = lerp(rest.center.x, rest.center.x.coerceIn(w, maxOf(w, size.width - w)), up.coerceIn(0f, 1f))
        return Rect(x - w, rest.center.y - h, x + w, rest.center.y + h)
    }
}

@Composable
private fun rememberHighlight(chosen: Int, count: Int, wider: Float, taller: Float): Highlight {
    val scope = rememberCoroutineScope()
    val highlight = remember(count) { Highlight(scope, count, chosen, wider, taller) }
    LaunchedEffect(chosen) { if (!highlight.held) highlight.head(chosen.toFloat()) }
    LaunchedEffect(highlight) {
        snapshotFlow { highlight.airborne }.collectLatest { up -> highlight.lift.animateTo(if (up) 1f else 0f, if (up) Lifting else Sinking) }
    }
    return highlight
}

/**
 * Taps and drags along a row. The highlight heads for the finger at once; the choice is made on letting go.
 */
internal fun Modifier.choosing(count: Int, chosen: () -> Int, touch: Touch, highlight: Highlight, onChoose: (Int) -> Unit) =
    pointerInput(count) {
        awaitEachGesture {
            val start = awaitFirstDown()
            fun index(p: Offset) = (p.x / size.width * count).toInt().coerceIn(0, count - 1)
            fun along(p: Offset) = (p.x / size.width * count - .5f).coerceIn(0f, count - 1f)
            start.consume()
            touch.press(start.position)
            var dragging = false
            var last = start.position
            highlight.pickUp(index(last).toFloat())
            var landed = chosen()
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == start.id } ?: break
                    last = change.position
                    touch.at = last
                    change.consume()
                    if (!change.pressed) break
                    if (abs(last.x - start.position.x) > viewConfiguration.touchSlop) dragging = true
                    if (dragging) highlight.head(along(last))
                }
                if (last.y in -size.height.toFloat()..size.height * 2f) { landed = index(last); onChoose(landed) }
            } finally {
                touch.release(); highlight.letGo(landed.toFloat())
            }
        }
    }

/**
 * Glass with a row on it. The lifted highlight is two lenses on top of each other: one bends the bar and the page
 * outwards at its rim, the other shows an enlarged copy of the row and folds it inwards. Both are kept ready, and drawn
 * once out of sight, so that nothing has to be prepared when a finger lands.
 */
@Composable
private fun Pane(highlight: Highlight, touch: Touch, glow: () -> Float, spread: Float, row: @Composable (through: Boolean, lensed: () -> Boolean) -> Unit) {
    val paper = MaterialTheme.colorScheme.background
    val dark = paper.luminance() < .5f
    val shade = { 1f - highlight.lift.value.coerceIn(0f, 1f) }
    val able = Build.VERSION.SDK_INT >= 33
    val lensed = { able && highlight.lift.value > .002f }
    Box(Modifier.fillMaxSize()) {
        Glass(highlight, if (able) shade else { { 1f } }, glow, spread, { touch.at })
        row(false, lensed)
        if (Build.VERSION.SDK_INT >= 33) {
            val behind = remember { Lens(BEHIND) }
            val within = remember { Lens(WITHIN) }
            var warming by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) { delay(500); warming = false }
            fun GraphicsLayerScope.look(lens: Lens) {
                alpha = if (lensed()) 1f else if (warming) .01f else 0f
                val room = LensRoom.roundToPx().toFloat()
                val shape = highlight.lens(Size(size.width - 2 * room, size.height - 2 * room), density)
                renderEffect = lens.effect(shape.translate(room, room), highlight.lift.value, density, dark)
            }
            // Ready but not drawn while idle: each would otherwise redraw the whole page behind it every time that moves.
            val idle = Modifier.drawWithContent { if (warming || lensed()) drawContent() }
            Box(idle.roomy().graphicsLayer { look(behind) }.background(paper)) {
                Box(Modifier.fillMaxSize().pageBehind(LocalGlass.current, .5.dp))
                Box(Modifier.fillMaxSize().padding(LensRoom)) { Glass(highlight, shade, glow, spread, { touch.at }) }
            }
            Box(idle.roomy().graphicsLayer { look(within) }.padding(LensRoom)) { row(true, lensed) }
        }
    }
}

/** Reaches [LensRoom] past its parent on every side without taking up more space. */
private fun Modifier.roomy() = layout { measurable, c ->
    val room = LensRoom.roundToPx()
    val placed = measurable.measure(Constraints.fixed(c.maxWidth + 2 * room, c.maxHeight + 2 * room))
    layout(c.maxWidth, c.maxHeight) { placed.place(-room, -room) }
}

@Composable
private fun Tabs(tabs: List<GlassTab>, chosen: Int, inks: Inks, onTab: (Int) -> Unit) {
    val touch = rememberTouch(PillSwell)
    val highlight = rememberHighlight(chosen, tabs.size, 1.178f, 1.292f)
    val current by rememberUpdatedState(chosen)
    val choose by rememberUpdatedState(onTab)
    val density = LocalDensity.current.density
    // the one under the finger gives way a little, as in the classic bar
    var under by remember { mutableStateOf(-1) }
    LaunchedEffect(touch, tabs.size) { snapshotFlow { if (touch.down) highlight.towards else -1 }.collect { under = it } }
    val presses = tabs.indices.map { i -> animateFloatAsState(if (under == i) .84f else 1f, tween(if (under == i) 100 else 200), label = "tabPress") }
    Box(
        Modifier.fillMaxSize().graphicsLayer { touch.grow(this) }
            .choosing(tabs.size, { current }, touch, highlight) { choose(it) }
    ) {
        // Touched, it brightens a little all over.
        Pane(highlight, touch, { touch.swell * .06f }, 600f) { through, lensed ->
            Box(Modifier.fillMaxSize().then(if (through) Modifier else Modifier.clip(CircleShape))) {
                tabs.forEachIndexed { i, tab ->
                    val near = { if (through) 1f else if (lensed()) 0f else (1f - abs(highlight.spot.value - i)).coerceIn(0f, 1f) }
                    TabFace(tab, { size -> highlight.at(i, size, density) }, near, { if (through) 1f + .17f * highlight.lift.value else 1f }, { presses[i].value }, through, inks)
                }
            }
        }
        Row(Modifier.fillMaxSize()) {
            tabs.forEachIndexed { i, tab ->
                Box(Modifier.weight(1f).fillMaxHeight().semantics {
                    role = Role.Tab; selected = i == chosen; contentDescription = tab.label; onClick { choose(i); true }
                })
            }
        }
    }
}

@Composable
private fun TabFace(tab: GlassTab, middle: (Size) -> Float, near: () -> Float, grown: () -> Float, press: () -> Float, through: Boolean, inks: Inks) {
    val blend = if (through) BlendMode.SrcOver else inks.blend
    val ink = { lerp(inks.plain, if (through) inks.lensed else inks.accent, near()) }
    // As the bar goes down its faces go half as far, so they stay in the middle of what is left of it, and shrink to nothing there.
    fun GraphicsLayerScope.put(y: Float, press: Float = 1f) {
        val s = grown() * BottomTabs.iconScale()
        translationX = size.width * (middle(size) - .5f)
        translationY = y * s - size.height * BottomTabs.down.value / 2f
        scaleX = s * press; scaleY = s * press
    }
    fun GraphicsLayerScope.placeIcon() = put(-7.dp.toPx(), press())
    val face = @Composable { ink: () -> Color ->
        if (tab.icon === tab.on) Inked(tab.icon, ink = ink)
        else Box { Inked(tab.icon, { 1f - near() }, ink); Inked(tab.on, near, ink) }
    }
    // A little shade first, so the added blue stays blue over bright photos.
    if (inks.dark && !through && tab.picture == null && tab.around == null) Box(Modifier.fillMaxSize().graphicsLayer { placeIcon(); alpha = .45f * near() }, Alignment.Center) { Inked(tab.on) { Color.Black } }
    Box(Modifier.fillMaxSize().blended(if (tab.picture == null) blend else BlendMode.SrcOver).graphicsLayer { placeIcon() }, Alignment.Center) {
        if (tab.picture != null) tab.picture.invoke()
        else if (tab.around != null) tab.around.invoke { m -> Box(m) { face(ink) } }
        else face(ink)
    }
    Box(Modifier.fillMaxSize().blended(blend).graphicsLayer { put(14.dp.toPx()) }, Alignment.Center) {
        BasicText(
            tab.label, Modifier.wrapContentSize(unbounded = true).clearAndSetSemantics { }, TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
            maxLines = 1, softWrap = false, color = { ink() },
        )
    }
}

/** Drawn onto what is there with [mode]; this version of Compose has no blend mode in its graphicsLayer block. */
@Composable
private fun Modifier.blended(mode: BlendMode): Modifier {
    if (mode == BlendMode.SrcOver) return this
    val layer = rememberGraphicsLayer()
    return drawWithContent {
        layer.blendMode = mode
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }
}

@Composable
private fun Inked(icon: ImageVector, there: () -> Float = { 1f }, ink: () -> Color) {
    // Coloured while drawing, so it changes in the same frame as the lens above it.
    val painter = rememberVectorPainter(icon)
    Box(Modifier.size(icon.defaultWidth, icon.defaultHeight).drawBehind { with(painter) { draw(size, alpha = there(), colorFilter = ColorFilter.tint(ink())) } })
}

/**
 * Clear, lightly blurred glass that bends what is behind it near the rim. Plain frosting before Android 13.
 * [chip] is how strongly the highlight's resting shape is tinted into it, [glow] how much it lights up within [spread] dp of [finger].
 */
@Composable
internal fun Glass(highlight: Highlight?, chip: () -> Float, glow: () -> Float, spread: Float, finger: () -> Offset) {
    val paper = MaterialTheme.colorScheme.background
    val dark = paper.luminance() < .5f
    if (Build.VERSION.SDK_INT >= 33) {
        val surface = remember { Surface() }
        Box(Modifier.fillMaxSize().graphicsLayer {
            clip = true
            renderEffect = surface.effect(size, density, dark, highlight?.rest(size, density) ?: Rect.Zero, chip(), glow(), spread, finger())
        }.pageBehind(LocalGlass.current, 2.5.dp))
    } else {
        val tint = if (dark) Color(0xFF3A3A3A) else Color.White
        val rim = if (dark) Color.White else Color.Black
        Box(Modifier.fillMaxSize().clip(CircleShape)
            .pageBehind(LocalGlass.current, 14.dp).background(tint.copy(alpha = if (Build.VERSION.SDK_INT >= 31) .5f else .96f))
            .drawBehind {
                drawRect(Color.White, alpha = glow().coerceIn(0f, 1f))
                if (highlight != null) highlight.rest(size, density).let { drawRoundRect(Color.Black, it.topLeft, it.size, CornerRadius(it.height / 2f), alpha = chip() * if (dark) .35f else .08f) }
            }
            .border(.7.dp, Brush.verticalGradient(listOf(rim.copy(alpha = .3f), rim.copy(alpha = .06f), rim.copy(alpha = .19f))), CircleShape))
    }
}

@RequiresApi(33)
private class Surface {
    private val shader = RuntimeShader(SURFACE)

    fun effect(size: Size, density: Float, dark: Boolean, chip: Rect, chipped: Float, glow: Float, spread: Float, finger: Offset): androidx.compose.ui.graphics.RenderEffect {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("dp", density)
        shader.setFloatUniform("dark", if (dark) 1f else 0f)
        shader.setFloatUniform("chip", chip.center.x, chip.center.y, chip.width / 2f, chip.height / 2f)
        shader.setFloatUniform("chipped", chipped)
        shader.setFloatUniform("glow", glow)
        shader.setFloatUniform("spread", spread * density)
        shader.setFloatUniform("finger", finger.x, finger.y)
        return RenderEffect.createRuntimeShaderEffect(shader, "behind").asComposeRenderEffect()
    }
}

@RequiresApi(33)
private class Lens(source: String) {
    private val shader = RuntimeShader(source)

    fun effect(shape: Rect, lift: Float, density: Float, dark: Boolean): androidx.compose.ui.graphics.RenderEffect {
        shader.setFloatUniform("centre", shape.center.x, shape.center.y)
        shader.setFloatUniform("reach", shape.width / 2f, shape.height / 2f)
        // The bending is there almost at once, well before it has finished growing.
        shader.setFloatUniform("optics", (lift * 1.8f).coerceIn(0f, 1f))
        shader.setFloatUniform("dp", density)
        shader.setFloatUniform("dark", if (dark) 1f else 0f)
        return RenderEffect.createRuntimeShaderEffect(shader, "seen").asComposeRenderEffect()
    }
}

/** Distance inside a pill of half-size `b`, in z, and the direction out of it, in xy. */
private const val PILL = """
float3 pill(float2 c, float2 b) {
    float r = min(b.x, b.y);
    float2 q = max(abs(c) - (b - r), 0.);
    float reach = length(q);
    return float3(reach > .001 ? sign(c) * q / reach : float2(0.), r - reach);
}
"""

private const val SURFACE = """
uniform shader behind;
uniform float2 size;
uniform float dp;
uniform float dark;
uniform float4 chip;
uniform float chipped;
uniform float glow;
uniform float spread;
uniform float2 finger;
$PILL
half4 main(float2 p) {
    float3 edge = pill(p - size * .5, size * .5);
    float2 n = edge.xy;
    float inside = edge.z;

    // Like a rounded glass edge: flat in the middle, bending steeply inwards at the rim.
    float t = clamp(1. - inside / (13. * dp), 0., 1.);
    float bend = 20. * dp * (1. - sqrt(max(1. - t * t, 0.)));
    half3 light = behind.eval(p - n * bend).rgb;

    // Dark glass lifts black to a soft grey and halves white, which keeps white labels readable on any photo.
    half grey = dot(light, half3(.2126, .7152, .0722));
    light = mix(half3(grey), light, 1.15);
    half3 tone = mix(light * .42 + .56, light * .5 + .114, dark);

    // The chosen one sits in a chip that keeps the photo's colour, only deeper.
    if (chipped > 0.) {
        float within = clamp(pill(p - chip.xy, chip.zw).z + .5, 0., 1.);
        tone = mix(tone, mix(tone * .92, tone * .76 - .037, dark), within * chipped);
    }

    // Light spreading from under the finger.
    float2 away = (p - finger) / spread;
    tone += glow * exp(-dot(away, away)) * (1. + tone);

    // Light caught along the top and bottom edges, hardly any at the sides.
    float line = smoothstep(1.5 * dp, .3 * dp, inside);
    float facing = n.y * n.y;
    float rim = line * mix(.03, n.y < 0. ? .32 : .2, facing) + t * t * facing * .03;
    tone += mix(rim * .8, rim, dark);
    return half4(clamp(tone, 0., 1.), 1.) * clamp(inside + .5, 0., 1.);
}
"""

private const val LENS = """
uniform shader seen;
uniform float2 centre;
uniform float2 reach;
uniform float optics;
uniform float dp;
uniform float dark;
$PILL
// How far the view is shifted at this depth: nothing in the middle, steeply more towards the rim.
float shift(float inside, float band, float most) {
    float t = clamp(1. - inside / (band * dp), 0., 1.);
    return optics * most * dp * (1. - sqrt(max(1. - t * t, 0.)));
}
"""

/** The bar and the page behind it, bent outwards at the rim and split into colours. */
private const val BEHIND = """
$LENS
half4 main(float2 p) {
    float3 edge = pill(p - centre, reach);
    float2 n = edge.xy;
    float inside = edge.z;
    if (inside < -1.) return half4(0.);
    float bend = shift(inside, 14., 24.);
    half3 light = half3(seen.eval(p + n * bend * .78).r, seen.eval(p + n * bend).g, seen.eval(p + n * bend * 1.22).b);

    light *= mix(1., .74, smoothstep(0., 5. * dp, bend));

    // A thin dark outline with a glint just inside it.
    float line = smoothstep(1.1 * dp, .2 * dp, inside);
    float glint = smoothstep(2.4 * dp, 1.3 * dp, inside) * (1. - line);
    light = light * (1. - line * optics * mix(.2, .6, dark)) + glint * optics * .07;
    return half4(clamp(light, 0., 1.), 1.) * clamp(inside + .5, 0., 1.);
}
"""

/** The enlarged row, folded back on itself near the rim. */
private const val WITHIN = """
$LENS
half4 main(float2 p) {
    float3 edge = pill(p - centre, reach);
    float2 n = edge.xy;
    float inside = edge.z;
    if (inside < -1.) return half4(0.);
    float bend = shift(inside, 12., 15.);
    n.y *= .78; // a little gentler up and down, so labels are not echoed along the rim
    half4 r = seen.eval(p - n * bend * .85);
    half4 g = seen.eval(p - n * bend);
    half4 b = seen.eval(p - n * bend * 1.15);
    half3 light = half3(r.r, g.g, b.b);
    // On dark glass the ink only half covers what is behind it and adds its own light, so it glows over bright photos.
    float cover = max(g.a, max(r.a, b.a)) * mix(1., .45, dark);
    return half4(light, cover) * clamp(inside + .5, 0., 1.);
}
"""
