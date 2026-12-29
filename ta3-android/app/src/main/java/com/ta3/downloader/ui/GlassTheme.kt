package com.ta3.downloader.ui

import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.AppSettings
import com.ta3.downloader.ui.glass.Glass
import com.ta3.downloader.ui.glass.LocalGlass

/*
 * The glass theme. Only the shared pieces (bottom bar, header, ⋯ menu) ask [Look] which one is on; pages never do.
 */

enum class AppLook(val label: String) { CLASSIC("Klasický"), GLASS("Sklo") }

/** The chosen theme; changing it redraws the app at once. */
object Look {
    var now by mutableStateOf(AppLook.CLASSIC)
        private set
    val glass get() = now == AppLook.GLASS

    fun start(context: Context) {
        now = AppSettings(context).look
        LookNews.notice.start(context)
        if (glass) LookNews.notice.done(context)   // found without being told
    }
    fun choose(context: Context, look: AppLook) { now = look; AppSettings(context).look = look; LookNews.notice.done(context) }
}

/** How much of a page's end lies under the floating tabs: lists end that much later. None in the classic theme. */
val LocalUnderTabs = compositionLocalOf { 0.dp }

/** Under the bottom bar, as in Fotky. */
internal val BarGap = 21.dp

/** A still pill of Fotky's glass over [b]'s page, as large as what it lies in. */
@Composable
internal fun StillGlass(b: Backdrop, modifier: Modifier = Modifier) = CompositionLocalProvider(LocalGlass provides b) {
    Box(modifier) { Glass(null, { 0f }, { 0f }, 75f, { Offset.Zero }) }
}

/** How far below a header its band goes on, fading. */
internal val BandFade = 18.dp

/** The band behind a glass header: the page out of focus and darker, both fading away downwards instead of ending in a line. */
internal fun Modifier.glassBand(b: Backdrop): Modifier = composed {
    val layer = rememberGraphicsLayer()   // [b] blurs its copy already
    drawBehind {
        if (Build.VERSION.SDK_INT >= 31) {
            // worked out here: inside record, density leads back to itself without end
            val solid = (1f - BandFade.toPx() / size.height).coerceIn(0f, 1f)
            layer.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
            b.blurred.record(size = IntSize(size.width.toInt(), size.height.toInt())) { drawRect(Yt.Page); drawLayer(b.page) }
            layer.record(size = IntSize(size.width.toInt(), size.height.toInt())) {
                drawLayer(b.blurred)
                drawRect(Brush.verticalGradient(0f to Yt.Page.copy(alpha = .8f), 1f to Yt.Page.copy(alpha = .6f)))
                drawRect(Brush.verticalGradient(solid to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
            }
            drawLayer(layer)
        } else drawRect(Brush.verticalGradient(0.6f to Yt.Page.copy(alpha = .96f), 1f to Color.Transparent))
    }
}

/** Nastavenia: which theme. */
@Composable
internal fun LookCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lit = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(LookNews.reveal) {
        if (LookNews.reveal) try { lit.animateTo(1f, Motion.ground()); kotlinx.coroutines.delay(2_000) } finally { LookNews.reveal = false }
        else lit.animateTo(0f, Motion.ground())
    }
    val light = MaterialTheme.colorScheme.primary
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.drawBehind { if (lit.value > 0f) drawRect(light, alpha = 0.22f * lit.value) }.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Vzhľad", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text("Lišty a ponuky aplikácie", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(Yt.Glass).padding(3.dp)) {
                for (look in AppLook.entries) {
                    val on = Look.now == look
                    Text(
                        look.label, color = if (on) Yt.Page else Yt.Light, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Yt.Light else Color.Transparent)
                            .clickable { Look.choose(context, look) }.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}
