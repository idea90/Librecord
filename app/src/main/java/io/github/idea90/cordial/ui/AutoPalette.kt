package io.github.idea90.cordial.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.Guild
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** Samples a dominant accent color (0xRRGGBB) from a server icon using Coil. */
object AutoPalette {
    private const val NONE = -1
    private const val BUCKETS = 36
    private val cache = ConcurrentHashMap<String, Int>()

    /**
     * Picks the dominant hue from ARGB [pixels], ignoring transparent pixels and preferring
     * saturated mid-tones over dark/white/gray backgrounds. Returns null only if fully transparent.
     */
    fun dominantColor(pixels: IntArray): Int? {
        val weights = DoubleArray(BUCKETS)
        val sumR = DoubleArray(BUCKETS)
        val sumG = DoubleArray(BUCKETS)
        val sumB = DoubleArray(BUCKETS)
        var grayCount = 0
        var grayR = 0L
        var grayG = 0L
        var grayB = 0L

        for (px in pixels) {
            val a = (px ushr 24) and 0xFF
            if (a < 128) continue
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF

            grayCount++
            grayR += r
            grayG += g
            grayB += b

            val rf = r / 255.0
            val gf = g / 255.0
            val bf = b / 255.0
            val max = maxOf(rf, gf, bf)
            val min = minOf(rf, gf, bf)
            val delta = max - min
            if (delta <= 0.0) continue

            val sat = if (max == 0.0) 0.0 else delta / max
            val value = max
            if (sat < 0.18 || value < 0.15 || value > 0.96) continue

            val hue = when (max) {
                rf -> 60.0 * (((gf - bf) / delta) % 6.0)
                gf -> 60.0 * (((bf - rf) / delta) + 2.0)
                else -> 60.0 * (((rf - gf) / delta) + 4.0)
            }.let { if (it < 0.0) it + 360.0 else it }

            val bucket = (hue / (360.0 / BUCKETS)).toInt().coerceIn(0, BUCKETS - 1)
            val w = sat * (0.4 + value * 0.6)
            weights[bucket] += w
            sumR[bucket] += r * w
            sumG[bucket] += g * w
            sumB[bucket] += b * w
        }

        if (grayCount == 0) return null

        var best = -1
        var bestW = 0.0
        for (i in 0 until BUCKETS) {
            if (weights[i] > bestW) {
                bestW = weights[i]
                best = i
            }
        }

        return if (best >= 0 && bestW > 0.0) {
            val r = (sumR[best] / bestW).roundToInt().coerceIn(0, 255)
            val g = (sumG[best] / bestW).roundToInt().coerceIn(0, 255)
            val b = (sumB[best] / bestW).roundToInt().coerceIn(0, 255)
            (r shl 16) or (g shl 8) or b
        } else {
            val r = (grayR.toDouble() / grayCount).roundToInt().coerceIn(0, 255)
            val g = (grayG.toDouble() / grayCount).roundToInt().coerceIn(0, 255)
            val b = (grayB.toDouble() / grayCount).roundToInt().coerceIn(0, 255)
            (r shl 16) or (g shl 8) or b
        }
    }

    internal fun cached(key: String): Int? = cache[key]?.takeIf { it != NONE }

    internal fun isCached(key: String): Boolean = cache.containsKey(key)

    internal fun put(key: String, color: Int?) {
        cache[key] = color ?: NONE
    }
}

/** Returns the sampled accent color (0xRRGGBB) for [guild]'s icon, or null if disabled or unavailable. */
@Composable
fun rememberGuildAccent(guild: Guild?, enabled: Boolean): Int? {
    val icon = guild?.icon
    val key = if (enabled && guild != null && icon != null) "${guild.id}:$icon" else null
    val context = LocalContext.current
    var accent by remember(key) { mutableStateOf(key?.let { AutoPalette.cached(it) }) }

    LaunchedEffect(key) {
        if (key == null || guild == null) {
            accent = null
            return@LaunchedEffect
        }
        if (AutoPalette.isCached(key)) {
            accent = AutoPalette.cached(key)
            return@LaunchedEffect
        }
        val url = Cdn.guildIcon(guild, size = 64, still = true) ?: return@LaunchedEffect
        val color = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(48)
                    .allowHardware(false)
                    .build()
                val result = context.imageLoader.execute(request) as? SuccessResult ?: return@runCatching null
                val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@runCatching null
                extractColor(bitmap)
            }.getOrNull()
        }
        AutoPalette.put(key, color)
        accent = color
    }

    return accent
}

private fun extractColor(bitmap: Bitmap): Int? {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return null
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    return AutoPalette.dominantColor(pixels)
}
