package io.github.idea90.cordial.data

/** Works out which channels you can see, the same way Discord does. */
object Permissions {
    const val ADMINISTRATOR = 1L shl 3
    const val VIEW_CHANNEL = 1L shl 10
    const val SEND_MESSAGES = 1L shl 11
    const val MANAGE_MESSAGES = 1L shl 13
    const val ATTACH_FILES = 1L shl 15
    const val CREATE_INSTANT_INVITE = 1L shl 0
    const val SEND_MESSAGES_IN_THREADS = 1L shl 38
    const val CREATE_PUBLIC_THREADS = 1L shl 35
    const val CHANGE_NICKNAME = 1L shl 26
    const val CREATE_PRIVATE_THREADS = 1L shl 36
    const val ALL = -1L

    fun base(guild: Guild, myId: String): Long {
        if (guild.ownerId == myId) return ALL
        val roles = guild.myRoles ?: return ALL
        var perms = guild.roles.firstOrNull { it.id == guild.id }?.permissions ?: 0L
        for (r in guild.roles) if (r.id in roles) perms = perms or r.permissions
        return if (perms and ADMINISTRATOR != 0L) ALL else perms
    }

    fun forChannel(guild: Guild, channel: Channel, myId: String, known: Long? = null): Long {
        val base = known ?: base(guild, myId)
        if (base == ALL) return ALL
        val roles = guild.myRoles ?: return ALL
        var perms = base
        channel.overwrites.firstOrNull { it.id == guild.id }?.let {
            perms = (perms and it.deny.inv()) or it.allow
        }
        var allow = 0L
        var deny = 0L
        for (o in channel.overwrites) {
            if (o.type == 0 && o.id != guild.id && o.id in roles) {
                allow = allow or o.allow
                deny = deny or o.deny
            }
        }
        perms = (perms and deny.inv()) or allow
        channel.overwrites.firstOrNull { it.type == 1 && it.id == myId }?.let {
            perms = (perms and it.deny.inv()) or it.allow
        }
        return perms
    }

    fun canView(guild: Guild, channel: Channel, myId: String, known: Long? = null): Boolean =
        forChannel(guild, channel, myId, known) and VIEW_CHANNEL != 0L

    fun canSend(guild: Guild, channel: Channel, myId: String): Boolean =
        forChannel(guild, channel, myId) and SEND_MESSAGES != 0L

    fun has(guild: Guild, channel: Channel, myId: String, bit: Long): Boolean =
        forChannel(guild, channel, myId) and bit != 0L
}
