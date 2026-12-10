package com.sanggi.ttlreader.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val OledDarkScheme = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = Color(0xFF061325),
    primaryContainer = Color(0xFF17253B),
    onPrimaryContainer = Color(0xFFD6E6FF),
    background = Color(0xFF000000),
    onBackground = Color(0xFFE5E7EB),
    surface = Color(0xFF0A0D12),
    onSurface = Color(0xFFE5E7EB),
    surfaceVariant = Color(0xFF141A23),
    onSurfaceVariant = Color(0xFF9CA3AF),
    outline = Color(0xFF263040)
)

private val PaperLightScheme = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    background = Color(0xFFF8F6F0),
    onBackground = Color(0xFF1F2937),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1F2937),
    surfaceVariant = Color(0xFFEDEAE0),
    onSurfaceVariant = Color(0xFF4B5563),
    outline = Color(0xFFD1D5DB)
)

@Composable
fun SanggiReaderTheme(
    oledDark: Boolean,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (oledDark) OledDarkScheme else PaperLightScheme,
        content = content
    )
}
