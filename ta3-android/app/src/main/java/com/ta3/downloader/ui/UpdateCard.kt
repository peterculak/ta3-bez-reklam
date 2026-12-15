package com.ta3.downloader.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.*
import com.ta3.downloader.player.PlaybackService
import com.ta3.downloader.player.Tv
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long Android may take over its window before the app offers to open it again. Play Protect scanning an update can take the better part of a minute; offering "try again" sooner would abandon the session mid-scan and restart it. */
private const val UNANSWERED_MS = 90_000L

/** What an update has to wait for now, as the end of "Počká, kým sa skončí …"; null: it can go in. */
@Composable
internal fun updateWaitsFor(): String? {
    val playing by PlaybackService.playing.collectAsState()
    val downloads by DownloadStateTracker.activeDownloads.collectAsState()
    return when {
        playing || Tv.device != null || Tv.connecting -> "prehrávanie"
        downloads.values.any { it.running } -> "sťahovanie"
        else -> null
    }
}

/** Settings card, the first one: the version, the update with its button, and whether it happens by itself. */
@Composable
fun UpdateCard() {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    var autoUpdate by remember { mutableStateOf(settings.autoUpdateEnabled) }
    val status by UpdateManager.status.collectAsState()
    val waits = updateWaitsFor()
    val scope = rememberCoroutineScope()
    var unanswered by remember { mutableStateOf(false) }
    LaunchedEffect(status) { unanswered = false; if (status is UpdateStatus.Installing) { delay(UNANSWERED_MS); unanswered = true } }

    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text("Verzia aplikácie ${UpdateManager.installedVersionName()}", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                val s = status
                val has = s is UpdateStatus.Available || s is UpdateStatus.Ready
                val text = when (s) {
                    UpdateStatus.Idle -> settings.lastUpdateCheckMs.let {
                        if (it == 0L) "Posledná kontrola: zatiaľ nebola"
                        else "Posledná kontrola: " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(it))
                    }
                    UpdateStatus.Checking -> "Hľadám novú verziu…"
                    UpdateStatus.UpToDate -> "Máš najnovšiu verziu."
                    is UpdateStatus.Available -> "Nová verzia ${s.info.versionName}" + if (s.info.sizeBytes > 0) " (${s.info.sizeBytes / 1_000_000} MB)" else ""
                    is UpdateStatus.Downloading -> "Sťahujem verziu ${s.info.versionName}… ${s.percent} %"
                    is UpdateStatus.Ready -> updateNotice(s)?.text
                        ?: if (autoUpdate) "Verzia ${s.versionName} je stiahnutá. Nainštaluje sa sama, keď aplikáciu nebudeš používať." else "Verzia ${s.versionName} je stiahnutá."
                    is UpdateStatus.Installing -> if (unanswered) "Android čaká na potvrdenie inštalácie." else "Inštalujem verziu ${s.versionName}…"
                    is UpdateStatus.Error -> s.message
                }
                Text(
                    if (has && waits != null) "$text\nPočká, kým sa skončí $waits." else text,
                    Modifier.animateContentSize(Motion.move()), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp
                )
                Spacer(Modifier.height(10.dp))
                val busy = s is UpdateStatus.Checking || s is UpdateStatus.Downloading || s is UpdateStatus.Installing && !unanswered
                if (has || s is UpdateStatus.Installing) Button(
                    onClick = { UpdateManager.updateNow(context) }, enabled = !busy && waits == null, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)
                ) { Text(if (s is UpdateStatus.Installing) "Skúsiť znova" else updateNotice(s)?.button ?: "Aktualizovať") }
                else OutlinedButton(
                    onClick = { scope.launch { UpdateManager.checkForUpdate(context) } }, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)
                ) { Text("Skontrolovať aktualizácie") }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Automatické aktualizácie", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("Nová verzia sa stiahne cez Wi-Fi a nainštaluje, keď aplikáciu nepoužívaš. Prehrávanie ani sťahovanie nikdy nepreruší.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 17.sp)
                }
                Switch(checked = autoUpdate, onCheckedChange = {
                    autoUpdate = it
                    settings.autoUpdateEnabled = it
                    UpdateWorker.sync(context)
                    if (it) UpdateWorker.runNow(context)
                })
            }
        }
    }
}
