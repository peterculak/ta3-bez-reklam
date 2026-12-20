package com.ta3.downloader.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.AppSettings
import com.ta3.downloader.DownloadedFile
import com.ta3.downloader.ui.Motion
import kotlinx.coroutines.delay
import java.io.File

/**
 * What the app may play from the internet without being asked to, for each kind of network, as the user chose:
 * [previews], the videos that play by themselves, and [allowed], the video of an episode downloaded as sound.
 */
object OnlineVideo {
    /** The network now is paid for by the megabyte. */
    var metered by mutableStateOf(false)
        private set
    /** The network now reaches the internet. */
    var connected by mutableStateOf(true)
        private set
    private var onWifi by mutableStateOf(true)
    private var onMobile by mutableStateOf(false)
    private var previewsOnWifi by mutableStateOf(true)
    private var previewsOnMobile by mutableStateOf(false)

    /** An episode downloaded as sound gets its video when it is opened. */
    val allowed get() = if (metered) onMobile else onWifi
    /** Videos that aren't downloaded play by themselves, in the cards and on top of a channel. */
    val previews get() = if (metered) previewsOnMobile else previewsOnWifi

    /** Whether the video of an episode, with its download if it has one, may play or be looked into without being asked for. */
    internal fun mayShow(file: DownloadedFile?) = file?.isVideo() == true || previews && (file == null || allowed)

    /** The app still has to tell that they do, and where to change it. */
    var notice by mutableStateOf(false)
        private set
    private var noticeCounted = false
    /** Nastavenia is to scroll to [previews]' switches and light them up, once. */
    var reveal by mutableStateOf(false)

    fun start(context: Context) {
        val s = AppSettings(context)
        onWifi = s.onlineVideoOnWifi
        onMobile = s.onlineVideoOnMobile
        previewsOnWifi = s.previewsOnWifi
        previewsOnMobile = s.previewsOnMobile
        notice = s.previewsNoticeShown < NOTICE_TIMES
        val m = context.getSystemService(ConnectivityManager::class.java)
        metered = m.isActiveNetworkMetered
        connected = m.activeNetwork != null
        m.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) {
                metered = !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                connected = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }
            override fun onLost(network: Network) { connected = false }
        })
    }

    /** It is on the screen: counted once for each run of the app. */
    fun noticeShown(context: Context) {
        if (noticeCounted || !notice) return
        noticeCounted = true
        AppSettings(context).previewsNoticeShown++
    }

    /** Answered, or the switches were found without it: it never comes back. */
    fun noticeDone(context: Context) {
        notice = false
        AppSettings(context).previewsNoticeShown = AppSettings.PREVIEWS_NOTICE_DONE
    }

    @Composable
    fun SettingsCard() {
        val context = LocalContext.current
        val s = AppSettings(context)
        val lit = remember { Animatable(0f) }
        LaunchedEffect(reveal) {
            if (!reveal) return@LaunchedEffect
            try {
                lit.animateTo(1f, Motion.ground())
                delay(LIT_MS)
            } finally { reveal = false }
        }
        // apart from the above, which ends as soon as it has put [reveal] out
        LaunchedEffect(reveal) { if (!reveal) lit.animateTo(0f, Motion.ground()) }
        val light = MaterialTheme.colorScheme.primary
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Text(
                "VIDEO Z INTERNETU", Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp
            )
            Choices(
                "Ukážky videí", "Videá, ktoré nie sú stiahnuté, sa v zozname epizód a na stránke kanála prehrávajú samy. Stiahnuté sa spustia hneď po otvorení. Cez mobilné dáta sa tým minie viac dát.",
                previewsOnWifi, { previewsOnWifi = it; s.previewsOnWifi = it; noticeDone(context) },
                previewsOnMobile, { previewsOnMobile = it; s.previewsOnMobile = it; noticeDone(context) },
                Modifier.drawBehind { if (lit.value > 0f) drawRect(light, alpha = 0.22f * lit.value) }
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            var rise by remember { mutableStateOf(s.previewsRise) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Otvoriť ukážku vo väčšom prehrávači", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("Ukážka na Domove sa po 11 sekundách sama presunie do prehrávača nad zoznamom.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                }
                Switch(checked = rise, onCheckedChange = { rise = it; s.previewsRise = it })
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            Choices(
                "Video k stiahnutému zvuku", "Epizóda stiahnutá ako zvuk sa prehrá s videom z internetu, aj v Stiahnutých.",
                onWifi, { onWifi = it; s.onlineVideoOnWifi = it },
                onMobile, { onMobile = it; s.onlineVideoOnMobile = it }
            )
        }
    }

    @Composable
    private fun Choices(title: String, about: String, wifi: Boolean, setWifi: (Boolean) -> Unit, mobile: Boolean, setMobile: (Boolean) -> Unit, modifier: Modifier = Modifier) =
        Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(title, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(about, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            Choice("Cez Wi-Fi", wifi, setWifi)
            Choice("Cez mobilné dáta", mobile, setMobile)
        }

    @Composable
    private fun Choice(text: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = MaterialTheme.colorScheme.onBackground, fontSize = 15.sp)
        Switch(checked = on, onCheckedChange = set)
    }
}

/** In how many runs of the app the notice comes if it isn't answered. */
private const val NOTICE_TIMES = 3
/** How long the switches the notice led to stay lit. */
private const val LIT_MS = 900L

/** The file holds the picture too, not only the sound. */
internal fun DownloadedFile.isVideo() = localPath.endsWith(".mp4", ignoreCase = true) && File(localPath).exists()
