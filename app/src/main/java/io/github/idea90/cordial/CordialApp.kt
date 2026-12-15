package io.github.idea90.cordial

import android.app.Application
import android.webkit.WebSettings
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.ImageDecoderDecoder
import io.github.idea90.cordial.data.DiscordClient

class CordialApp : Application(), ImageLoaderFactory {

    /** A normal browser user agent, the same one the sign-in page uses. */
    val userAgent: String by lazy {
        runCatching { WebSettings.getDefaultUserAgent(this) }.getOrDefault("Mozilla/5.0 (Linux; Android)")
            .replace("; wv", "")
            .replace(Regex("Version/[\\d.]+ "), "")
    }

    val client: DiscordClient by lazy { DiscordClient(this, userAgent) }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components { add(ImageDecoderDecoder.Factory()) }
        .crossfade(true)
        .build()
}
