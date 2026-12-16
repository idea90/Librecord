package io.github.idea90.cordial

import android.app.Application
import android.os.Build
import android.webkit.WebSettings
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.ImageDecoderDecoder
import coil.decode.VideoFrameDecoder
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.notify.Notifier

class CordialApp : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        CrashLog.watchMainThread(this)
        runCatching { Notifier.ensureChannels(this) }
        runCatching { io.github.idea90.cordial.notify.Reminders.ensureChannel(this) }
        runCatching { io.github.idea90.cordial.notify.Reminders.scheduleAll(this, client.prefs) }
    }

    /** A normal browser user agent, the same one the sign-in page uses. */
    val userAgent: String by lazy {
        runCatching { WebSettings.getDefaultUserAgent(this) }.getOrDefault("Mozilla/5.0 (Linux; Android)")
            .replace("; wv", "")
            .replace(Regex("Version/[\\d.]+ "), "")
    }

    val client: DiscordClient by lazy {
        DiscordClient(this, userAgent).also { c ->
            c.onNotify = { m, ch -> notifier.show(m, ch) }
            c.onRead = { id -> notifier.cancel(id) }
        }
    }

    val notifier: Notifier by lazy { Notifier(this, client) }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(ImageDecoderDecoder.Factory())
            add(VideoFrameDecoder.Factory())
        }
        .crossfade(true)
        .build()
}
