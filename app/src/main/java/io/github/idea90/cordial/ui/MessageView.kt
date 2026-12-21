@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import io.github.idea90.cordial.data.StickerItem
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.blur
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.idea90.cordial.data.Attachment
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Embed
import io.github.idea90.cordial.data.Markdown
import io.github.idea90.cordial.data.Message
import io.github.idea90.cordial.data.Reaction
import io.github.idea90.cordial.data.Component
import io.github.idea90.cordial.data.Poll
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.ArrowDropDown

private val normalTypes = setOf(0, 19, 20, 21, 23)

fun Message.isNormal() = type in normalTypes

/** Whether [m] continues the run of messages started by [prev], so it skips the name and avatar. */
fun groupsWith(prev: Message?, m: Message): Boolean =
    prev != null && prev.author.id == m.author.id && prev.isNormal() && m.isNormal() &&
        m.referencedId == null && m.referenced == null && m.interactionName == null &&
        Format.sameDay(prev.timestamp, m.timestamp) && Format.minutesApart(prev.timestamp, m.timestamp) < 7

/** Whether [m] mentions the signed-in user, directly, by role or with @everyone. */
fun mentionsMe(c: DiscordClient, m: Message): Boolean {
    val me = c.me?.id ?: return false
    if (m.mentions.any { it.id == me } || m.mentionEveryone) return true
    if (m.mentionRoles.isEmpty()) return false
    val mine = c.guild(m.guildId ?: c.channel(m.channelId)?.guildId)?.myRoles.orEmpty()
    return m.mentionRoles.any { it in mine }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageItem(
    c: DiscordClient,
    m: Message,
    grouped: Boolean,
    onLongPress: () -> Unit,
    onOpenImage: (String) -> Unit,
    onReact: (Reaction) -> Unit,
    highlighted: Boolean = false,
    onSwipeReply: (() -> Unit)? = null,
    onSwipeBack: (() -> Unit)? = null,
    onClick: () -> Unit = {},
) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val threshold = with(density) { 72.dp.toPx() }
    val offset = remember(m.id) { Animatable(0f) }
    val guildId = m.guildId ?: c.channel(m.channelId)?.guildId
    val look = LocalLook.current
    val compact = c.prefs.compact
    val bubbles = look.bubbles && !compact
    val mine = m.author.id == c.me?.id
    val avatar = look.avatarSize
    val mention = remember(m.id, m.mentions, m.mentionRoles, c.me) { mentionsMe(c, m) }
    val flash by animateColorAsState(
        when {
            highlighted -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
            mention -> Color(0x26F0B232)
            else -> Color.Transparent
        },
        label = "flash",
    )
    val swipe = if (!look.swipe || (onSwipeReply == null && onSwipeBack == null)) Modifier else Modifier.draggable(
        orientation = Orientation.Horizontal,
        state = rememberDraggableState { d ->
            scope.launch {
                val next = (offset.value + d).let {
                    when {
                        it < 0 && onSwipeReply == null -> 0f
                        it > 0 && onSwipeBack == null -> 0f
                        else -> it.coerceIn(-threshold * 1.4f, threshold * 1.4f)
                    }
                }
                offset.snapTo(next)
            }
        },
        onDragStopped = {
            val v = offset.value
            if (v <= -threshold) onSwipeReply?.invoke()
            if (v >= threshold) onSwipeBack?.invoke()
            offset.animateTo(0f)
        },
    )
    Box(Modifier.fillMaxWidth().then(swipe)) {
        if (offset.value < -8f) {
            Icon(
                Icons2.Reply, contentDescription = null,
                tint = if (offset.value <= -threshold) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 20.dp),
            )
        }
        Column(
            Modifier.fillMaxWidth()
                .graphicsLayer { translationX = offset.value }
                .background(flash)
                .then(if (mention) Modifier.drawBehind { drawRect(Color(0xFFF0B232), size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)) } else Modifier)
                .combinedClickable(onClick = onClick, onLongClick = onLongPress)
                .padding(start = 12.dp, end = 12.dp, top = if (grouped || compact) (if (bubbles) 2.dp else 1.dp) else (12 * look.spacing).dp, bottom = 1.dp)
        ) {
            if (m.referencedId != null || m.referenced != null) {
                val shown = m.referenced ?: m.referencedId?.let { c.cachedMessage(m.channelId, it) }
                ReplyPreview(c, guildId, shown, m.referenceDeleted) {
                    val ref = m.referencedId ?: m.referenced?.id
                    if (ref != null) nav.openMessage(m.channelId, ref)
                }
            }
            if (m.interactionName != null && m.referencedId == null && !grouped) {
                Text(
                    (m.interactionUser?.let { "$it used " } ?: "Used ") + "/" + m.interactionName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 48.dp, bottom = 2.dp),
                )
            }
            if (!m.isNormal()) {
                SystemLine(c, m)

                m.thread?.let { ThreadChip(it) { nav.openChannel(it.id) } }
                return@Column
            }
            val nameColor = c.roleColor(guildId, m.author.id)
                .let { if (it != 0 && look.roleColors) Color(0xFF000000 or it.toLong()) else MaterialTheme.colorScheme.onSurface }
            val name = c.nameIn(guildId, m.author).let { n -> m.member?.nick ?: n }
            val openProfile = { nav.openProfile(m.author.id, guildId) }
            val bubbleShape = RoundedCornerShape(
                topStart = if (!mine && grouped) (6 * look.radius).dp else (18 * look.radius).dp,
                topEnd = if (mine && grouped) (6 * look.radius).dp else (18 * look.radius).dp,
                bottomStart = (if (mine) 18 else 6).let { (it * look.radius).dp },
                bottomEnd = (if (mine) 6 else 18).let { (it * look.radius).dp },
            )
            val bubbleColor = if (mine) LocalChatTone.current?.card ?: MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
            Row(horizontalArrangement = if (bubbles && mine) Arrangement.End else Arrangement.Start) {
                if (compact || (bubbles && mine)) {
                    // Compact: time and name on the same line as the text. Bubbles: no avatar on your own.
                    if (bubbles) Spacer(Modifier.width(48.dp))
                } else if (grouped) Spacer(Modifier.width(avatar)) else Avatar(m.author, avatar, Modifier.clickable(onClick = openProfile))
                Column(
                    Modifier.weight(1f, fill = !bubbles)
                        .padding(start = if (compact || (bubbles && mine)) 0.dp else if (bubbles) 8.dp else 12.dp)
                        .then(
                            if (bubbles) Modifier.clip(bubbleShape).background(bubbleColor).padding(horizontal = 12.dp, vertical = 7.dp)
                            else Modifier
                        )
                        .alpha(if (m.pending) 0.55f else 1f)
                ) {
                    if (compact) {
                        if (!grouped) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                Format.clock(m.timestamp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                name, fontWeight = FontWeight.SemiBold, color = nameColor, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 6.dp).weight(1f, fill = false).clickable(onClick = openProfile),
                            )
                            if (m.author.bot) BotBadge()
                        }
                    } else if (!grouped && !(bubbles && mine)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                name,
                                fontWeight = FontWeight.SemiBold,
                                color = nameColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false).clickable(onClick = openProfile),
                            )
                            if (m.author.bot) BotBadge()
                            if (!bubbles) Text(
                                Format.stamp(m.timestamp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                    // A message that is only a GIF or image link shows the picture without the link, as in Discord.
                    val translation = c.translations[m.id]
                    if (m.content.isNotBlank() && !(c.prefs.showEmbeds && mediaOnlyLabel(m) != null)) {
                        val translated = translation?.text
                        if (translated != null) MessageBody(c, m.copy(content = translated)) else MessageBody(c, m)
                    }
                    if (translation != null) TranslationNote(c, m, translation)
                    if (bubbles) {
                        Text(
                            Format.clock(m.timestamp) + if (m.editedTimestamp != null) " · edited" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(if (mine) Alignment.End else Alignment.Start),
                        )
                    } else if (m.editedTimestamp != null && m.content.isNotBlank()) {
                        Text("(edited)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    for (a in m.attachments) AttachmentView(c, a, m.flags and 8192 != 0, onOpenImage)
                    if (m.pending && m.attachments.isNotEmpty()) UploadProgress(c, m)
                    for (st in m.stickers) StickerView(st)
                    if (c.prefs.showEmbeds) for (e in m.embeds) EmbedView(c, m, e, onOpenImage)
                    for (code in remember(m.content) { inviteCodes(m.content) }) InviteCard(c, code)
                    if (m.components.isNotEmpty()) ComponentsView(c, m, m.components, onOpenImage)
                    m.forward?.let { f -> ForwardView(c, m, f, onOpenImage) }
                    m.poll?.let { PollView(c, m, it) }
                    if (m.content.all { it.isWhitespace() || Character.getType(it) == Character.FORMAT.toInt() } && m.attachments.isEmpty()
 && m.stickers.isEmpty() && m.embeds.isEmpty() &&
                        m.components.isEmpty() && m.forward == null && m.poll == null
                    ) {
                        Text(
                            when {
                                m.flags and 128 != 0 -> "$name is thinking…"
                                m.raw != null -> "Librecord can't show this message yet. Press and hold it to copy its data."
                                else -> "Librecord can't show this message yet."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (m.reactions.isNotEmpty()) Reactions(c, m, onReact)
                    m.thread?.let { ThreadChip(it) { nav.openChannel(it.id) } }
                    if (m.failed) {
                        Text(
                            "Not sent. Press and hold to remove it.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThreadChip(t: io.github.idea90.cordial.data.Channel, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.padding(top = 6.dp).widthIn(max = 320.dp),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons2.Thread, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.padding(start = 8.dp)) {
                Text(t.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (t.messageCount > 0) "${t.messageCount} messages" else "Open thread",
                    style = MaterialTheme.typography.labelSmall, color = LocalLook.current.link,
                )
            }
        }
    }
}

/** With Hide media on, blurs a picture until it's tapped. */
@Composable
private fun MediaVeil(c: DiscordClient, key: String, modifier: Modifier, spoiler: Boolean = false, content: @Composable (Modifier) -> Unit) {
    var shown by remember(key) { mutableStateOf(false) }
    if ((!c.prefs.hideMedia && !spoiler) || shown) {
        Box(modifier) { content(Modifier) }
        return
    }
    val canBlur = android.os.Build.VERSION.SDK_INT >= 31
    Box(modifier) {
        content(if (canBlur) Modifier.blur(40.dp) else Modifier.alpha(0f))
        Box(
            Modifier.matchParentSize().clip(RoundedCornerShape(10.dp))
                .background(if (canBlur) Color.Black.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceContainerHighest)
                .clickable { shown = true },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (spoiler) "SPOILER" else "Tap to show",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (spoiler) FontWeight.Bold else null,
                color = Color.White,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.5f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun StickerView(st: StickerItem) {
    if (st.formatType == 3) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(8.dp),
            modifier = Modifier.padding(top = 6.dp),
        ) { Text("Sticker: ${st.name}", modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.labelMedium) }
        return
    }
    val ext = if (st.formatType == 4) "gif" else "png"
    AsyncImage(
        model = "https://media.discordapp.net/stickers/${st.id}.$ext?size=320",
        contentDescription = st.name,
        modifier = Modifier.padding(top = 6.dp).size(160.dp),
    )
}

@Composable
private fun BotBadge() {
    Text(
        "BOT",
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.primary).padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

@Composable
private fun ReplyPreview(c: DiscordClient, guildId: String?, ref: Message?, deleted: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.padding(start = 20.dp, bottom = 4.dp).clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A small bent line pointing at the message below.
        Box(
            Modifier.padding(top = 8.dp).width(28.dp).height(10.dp)
                .clip(RoundedCornerShape(topStart = 6.dp))
                .background(MaterialTheme.colorScheme.outline)
                .padding(start = 2.dp, top = 2.dp)
                .clip(RoundedCornerShape(topStart = 5.dp))
                .background(MaterialTheme.colorScheme.surface)
        )
        if (ref == null) {
            Text(
                if (deleted) "Original message was deleted" else "Replying to a message",

                style = MaterialTheme.typography.bodySmall,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
        } else {
            val color = c.roleColor(guildId, ref.author.id)
            Avatar(ref.author, 16.dp, Modifier.padding(start = 4.dp))
            Text(
                c.nameIn(guildId, ref.author),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = if (color != 0) Color(0xFF000000 or color.toLong()) else MaterialTheme.colorScheme.secondary,
                maxLines = 1,
                modifier = Modifier.padding(start = 6.dp),
            )
            Text(
                previewText(ref, c).replace('\n', ' '),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

/** What a system message says, and the icon beside it. */
internal fun systemText(c: DiscordClient, m: Message): Pair<String, ImageVector> {
    val mine = m.author.id == c.me?.id
    val who = if (mine) "You" else m.author.displayName
    val other = m.mentions.firstOrNull()?.let { if (it.id == c.me?.id) "you" else it.displayName } ?: "someone"
    val place = if (c.channel(m.channelId)?.isThread == true) "the thread" else "the group"
    val (text, icon) = when (m.type) {
        1 -> "$who added $other to $place." to Icons2.PersonAdd
        2 -> (if (m.mentions.firstOrNull()?.id == m.author.id) "$who left $place." else "$who removed $other from $place.") to Icons2.Person
        3 -> "$who started a call." to Icons2.Phone
        4 -> (if (m.content.isBlank()) "$who changed the channel name." else "$who changed the channel name to ${m.content}.") to Icons2.Edit
        5 -> "$who changed the channel icon." to Icons2.Edit
        6 -> "$who pinned a message." to Icons2.Pin
        7 -> "$who joined the server." to Icons2.PersonAdd
        8, 9, 10, 11 -> "$who boosted the server${m.content.toIntOrNull()?.takeIf { it > 1 }?.let { " $it times" } ?: ""}." to Icons2.Star
        12 -> "$who followed ${m.content.ifBlank { "a channel" }} here." to Icons2.Megaphone
        18 -> "$who started a thread: ${m.content}" to Icons2.Thread
        24 -> "AutoMod blocked a message." to Icons2.Shield
        27 -> "$who started a stage: ${m.content}" to Icons2.Volume
        28 -> "$who ended the stage: ${m.content}" to Icons2.Volume
        29 -> "$who is now a speaker." to Icons2.Mic
        30 -> "$who asked to speak." to Icons2.Mic
        31 -> "$who changed the stage topic to ${m.content}." to Icons2.Volume
        36 -> "$who paused invites and DMs for safety." to Icons2.Shield
        37 -> "$who turned safety actions back off." to Icons2.Shield
        38 -> "$who reported a raid." to Icons2.Shield
        39 -> "$who reported a false alarm." to Icons2.Shield
        46 -> "A poll has ended." to Icons2.Poll
        65 -> "$who started a voice hangout." to Icons2.Volume
        67 -> {
            // Discord posts this in the DM, written by whoever accepted.
            val them = c.channel(m.channelId)?.recipients?.firstOrNull()?.displayName ?: "them"
            (if (mine) "You accepted $them's friend request." else "$who accepted your friend request. You're friends now.") to Icons2.PersonAdd
        }
        else -> m.content.ifBlank { "$who did something Librecord can't show yet." } to Icons2.Chat
    }
    return text to icon
}

@Composable
private fun SystemLine(c: DiscordClient, m: Message) {
    val (text, icon) = systemText(c, m)
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(scheme.primary.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(16.dp)) }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
            Text(Format.stamp(m.timestamp), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
    }
}

/** Discord Markdown outside a message, such as a profile's About me. */
@Composable
fun MarkdownText(c: DiscordClient, text: String) {
    val blocks = remember(text) { Markdown.parse(text) }
    val revealed = remember(text) { mutableStateOf(false) }
    Column { MarkdownBlocks(c, null, blocks, revealed) }
}

@Composable
fun MessageBody(c: DiscordClient, m: Message) {
    val blocks = remember(m.content) { Markdown.parse(m.content) }
    val revealed = remember(m.id) { mutableStateOf(false) }
    MarkdownBlocks(c, m, blocks, revealed)
}

@Composable
private fun MarkdownBlocks(c: DiscordClient, m: Message?, blocks: List<Markdown.Block>, revealed: MutableState<Boolean>) {
    for (b in blocks) {
        when (b) {
            is Markdown.Block.Paragraph -> RichText(c, m, b.spans, MaterialTheme.typography.bodyLarge, revealed)
            is Markdown.Block.Heading -> RichText(
                c, m, b.spans,
                when (b.level) {
                    1 -> MaterialTheme.typography.titleLarge
                    2 -> MaterialTheme.typography.titleMedium
                    else -> MaterialTheme.typography.titleSmall
                }.copy(fontWeight = FontWeight.Bold),
                revealed,
            )
            is Markdown.Block.Subtext -> RichText(
                c, m, b.spans,
                MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                revealed,
            )
            is Markdown.Block.Quote -> Row(Modifier.height(IntrinsicSize.Min).padding(vertical = 2.dp)) {
                Box(
                    Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.outline)
                )
                Box(Modifier.padding(start = 10.dp)) {
                    RichText(c, m, b.spans, MaterialTheme.typography.bodyLarge, revealed)
                }
            }
            is Markdown.Block.Code -> Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Text(
                    b.text,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    softWrap = false,
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(10.dp),
                )
            }
        }
    }
}

@Composable
private fun RichText(
    c: DiscordClient,
    m: Message?,
    spans: List<Markdown.Span>,
    style: TextStyle,
    revealed: MutableState<Boolean>,
) {
    val scheme = MaterialTheme.colorScheme
    val linkColor = LocalLook.current.link
    val mentionStyle = SpanStyle(color = LocalLook.current.mentionText, background = scheme.primary.copy(alpha = 0.22f), fontWeight = FontWeight.Medium)
    val codeBg = scheme.surfaceContainerHighest
    val spoilerBg = scheme.surfaceContainerHighest
    val jumbo = spans.any { it is Markdown.Span.Emoji } &&
        spans.all { it is Markdown.Span.Emoji || (it is Markdown.Span.Text && it.text.isBlank()) } &&
        spans.count { it is Markdown.Span.Emoji } <= 27
    val emojiSize = if (jumbo) 2.4.em else 1.35.em
    val inline = HashMap<String, InlineTextContent>()
    @Suppress("UNUSED_VARIABLE") val rev = c.usersRevision
    val missing = ArrayList<String>()

    val text: AnnotatedString = buildAnnotatedString {
        spans.forEachIndexed { index, s ->
            val st = s.style
            val decoration = when {
                st.underline && st.strike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                st.underline -> TextDecoration.Underline
                st.strike -> TextDecoration.LineThrough
                else -> null
            }
            var base = SpanStyle(
                fontWeight = if (st.bold) FontWeight.Bold else null,
                fontStyle = if (st.italic) FontStyle.Italic else null,
                textDecoration = decoration,
                fontFamily = if (st.code) FontFamily.Monospace else null,
                background = if (st.code) codeBg else Color.Unspecified,
            )
            val hidden = st.spoiler && !revealed.value
            if (hidden) base = base.merge(SpanStyle(color = Color.Transparent, background = spoilerBg))

            fun put(str: String, extra: SpanStyle? = null) {
                if (hidden) {
                    withLink(LinkAnnotation.Clickable("spoiler") { revealed.value = true }) {
                        withStyle(base) { append(str) }
                    }
                } else {
                    withStyle(if (extra != null) base.merge(extra) else base) { append(str) }
                }
            }

            when (s) {
                is Markdown.Span.Text -> put(s.text)
                is Markdown.Span.Link -> if (hidden) put(s.label) else {
                    withLink(LinkAnnotation.Url(s.url, TextLinkStyles(style = base.merge(SpanStyle(color = linkColor))))) {
                        append(s.label)
                    }
                }
                is Markdown.Span.UserMention -> {
                    val name = c.user(s.id)?.displayName
                        ?: m?.mentions?.firstOrNull { it.id == s.id }?.displayName
                        ?: run { missing.add(s.id); "unknown-user" }

                    put("@$name", mentionStyle)
                }
                is Markdown.Span.ChannelMention -> put("#" + (c.channel(s.id)?.title ?: "unknown"), mentionStyle)
                is Markdown.Span.RoleMention -> put("@" + (c.roleName(s.id) ?: "role"), mentionStyle)
                is Markdown.Span.Everyone -> put(s.text, mentionStyle)
                is Markdown.Span.Command -> put("/" + s.name, mentionStyle)
                is Markdown.Span.Timestamp -> put(Format.discordTime(s.seconds, s.format), SpanStyle(background = codeBg))

                is Markdown.Span.Emoji -> {
                    if (hidden) put(":${s.name}:") else {
                        val key = "emoji$index"
                        appendInlineContent(key, ":${s.name}:")
                        inline[key] = InlineTextContent(
                            Placeholder(emojiSize, emojiSize, PlaceholderVerticalAlign.Center)
                        ) {
                            AsyncImage(
                                model = Cdn.emoji(s.id, s.animated, if (jumbo) 96 else 48),
                                contentDescription = s.name,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
    if (missing.isNotEmpty()) {
        val gid = m?.guildId ?: m?.channelId?.let { c.channel(it)?.guildId }
        val ids = missing.toList()
        androidx.compose.runtime.LaunchedEffect(gid, ids) { ids.forEach { c.resolveUser(gid, it) } }
    }
    Text(text, style = style, inlineContent = inline)
}

@Composable
private fun AttachmentView(
c: DiscordClient, a: Attachment, voice: Boolean, onOpenImage: (String) -> Unit) {
    val uri = LocalUriHandler.current
    val ratioOf = { w: Int?, h: Int? -> if (w != null && h != null && h > 0) (w.toFloat() / h).coerceIn(0.5f, 2.5f) else 1.5f }
    val spoiler = a.filename.startsWith("SPOILER_")
    if (a.isVideo && a.url.isNotEmpty()) {
        val poster = (a.proxyUrl ?: a.url).let { if ("?" in it) "$it&format=jpeg" else "$it?format=jpeg" }
        if (spoiler) {
            MediaVeil(c, a.url, Modifier.padding(top = 6.dp), spoiler = true) { veil ->
                VideoPlayer(url = a.url, poster = poster, ratio = ratioOf(a.width, a.height), modifier = veil)
            }
        } else {
            VideoPlayer(url = a.url, poster = poster, ratio = ratioOf(a.width, a.height), modifier = Modifier.padding(top = 6.dp))
        }
    } else if ((a.isAudio || voice) && a.url.isNotEmpty()) {
        AudioPlayer(a.url, a.filename, a.durationSecs, if (voice) a.waveform ?: "" else a.waveform)
    } else if (a.isImage && a.url.isNotEmpty()) {
        val ratio = ratioOf(a.width, a.height)
        MediaVeil(c, a.url, Modifier.padding(top = 6.dp), spoiler = spoiler) { veil ->
        val small = c.prefs.savingData()
        AsyncImage(
            model = if (small && a.proxyUrl != null && a.width != null && a.height != null && a.width > 480) {
                val h = (a.height * 480L / a.width).toInt().coerceAtLeast(1)
                a.proxyUrl + (if ("?" in a.proxyUrl) "&" else "?") + "width=480&height=$h&format=webp&quality=lossy"
            } else a.proxyUrl ?: a.url,
            contentDescription = a.filename,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .widthIn(max = if (ratio < 1f) 220.dp else 320.dp)
                .fillMaxWidth()
                .aspectRatio(ratio)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable { onOpenImage(a.url) }
                .then(veil),
        )
        }
    } else {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.padding(top = 6.dp).widthIn(max = 320.dp).fillMaxWidth()
                .clickable(enabled = a.url.isNotEmpty()) { uri.openUri(a.url) },
        ) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        a.filename.substringAfterLast('.', "file").take(4).uppercase(),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Column(Modifier.padding(start = 10.dp).weight(1f)) {
                    Text(a.filename, maxLines = 1, overflow = TextOverflow.Ellipsis, color = LocalLook.current.link)
                    Text(Format.size(a.size), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val context = LocalContext.current
                IconButton(onClick = {
                    c.notice = if (saveFile(context, a.url, a.filename, false)) "Saving ${a.filename} to Downloads/Librecord." else "Couldn't save that file."
                }) { Icon(Icons2.Download, contentDescription = "Save") }
            }
        }
    }
}

@Composable
private fun EmbedView(c: DiscordClient, m: Message, e: Embed, onOpenImage: (String) -> Unit) {
    val uri = LocalUriHandler.current
    val yt = e.youtubeId
    if (yt != null) {
        YouTubePlayer(yt, e.thumbnailUrl, e.title) { uri.openUri(e.url ?: "https://www.youtube.com/watch?v=$yt") }
        return
    }
    if (e.type == "gifv" && e.videoUrl != null && c.prefs.autoplayGifs && !c.prefs.savingData()) {
        VideoPlayer(e.videoUrl, e.thumbnailUrl, 1.4f, autoLoop = true, modifier = Modifier.padding(top = 6.dp))
        return
    }
    if (e.type == "video" && e.videoUrl != null && e.title == null && e.description == null) {
        VideoPlayer(e.videoUrl, e.thumbnailUrl, 16f / 9f, modifier = Modifier.padding(top = 6.dp))
        return
    }
    if (e.type == "image" || e.type == "gifv") {
        val img = e.thumbnailUrl ?: e.imageUrl ?: return
        MediaVeil(c, img, Modifier.padding(top = 6.dp)) { veil ->
        AsyncImage(
            model = img,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.widthIn(max = 320.dp).heightIn(max = 320.dp)
                .clip(RoundedCornerShape(10.dp)).clickable { onOpenImage(img) }.then(veil),
        )
        }
        return
    }
    if (e.title == null && e.description == null && e.imageUrl == null && e.thumbnailUrl == null &&
        e.fields.isEmpty() && e.authorName == null && e.footer == null) return
    val bar = e.color?.let { Color(0xFF000000 or it.toLong()) } ?: MaterialTheme.colorScheme.outline
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.padding(top = 6.dp).widthIn(max = 360.dp).fillMaxWidth(),
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(bar))
            Column(Modifier.padding(10.dp).weight(1f)) {
                e.providerName?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                e.authorName?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
                e.title?.let { t ->
                    val url = e.url
                    Text(
                        t,
                        fontWeight = FontWeight.SemiBold,
                        color = if (url != null) LocalLook.current.link else MaterialTheme.colorScheme.onSurface,
                        modifier = if (url != null) Modifier.clickable { uri.openUri(url) } else Modifier,
                    )
                }
                e.description?.let { d ->
                    val blocks = remember(d) { Markdown.parse(d) }
                    val revealed = remember { mutableStateOf(false) }
                    Box(Modifier.padding(top = 2.dp)) {
                        Column { MarkdownBlocks(c, m, blocks, revealed) }
                    }
                }
                for ((name, value) in e.fields) {
                    Text(name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    val blocks = remember(value) { Markdown.parse(value) }
                    val revealed = remember { mutableStateOf(false) }
                    Column { MarkdownBlocks(c, m, blocks, revealed) }
                }
                val img = e.imageUrl ?: e.thumbnailUrl
                if (img != null) {
                    AsyncImage(
                        model = img,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(max = 240.dp)
                            .clip(RoundedCornerShape(6.dp)).clickable { onOpenImage(img) },
                    )
                }
                e.footer?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

// ---- Forwarded messages and polls ----

@Composable
private fun ForwardView(c: DiscordClient, m: Message, f: Message, onOpenImage: (String) -> Unit) {
    val nav = LocalNav.current
    val from = m.forwardChannelId?.let { c.channel(it) }
    Row(Modifier.padding(top = 4.dp).fillMaxWidth()) {
        Column(
            Modifier.drawBehind {
                drawRect(Color.Gray.copy(alpha = 0.5f), size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height))
            }.padding(start = 12.dp)
        ) {
            Text(
                "↪ Forwarded",
                style = MaterialTheme.typography.labelMedium,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (f.content.isNotBlank()) MessageBody(c, f)
            for (a in f.attachments) AttachmentView(c, a, f.flags and 8192 != 0, onOpenImage)
            for (st in f.stickers) StickerView(st)
            if (c.prefs.showEmbeds) for (e in f.embeds) EmbedView(c, f, e, onOpenImage)
            if (f.components.isNotEmpty()) ComponentsView(c, f, f.components, onOpenImage)
            val where = from?.let { if (it.isDm) it.title else "#" + it.name }
            Text(
                listOfNotNull(where, Format.stamp(f.timestamp).ifBlank { null }).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp).then(
                    if (from != null && m.forwardMessageId != null) Modifier.clickable { nav.openMessage(from.id, m.forwardMessageId) } else Modifier
                ),
            )
        }
    }
}

@Composable
private fun PollView(c: DiscordClient, m: Message, p: Poll) {
    val total = p.answers.sumOf { it.count }
    val ended = p.finalized || p.expiry?.let { Format.parse(it)?.toInstant()?.isBefore(java.time.Instant.now()) } == true
    val voted = p.answers.any { it.meVoted }
    // Like Discord: until you vote you pick; afterwards you see the results and can take it back.
    val picking = !ended && !voted && !m.pending
    var chosen by remember(m.id) { mutableStateOf(setOf<Int>()) }
    var sending by remember(m.id) { mutableStateOf(false) }
    fun vote(ids: List<Int>) {
        sending = true
        c.votePoll(m, ids) { sending = false; chosen = emptySet() }
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.padding(top = 6.dp).widthIn(max = 420.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(p.question, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                if (p.multiselect) "Pick one or more" else "Pick one",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val top = p.answers.maxOfOrNull { it.count } ?: 0
            for (a in p.answers) {
                val share = if (total > 0) a.count.toFloat() / total else 0f
                val win = ended && a.count == top && top > 0
                val marked = a.meVoted || a.id in chosen
                Box(
                    Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .then(if (marked) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier)
                        .then(
                            if (picking && !sending) Modifier.clickable {
                                if (p.multiselect) chosen = if (a.id in chosen) chosen - a.id else chosen + a.id
                                else vote(listOf(a.id))
                            } else Modifier
                        )
                ) {
                    if (!picking) Box(Modifier.matchParentSize()) {
                        Box(
                            Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = if (win) 0.35f else 0.18f))
                        )
                    }
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val eid = a.emojiId
                        if (eid != null) AsyncImage(model = Cdn.emoji(eid, false, 48), contentDescription = a.emoji, modifier = Modifier.size(18.dp))
                        else if (!a.emoji.isNullOrEmpty()) Text(a.emoji)
                        Text(
                            a.text, modifier = Modifier.weight(1f).padding(start = if (eid != null || !a.emoji.isNullOrEmpty()) 6.dp else 0.dp),
                            fontWeight = if (win) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        if (picking) {
                            if (p.multiselect) Checkbox(checked = a.id in chosen, onCheckedChange = null, modifier = Modifier.size(20.dp))
                            else RadioButton(selected = false, onClick = null, modifier = Modifier.size(20.dp))
                        } else Text(
                            if (total > 0) "${(share * 100).toInt()}%" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val left = p.expiry?.let { Format.parse(it) }?.let { t ->
                val mins = java.time.Duration.between(java.time.ZonedDateTime.now(), t).toMinutes()
                when {
                    mins >= 60 * 24 -> "${mins / (60 * 24)}d left"
                    mins >= 60 -> "${mins / 60}h left"
                    mins > 0 -> "${mins}m left"
                    else -> null
                }
            }
            Row(Modifier.padding(top = 4.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull("$total vote" + if (total == 1) "" else "s", if (ended) "Poll closed" else left).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                when {
                    sending -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    picking && p.multiselect -> TextButton(onClick = { vote(chosen.toList()) }, enabled = chosen.isNotEmpty()) { Text("Vote") }
                    !ended && voted -> TextButton(onClick = { vote(emptyList()) }) { Text("Remove vote") }
                }
            }
        }
    }
}

// ---- Message components (Components V2 layouts, buttons, menus) ----


@Composable
private fun ComponentsView(c: DiscordClient, m: Message, list: List<Component>, onOpenImage: (String) -> Unit) {
    Column(Modifier.padding(top = 4.dp).widthIn(max = 420.dp)) {
        for (x in list) ComponentView(c, m, x, onOpenImage)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComponentView(c: DiscordClient, m: Message, x: Component, onOpenImage: (String) -> Unit) {
    when (x.type) {
        1 -> FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(top = 6.dp),
        ) { for (b in x.children) ComponentView(c, m, b, onOpenImage) }
        2 -> ComponentButton(c, m, x)
        3, 5, 6, 7, 8 -> ComponentSelect(c, m, x)
        9 -> Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) { for (t in x.children) ComponentView(c, m, t, onOpenImage) }
            x.accessory?.let { a -> Box(Modifier.padding(start = 10.dp)) { ComponentView(c, m, a, onOpenImage) } }
        }
        10 -> x.content?.takeIf { it.isNotBlank() }?.let { text ->
            val blocks = remember(text) { Markdown.parse(text) }
            val revealed = remember(m.id) { mutableStateOf(false) }
            Column(Modifier.padding(vertical = 2.dp)) { MarkdownBlocks(c, m, blocks, revealed) }
        }
        11 -> x.media.firstOrNull()?.let { url ->
            AsyncImage(
                model = url, contentDescription = x.description, contentScale = ContentScale.Crop,
                modifier = Modifier.size(80.dp).clip(RoundedCornerShape(8.dp)).clickable { onOpenImage(url) },
            )
        }
        12 -> MediaGallery(x.media, onOpenImage)
        13 -> Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(8.dp),
            modifier = Modifier.padding(top = 6.dp),
        ) {
            Text(
                "File: " + (x.filename ?: "attachment"), style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
        14 -> {
            val gap = if (x.spacing >= 2) 12.dp else 6.dp
            if (x.divider) HorizontalDivider(Modifier.padding(vertical = gap), color = MaterialTheme.colorScheme.outlineVariant)
            else Spacer(Modifier.height(gap * 2))
        }
        17 -> {
            val accent = x.accentColor?.let { Color(0xFF000000 or it.toLong()) }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
            ) {
                Column(
                    Modifier
                        .then(if (accent != null) Modifier.drawBehind {
                            drawRect(accent, size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height))
                        } else Modifier)
                        .padding(start = if (accent != null) 16.dp else 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)
                ) { for (t in x.children) ComponentView(c, m, t, onOpenImage) }
            }
        }
        else -> for (t in x.children) ComponentView(c, m, t, onOpenImage)
    }
}

@Composable
private fun MediaGallery(urls: List<String>, onOpenImage: (String) -> Unit) {
    if (urls.isEmpty()) return
    Column(Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))) {
        if (urls.size == 1) {
            AsyncImage(
                model = urls[0], contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).clickable { onOpenImage(urls[0]) },
            )
            return@Column
        }
        for (row in urls.chunked(2)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (u in row) AsyncImage(
                    model = u, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.weight(1f).aspectRatio(1f).clickable { onOpenImage(u) },
                )
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ComponentEmoji(x: Component) {
    val id = x.emojiId
    if (id != null) {
        AsyncImage(model = Cdn.emoji(id, false, 48), contentDescription = x.emoji, modifier = Modifier.size(18.dp))
    } else if (!x.emoji.isNullOrEmpty()) {
        Text(x.emoji)
    }
}

@Composable
private fun ComponentButton(c: DiscordClient, m: Message, x: Component) {
    val uri = LocalUriHandler.current
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = when (x.style) {
        1 -> scheme.primary to scheme.onPrimary
        3 -> Color(0xFF248046) to Color.White
        4 -> Color(0xFFDA373C) to Color.White
        else -> scheme.surfaceContainerHighest to scheme.onSurface
    }
    val link = x.style == 5 && x.url != null
    val busy = x.customId != null && c.interactionBusy(m.id + ":" + x.customId)
    Surface(
        onClick = {
            when {
                link -> uri.openUri(x.url!!)
                x.style == 6 -> c.notice = "Buying from apps isn't in Librecord."
                x.customId != null && !busy -> c.useComponent(m, x)
            }
        },
        enabled = !x.disabled && !m.pending,
        color = bg, contentColor = fg, shape = RoundedCornerShape(8.dp),
        modifier = Modifier.alpha(if (x.disabled) 0.5f else 1f),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = fg) else ComponentEmoji(x)
            x.label?.let { Text(it, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (link) Text("↗", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun ComponentSelect(c: DiscordClient, m: Message, x: Component) {
    var open by remember { mutableStateOf(false) }
    if (open) BotSelectDialog(c, m, x) { open = false }
    val busy = x.customId != null && c.interactionBusy(m.id + ":" + x.customId)
    Surface(
        onClick = {
            when {
                x.disabled || busy || m.pending -> Unit
                // User, role and channel menus would need their own pickers.
                x.type != 3 -> c.notice = "This kind of menu isn't in Librecord yet."
                else -> open = true
            }
        },
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().alpha(if (x.disabled) 0.5f else 1f),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                x.placeholder ?: "Choose an option", modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Reactions(c: DiscordClient, m: Message, onReact: (Reaction) -> Unit) {
    val reactions = m.reactions
    var who by remember(m.id) { mutableStateOf<Reaction?>(null) }
    who?.let { r -> ReactorsSheet(c, m, r) { who = null } }
    FlowRow(
        Modifier.padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (r in reactions) {
            if (r.normalCount > 0 || r.burstCount == 0) Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (r.me) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                border = if (r.me) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = { onReact(r) }, onLongClick = { who = r }),
            ) {
                ReactionContent(r, r.normalCount.coerceAtLeast(1))
            }
            // Super reactions get their own chip with a glowing edge in the emoji's colors.
            if (r.burstCount > 0) {
                val glow = r.burstColors.map { Color(0xFF000000 or (it.toLong() and 0xFFFFFF)) }
                    .ifEmpty { listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary) }
                val brush = androidx.compose.ui.graphics.Brush.linearGradient(if (glow.size == 1) glow + glow else glow)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (r.meBurst) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(if (r.meBurst) 2.dp else 1.5.dp, brush),
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(
                        onClickLabel = "Super reaction",
                        onClick = { if (!m.pending) c.toggleReaction(m, r.apiKey, burst = true) },
                        onLongClick = { who = r },
                    ),
                ) {
                    ReactionContent(r, r.burstCount, sparkle = true)
                }
            }
        }
    }
}

@Composable
private fun ReactionContent(r: Reaction, count: Int, sparkle: Boolean = false) {
    Row(Modifier.heightIn(min = 32.dp).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        val id = r.emojiId
        if (id != null) {
            AsyncImage(model = Cdn.emoji(id, r.animated), contentDescription = r.name, modifier = Modifier.size(20.dp))
        } else {
            Text(r.name, fontSize = 16.sp)
        }
        if (sparkle) Text("✨", fontSize = 11.sp, modifier = Modifier.padding(start = 2.dp))
        Text(
            count.toString(),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

@Composable
fun DayDivider(ts: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            Format.day(ts),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** Under a translated message: where it was translated from, and the way back to the original. */
@Composable
private fun TranslationNote(c: DiscordClient, m: Message, t: DiscordClient.Translation) {
    Text(
        when {
            t.failed -> "Couldn't translate this. Tap to try again."
            t.text == null -> "Translating…"
            else -> "Translated" + (t.from?.let { " from " + io.github.idea90.cordial.net.Translate.name(it) } ?: "") + " by Google · Show original"
        },
        style = MaterialTheme.typography.labelSmall,
        color = if (t.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 2.dp).clickable(enabled = t.text != null || t.failed) {
            if (t.failed) c.translate(m) else c.translations.remove(m.id)
        },
    )
}

/** A bar for files still going up to Discord. */
@Composable
private fun UploadProgress(c: DiscordClient, m: Message) {
    val p = m.nonce?.let { c.uploadProgress[it] }
    val total = m.attachments.sumOf { it.size }
    Column(Modifier.padding(top = 6.dp).widthIn(max = 320.dp)) {
        if (p == null) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
        else androidx.compose.material3.LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
        Text(
            when {
                p == null -> "Getting ready…"
                p >= 1f -> "Almost there…"
                else -> "Uploading ${(p * 100).toInt()}% of ${Format.size(total)}"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
