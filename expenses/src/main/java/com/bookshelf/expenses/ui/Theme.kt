package com.bookshelf.expenses.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Brand = Color(0xFF0F9D74)
val Owed = Color(0xFF0F9D74)
val Owe = Color(0xFFE5533D)

private val Light = lightColorScheme(
    primary = Brand,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD7F5EA),
    onPrimaryContainer = Color(0xFF00382A),
    secondaryContainer = Color(0xFFDDF3EC),
    onSecondaryContainer = Color(0xFF0B3B2E),
    background = Color(0xFFF6F7F9),
    surface = Color(0xFFF6F7F9),
    surfaceVariant = Color(0xFFE9EDEF),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEFF2F4),
    surfaceContainerHigh = Color(0xFFE8ECEE),
    onSurfaceVariant = Color(0xFF59636A),
    outlineVariant = Color(0xFFDCE2E5),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF3FD0A1),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF0E4A3A),
    onPrimaryContainer = Color(0xFFC8F5E4),
    secondaryContainer = Color(0xFF16352C),
    onSecondaryContainer = Color(0xFFCDEEE2),
    background = Color(0xFF0F1214),
    surface = Color(0xFF0F1214),
    surfaceVariant = Color(0xFF1B2023),
    surfaceContainerLowest = Color(0xFF161A1D),
    surfaceContainerLow = Color(0xFF171C1F),
    surfaceContainer = Color(0xFF1A1F22),
    surfaceContainerHigh = Color(0xFF22282B),
    onSurface = Color(0xFFE6EAEC),
    onSurfaceVariant = Color(0xFF9BA6AC),
    outlineVariant = Color(0xFF2A3236),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
