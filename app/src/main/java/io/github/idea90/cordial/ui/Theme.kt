package io.github.idea90.cordial.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Blue = Color(0xFF3B82F6)
val BlueSoft = Color(0xFF1E3A66)

private val colors = darkColorScheme(
    primary = Blue,
    onPrimary = Color.White,
    primaryContainer = BlueSoft,
    onPrimaryContainer = Color(0xFFDCE7FF),
    secondary = Color(0xFF8FB4FF),
    onSecondary = Color(0xFF0B1A33),
    secondaryContainer = BlueSoft,
    onSecondaryContainer = Color(0xFFDCE7FF),
    background = Color(0xFF0E1116),
    onBackground = Color(0xFFE6E8EE),
    surface = Color(0xFF0E1116),
    onSurface = Color(0xFFE6E8EE),
    surfaceVariant = Color(0xFF1A1F29),
    onSurfaceVariant = Color(0xFF9AA3B2),
    surfaceContainerLowest = Color(0xFF0A0C10),
    surfaceContainerLow = Color(0xFF12161D),
    surfaceContainer = Color(0xFF151A22),
    surfaceContainerHigh = Color(0xFF1A1F29),
    surfaceContainerHighest = Color(0xFF202633),
    outline = Color(0xFF2C3342),
    outlineVariant = Color(0xFF232937),
    error = Color(0xFFF87171),
    onError = Color(0xFF2A0A0A),
)

@Composable
fun CordialTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = Typography(), content = content)
}
