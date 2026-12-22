package io.github.idea90.cordial.data

/** Works out which channels you can see, the same way Discord does. */
object Permissions {
    const val ADMINISTRATOR = 1L shl 3
    const val VIEW_CHANNEL = 1L shl 10
    const val STREAM = 1L shl 9
    const val USE_SOUNDBOARD = 1L shl 42
    const val SEND_MESSAGES = 1L shl 11
    const val MANAGE_MESSAGES = 1L shl 13
    const val ATTACH_FILES = 1L shl 15
    const val CREATE_INSTANT_INVITE = 1L shl 0
    const val SEND_MESSAGES_IN_THREADS = 1L shl 38
    const val CREATE_PUBLIC_THREADS = 1L shl 35
    const val CHANGE_NICKNAME = 1L shl 26
    const val CREATE_PRIVATE_THREADS = 1L shl 36
    const val ALL = -1L
    const val KICK_MEMBERS = 1L shl 1
    const val BAN_MEMBERS = 1L shl 2
    const val MANAGE_CHANNELS = 1L shl 4
    const val MANAGE_GUILD = 1L shl 5
    const val MANAGE_NICKNAMES = 1L shl 27
    const val MANAGE_ROLES = 1L shl 28
    const val VIEW_AUDIT_LOG = 1L shl 7
    const val MODERATE_MEMBERS = 1L shl 40
    const val MANAGE_WEBHOOKS = 1L shl 29

    /** A permission bit with a name and what it allows, for the role and channel editors. */
    data class Bit(val bit: Long, val name: String, val about: String, val channel: Boolean)

    /** The permissions people change most, in Discord's order. [Bit.channel] marks ones a channel can override. */
    val named: List<Bit> = listOf(
        Bit(ADMINISTRATOR, "Administrator", "Every permission, and skips channel overrides. Risky.", false),
        Bit(VIEW_CHANNEL, "View channels", "See channels and read their messages.", true),
        Bit(MANAGE_CHANNELS, "Manage channels", "Create, edit and delete channels.", true),
        Bit(MANAGE_ROLES, "Manage roles", "Create and edit roles below their own, and channel permissions.", true),
        Bit(MANAGE_GUILD, "Manage server", "Change the server's name, region and settings.", false),
        Bit(VIEW_AUDIT_LOG, "View audit log", "See who changed what.", false),
        Bit(MANAGE_WEBHOOKS, "Manage webhooks", "Create, edit and delete webhooks.", true),
        Bit(CREATE_INSTANT_INVITE, "Create invites", "Invite people to the server.", true),
        Bit(CHANGE_NICKNAME, "Change nickname", "Change their own nickname.", false),
        Bit(MANAGE_NICKNAMES, "Manage nicknames", "Change other members' nicknames.", false),
        Bit(KICK_MEMBERS, "Kick members", "Remove members; they can join again with an invite.", false),
        Bit(BAN_MEMBERS, "Ban members", "Remove members for good.", false),
        Bit(MODERATE_MEMBERS, "Timeout members", "Stop members from talking for a while.", false),
        Bit(SEND_MESSAGES, "Send messages", "Talk in text channels.", true),
        Bit(SEND_MESSAGES_IN_THREADS, "Send messages in threads", "Talk in threads.", true),
        Bit(CREATE_PUBLIC_THREADS, "Create public threads", "Start threads everyone can see.", true),
        Bit(CREATE_PRIVATE_THREADS, "Create private threads", "Start invite-only threads.", true),
        Bit(1L shl 14, "Embed links", "Links show a preview.", true),
        Bit(ATTACH_FILES, "Attach files", "Upload files and images.", true),
        Bit(1L shl 6, "Add reactions", "React to messages.", true),
        Bit(1L shl 18, "Use external emoji", "Use emoji from other servers.", true),
        Bit(1L shl 17, "Mention everyone", "Use @everyone, @here and ping any role.", true),
        Bit(MANAGE_MESSAGES, "Manage messages", "Delete and pin others' messages, and skip slowmode.", true),
        Bit(1L shl 16, "Read message history", "See messages sent before they came in.", true),
        Bit(1L shl 31, "Use application commands", "Use slash commands.", true),
        Bit(1L shl 20, "Connect", "Join voice channels.", true),
        Bit(1L shl 21, "Speak", "Talk in voice channels.", true),
        Bit(1L shl 22, "Mute members", "Mute others in voice.", true),
        Bit(1L shl 23, "Deafen members", "Deafen others in voice.", true),
        Bit(1L shl 24, "Move members", "Move others between voice channels.", true),
    )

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
