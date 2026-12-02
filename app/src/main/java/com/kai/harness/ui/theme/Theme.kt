package com.kai.harness.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val KaiColors = darkColorScheme(
    primary = Color(0xFF3DD6C4),
    onPrimary = Color(0xFF00201C),
    primaryContainer = Color(0xFF16403C),
    onPrimaryContainer = Color(0xFFB8FFF4),
    secondary = Color(0xFF9BB8FF),
    onSecondary = Color(0xFF0B1B33),
    secondaryContainer = Color(0xFF1B2A44),
    onSecondaryContainer = Color(0xFFD7E3FF),
    tertiary = Color(0xFFFFC98B),
    background = Color(0xFF0B1116),
    onBackground = Color(0xFFE3E8EC),
    surface = Color(0xFF121A20),
    onSurface = Color(0xFFE3E8EC),
    surfaceVariant = Color(0xFF1B252C),
    onSurfaceVariant = Color(0xFFB3C0C8),
    outline = Color(0xFF3A464E),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF3A0A08)
)

@Composable
fun KaiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KaiColors,
        typography = Typography(),
        content = content
    )
}
