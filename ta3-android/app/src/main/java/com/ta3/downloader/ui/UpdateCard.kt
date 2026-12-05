package com.ta3.downloader.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import kotlinx.coroutines.launch

/** Settings card: installed version, auto-update toggle and a manual check / install button. */
@Composable
fun UpdateCard() {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    var autoUpdate by remember { mutableStateOf(settings.autoUpdateEnabled) }
    val status by UpdateManager.status.collectAsState()
    val scope = rememberCoroutineScope()

    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Verzia aplikácie", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("${UpdateManager.installedVersionName()} (${UpdateManager.installedVersionCode()})", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Automatické aktualizácie", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("Kontrola raz za 24 hodín, sťahuje a inštaluje nové verzie z GitHubu. Dáta a stiahnuté epizódy zostanú zachované.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                }
                Switch(checked = autoUpdate, onCheckedChange = {
                    autoUpdate = it
                    settings.autoUpdateEnabled = it
                    UpdateWorker.sync(context)
                    if (it) UpdateWorker.runNow(context)
                })
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                val text = when (val s = status) {
                    UpdateStatus.Idle -> settings.lastUpdateCheckMs.let {
                        if (it == 0L) "Posledná kontrola: zatiaľ nebola"
                        else "Posledná kontrola: " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(it))
                    }
                    UpdateStatus.Checking -> "Kontrolujem…"
                    UpdateStatus.UpToDate -> "Máte najnovšiu verziu"
                    is UpdateStatus.Available -> "Dostupná verzia ${s.info.versionName}"
                    is UpdateStatus.Downloading -> "Sťahujem ${s.info.versionName}… ${s.percent}%"
                    is UpdateStatus.Installing -> "Inštalujem ${s.info.versionName}…"
                    is UpdateStatus.NeedsPermission -> "Povoľte tejto aplikácii inštalovať aktualizácie (jednorazovo) a skúste znova"
                    is UpdateStatus.Error -> s.message
                }
                Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                val busy = status is UpdateStatus.Checking || status is UpdateStatus.Downloading || status is UpdateStatus.Installing
                when (val s = status) {
                    is UpdateStatus.NeedsPermission -> Button(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }, modifier = Modifier.fillMaxWidth()) { Text("Povoliť inštaláciu") }
                    is UpdateStatus.Available -> Button(onClick = {
                        scope.launch { UpdateManager.downloadAndInstall(context, s.info) }
                    }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Nainštalovať ${s.info.versionName}") }
                    else -> OutlinedButton(onClick = {
                        scope.launch { UpdateManager.checkForUpdate(context) }
                    }, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) { Text("Skontrolovať aktualizácie") }
                }
            }
        }
    }
}
