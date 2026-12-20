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
import io.github.idea90.cordial.data.BuiltInThemes
import io.github.idea90.cordial.data.Prefs
import io.github.idea90.cordial.data.ThemeSpec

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
    /** A plugin hides the "is typing" line. */
    val hideTyping: Boolean = false,
)

val LocalLook = staticCompositionLocalOf { Look() }

/** True on a short, wide window such as a phone in landscape. */
val LocalCompactLandscape = staticCompositionLocalOf { false }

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

/** Every full theme you can pick now: Librecord's own, then those from turned-on plugins. */
fun availableThemes(prefs: Prefs): List<ThemeSpec> = BuiltInThemes.all + prefs.plugins.themes

/** The full theme picked in Appearance, or null when colors come from the accent or the wallpaper. */
fun pickedTheme(prefs: Prefs?): ThemeSpec? {
    val id = prefs?.theme ?: return null
    if (id == "blue" || id == "you") return null
    return availableThemes(prefs).firstOrNull { it.id == id }
}

/** A whole color scheme from a theme. Colors it leaves out are worked out from the ones it gives. */
fun themeScheme(t: ThemeSpec): ColorScheme {
    fun c(v: Int) = Color(v)
    val bg = c(t.background)
    val dark = t.dark
    val text = t.text?.let(::c) ?: if (dark) Color(0xFFE8EAF0) else Color(0xFF15181F)
    val sub = t.subtext?.let(::c) ?: lerp(text, bg, 0.4f)
    val card = t.card?.let(::c) ?: lerp(bg, text, if (dark) 0.08f else 0.06f)
    val primary = c(t.primary)
    val secondary = t.secondary?.let(::c) ?: lerp(primary, text, 0.35f)
    val tertiary = t.tertiary?.let(::c) ?: lerp(primary, Color(0xFFF0B232), 0.5f)
    val outline = t.outline?.let(::c) ?: lerp(card, text, 0.18f)
    fun on(x: Color) = if (x.luminance() > 0.45f) Color(0xFF0B0F17) else Color.White
    val deepest = if (dark) lerp(bg, Color.Black, 0.35f) else lerp(bg, Color.White, 0.6f)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = primary,
        onPrimary = on(primary),
        primaryContainer = lerp(bg, primary, 0.3f),
        onPrimaryContainer = lerp(text, primary, 0.25f),
        inversePrimary = lerp(primary, bg, 0.4f),
        secondary = secondary,
        onSecondary = on(secondary),
        secondaryContainer = lerp(bg, secondary, 0.24f),
        onSecondaryContainer = lerp(text, secondary, 0.2f),
        tertiary = tertiary,
        onTertiary = on(tertiary),
        tertiaryContainer = lerp(bg, tertiary, 0.24f),
        onTertiaryContainer = lerp(text, tertiary, 0.2f),
        background = bg,
        onBackground = text,
        surface = bg,
        onSurface = text,
        surfaceVariant = card,
        onSurfaceVariant = sub,
        surfaceTint = primary,
        inverseSurface = text,
        inverseOnSurface = bg,
        surfaceBright = lerp(card, text, 0.08f),
        surfaceDim = deepest,
        surfaceContainerLowest = deepest,
        surfaceContainerLow = lerp(bg, card, 0.4f),
        surfaceContainer = lerp(bg, card, 0.7f),
        surfaceContainerHigh = card,
        surfaceContainerHighest = lerp(card, text, 0.06f),
        outline = outline,
        outlineVariant = lerp(card, outline, 0.5f),
        error = if (dark) Color(0xFFF87171) else Color(0xFFDC2626),
        onError = if (dark) Color(0xFF2A0A0A) else Color.White,
        errorContainer = lerp(bg, Color(0xFFEF4444), 0.25f),
        onErrorContainer = lerp(text, Color(0xFFEF4444), 0.3f),
        scrim = Color.Black,
    )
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
fun isDark(prefs: Prefs?): Boolean = pickedTheme(prefs)?.dark ?: when (prefs?.themeMode) {
    "light" -> false
    "system" -> isSystemInDarkTheme()
    else -> true
}

@Composable
fun CordialTheme(prefs: Prefs? = null, accentOverride: Int? = null, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isDark(prefs)
    val picked = pickedTheme(prefs)
    val serverAccent = accentOverride?.let {
        androidx.compose.animation.animateColorAsState(
            it.toAccentColor(),
            androidx.compose.animation.core.tween(250),
            label = "server-accent",
        ).value
    }
    var scheme = when {
        serverAccent != null -> accentScheme(serverAccent, dark, prefs?.tint ?: 0.35f)
        picked != null -> themeScheme(picked)
        prefs?.theme == "you" && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> accentScheme((prefs?.accent ?: 0x3B82F6).toAccentColor(), dark, prefs?.tint ?: 0.35f)
    }
    if (dark && prefs?.amoled == true) scheme = scheme.amoled()
    // Turned-on plugins win, then the theme's own style (when that's on), then your settings.
    val over = prefs?.plugins?.look
    val style = picked?.takeIf { prefs?.themeStyle != false }
    val tweaks = prefs?.plugins?.tweaks
    val r = over?.roundness ?: style?.roundness ?: prefs?.roundness ?: 1f
    val link = picked?.takeIf { serverAccent == null }?.link?.let { Color(it) }
        ?: if (dark) lerp(scheme.primary, Color.White, 0.35f) else lerp(scheme.primary, Color.Black, 0.1f)
    val mention = picked?.takeIf { serverAccent == null }?.mention?.let { Color(it) }
        ?: if (dark) lerp(scheme.primary, Color.White, 0.65f) else lerp(scheme.primary, Color.Black, 0.3f)
    val look = Look(
        avatarShape = when (over?.avatarShape ?: style?.avatarShape ?: prefs?.avatarShape) {
            "rounded" -> RoundedCornerShape(28)
            "square" -> RoundedCornerShape(12)
            else -> CircleShape
        },
        avatarSize = (over?.avatarSize ?: prefs?.avatarSize ?: 40).dp,
        serverCorners = when (over?.serverShape ?: style?.serverShape ?: prefs?.serverShape) {
            "circle" -> 24.dp to 24.dp
            "rounded" -> 14.dp to 14.dp
            "square" -> 6.dp to 6.dp
            else -> 24.dp to 16.dp
        },
        link = link,
        mentionText = mention,
        bubbles = (over?.messageStyle ?: prefs?.messageStyle) == "bubbles",
        spacing = over?.spacing ?: prefs?.spacing ?: 1f,
        roleColors = (prefs?.roleColors ?: true) && tweaks?.plainNames != true,
        swipe = prefs?.swipeGestures ?: true,
        radius = r,
        quickReactions = prefs?.plugins?.reactions ?: prefs?.quickReactions ?: Look().quickReactions,
        hideTyping = tweaks?.hideTyping == true,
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
    val size = when (over?.uiSize ?: prefs?.uiSize) { "compact" -> 0.9f; "comfortable" -> 1.1f; else -> 1f }
    CompositionLocalProvider(
        LocalDensity provides Density(base.density * size, base.fontScale * scale),
        LocalLook provides look,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = Typography().withFont(fontFamily(over?.font ?: style?.font ?: prefs?.font ?: "default")),
            shapes = shapes(r),
        ) {
            // Screens that paint their own background (not a Surface) would otherwise get black text.
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides scheme.onSurface, content = content)
        }
    }
}
