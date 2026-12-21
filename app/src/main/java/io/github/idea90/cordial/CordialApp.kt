package io.github.idea90.cordial

import android.app.Application
import android.os.Build
import android.webkit.WebSettings
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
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
        // The user agent is worked out here, on the main thread: when it isn't cached it needs WebView,
        // and WebView may block waiting on the main thread, so the thread below must never ask it.
        userAgent
        // Encrypted sign-in storage, settings and the connection take a while to set up. They're built
        // off the main thread so the first frame doesn't wait; MainActivity waits for them instead.
        Thread({
            client
            runCatching { io.github.idea90.cordial.notify.Reminders.scheduleAll(this, client.prefs) }
            // Make sure the plugin sandbox works on this phone (once per version).
            runCatching { io.github.idea90.cordial.plugins.Scripts.selfTestOnce(this) }
        }, "client-start").start()
    }

    /**
     * A normal browser user agent, the same one the sign-in page uses. Asking WebView for it starts
     * WebView, which takes a few hundred milliseconds, so it's kept until WebView or Android updates.
     */
    val userAgent: String by lazy {
        val sp = getSharedPreferences("startup", MODE_PRIVATE)
        val key = runCatching {
            android.webkit.WebView.getCurrentWebViewPackage()?.let { "${it.packageName}:${it.longVersionCode}" }
        }.getOrNull() + "|" + Build.FINGERPRINT
        val cached = sp.getString("user_agent", null)
        if (cached != null && sp.getString("user_agent_key", null) == key) {
            cached
        } else {
            val fresh = runCatching { WebSettings.getDefaultUserAgent(this) }.getOrNull()
                ?.replace("; wv", "")
                ?.replace(Regex("Version/[\\d.]+ "), "")
            if (fresh != null) sp.edit().putString("user_agent", fresh).putString("user_agent_key", key).apply()
            fresh ?: "Mozilla/5.0 (Linux; Android)"
        }
    }

    private val clientLazy = lazy {
        DiscordClient(this, userAgent).also { c ->
            c.onNotify = { m, ch -> notifier.show(m, ch) }
            c.onRead = { id -> notifier.cancel(id) }
            c.onIncomingCall = { ch -> if (ch != null) notifier.showCall(ch) else notifier.cancelCall() }
        }
    }

    /** Built on a background thread at start-up; touching it before then waits for it. */
    val client: DiscordClient by clientLazy

    /** True once [client] is built, so reading it won't wait. */
    val clientBuilt: Boolean get() = clientLazy.isInitialized()

    val notifier: Notifier by lazy { Notifier(this, client) }

    /** True when GIFs and animated emoji should move. With Play GIFs off, or Data saver on, they show their first frame. */
    private fun animateImages(): Boolean = !clientBuilt || client.prefs.let { it.autoplayGifs && !it.savingData() }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            // GIFs are played by drawing each frame ourselves on the main thread. Android's own
            // animated drawable decodes frames for the drawing thread, which then waits on them,
            // and with many moving server icons on screen that wait could freeze the app.
            // Animated WebP stickers show their first frame.
            val animated = GifDecoder.Factory()
            // Returning no decoder makes Coil fall back to its plain one, which shows the first frame.
            add(coil.decode.Decoder.Factory { result, options, loader ->
                if (animateImages()) animated.create(result, options, loader) else null
            })
            add(VideoFrameDecoder.Factory())
            // Gallery previews for the photo picker, made by Android's media store.
            add(io.github.idea90.cordial.ui.GalleryThumbKeyer())
            add(io.github.idea90.cordial.ui.GalleryThumbFetcher.Factory())
        }
        // Pictures stay in normal memory instead of being moved into the GPU's memory. On the
        // Pixel 9, the drawing thread stalled for 18 seconds at a time with almost nothing to
        // draw, right when sign-in loads dozens of icons at once. Moving each picture into GPU
        // memory competes with the drawing thread for the GPU, so this takes that out.
        .allowHardware(false)
        .eventListener(CrashLog.imageListener)
        .crossfade(true)
        .build()
}
