package com.audioread.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF1F4E52),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC2E8EB),
    onPrimaryContainer = Color(0xFF052427),
    secondary = Color(0xFF9E5A3E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDBD0),
    onSecondaryContainer = Color(0xFF391406),
    tertiary = Color(0xFF53634F),
    background = Color(0xFFFAF7F2),
    onBackground = Color(0xFF1C1B18),
    surface = Color(0xFFFAF7F2),
    onSurface = Color(0xFF1C1B18),
    surfaceVariant = Color(0xFFEDE6DA),
    onSurfaceVariant = Color(0xFF4C463D),
    outline = Color(0xFF7D766B)
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF8CD2D8),
    onPrimary = Color(0xFF00363A),
    primaryContainer = Color(0xFF0A4E54),
    onPrimaryContainer = Color(0xFFC2E8EB),
    secondary = Color(0xFFE7B8A5),
    onSecondary = Color(0xFF4F2312),
    secondaryContainer = Color(0xFF6B3520),
    onSecondaryContainer = Color(0xFFFFDBD0),
    tertiary = Color(0xFFB9CCB4),
    background = Color(0xFF141311),
    onBackground = Color(0xFFE7E2DA),
    surface = Color(0xFF141311),
    onSurface = Color(0xFFE7E2DA),
    surfaceVariant = Color(0xFF282520),
    onSurfaceVariant = Color(0xFFCFC7BA),
    outline = Color(0xFF989083)
)

@Composable
fun AudioReadTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
