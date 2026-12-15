package io.github.idea90.cordial.ui

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import io.github.idea90.cordial.data.Prefs

val Blue = Color(0xFF3B82F6)
val BlueSoft = Color(0xFF1E3A66)

private val blueColors = darkColorScheme(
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

/** Pure black backgrounds for OLED screens, keeping the accent colors. */
private fun ColorScheme.amoled(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF07080A),
    surfaceContainer = Color(0xFF0C0E12),
    surfaceContainerHigh = Color(0xFF13161C),
    surfaceContainerHighest = Color(0xFF1A1E26),
    surfaceVariant = Color(0xFF13161C),
)

@Composable
fun CordialTheme(prefs: Prefs? = null, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var scheme = if (prefs?.theme == "you" && Build.VERSION.SDK_INT >= 31) dynamicDarkColorScheme(context) else blueColors
    if (prefs?.amoled == true) scheme = scheme.amoled()
    val base = LocalDensity.current
    val scale = prefs?.textScale ?: 1f
    CompositionLocalProvider(LocalDensity provides Density(base.density, base.fontScale * scale)) {
        MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
    }
}
