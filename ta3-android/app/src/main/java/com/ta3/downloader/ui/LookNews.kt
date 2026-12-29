package com.ta3.downloader.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.AppSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Tells once that there is a glass theme, to those who don't have it on. */
internal object LookNews {
    val notice = OnceNotice({ AppSettings(it).lookNoticeShown }, { c, n -> AppSettings(c).lookNoticeShown = n })
    /** The sheet has just been answered: a notice says where the theme is changed. */
    var after by mutableStateOf(false)
    /** The notice led to the switch: it lights up. */
    var reveal by mutableStateOf(false)
}

/** The sheet about the glass theme, with a piece of it to see; it comes by itself once the first page is still and [allowed]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LookNewsHost(allowed: Boolean) {
    if (!LookNews.notice.due) return
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(allowed) { if (allowed && !open) { delay(1_500); open = true } }
    if (!open) return
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun close() { LookNews.after = true; LookNews.notice.done(context) }
    fun answer(glass: Boolean) {
        scope.launch { sheet.hide() }.invokeOnCompletion { close(); if (glass) Look.choose(context, AppLook.GLASS) }
    }
    LaunchedEffect(Unit) { LookNews.notice.seen(context) }
    YtSheet(::close, sheet) {
        SheetTitle("Novinka: vzhľad Sklo")
        GlassPiece(Modifier.fillMaxWidth().padding(horizontal = 17.dp).height(190.dp))
        Text(
            "Lišty, tlačidlá a ponuky sú zo skla a obsah pod nimi presvitá. Spodná lišta sa pri posúvaní zbalí a potom schová, aby bolo viac miesta na videá.",
            fontSize = 15.sp, lineHeight = 21.sp, color = Yt.Light, modifier = Modifier.padding(start = 17.dp, end = 17.dp, top = 16.dp)
        )
        Text("Vzhľad si kedykoľvek prepnete tu: Vy → ozubené koliesko hore → Vzhľad.", fontSize = 13.sp, lineHeight = 18.sp, color = Yt.Grey, modifier = Modifier.padding(start = 17.dp, end = 17.dp, top = 8.dp, bottom = 16.dp))
        PillButton("Zapnúť Sklo", Modifier.padding(horizontal = 17.dp)) { answer(true) }
        Text(
            "Nechať klasický", fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Yt.Light, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 17.dp, vertical = 8.dp).clip(RoundedCornerShape(20.dp)).clickable { answer(false) }.padding(vertical = 10.dp)
        )
    }
}

private val Cards = listOf(
    Color(0xFF1565C0) to Color(0xFF4FC3F7), Color(0xFFC62828) to Color(0xFFFF8A65), Color(0xFF2E7D32) to Color(0xFFAED581),
    Color(0xFF6A1B9A) to Color(0xFFF06292), Color(0xFFEF6C00) to Color(0xFFFFD54F)
)

/** Coloured cards going by under a glass bar as the app's own. */
@Composable
private fun GlassPiece(modifier: Modifier) = Box(modifier.clip(RoundedCornerShape(20.dp)).background(Yt.Page)) {
    val under = rememberBackdrop()
    val way by rememberInfiniteTransition(label = "cards").animateFloat(0f, 1f, infiniteRepeatable(tween(14_000, easing = LinearEasing)), label = "way")
    Box(Modifier.fillMaxSize().underGlass(under).drawBehind {
        drawRect(Yt.Page)
        val gap = 12.dp.toPx(); val high = 84.dp.toPx(); val step = high + gap
        val gone = way * Cards.size * step
        for (i in 0..Cards.size + 2) {
            val y = i * step - gone + gap
            if (y > size.height || y + high < 0f) continue
            val (a, b) = Cards[i % Cards.size]
            drawRoundRect(Brush.linearGradient(listOf(a, b), Offset(0f, y), Offset(size.width, y + high)), Offset(gap, y), Size(size.width - 2 * gap, high), CornerRadius(14.dp.toPx()))
            drawRoundRect(Color.White, Offset(gap * 2, y + high * .56f), Size(size.width * .5f, 9.dp.toPx()), CornerRadius(5.dp.toPx()), alpha = .9f)
            drawRoundRect(Color.White, Offset(gap * 2, y + high * .76f), Size(size.width * .3f, 7.dp.toPx()), CornerRadius(4.dp.toPx()), alpha = .55f)
        }
    })
    Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp, vertical = 16.dp).fillMaxWidth().height(60.dp)) {
        StillGlass(under, Modifier.matchParentSize())
        Row(Modifier.fillMaxSize().padding(horizontal = 5.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            listOf(YtIcons.HomeOn, YtIcons.ShortsOn, YtIcons.Download, YtIcons.Person).forEachIndexed { i, icon ->
                Box(Modifier.weight(1f).height(50.dp).then(if (i == 0) Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.32f)) else Modifier), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = if (i == 0) Color(0xFF1E9BFF) else Color.White, modifier = Modifier.size(25.dp))
                }
            }
        }
    }
}
