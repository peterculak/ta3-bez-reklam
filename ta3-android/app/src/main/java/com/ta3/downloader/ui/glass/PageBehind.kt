package com.ta3.downloader.ui.glass

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ta3.downloader.ui.Backdrop

/** The page the glass controls look at. */
val LocalGlass = staticCompositionLocalOf<Backdrop> { error("No glass provided") }

/** What lies under this place of [page], a little blurred, or by [now] dp while that changes; nothing before Android 12. */
@Composable
internal fun Modifier.pageBehind(page: Backdrop, blur: Dp, now: (() -> Float)? = null): Modifier {
    if (Build.VERSION.SDK_INT < 31) return this
    val layer = rememberGraphicsLayer()
    val paper = MaterialTheme.colorScheme.background
    val px = with(LocalDensity.current) { blur.toPx() }
    remember(layer, px) { layer.clip = true; layer.renderEffect = BlurEffect(px, px, TileMode.Clamp); px }
    var at by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { at = it.positionInRoot() }.drawBehind {
        if (size.width < 1f || size.height < 1f) return@drawBehind
        if (now != null) { val b = now().dp.toPx(); layer.renderEffect = BlurEffect(b, b, TileMode.Clamp) }
        layer.record(size = IntSize(size.width.toInt(), size.height.toInt())) {
            drawRect(paper)
            translate(page.origin.x - at.x, page.origin.y - at.y) { drawLayer(page.page) }
        }
        drawLayer(layer)
    }
}
