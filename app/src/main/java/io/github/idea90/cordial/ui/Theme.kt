package io.github.idea90.cordial.ui

import android.os.Build
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.Prefs

val Blue = Color(0xFF3B82F6)

/** Accent colors offered in Appearance. */
val AccentPresets: List<Pair<String, Int>> = listOf(
    "Blue" to 0x3B82F6,
    "Sky" to 0x0EA5E9,
    "Indigo" to 0x6366F1,
    "Violet" to 0x8B5CF6,
    "Pink" to 0xEC4899,
    "Rose" to 0xF43F5E,
    "Orange" to 0xF97316,
    "Amber" to 0xF59E0B,
    "Lime" to 0x84CC16,
    "Green" to 0x22C55E,
    "Teal" to 0x14B8A6,
    "Slate" to 0x64748B,
)

/** The parts of Librecord's look that aren't in Material's theme. */
@Immutable
data class Look(
    val avatarShape: Shape = CircleShape,
    val avatarSize: Dp = 40.dp,
    /** Corner radius of a server icon when not selected and when selected. */
    val serverCorners: Pair<Dp, Dp> = 24.dp to 16.dp,
    val link: Color = Color(0xFF7FB0FF),
    val mentionText: Color = Color(0xFFC9DAFF),
    val bubbles: Boolean = false,
    val spacing: Float = 1f,
    val roleColors: Boolean = true,
    val swipe: Boolean = true,
    val radius: Float = 1f,
    val quickReactions: List<String> = listOf("👍", "❤️", "😂", "😮", "😢", "🎉"),
)

val LocalLook = staticCompositionLocalOf { Look() }

fun Int.toAccentColor(): Color = Color(0xFF000000 or (this.toLong() and 0xFFFFFF))

/** A full color scheme grown from one accent color. [tint] is how much the accent colors the backgrounds. */
fun accentScheme(accent: Color, dark: Boolean, tint: Float): ColorScheme {
    fun mix(base: Color, amount: Float) = lerp(base, accent, amount * tint)
    return if (dark) {
        val bright = if (accent.luminance() < 0.12f) lerp(accent, Color.White, 0.35f) else accent
        darkColorScheme(
            primary = bright,
            onPrimary = if (bright.luminance() > 0.5f) Color(0xFF0B0F17) else Color.White,
            primaryContainer = lerp(Color(0xFF10141B), bright, 0.32f),
            onPrimaryContainer = lerp(Color.White, bright, 0.15f),
            secondary = lerp(bright, Color.White, 0.4f),
            onSecondary = Color(0xFF0B1A33),
            secondaryContainer = lerp(Color(0xFF10141B), bright, 0.22f),
            onSecondaryContainer = lerp(Color.White, bright, 0.12f),
            tertiary = lerp(bright, Color(0xFFF0B232), 0.5f),
            background = mix(Color(0xFF0E1116), 0.05f),
            onBackground = Color(0xFFE6E8EE),
            surface = mix(Color(0xFF0E1116), 0.05f),
            onSurface = Color(0xFFE6E8EE),
            surfaceVariant = mix(Color(0xFF1A1F29), 0.08f),
            onSurfaceVariant = Color(0xFF9AA3B2),
            surfaceContainerLowest = mix(Color(0xFF0A0C10), 0.04f),
            surfaceContainerLow = mix(Color(0xFF12161D), 0.06f),
            surfaceContainer = mix(Color(0xFF151A22), 0.07f),
            surfaceContainerHigh = mix(Color(0xFF1A1F29), 0.08f),
            surfaceContainerHighest = mix(Color(0xFF202633), 0.09f),
            outline = mix(Color(0xFF2C3342), 0.1f),
            outlineVariant = mix(Color(0xFF232937), 0.08f),
            error = Color(0xFFF87171),
            onError = Color(0xFF2A0A0A),
        )
    } else {
        val deep = if (accent.luminance() > 0.45f) lerp(accent, Color.Black, 0.35f) else accent
        lightColorScheme(
            primary = deep,
            onPrimary = Color.White,
            primaryContainer = lerp(Color.White, deep, 0.18f),
            onPrimaryContainer = lerp(Color.Black, deep, 0.6f),
            secondary = lerp(deep, Color.Black, 0.2f),
            onSecondary = Color.White,
            secondaryContainer = lerp(Color.White, deep, 0.12f),
            onSecondaryContainer = lerp(Color.Black, deep, 0.55f),
            tertiary = lerp(deep, Color(0xFFB7791F), 0.5f),
            background = mix(Color(0xFFFAFBFD), 0.03f),
            onBackground = Color(0xFF14171F),
            surface = mix(Color(0xFFFAFBFD), 0.03f),
            onSurface = Color(0xFF14171F),
            surfaceVariant = mix(Color(0xFFE9ECF2), 0.06f),
            onSurfaceVariant = Color(0xFF555D6B),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = mix(Color(0xFFF4F6F9), 0.04f),
            surfaceContainer = mix(Color(0xFFEFF2F6), 0.05f),
            surfaceContainerHigh = mix(Color(0xFFE9ECF2), 0.06f),
            surfaceContainerHighest = mix(Color(0xFFE3E7EE), 0.07f),
            outline = mix(Color(0xFFC3C9D4), 0.08f),
            outlineVariant = mix(Color(0xFFDADFE7), 0.06f),
            error = Color(0xFFDC2626),
            onError = Color.White,
        )
    }
}

/** Pure black backgrounds for OLED screens, keeping the accent colors. */
private fun ColorScheme.amoled(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = lerp(Color.Black, surfaceContainerLow, 0.4f),
    surfaceContainer = lerp(Color.Black, surfaceContainer, 0.6f),
    surfaceContainerHigh = lerp(Color.Black, surfaceContainerHigh, 0.75f),
    surfaceContainerHighest = lerp(Color.Black, surfaceContainerHighest, 0.85f),
    surfaceVariant = lerp(Color.Black, surfaceVariant, 0.75f),
)

private fun fontFamily(name: String): FontFamily = when (name) {
    "serif" -> FontFamily.Serif
    "mono" -> FontFamily.Monospace
    "condensed" -> FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL))
    "rounded" -> FontFamily(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL))
    else -> FontFamily.Default
}

private fun Typography.withFont(f: FontFamily): Typography {
    fun TextStyle.f() = copy(fontFamily = f)
    return copy(
        displayLarge = displayLarge.f(), displayMedium = displayMedium.f(), displaySmall = displaySmall.f(),
        headlineLarge = headlineLarge.f(), headlineMedium = headlineMedium.f(), headlineSmall = headlineSmall.f(),
        titleLarge = titleLarge.f(), titleMedium = titleMedium.f(), titleSmall = titleSmall.f(),
        bodyLarge = bodyLarge.f(), bodyMedium = bodyMedium.f(), bodySmall = bodySmall.f(),
        labelLarge = labelLarge.f(), labelMedium = labelMedium.f(), labelSmall = labelSmall.f(),
    )
}

private fun shapes(r: Float) = Shapes(
    extraSmall = RoundedCornerShape((4 * r).dp),
    small = RoundedCornerShape((8 * r).dp),
    medium = RoundedCornerShape((12 * r).dp),
    large = RoundedCornerShape((16 * r).dp),
    extraLarge = RoundedCornerShape((28 * r).dp),
)

/** Whether the app is drawn dark with these settings. */
@Composable
fun isDark(prefs: Prefs?): Boolean = when (prefs?.themeMode) {
    "light" -> false
    "system" -> isSystemInDarkTheme()
    else -> true
}

@Composable
fun CordialTheme(prefs: Prefs? = null, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isDark(prefs)
    var scheme = when {
        prefs?.theme == "you" && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> accentScheme((prefs?.accent ?: 0x3B82F6).toAccentColor(), dark, prefs?.tint ?: 0.35f)
    }
    if (dark && prefs?.amoled == true) scheme = scheme.amoled()
    val r = prefs?.roundness ?: 1f
    val link = if (dark) lerp(scheme.primary, Color.White, 0.35f) else lerp(scheme.primary, Color.Black, 0.1f)
    val look = Look(
        avatarShape = when (prefs?.avatarShape) {
            "rounded" -> RoundedCornerShape(28)
            "square" -> RoundedCornerShape(12)
            else -> CircleShape
        },
        avatarSize = (prefs?.avatarSize ?: 40).dp,
        serverCorners = when (prefs?.serverShape) {
            "circle" -> 24.dp to 24.dp
            "rounded" -> 14.dp to 14.dp
            "square" -> 6.dp to 6.dp
            else -> 24.dp to 16.dp
        },
        link = link,
        mentionText = if (dark) lerp(scheme.primary, Color.White, 0.65f) else lerp(scheme.primary, Color.Black, 0.3f),
        bubbles = prefs?.messageStyle == "bubbles",
        spacing = prefs?.spacing ?: 1f,
        roleColors = prefs?.roleColors ?: true,
        swipe = prefs?.swipeGestures ?: true,
        radius = r,
        quickReactions = prefs?.quickReactions ?: Look().quickReactions,
    )
    Format.clockMode = prefs?.clock ?: "system"
    val activity = context as? androidx.activity.ComponentActivity
    androidx.compose.runtime.LaunchedEffect(dark, activity) {
        val t = android.graphics.Color.TRANSPARENT
        val bars = if (dark) androidx.activity.SystemBarStyle.dark(t) else androidx.activity.SystemBarStyle.light(t, t)
        activity?.enableEdgeToEdge(bars, bars)
    }
    val base = LocalDensity.current
    val scale = prefs?.textScale ?: 1f
    // App size scales everything (spacing, icons and text) together; text size scales text on top.
    val size = when (prefs?.uiSize) { "compact" -> 0.9f; "comfortable" -> 1.1f; else -> 1f }
    CompositionLocalProvider(
        LocalDensity provides Density(base.density * size, base.fontScale * scale),
        LocalLook provides look,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = Typography().withFont(fontFamily(prefs?.font ?: "default")),
            shapes = shapes(r),
        ) {
            // Screens that paint their own background (not a Surface) would otherwise get black text.
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides scheme.onSurface, content = content)
        }
    }
}
