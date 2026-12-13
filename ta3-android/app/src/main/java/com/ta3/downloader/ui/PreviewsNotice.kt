package com.ta3.downloader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.player.OnlineVideo
import com.ta3.downloader.player.PlayerStage
import kotlinx.coroutines.delay

/** The first page is there and still before the notice comes. */
private const val AFTER_MS = 1_500L

/**
 * Tells everyone once that videos play by themselves and where to change it ([onSettings]): over the page, above the
 * bottom bar, until it is answered. Not while [allowed] is false (an open player). The small player stands above it.
 */
@Composable
internal fun PreviewsNotice(allowed: Boolean, onSettings: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(AFTER_MS); ready = true }
    val visible = ready && allowed && OnlineVideo.notice
    var height by remember { mutableStateOf(0.dp) }
    LaunchedEffect(visible) { if (visible) OnlineVideo.noticeShown(context) }
    LaunchedEffect(visible, height) {
        PlayerStage.raised.animateTo(if (visible) height else 0.dp, if (visible) Motion.enter() else Motion.leave())
    }
    Box(Modifier.fillMaxSize().padding(bottom = LocalBottomBar.current), contentAlignment = Alignment.BottomCenter) {
        // from behind the bottom bar, which is drawn over it
        AnimatedVisibility(visible, enter = slideInVertically(Motion.enter()) { it }, exit = slideOutVertically(Motion.leave()) { it }) {
            Column(
                Modifier.onSizeChanged { height = with(density) { it.height.toDp() } }.padding(8.dp).fillMaxWidth()
                    .shadow(6.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            ) {
                Row {
                    Text(
                        "Ukážky videí sa cez Wi-Fi prehrávajú samy. Cez mobilné dáta sú vypnuté.", Modifier.weight(1f).padding(start = 14.dp, top = 12.dp),
                        color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, lineHeight = 19.sp
                    )
                    IconButton(onClick = { OnlineVideo.noticeDone(context) }) {
                        Icon(Icons.Filled.Close, "Zavrieť oznam", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                TextButton(onClick = { OnlineVideo.noticeDone(context); onSettings() }, Modifier.align(Alignment.End).padding(end = 4.dp)) {
                    Text("Nastaviť", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
