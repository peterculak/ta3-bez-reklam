package com.ta3.downloader.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/*
 * Material 3's container transform: the picture of a tile grows into the picture of the page it opens, and back.
 *
 * Compose's own shared elements (there in our version, 1.7, as an experiment) don't fit [Screens]: those that need no
 * AnimatedContent around the pages draw only the picture that comes, so a JOJ poster could not blend into its page's
 * wide picture, and they lay out the whole app twice. Here both pictures stay where they are on their pages, which
 * don't draw them meanwhile. They are drawn over the pages instead, in one box between the two places. One number (how
 * far in the page is) moves all of it, so it can turn round anywhere.
 */

/** A picture on a screen that can fly: where it is, and what it looks like while it does. */
class FlyingPicture internal constructor(internal val corner: Float) {
    internal var at: LayoutCoordinates? = null
    /** While set, the picture is drawn by the flight and not in its place. */
    internal var copy by mutableStateOf<GraphicsLayer?>(null)
    internal var flight: Flight? = null
    /** Some of it can be seen on the screen. */
    internal val seen get() = at?.let { it.isAttached && !it.boundsInRoot().isEmpty } == true
}

/** The pictures of one screen that can fly: of its tiles by show ([showKey]), or the one its page opens into. */
class FlyingPictures {
    internal val tiles = HashMap<String, FlyingPicture>()
    internal var page: FlyingPicture? = null
    /** Buttons lying on the page's picture. */
    internal val over = LinkedHashSet<FlyingPicture>()
}

val LocalFlyingPictures = compositionLocalOf<FlyingPictures?> { null }

fun showKey(channel: com.ta3.downloader.Tab, show: String) = "${channel.name}:$show"

/** A channel's tile on Kanály, whose picture grows into the one on top of the channel's page. */
fun channelKey(channel: com.ta3.downloader.Tab) = "channel:${channel.name}"

/**
 * The picture of the tile of [show] ([showKey]), which grows into its page. Goes inside the clip with [corner], so that
 * the corners aren't in the picture.
 */
@Composable
fun Modifier.tilePicture(show: String?, corner: Dp): Modifier =
    if (show == null) this else flies(show, corner, { p -> tiles[show] = p }, { p -> if (tiles[show] === p) tiles.remove(show) })

/** The picture on top of a page, into which its tile grows. */
@Composable
fun Modifier.pagePicture(corner: Dp = 0.dp): Modifier = flies(Unit, corner, { page = it }, { if (page === it) page = null })

/** A button on the page's picture: stays on it while it flies. */
@Composable
fun Modifier.overPagePicture(): Modifier = flies(Unit, 0.dp, { over.add(it) }, { over.remove(it) })

@Composable
private fun Modifier.flies(key: Any, corner: Dp, add: FlyingPictures.(FlyingPicture) -> Unit, remove: FlyingPictures.(FlyingPicture) -> Unit): Modifier {
    val all = LocalFlyingPictures.current ?: return this
    val px = with(LocalDensity.current) { corner.toPx() }
    val picture = remember(all, key, px) { FlyingPicture(px) }
    DisposableEffect(picture) { onDispose { picture.flight?.end(); all.remove(picture) } }
    return this.onPlaced { picture.at = it; all.add(picture) }.drawWithContent {
        val copy = picture.copy
        if (copy == null) drawContent() else copy.record { this@drawWithContent.drawContent() }
    }
}

/**
 * The way between a picture on the [lower] screen and one on the [upper], which fades in over it. [over]: the buttons on
 * the page's picture, the page being the upper screen or not. [start]: where the lower one is taken from when it was
 * still in the air.
 */
internal class Flight(
    private val context: GraphicsContext, private val lower: FlyingPicture, private val upper: FlyingPicture,
    over: Collection<FlyingPicture>, private val pageIsUpper: Boolean, private val start: Rect? = null
) {
    private val over = over.toList()
    private val path = Path()
    /** False once it is over, or one of the pictures is gone (its list was scrolled or replaced). */
    var flying by mutableStateOf(true)
        private set
    /** Where the picture was last drawn. */
    var box: Rect? = null
        private set

    init {
        for (p in this.over + lower + upper) { p.flight?.end(); p.copy = context.createGraphicsLayer(); p.flight = this }
    }

    /** The pictures are back in their own places. */
    fun end() {
        if (!flying) return
        flying = false
        for (p in over + lower + upper) if (p.flight === this) { p.copy?.let(context::releaseGraphicsLayer); p.copy = null; p.flight = null }
    }

    /** [way]: 0 = in the lower screen's place, 1 = in the upper's; [fade]: how much of the upper screen is seen. */
    fun DrawScope.draw(host: LayoutCoordinates, way: Float, fade: Float) {
        val a = lower.at?.takeIf { it.isAttached } ?: return
        val b = upper.at?.takeIf { it.isAttached } ?: return
        if (!host.isAttached) return
        val box = lerp(start ?: host.localBoundingBoxOf(a, false), host.localBoundingBoxOf(b, false), way)
        this@Flight.box = box
        // a picture partly scrolled out of its list comes out from there
        val seen = lerp(start ?: host.localBoundingBoxOf(a, true), host.localBoundingBoxOf(b, true), way)
        path.rewind()
        path.addRoundRect(RoundRect(box, CornerRadius(lerp(lower.corner, upper.corner, way))))
        clipRect(seen.left, seen.top, seen.right, seen.bottom) {
            clipPath(path) {
                fill(lower, a, box, 1f)
                fill(upper, b, box, fade)
            }
        }
        for (p in over) {
            val c = p.at?.takeIf { it.isAttached } ?: continue
            val copy = p.copy ?: continue
            val place = host.localBoundingBoxOf(c, false)
            copy.alpha = if (pageIsUpper) fade else 1f - fade
            withTransform({ translate(place.left, place.top) }) { drawLayer(copy) }
        }
    }

    /** The whole [box] covered by the picture, its middle in the middle. */
    private fun DrawScope.fill(picture: FlyingPicture, at: LayoutCoordinates, box: Rect, alpha: Float) {
        val copy = picture.copy ?: return
        val w = at.size.width.toFloat(); val h = at.size.height.toFloat()
        if (w == 0f || h == 0f) return
        // drawn even where nothing of it is seen yet: Android empties a drawing that is nowhere on the screen for a frame
        val scale = maxOf(box.width / w, box.height / h)
        copy.alpha = alpha
        withTransform({
            translate(box.center.x - w * scale / 2, box.center.y - h * scale / 2)
            scale(scale, scale, androidx.compose.ui.geometry.Offset.Zero)
        }) { drawLayer(copy) }
    }
}

/** Draws [flight] over its two screens. */
@Composable
internal fun FlightHost(flight: Flight, modifier: Modifier, way: () -> Float, fade: () -> Float) {
    val host = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Spacer(modifier.fillMaxSize().onPlaced { host[0] = it }.drawBehind {
        val h = host[0]
        if (flight.flying && h != null) with(flight) { draw(h, way(), fade()) }
    })
}
