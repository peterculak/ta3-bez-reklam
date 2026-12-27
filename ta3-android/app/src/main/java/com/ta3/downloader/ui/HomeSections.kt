package com.ta3.downloader.ui

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.AppSettings
import com.ta3.downloader.ChannelLogos
import com.ta3.downloader.Episode
import com.ta3.downloader.R
import com.ta3.downloader.Tab
import com.ta3.downloader.YouTubeScraper
import com.ta3.downloader.feedAt

/** What Home shows, chosen in Nastavenia. A channel goes by its [Tab]'s name. */
object HomeSections {
    const val CONTINUE = "continue"
    const val LIVE = "live"
    const val DOWNLOADS = "downloads"
    const val SHORT = "short"
    /** What YouTube recommends, and its Shorts, among the rest. */
    const val TIPS = "ytTips"
    const val SHORTS = "ytShorts"
    /** Shorter than this is a short show (Šport, Najlepšie počasie). */
    private const val SHORT_SECONDS = 10 * 60

    /** What was taken off. Kept so, and not what is on, so that a channel the app gets later is there by itself. */
    var hidden by mutableStateOf<Set<String>>(emptySet())
        private set

    /** That YouTube is on Home too, and that this is where to choose; who has changed anything here knows. */
    internal val notice = OnceNotice({ AppSettings(it).homeNoticeShown }, { c, n -> AppSettings(c).homeNoticeShown = n })
    /** Nastavenia is to scroll to this card, open it and light it up, once. */
    var reveal by mutableStateOf(false)

    fun start(context: Context) {
        hidden = AppSettings(context).homeHidden
        notice.start(context)
        if (hidden.isNotEmpty() && notice.due) notice.done(context)
    }

    private fun changed(context: Context) {
        AppSettings(context).homeHidden = hidden
        if (notice.due) notice.done(context)
    }

    fun show(context: Context, what: String, on: Boolean) {
        hidden = if (on) hidden - what else hidden + what
        changed(context)
    }

    /** Every channel off or on at once: the quick way to only one or two of them. */
    private fun showAll(context: Context, channels: List<Tab>, on: Boolean) {
        val names = channels.map { it.name }.toSet()
        hidden = if (on) hidden - names else hidden + names
        changed(context)
    }

    /** A short show of a TV channel; one whose length isn't known counts as long, and YouTube's videos have no such rule. */
    internal fun isShort(e: Episode) = e.durationSeconds in 1 until SHORT_SECONDS && !YouTubeScraper.isVideoUrl(e.url)

    /** Nastavenia's card: a switch for everything Home can have. Folded until it is tapped. */
    @Composable
    fun SettingsCard(channels: List<Tab>) {
        val signedIn by com.ta3.downloader.YouTubeAccount.isSignedIn.collectAsState()
        var open by rememberSaveable { mutableStateOf(reveal) }
        if (reveal && !open) open = true
        val parts = listOf(CONTINUE to "Pokračovať", LIVE to "Naživo", DOWNLOADS to "Stiahnuté", SHORT to "Krátke relácie") + if (signedIn) listOf(TIPS to "Odporúčané z YouTube", SHORTS to "Shorts") else emptyList()
        val off = parts.filter { it.first in hidden }.map { it.second } + channels.filter { it.name in hidden }.map(::channelName)
        val lit = remember { Animatable(0f) }
        LaunchedEffect(reveal) {
            if (!reveal) return@LaunchedEffect
            try { lit.animateTo(1f, Motion.ground()); delay(LIT_MS) } finally { reveal = false }
        }
        LaunchedEffect(reveal) { if (!reveal) lit.animateTo(0f, Motion.ground()) }
        val light = MaterialTheme.colorScheme.onSurface
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Row(Modifier.fillMaxWidth().drawBehind { if (lit.value > 0f) drawRect(light, alpha = 0.22f * lit.value) }.clickable { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Čo je na Domove", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
                    Text(
                        if (off.isEmpty()) "Všetky časti a kanály" else "Vypnuté: ${off.joinToString(", ")}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                val turn by animateFloatAsState(if (open) 180f else 0f, Motion.change(), label = "arrow")
                Icon(Icons.Default.KeyboardArrowDown, if (open) "Zbaliť" else "Rozbaliť", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.graphicsLayer { rotationZ = turn })
            }
            // led here, it is open already as the page comes
            AnimatedVisibility(open, enter = if (reveal) EnterTransition.None else fadeIn() + expandVertically()) {
                Column(Modifier.padding(bottom = 8.dp)) {
                    Line()
                    Choice(CONTINUE, "Pokračovať", "Čo ste začali pozerať")
                    Choice(LIVE, "Naživo", "Čo práve ide v televízii")
                    Choice(DOWNLOADS, "Stiahnuté", "Stiahnuté epizódy medzi ostatnými")
                    Choice(SHORT, "Krátke relácie", "Do 10 minút, napríklad Šport a Najlepšie počasie")
                    if (signedIn && Tab.YOUTUBE.name !in hidden) {
                        Choice(TIPS, "Odporúčané z YouTube", "Videá z vašej domovskej stránky YouTube medzi ostatnými")
                        Choice(SHORTS, "Shorts", "Krátke videá z YouTube")
                    }
                    Line()
                    val context = LocalContext.current
                    val none = channels.all { it.name in hidden }
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Kanály", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        androidx.compose.material3.TextButton(onClick = { showAll(context, channels, on = none) }) { Text(if (none) "Zapnúť všetky" else "Vypnúť všetky", fontSize = 13.sp) }
                    }
                    channels.forEach { tab ->
                        Choice(tab.name, channelName(tab), when {
                            tab == Tab.YOUTUBE -> if (signedIn) (if (channels.all { it == tab || it.name in hidden }) "Vaša domovská stránka YouTube" else "Videá z vašich odberov") else "Videá z odberov, po prihlásení na YouTube"
                            feedAt(tab) != null -> null
                            else -> "Záložka hore a stiahnuté"
                        }, logo = { ChannelCircle(logoOf(tab), channelName(tab), null, 32.dp) })
                    }
                }
            }
        }
    }

    private fun logoOf(tab: Tab): Any? = when (tab) {
        Tab.YOUTUBE -> R.drawable.logo_youtube
        Tab.JOJ -> R.drawable.logo_joj
        Tab.JOJ24 -> R.drawable.logo_joj24
        Tab.TA3_ARCHIVE -> R.drawable.logo_ta3
        Tab.PREHRAJ -> R.drawable.logo_prehraj
        Tab.TYZDEN -> ChannelLogos.TYZDEN
        else -> com.ta3.downloader.channelAt(tab)?.logo
    }

    @Composable
    private fun Line() = HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

    @Composable
    private fun Choice(what: String, title: String, about: String?, logo: (@Composable () -> Unit)? = null) {
        val context = LocalContext.current
        val on = what !in hidden
        Row(
            Modifier.fillMaxWidth().toggleable(on, role = Role.Switch) { show(context, what, it) }.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (logo != null) { logo(); Spacer(Modifier.width(12.dp)) }
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(title, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
                if (about != null) Text(about, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 16.sp)
            }
            Switch(checked = on, onCheckedChange = null)
        }
    }
}

/** How long the card stays lit. */
private const val LIT_MS = 900L

/** Home with everything switched off. */
@Composable
internal fun NothingOnHome(onSettings: () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally
) {
    Text("Domov je prázdny", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Yt.Light, textAlign = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    Text("Čo na ňom má byť, si vyberiete v Nastaveniach v časti Čo je na Domove.", fontSize = 14.sp, lineHeight = 20.sp, color = Yt.Grey, textAlign = TextAlign.Center)
    Spacer(Modifier.height(24.dp))
    PillButton("Otvoriť Nastavenia", onClick = onSettings)
}
