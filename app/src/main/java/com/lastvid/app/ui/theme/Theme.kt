package com.lastvid.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LastVidDarkColors = darkColorScheme(
    primary = Color(0xFFFF5C5C),
    onPrimary = Color(0xFF1F0000),
    primaryContainer = Color(0xFF5E1616),
    onPrimaryContainer = Color(0xFFFFDAD8),
    secondary = Color(0xFF8AB4F8),
    onSecondary = Color(0xFF002E69),
    secondaryContainer = Color(0xFF1C3B6E),
    onSecondaryContainer = Color(0xFFD6E3FF),
    tertiary = Color(0xFF5865F2),
    background = Color(0xFF0F1117),
    onBackground = Color(0xFFE6E8F0),
    surface = Color(0xFF161922),
    onSurface = Color(0xFFE6E8F0),
    surfaceVariant = Color(0xFF222634),
    onSurfaceVariant = Color(0xFFB4BACB),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF2B0000),
    errorContainer = Color(0xFF4D1A1A),
    onErrorContainer = Color(0xFFFFD6D6)
)

private val LastVidLightColors = lightColorScheme(
    primary = Color(0xFFD32F2F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD6),
    onPrimaryContainer = Color(0xFF410002),
    secondary = Color(0xFF2B5EA7),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD8E2FF),
    onSecondaryContainer = Color(0xFF001A41),
    tertiary = Color(0xFF5865F2),
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF171923),
    surface = Color.White,
    onSurface = Color(0xFF171923),
    surfaceVariant = Color(0xFFEAECF4),
    onSurfaceVariant = Color(0xFF4A5060),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

@Composable
fun LastVidTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) LastVidDarkColors else LastVidLightColors,
        content = content
    )
}
