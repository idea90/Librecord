package io.github.idea90.cordial.ui

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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

private val normalTypes = setOf(0, 19, 20, 21, 23)

fun Message.isNormal() = type in normalTypes

/** Whether [m] continues the run of messages started by [prev], so it skips the name and avatar. */
fun groupsWith(prev: Message?, m: Message): Boolean =
    prev != null && prev.author.id == m.author.id && prev.isNormal() && m.isNormal() &&
        m.referencedId == null && m.referenced == null &&
        Format.sameDay(prev.timestamp, m.timestamp) && Format.minutesApart(prev.timestamp, m.timestamp) < 7

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageItem(
    c: DiscordClient,
    m: Message,
    grouped: Boolean,
    onLongPress: () -> Unit,
    onOpenImage: (String) -> Unit,
    onReact: (Reaction) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = {}, onLongClick = onLongPress)
            .padding(start = 12.dp, end = 12.dp, top = if (grouped) 1.dp else 12.dp, bottom = 1.dp)
    ) {
        if (m.referencedId != null || m.referenced != null) ReplyPreview(m.referenced)
        if (!m.isNormal()) {
            SystemLine(m)
            return@Column
        }
        Row {
            if (grouped) Spacer(Modifier.width(40.dp)) else Avatar(m.author, 40.dp)
            Column(
                Modifier.weight(1f).padding(start = 12.dp).alpha(if (m.pending) 0.55f else 1f)
            ) {
                if (!grouped) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            m.author.displayName,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (m.author.bot) BotBadge()
                        Text(
                            Format.stamp(m.timestamp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                if (m.content.isNotBlank()) MessageBody(c, m)
                for (a in m.attachments) AttachmentView(a, onOpenImage)
                for (e in m.embeds) EmbedView(c, m, e, onOpenImage)
                if (m.reactions.isNotEmpty()) Reactions(m.reactions, onReact)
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

@Composable
private fun BotBadge() {
    Text(
        "BOT",
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.primary).padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

@Composable
private fun ReplyPreview(ref: Message?) {
    Row(
        Modifier.padding(start = 20.dp, bottom = 4.dp),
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
                "Original message was deleted",
                style = MaterialTheme.typography.bodySmall,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
        } else {
            Avatar(ref.author, 16.dp, Modifier.padding(start = 4.dp))
            Text(
                ref.author.displayName,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 1,
                modifier = Modifier.padding(start = 6.dp),
            )
            Text(
                ref.content.replace('\n', ' ').ifBlank { if (ref.attachments.isNotEmpty()) "Sent an attachment" else "…" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

@Composable
private fun SystemLine(m: Message) {
    val who = m.author.displayName
    val text = when (m.type) {
        1 -> "$who added someone to the group."
        2 -> "$who removed someone from the group."
        3 -> "$who started a call."
        4 -> "$who changed the channel name: ${m.content}"
        5 -> "$who changed the channel icon."
        6 -> "$who pinned a message."
        7 -> "$who joined the server."
        8, 9, 10, 11 -> "$who boosted the server."
        18 -> "$who started a thread: ${m.content}"
        else -> m.content.ifBlank { "System message" }
    }
    Row(Modifier.padding(start = 52.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(
            Format.stamp(m.timestamp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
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
    val linkColor = Color(0xFF7FB0FF)
    val mentionStyle = SpanStyle(color = Color(0xFFC9DAFF), background = scheme.primary.copy(alpha = 0.22f), fontWeight = FontWeight.Medium)
    val codeBg = scheme.surfaceContainerHighest
    val spoilerBg = scheme.surfaceContainerHighest
    val jumbo = spans.any { it is Markdown.Span.Emoji } &&
        spans.all { it is Markdown.Span.Emoji || (it is Markdown.Span.Text && it.text.isBlank()) } &&
        spans.count { it is Markdown.Span.Emoji } <= 27
    val emojiSize = if (jumbo) 2.4.em else 1.35.em
    val inline = HashMap<String, InlineTextContent>()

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
                        ?: "unknown-user"
                    put("@$name", mentionStyle)
                }
                is Markdown.Span.ChannelMention -> put("#" + (c.channel(s.id)?.title ?: "unknown"), mentionStyle)
                is Markdown.Span.RoleMention -> put("@" + (c.roleName(s.id) ?: "role"), mentionStyle)
                is Markdown.Span.Everyone -> put(s.text, mentionStyle)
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
    Text(text, style = style, inlineContent = inline)
}

@Composable
private fun AttachmentView(a: Attachment, onOpenImage: (String) -> Unit) {
    val uri = LocalUriHandler.current
    if (a.isImage && a.url.isNotEmpty()) {
        val w = a.width
        val h = a.height
        val ratio = if (w != null && h != null && h > 0) (w.toFloat() / h).coerceIn(0.5f, 2.5f) else 1.5f
        AsyncImage(
            model = a.proxyUrl ?: a.url,
            contentDescription = a.filename,
            contentScale = ContentScale.Crop,
            modifier = Modifier.padding(top = 6.dp)
                .widthIn(max = if (ratio < 1f) 220.dp else 320.dp)
                .fillMaxWidth()
                .aspectRatio(ratio)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable { onOpenImage(a.url) },
        )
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
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Column(Modifier.padding(start = 10.dp)) {
                    Text(a.filename, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color(0xFF7FB0FF))
                    Text(Format.size(a.size), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun EmbedView(c: DiscordClient, m: Message, e: Embed, onOpenImage: (String) -> Unit) {
    val uri = LocalUriHandler.current
    if (e.type == "image" || e.type == "gifv") {
        val img = e.thumbnailUrl ?: e.imageUrl ?: return
        AsyncImage(
            model = img,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.padding(top = 6.dp).widthIn(max = 320.dp).heightIn(max = 320.dp)
                .clip(RoundedCornerShape(10.dp)).clickable { onOpenImage(img) },
        )
        return
    }
    if (e.title == null && e.description == null && e.imageUrl == null && e.thumbnailUrl == null) return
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
                        color = if (url != null) Color(0xFF7FB0FF) else MaterialTheme.colorScheme.onSurface,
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
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Reactions(reactions: List<Reaction>, onReact: (Reaction) -> Unit) {
    FlowRow(
        Modifier.padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (r in reactions) {
            Surface(
                onClick = { onReact(r) },
                shape = RoundedCornerShape(8.dp),
                color = if (r.me) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                border = if (r.me) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
            ) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val id = r.emojiId
                    if (id != null) {
                        AsyncImage(model = Cdn.emoji(id, r.animated), contentDescription = r.name, modifier = Modifier.size(18.dp))
                    } else {
                        Text(r.name, fontSize = 15.sp)
                    }
                    Text(
                        r.count.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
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
