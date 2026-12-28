package com.ta3.downloader.ui

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.ta3.downloader.AppSettings
import com.ta3.downloader.LiveProgress
import kotlinx.coroutines.delay

/** The switch for downloads' progress on the locked screen ([LiveProgress]), and the notice that it is on. */
internal object LiveProgressSettings {
    /** Told once something downloads, as that is when it shows. */
    val notice = OnceNotice({ AppSettings(it).liveNoticeShown }, { c, n -> AppSettings(c).liveNoticeShown = n })
    /** The notice led to the switch: it lights up. */
    var reveal by mutableStateOf(false)

    fun start(context: Context) {
        notice.start(context)
        if (notice.due && !AppSettings(context).liveProgress) notice.done(context)
    }

    /** Whether Android lets the app show it; before Android 16 it is an ordinary notification. */
    private fun allowed(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java)
        return nm.areNotificationsEnabled() && (Build.VERSION.SDK_INT < 36 || nm.canPostPromotedNotifications())
    }

    private fun openAndroid(context: Context) {
        val on = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        val action = if (on && Build.VERSION.SDK_INT >= 36) Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS else Settings.ACTION_APP_NOTIFICATION_SETTINGS
        fun open(a: String) = context.startActivity(Intent(a).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        try { open(action) } catch (_: android.content.ActivityNotFoundException) { runCatching { open(Settings.ACTION_APP_NOTIFICATION_SETTINGS) } }
    }

    @Composable
    fun SettingsCard() {
        val context = LocalContext.current
        val settings = AppSettings(context)
        var on by remember { mutableStateOf(settings.liveProgress) }
        var allowed by remember { mutableStateOf(allowed(context)) }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = allowed(context) }
        val lit = remember { Animatable(0f) }
        LaunchedEffect(reveal) {
            if (reveal) try { lit.animateTo(1f, Motion.ground()); delay(2_000) } finally { reveal = false }
        }
        LaunchedEffect(reveal) { if (!reveal) lit.animateTo(0f, Motion.ground()) }
        val light = MaterialTheme.colorScheme.primary
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.drawBehind { if (lit.value > 0f) drawRect(light, alpha = 0.22f * lit.value) }) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Priebeh na zamknutej obrazovke", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(
                            if (on && !allowed) "Android to má pre túto aplikáciu vypnuté."
                            else "Počas sťahovania ukazuje, koľko percent je hotových. V Androide sa to volá živé aktualizácie (Live Updates).",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp
                        )
                    }
                    Switch(checked = on, onCheckedChange = { on = it; settings.liveProgress = it; if (notice.due) notice.done(context) })
                }
                if (on && !allowed) TextButton(onClick = { openAndroid(context) }, Modifier.padding(start = 4.dp, bottom = 4.dp)) { Text("Povoliť v Androide") }
            }
        }
    }
}
