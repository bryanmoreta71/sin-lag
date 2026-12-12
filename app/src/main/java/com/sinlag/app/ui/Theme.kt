package com.sinlag.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFF00E5A0)
val Warn = Color(0xFFFFB74D)
val Danger = Color(0xFFFF5370)
val Info = Color(0xFF4FC3F7)

private val Scheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF00140D),
    secondary = Info,
    onSecondary = Color(0xFF001521),
    background = Color(0xFF0B0F14),
    onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF121821),
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Color(0xFF1C2532),
    onSurfaceVariant = Color(0xFF9AA7B4),
    surfaceContainer = Color(0xFF121821),
    error = Danger,
)

@Composable
fun SinLagTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}
