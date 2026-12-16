package io.github.idea90.cordial.ui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.DiscordClient
import kotlin.math.ceil

/**
 * Liquid Glass. Content that scrolls is drawn into a layer by [glassSource]; floating bars and
 * buttons drawn with [GlassSurface] show that layer behind them, blurred and tinted.
 * Live blur needs Android 12. The bending at the edges needs Android 13 (AGSL).
 * Older phones, or Liquid Glass turned off, get a solid tonal fill instead.
 */
class GlassState {
    internal var layer: GraphicsLayer? by mutableStateOf(null)
    internal var origin by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberGlassState(): GlassState = remember { GlassState() }

/** Whether glass should be drawn: the setting is on and the phone can blur. */
fun glassOn(c: DiscordClient): Boolean = c.prefs.liquidGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** Records this content so glass on top of it can show it. Never put glass that reads [state] inside it. */
fun Modifier.glassSource(state: GlassState?): Modifier = if (state == null) this else composed {
    val layer = rememberGraphicsLayer()
    DisposableEffect(state, layer) {
        state.layer = layer
        onDispose { if (state.layer === layer) state.layer = null }
    }
    this
        .onGloballyPositioned { state.origin = it.positionInWindow() }
        .drawWithContent {
            layer.record(this, layoutDirection, IntSize(ceil(size.width).toInt(), ceil(size.height).toInt())) {
                this@drawWithContent.drawContent()
            }
            drawLayer(layer)
        }
}

/** Space the floating top bar of the home screen takes. */
val GlassTopSpace = 76.dp

/** Space the floating tab bar takes, including the system navigation bar. */
@Composable
fun glassTabSpace(): Dp = 96.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

private const val REFRACT = """
uniform shader content;
uniform float2 glassSize;
uniform float margin;
uniform float radius;
uniform float band;
uniform float strength;
half4 main(float2 p) {
    float2 q = p - float2(margin, margin);
    float2 c = glassSize * 0.5;
    float r = min(radius, min(c.x, c.y));
    float2 d = abs(q - c) - (c - float2(r, r));
    float sd = length(max(d, float2(0.0, 0.0))) + min(max(d.x, d.y), 0.0) - r;
    if (sd > 0.0 || sd < -band) return content.eval(p);
    float t = 1.0 - (-sd / band);
    float2 dir = q - c;
    float2 n = normalize(float2(dir.x / max(c.x, 1.0), dir.y / max(c.y, 1.0)) + float2(0.0001, 0.0001));
    return content.eval(p - n * strength * t * t);
}
"""

/** Builds the blur, the color lift and, on Android 13+, the bent edges. */
@RequiresApi(Build.VERSION_CODES.S)
private fun glassEffect(blurPx: Float, w: Float, h: Float, margin: Float, radius: Float, band: Float, strength: Float, shader: Any?): androidx.compose.ui.graphics.RenderEffect {
    val blur = android.graphics.RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
    val sat = ColorMatrix().apply { setSaturation(1.5f) }
    val lifted = android.graphics.RenderEffect.createChainEffect(
        android.graphics.RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(sat)),
        blur,
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shader is RuntimeShader) {
        val bent = runCatching {
            shader.setFloatUniform("glassSize", w, h)
            shader.setFloatUniform("margin", margin)
            shader.setFloatUniform("radius", radius)
            shader.setFloatUniform("band", band)
            shader.setFloatUniform("strength", strength)
            android.graphics.RenderEffect.createChainEffect(
                android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"),
                lifted,
            )
        }.getOrNull()
        if (bent != null) return bent.asComposeRenderEffect()
    }
    return lifted.asComposeRenderEffect()
}

/** The effect one piece of glass last used, kept while its size stays the same. Not state: it's only read while drawing. */
private class EffectCache {
    var key: List<Float>? = null
    var effect: androidx.compose.ui.graphics.RenderEffect? = null
}

/**
 * Draws the glass behind this element: the source layer under it, blurred, then [tint] and a
 * thin light edge. With no [state] it draws a solid [fallback] instead.
 */
fun Modifier.glass(state: GlassState?, shape: Shape, tint: Color, fallback: Color, cornerRadius: Dp, bend: Boolean = true): Modifier = composed {
    if (state == null) {
        return@composed this.drawWithContent {
            val outline = shape.createOutline(size, layoutDirection, this)
            clipPath(Path().apply { addOutline(outline) }) { drawRect(fallback) }
            drawContent()
        }
    }
    var me by remember { mutableStateOf(Offset.Zero) }
    val blurLayer = rememberGraphicsLayer()
    val cache = remember { EffectCache() }
    this
        .onGloballyPositioned { me = it.positionInWindow() }
        .drawWithContent {
            val outline = shape.createOutline(size, layoutDirection, this)
            val path = Path().apply { addOutline(outline) }
            val src = state.layer
            clipPath(path) {
                if (src != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val m = 32.dp.toPx()
                    val w = ceil(size.width + 2 * m).toInt()
                    val h = ceil(size.height + 2 * m).toInt()
                    val dx = state.origin.x - me.x + m
                    val dy = state.origin.y - me.y + m
                    blurLayer.record(this, layoutDirection, IntSize(w, h)) {
                        drawRect(fallback)
                        translate(dx, dy) { drawLayer(src) }
                    }
                    val key = listOf(size.width, size.height, m, cornerRadius.toPx(), 22.dp.toPx())
                    val effect = cache.effect?.takeIf { cache.key == key } ?: glassEffect(
                        blurPx = 22.dp.toPx(), w = size.width, h = size.height, margin = m,
                        radius = cornerRadius.toPx(), band = 14.dp.toPx(), strength = 10.dp.toPx(),
                        // A new shader for each new effect: changing the old one's numbers while the
                        // drawing thread may still use it for the last frame is a race on GPU state.
                        shader = if (bend && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            runCatching { RuntimeShader(REFRACT) }.getOrNull()
                        } else null,
                    ).also { cache.key = key; cache.effect = it }
                    // Set only when it changes: a new effect every frame made the drawing thread build
                    // the blur and the bending again on every frame, for every piece of glass.
                    if (blurLayer.renderEffect !== effect) blurLayer.renderEffect = effect
                    translate(-m, -m) { drawLayer(blurLayer) }
                    drawRect(tint)
                } else {
                    drawRect(fallback)
                }
            }
            drawOutline(
                outline,
                brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.06f))),
                style = Stroke(width = 1.dp.toPx()),
            )
            drawContent()
        }
}

/** A floating piece of glass with content on top, such as a bar or a round button. */
@Composable
fun GlassSurface(
    state: GlassState?,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    cornerRadius: Dp = 0.dp,
    tint: Color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.52f),
    fallback: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    elevation: Dp = 8.dp,
    onClick: (() -> Unit)? = null,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier
            .shadow(elevation, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.35f))
            .glass(state, shape, tint, fallback, cornerRadius)
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = contentAlignment,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}
