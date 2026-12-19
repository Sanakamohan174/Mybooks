package com.bookshelf.videoplayer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFF3D8BFF)

private val Dark = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    secondary = Color(0xFF8AB4FF),
    secondaryContainer = Color(0xFF1E3358),
    onSecondaryContainer = Color(0xFFD6E4FF),
    primaryContainer = Color(0xFF1E3358),
    onPrimaryContainer = Color(0xFFD6E4FF),
    background = Color(0xFF0E1015),
    surface = Color(0xFF0E1015),
    surfaceVariant = Color(0xFF1A1D24),
    surfaceContainer = Color(0xFF15181E),
    surfaceContainerHigh = Color(0xFF1C2028),
    onSurface = Color(0xFFE8EAF0),
    onSurfaceVariant = Color(0xFF9AA0AC),
    outlineVariant = Color(0xFF2A2E37),
)

private val Light = lightColorScheme(
    primary = Color(0xFF1F6FEB),
    onPrimary = Color.White,
    secondaryContainer = Color(0xFFDCE8FF),
    onSecondaryContainer = Color(0xFF0B2A5B),
    primaryContainer = Color(0xFFDCE8FF),
    onPrimaryContainer = Color(0xFF0B2A5B),
    background = Color(0xFFF7F8FA),
    surface = Color(0xFFF7F8FA),
    surfaceVariant = Color(0xFFE9ECF2),
    surfaceContainer = Color(0xFFEFF1F5),
    surfaceContainerHigh = Color(0xFFE6E9EF),
    onSurfaceVariant = Color(0xFF5B6270),
)

@Composable
fun CineTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
