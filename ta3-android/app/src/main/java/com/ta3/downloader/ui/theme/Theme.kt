package com.ta3.downloader.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.ta3.downloader.ui.GlassPress
import com.ta3.downloader.ui.Yt

// YouTube's dark colours, sampled from its app on the phone ([Yt]); blue only where something is a link or switched on
private val DarkColors = darkColorScheme(
    primary = Color(0xFF3EA6FF),
    onPrimary = Color(0xFF0F0F0F),
    primaryContainer = Color(0xFF263850),
    secondary = Color(0xFF2BC48A),        // green: watched
    onSecondary = Color.White,
    background = Yt.Page,
    surface = Yt.Panel,                   // cards, fields, bars
    surfaceVariant = Color(0xFF3F3F3F),   // grey buttons, tracks
    surfaceContainerHighest = Color(0xFF3F3F3F),
    onBackground = Yt.Light,
    onSurface = Yt.Light,
    onSurfaceVariant = Yt.Grey,           // secondary text
    error = Color(0xFFEF4444),
    outline = Yt.Divider
)

/** Material spaces small letters out; YouTube doesn't. */
private val Letters = Typography().run {
    fun TextStyle.tight() = copy(letterSpacing = 0.sp)
    Typography(
        displayLarge.tight(), displayMedium.tight(), displaySmall.tight(), headlineLarge.tight(), headlineMedium.tight(), headlineSmall.tight(),
        titleLarge.tight(), titleMedium.tight(), titleSmall.tight(), bodyLarge.tight(), bodyMedium.tight(), bodySmall.tight(),
        labelLarge.tight(), labelMedium.tight(), labelSmall.tight()
    )
}

@Composable
fun TA3Theme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors, typography = Letters
    ) { CompositionLocalProvider(LocalIndication provides GlassPress, content = content) }
}
