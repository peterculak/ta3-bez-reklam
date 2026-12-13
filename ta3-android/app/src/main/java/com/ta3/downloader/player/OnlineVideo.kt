package com.ta3.downloader.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.AppSettings
import com.ta3.downloader.DownloadedFile
import java.io.File

/** Whether an episode downloaded as sound gets its video from the internet when it is opened: the user's choice, for each kind of network. */
object OnlineVideo {
    /** The network now is paid for by the megabyte. */
    var metered by mutableStateOf(false)
        private set
    private var onWifi by mutableStateOf(true)
    private var onMobile by mutableStateOf(false)

    val allowed get() = if (metered) onMobile else onWifi

    fun start(context: Context) {
        val s = AppSettings(context)
        onWifi = s.onlineVideoOnWifi
        onMobile = s.onlineVideoOnMobile
        val m = context.getSystemService(ConnectivityManager::class.java)
        metered = m.isActiveNetworkMetered
        m.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) {
                metered = !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            }
        })
    }

    @Composable
    fun SettingsCard() {
        val s = AppSettings(LocalContext.current)
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text("Video k stiahnutému zvuku", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text("Epizóda stiahnutá ako zvuk sa prehrá s videom z internetu. V Stiahnutých hrá len zvuk.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Choice("Cez Wi-Fi", onWifi) { onWifi = it; s.onlineVideoOnWifi = it }
                Choice("Cez mobilné dáta", onMobile) { onMobile = it; s.onlineVideoOnMobile = it }
            }
        }
    }

    @Composable
    private fun Choice(text: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = MaterialTheme.colorScheme.onBackground, fontSize = 15.sp)
        Switch(checked = on, onCheckedChange = set)
    }
}

/** On a picture that comes from the internet although the episode is downloaded: only its sound is. */
@Composable
internal fun OnlineLabel(modifier: Modifier) = PictureLabel(androidx.compose.material.icons.Icons.Filled.Wifi, "Video online", modifier)

/** The file holds the picture too, not only the sound. */
internal fun DownloadedFile.isVideo() = localPath.endsWith(".mp4", ignoreCase = true) && File(localPath).exists()
