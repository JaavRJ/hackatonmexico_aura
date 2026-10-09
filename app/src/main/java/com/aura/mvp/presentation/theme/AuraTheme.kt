package com.aura.mvp.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF24467B), onPrimary = Color.White,
    primaryContainer = Color(0xFFE5EDFA), onPrimaryContainer = Color(0xFF152F55),
    secondary = Color(0xFF24574E), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDEFE9), onSecondaryContainer = Color(0xFF163D35),
    background = Color(0xFFF7F9FC), onBackground = Color(0xFF17283F),
    surface = Color.White, onSurface = Color(0xFF17283F),
    surfaceVariant = Color(0xFFEBEFF5), onSurfaceVariant = Color(0xFF394C64),
    outline = Color(0xFF68788E)
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFFB8D3FF), onPrimary = Color(0xFF15325D),
    primaryContainer = Color(0xFF233C60), onPrimaryContainer = Color(0xFFE4EDFF),
    secondary = Color(0xFFADE1CF), onSecondary = Color(0xFF133B31),
    secondaryContainer = Color(0xFF254940), onSecondaryContainer = Color(0xFFD8F5E9),
    background = Color(0xFF111B2A), onBackground = Color(0xFFEAF0FA),
    surface = Color(0xFF192638), onSurface = Color(0xFFEAF0FA),
    surfaceVariant = Color(0xFF27354A), onSurfaceVariant = Color(0xFFCFDAE9),
    outline = Color(0xFF94A4BB)
)

@Composable
fun AuraTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, typography = Typography, content = content)
}
