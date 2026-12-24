package com.ta3.downloader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ta3.downloader.LanShare

/** Nastavenia's card for sharing the downloads with the TV apps: the switch, the phone's name, the code and address. */
@Composable
fun LanShareCard() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(LanShare.isOn(context)) }
    var name by remember { mutableStateOf(LanShare.name(context)) }
    var code by remember { mutableStateOf(if (on) LanShare.code(context) else "") }
    val status by LanShare.status.collectAsState()
    val divider = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Text(
            "TELEVÍZOR", Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Zdieľať stiahnuté s TV", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(
                    "Televízory na tejto Wi-Fi uvidia stiahnuté epizódy a prehrajú ich, aj keď je telefón zamknutý. Kým je zapnuté, je v lište upozornenie.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp
                )
            }
            Switch(checked = on, onCheckedChange = {
                on = it
                if (it) code = LanShare.code(context)
                LanShare.setOn(context, it)
            })
        }
        AnimatedVisibility(on, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = divider)
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    OutlinedTextField(
                        value = name, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Názov telefónu na TV") },
                        onValueChange = { name = it.take(40); LanShare.setName(context, it) }
                    )
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = divider)
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Kód pre TV", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        Text(code.chunked(3).joinToString(" "), color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = 2.sp)
                        Text("Zadáva sa raz na každom televízore.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    }
                    TextButton(onClick = { code = LanShare.newCode(context) }) { Text("Nový kód", fontWeight = FontWeight.Bold) }
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = divider)
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Adresa", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    Text(
                        status.address ?: status.error ?: "Telefón nie je na Wi-Fi",
                        color = MaterialTheme.colorScheme.onBackground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}
