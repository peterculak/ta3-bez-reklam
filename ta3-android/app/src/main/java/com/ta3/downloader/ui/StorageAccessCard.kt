package com.ta3.downloader.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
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
import kotlinx.coroutines.delay

/** True when the app may manage all files (needed to delete/clean files left by an earlier install). Always true below Android 11. */
fun hasAllFilesAccess(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

/**
 * Settings card for "All files access". Without it Android only lets the app delete files its own install created, so
 * downloads left by an earlier install (before a reinstall) can't be removed or cleaned up. The status refreshes while
 * the card is on screen, so it flips as soon as the user comes back from Android's switch.
 */
@Composable
fun StorageAccessCard() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasAllFilesAccess()) }
    LaunchedEffect(Unit) {
        while (true) {
            granted = hasAllFilesAccess()
            delay(1000)
        }
    }

    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("Prístup ku všetkým súborom", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                if (granted) "Povolený. Aplikácia môže spravovať aj súbory zo starších inštalácií."
                else "Prečo to žiadame: sťahovania ukladáme do zdieľaného priečinka Download. Bez tohto povolenia smie Android aplikácii dovoliť prepisovať a mazať len súbory, ktoré sama vytvorila v aktuálnej inštalácii. Po opätovnej inštalácii preto sťahovanie síce prebehne celé, ale na poslednom kroku zlyhá (nevie prepnúť hotový súbor na miesto existujúceho) a zostávajú po ňom zvyšky. S povolením môže aplikácia spravovať všetky súbory vo svojich priečinkoch na stiahnutie vrátane tých zo staršej inštalácie.",
                color = if (granted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                fontSize = 12.sp
            )
            if (!granted) {
                Spacer(Modifier.height(10.dp))
                Button(onClick = {
                    val appIntent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(appIntent)
                    } catch (e: Exception) {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Povoliť prístup") }
            }
        }
    }
}
