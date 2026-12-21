package com.ta3.downloader.player

import com.ta3.downloader.ui.YtIcons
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
import androidx.media3.common.MediaItem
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

/** [about] with its first line left out when that is the channel's [name] again, which the title's row already says. */
internal fun lineAbout(about: String?, name: String): String? {
    if (about == null) return null
    val lines = about.split("\n")
    val rest = if (lines.first().trim().equals(name.trim(), ignoreCase = true)) lines.drop(1) else lines
    return rest.joinToString("  ").takeIf { it.isNotBlank() }
}

/** What is said about the video that plays. */
internal class WatchFacts(val item: MediaItem) {
    private val extras = item.mediaMetadata.extras
    val show = extras?.getString(Playback.EXTRA_SHOW).orEmpty()
    val channel = channelOf(show)
    private val onYouTube = com.ta3.downloader.ui.youTubeChannel(show)
    private val liveTv = com.ta3.downloader.LiveTv.channelOf(item.mediaId)
    val logo: Any? get() = liveTv?.logo ?: channel?.logo ?: onYouTube?.let { com.ta3.downloader.ui.ChannelPicture(it.channelUrl) } ?: pictureOfVideo() ?: ChannelLogos.fixedLogo(show)
    /** The picture of the video's own channel when it isn't one followed: what the list said, else what the look-up saw. */
    private fun pictureOfVideo(): Any? {
        extras?.getString(Playback.EXTRA_AVATAR)?.let { return com.ta3.downloader.ui.Avatar(com.ta3.downloader.YouTubeLists.larger(it)) }
        extras?.getString(Playback.EXTRA_CHANNEL_ID)?.let { return com.ta3.downloader.ui.ChannelPicture("https://www.youtube.com/channel/$it") }
        val up = com.ta3.downloader.YouTubeScraper.uploaderOf(Playback.addressOf(item)) ?: return null
        return up.avatar?.let { com.ta3.downloader.ui.Avatar(com.ta3.downloader.YouTubeLists.larger(it)) }
            ?: com.ta3.downloader.ui.ChannelPicture("https://www.youtube.com/channel/${up.id}")
    }
    val title = item.mediaMetadata.title?.toString().orEmpty()
    val about = extras?.getString(Playback.EXTRA_ABOUT)?.takeIf { it.isNotBlank() }
    val date = extras?.getString(Playback.EXTRA_WHEN).orEmpty().substringBefore(" ")
    val time = extras?.getString(Playback.EXTRA_WHEN).orEmpty().substringAfter(" ", "")
    val seconds = extras?.getInt(Playback.EXTRA_SECONDS) ?: 0
    val size = extras?.getLong(Playback.EXTRA_SIZE) ?: 0L
    val name = liveTv?.label ?: channel?.label ?: onYouTube?.displayName ?: item.mediaMetadata.subtitle?.toString()?.let(::readable)?.substringBefore(" · ").orEmpty()
    val showTitle = channel?.show(show)?.displayName?.takeIf { it != name }
    /** The grey rest of the line under the title. */
    val line = listOfNotNull(lineAbout(about, name) ?: com.ta3.downloader.ui.formatWhen(date, time).takeIf { date.isNotBlank() }, showTitle).joinToString("  ")
}

/**
 * What stands right under the picture, as on YouTube: the title, one line about the video (a tap on either opens [onAbout]),
 * and the channel with what can be done: subscribe, download, share, play on a TV, picture or sound alone.
 */
@Composable
internal fun WatchHeader(c: MediaController, s: PlayerSnapshot, onAbout: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val item = s.queue.getOrNull(s.current) ?: return
    val facts = remember(item) { WatchFacts(item) }
    val show = facts.show; val name = facts.name
    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 14.dp)) {
        Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Podrobnosti", onClick = onAbout).padding(horizontal = 12.dp)) {
            Text(
                facts.title, fontFamily = TitleFace, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp, color = Yt.Light,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Clip, modifier = Modifier.fillMaxWidth().fadesOut()
            )
            Row(Modifier.padding(top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = Yt.Light, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                Text(facts.line, fontSize = 13.sp, lineHeight = 18.sp, color = Yt.Grey, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip, modifier = Modifier.weight(1f).fadesOut())
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 1.dp, top = 6.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            // a video played from outside YouTube's lists learns its channel from the look-up, which lands a moment later
            val logo by androidx.compose.runtime.produceState(facts.logo, item) {
                var tries = 0
                while (value == null && tries++ < 60) { kotlinx.coroutines.delay(250); value = facts.logo }
            }
            ChannelCircle(logo, name, null, 32.dp)
            Spacer(Modifier.width(8.dp))
            val changed by Subscriptions.changes.collectAsState()
            val sub = remember(show) { Subscriptions.of(show) }
            val subscribed = remember(sub, changed) { sub != null && Subscriptions.isSubscribed(context, sub) }
            if (sub != null) SubscribePill(subscribed) { Subscriptions.set(context, sub, !subscribed) }
            // 41 dp from one to the next, up to the right edge
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                VideoAudioButton(s.picture, {}, small = true)
                PlayerDownloadButton(c, item, {})
                val online = remember(item.mediaId, item.localConfiguration?.uri?.scheme) { Playback.downloadOf(item) }
                if (online != null) GlassIcon(YtIcons.Share, "Zdieľať", size = 41.dp) { scope.launch { shareVideo(context, Playback.episodeOf(item)) } }
                TvButton(item, {}, 41.dp)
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
