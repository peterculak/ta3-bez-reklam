package com.ta3.downloader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.AppSettings
import com.ta3.downloader.CutAi

/** Nastavenia's card for cutting recordings: without asking, and the AI, which has to be downloaded. */
@Composable
fun CutCard() {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    var auto by remember { mutableStateOf(settings.autoCut) }
    val state by CutAi.state.collectAsState()
    val unable = remember { CutAi.unable(context) }
    var said by remember { mutableStateOf<String?>(null) }
    val ai = state !is CutAi.State.Off
    @Composable
    fun Line(title: String, text: String, on: Boolean, able: Boolean, set: (Boolean) -> Unit) = Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
        Switch(checked = on, onCheckedChange = set, enabled = able)
    }
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Text(
            "STRIHANIE NAHRÁVOK", Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp
        )
        Line("Strihať bez pýtania", "Keď dvakrát po sebe necháte navrhnutý strih, ďalšie časti relácie sa orežú samy. Celá nahrávka ostane 7 dní.", auto, true) { auto = it; settings.autoCut = it }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
        Line(
            "Hľadať strih pomocou AI",
            said ?: unable ?: when (val s = state) {
                is CutAi.State.Coming -> if (s.waits) "Čaká na Wi-Fi (${(s.share * 100).toInt()} %)" else "Sťahuje sa, ${(s.share * 100).toInt()} % z 2,5 GB"
                CutAi.State.Ready -> "Pripravené. Pracuje hneď po skončení nahrávky. Vypnutím uvoľníte asi 3,4 GB."
                else -> "Nájde začiatok a koniec relácie priamo v telefóne, zadarmo. Cez Wi-Fi stiahne 2,5 GB, zaberie asi 3,4 GB."
            }, ai, unable == null || ai
        ) { said = CutAi.set(context, it) }
        AnimatedVisibility(state is CutAi.State.Coming) {
            val share = (state as? CutAi.State.Coming)?.share ?: 1f
            LinearProgressIndicator({ share }, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp))
        }
    }
}
