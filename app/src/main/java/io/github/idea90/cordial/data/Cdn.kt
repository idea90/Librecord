package io.github.idea90.cordial.data

/** Image addresses on Discord's CDN. */
object Cdn {
    private const val BASE = "https://cdn.discordapp.com"

    fun avatar(u: User, size: Int = 64): String {
        val a = u.avatar
        if (a != null) {
            val ext = if (a.startsWith("a_")) "gif" else "png"
            return "$BASE/avatars/${u.id}/$a.$ext?size=$size"
        }
        val index = if (u.discriminator == "0" || u.discriminator.isBlank()) {
            ((u.id.toLongOrNull() ?: 0L) ushr 22) % 6
        } else {
            (u.discriminator.toLongOrNull() ?: 0L) % 5
        }
        return "$BASE/embed/avatars/$index.png"
    }

    /** [still] asks for the first frame of an animated icon as a plain picture. */
    fun guildIcon(g: Guild, size: Int = 96, still: Boolean = false): String? = g.icon?.let {
        val ext = if (it.startsWith("a_") && !still) "gif" else "png"
        "$BASE/icons/${g.id}/$it.$ext?size=$size"
    }

    fun guildBanner(g: Guild, size: Int = 600): String? = g.banner?.let {
        val ext = if (it.startsWith("a_")) "gif" else "png"
        "$BASE/banners/${g.id}/$it.$ext?size=$size"
    }

    fun groupIcon(c: Channel): String? = c.icon?.let { "$BASE/channel-icons/${c.id}/$it.png?size=64" }

    fun emoji(id: String, animated: Boolean, size: Int = 48): String =
        "$BASE/emojis/$id.${if (animated) "gif" else "png"}?size=$size"
}
