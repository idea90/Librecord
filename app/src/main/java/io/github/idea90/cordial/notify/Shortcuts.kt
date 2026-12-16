package io.github.idea90.cordial.notify

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import coil.imageLoader
import coil.request.ImageRequest
import coil.transform.CircleCropTransformation
import io.github.idea90.cordial.R
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.ui.MainActivity

/** Your top direct messages as app shortcuts: long-press Librecord's icon, or drag one to the home screen. */
object Shortcuts {
    private var last: List<String> = emptyList()

    suspend fun update(context: Context, c: DiscordClient) {
        val dms = c.sortedDms().take(4)
        val ids = dms.map { it.id + it.title }
        if (ids == last) return
        last = ids
        val list = dms.mapIndexed { i, ch ->
            val single = ch.recipients.singleOrNull()
            val url = if (ch.type == ChannelType.DM && single != null) Cdn.avatar(single, 128) else Cdn.groupIcon(ch)
            val icon = url?.let { load(context, it) } ?: IconCompat.createWithResource(context, R.mipmap.ic_launcher)
            ShortcutInfoCompat.Builder(context, ch.id)
                .setShortLabel(ch.title.take(25).ifEmpty { "Chat" })
                .setLongLabel(ch.title.ifEmpty { "Chat" })
                .setIcon(icon)
                .setIntent(
                    Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
                        .putExtra(Notifier.EXTRA_CHANNEL, ch.id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
                .setLongLived(true)
                .setRank(i)
                .build()
        }
        runCatching { ShortcutManagerCompat.setDynamicShortcuts(context, list) }
    }

    private suspend fun load(context: Context, url: String): IconCompat? = runCatching {
        val req = ImageRequest.Builder(context).data(url).size(128).allowHardware(false)
            .transformations(CircleCropTransformation()).build()
        val d = context.imageLoader.execute(req).drawable as? BitmapDrawable ?: return null
        IconCompat.createWithBitmap(d.bitmap.copy(Bitmap.Config.ARGB_8888, false))
    }.getOrNull()
}
