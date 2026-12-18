package com.ta3.downloader.player

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import com.ta3.downloader.ChannelLogos
import com.ta3.downloader.Subscriptions
import com.ta3.downloader.channelOf
import com.ta3.downloader.ui.ChannelCircle
import com.ta3.downloader.ui.GlassIcon
import com.ta3.downloader.ui.Motion
import com.ta3.downloader.ui.Yt
import com.ta3.downloader.ui.shareVideo
import kotlinx.coroutines.launch

/** The narrow bold face of YouTube's titles; the phone's own. */
internal val TitleFace = FontFamily(Font(DeviceFontFamilyName("sans-serif-condensed"), weight = FontWeight.Bold))

/** A line too long for its room fades out at the end instead of being cut. */
private fun Modifier.fadesOut() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = size.width - 40.dp.toPx(), endX = size.width), blendMode = BlendMode.DstIn)
}

/**
 * What stands right under the picture, as on YouTube: the title, one line about the video ("viac" opens both up), and
 * the channel with what can be done: subscribe, download, share, play on a TV, picture or sound alone.
 */
@Composable
internal fun WatchHeader(c: MediaController, s: PlayerSnapshot) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val item = s.queue.getOrNull(s.current) ?: return
    val extras = item.mediaMetadata.extras
    val show = extras?.getString(Playback.EXTRA_SHOW).orEmpty()
    val channel = remember(show) { channelOf(show) }
    val about = extras?.getString(Playback.EXTRA_ABOUT)?.takeIf { it.isNotBlank() } ?: extras?.getString(Playback.EXTRA_WHEN)?.takeIf { it.isNotBlank() }?.let(::readable)
    val showTitle = remember(show) { channel?.show(show)?.displayName }
    val name = channel?.label ?: item.mediaMetadata.subtitle?.toString()?.let(::readable)?.substringBefore(" · ").orEmpty()
    var whole by remember(item.mediaId) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp).animateContentSize(Motion.move())) {
        Column(Modifier.fillMaxWidth().clickable { whole = !whole }.padding(horizontal = 12.dp)) {
            Text(
                item.mediaMetadata.title?.toString().orEmpty(), fontFamily = TitleFace, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp, color = Yt.Light,
                maxLines = if (whole) Int.MAX_VALUE else 1, softWrap = whole, overflow = TextOverflow.Clip,
                modifier = Modifier.fillMaxWidth().then(if (whole) Modifier else Modifier.fadesOut())
            )
            Row(Modifier.padding(top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                Text(listOfNotNull(about, showTitle?.takeIf { it != name }).joinToString("  "), fontSize = 13.sp, lineHeight = 18.sp, color = Yt.Grey, maxLines = if (whole) 3 else 1,
                    softWrap = whole, overflow = TextOverflow.Clip, modifier = Modifier.weight(1f).then(if (whole) Modifier else Modifier.fadesOut()))
                Text(if (whole) "menej" else "viac", fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 1)
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelCircle(channel?.logo ?: ChannelLogos.fixedLogo(show), name, null, 32.dp)
            Spacer(Modifier.width(8.dp))
            val changed by Subscriptions.changes.collectAsState()
            val sub = remember(show) { Subscriptions.of(show) }
            val subscribed = remember(sub, changed) { sub != null && Subscriptions.isSubscribed(context, sub) }
            if (sub != null) SubscribePill(subscribed) { Subscriptions.set(context, sub, !subscribed) }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                VideoAudioButton(s.picture, {}, small = true)
                PlayerDownloadButton(c, item, {})
                val online = remember(item.mediaId, item.localConfiguration?.uri?.scheme) { Playback.downloadOf(item) }
                if (online != null) GlassIcon(Icons.Outlined.Share, "Zdieľať") { scope.launch { shareVideo(context, Playback.episodeOf(item)) } }
                TvButton(item) {}
            }
        }
    }
}

/** YouTube's: white until subscribed, then quiet glass. */
@Composable
internal fun SubscribePill(on: Boolean, onClick: () -> Unit) {
    val ground by androidx.compose.animation.animateColorAsState(if (on) Yt.Glass else Yt.Light, Motion.change(), label = "subscribe")
    val ink by androidx.compose.animation.animateColorAsState(if (on) Yt.Light else Yt.Page, Motion.change(), label = "subscribe text")
    Box(Modifier.height(34.dp).clip(RoundedCornerShape(50)).background(ground).clickable(onClick = onClick).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Text(if (on) "Odoberané" else "Odoberať", color = ink, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
