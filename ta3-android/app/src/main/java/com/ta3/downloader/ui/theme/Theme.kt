package com.ta3.downloader.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Prime Video's Android colours, sampled from the app on the phone: near-black page, grey buttons, white Play, blue accent
private val DarkColors = darkColorScheme(
    primary = Color(0xFF1A98FF),          // Prime blue: links, selection, progress
    onPrimary = Color.White,
    primaryContainer = Color(0xFF0F79D0),
    secondary = Color(0xFF2BC48A),        // green: watched
    onSecondary = Color.White,
    background = Color(0xFF00050D),       // page
    surface = Color(0xFF1A1F26),          // cards, fields, bars
    surfaceVariant = Color(0xFF33373D),   // grey buttons, tracks
    onBackground = Color(0xFFF2F4F5),
    onSurface = Color(0xFFF2F4F5),
    onSurfaceVariant = Color(0xFFA0A5AB), // secondary text
    error = Color(0xFFEF4444),
    outline = Color(0xFF2A2F36)
)

@Composable
fun TA3Theme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
