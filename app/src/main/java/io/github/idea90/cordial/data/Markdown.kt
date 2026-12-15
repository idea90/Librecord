package io.github.idea90.cordial.data

/**
 * A small reader for the Markdown Discord uses in messages. It only splits text into
 * pieces; the UI decides how each piece looks. Pure Kotlin so it can be tested on a computer.
 */
object Markdown {

    data class Style(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        val strike: Boolean = false,
        val code: Boolean = false,
        val spoiler: Boolean = false,
    )

    sealed class Span {
        abstract val style: Style
        data class Text(val text: String, override val style: Style = Style()) : Span()
        data class Link(val url: String, val label: String, override val style: Style = Style()) : Span()
        data class UserMention(val id: String, override val style: Style = Style()) : Span()
        data class ChannelMention(val id: String, override val style: Style = Style()) : Span()
        data class RoleMention(val id: String, override val style: Style = Style()) : Span()
        data class Emoji(val name: String, val id: String, val animated: Boolean, override val style: Style = Style()) : Span()
        data class Everyone(val text: String, override val style: Style = Style()) : Span()
        /** <t:seconds:format>, shown in the reader's own time. */
        data class Timestamp(val seconds: Long, val format: Char, override val style: Style = Style()) : Span()
        /** </name:id>, a slash command someone can run. */
        data class Command(val name: String, override val style: Style = Style()) : Span()
    }

    sealed class Block {
        data class Paragraph(val spans: List<Span>) : Block()
        data class Quote(val spans: List<Span>) : Block()
        data class Code(val language: String, val text: String) : Block()
        data class Heading(val level: Int, val spans: List<Span>) : Block()
        /** "-# text": small grey text under a message. */
        data class Subtext(val spans: List<Span>) : Block()
    }

    fun parse(content: String): List<Block> {
        val blocks = ArrayList<Block>()
        var rest = content
        while (rest.isNotEmpty()) {
            val start = rest.indexOf("```")
            val end = if (start >= 0) rest.indexOf("```", start + 3) else -1
            if (start < 0 || end < 0) {
                textBlocks(rest, blocks)
                break
            }
            if (start > 0) textBlocks(rest.substring(0, start), blocks)
            var body = rest.substring(start + 3, end)
            var lang = ""
            val nl = body.indexOf('\n')
            if (nl > 0 && body.substring(0, nl).matches(Regex("[A-Za-z0-9_+#.-]{1,20}"))) {
                lang = body.substring(0, nl)
                body = body.substring(nl + 1)
            } else if (nl == 0) {
                body = body.substring(1)
            }
            blocks.add(Block.Code(lang, body.trimEnd('\n')))
            rest = rest.substring(end + 3).removePrefix("\n")
        }
        return blocks
    }

    private fun textBlocks(text: String, out: MutableList<Block>) {
        val para = StringBuilder()
        val quote = StringBuilder()
        fun flushPara() {
            if (para.isNotEmpty()) {
                val t = para.toString().trimEnd('\n')
                if (t.isNotEmpty()) out.add(Block.Paragraph(inline(t)))
                para.clear()
            }
        }
        fun flushQuote() {
            if (quote.isNotEmpty()) {
                out.add(Block.Quote(inline(quote.toString().trimEnd('\n'))))
                quote.clear()
            }
        }
        val lines = text.split('\n')
        for ((i, line) in lines.withIndex()) {
            val last = i == lines.lastIndex
            when {
                line.startsWith(">>> ") -> {
                    flushPara(); flushQuote()
                    val restLines = listOf(line.removePrefix(">>> ")) + lines.drop(i + 1)
                    out.add(Block.Quote(inline(restLines.joinToString("\n").trimEnd('\n'))))
                    return
                }
                line.startsWith("> ") || line == ">" -> {
                    flushPara()
                    quote.append(line.removePrefix(">").removePrefix(" ")).append('\n')
                }
                line.startsWith("-# ") -> {
                    flushPara(); flushQuote()
                    out.add(Block.Subtext(inline(line.removePrefix("-# "))))
                }
                Regex("^(#{1,3}) (.+)$").matches(line) -> {
                    flushPara(); flushQuote()
                    val m = Regex("^(#{1,3}) (.+)$").find(line)!!
                    out.add(Block.Heading(m.groupValues[1].length, inline(m.groupValues[2])))
                }
                else -> {
                    flushQuote()
                    // Lists: "- item" and "* item" become bullets, keeping any indent.
                    val bullet = Regex("^(\\s*)[-*] (.*)$").find(line)
                    para.append(if (bullet != null) bullet.groupValues[1] + "• " + bullet.groupValues[2] else line)
                    if (!last) para.append('\n')
                }
            }
        }
        flushQuote(); flushPara()
    }

    private val pairs = listOf("**", "__", "~~", "||", "*", "_")
    private val urlEnd = Regex("[\\s<>]")
    private val mention = Regex("^<(@!?|#|@&)(\\d+)>")
    private val customEmoji = Regex("^<(a?):(\\w{1,32}):(\\d+)>")
    private val angleUrl = Regex("^<(https?://[^\\s>]+)>")
    private val maskedLink = Regex("^\\[([^\\]\\n]+)]\\(<?(https?://[^\\s)>]+)>?\\)")
    private val timestamp = Regex("^<t:(-?\\d{1,13})(?::([tTdDfFR]))?>")
    private val command = Regex("^</([\\w -]{1,96}):\\d+>")

    fun inline(text: String, style: Style = Style()): List<Span> {
        val out = ArrayList<Span>()
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotEmpty()) {
                out.add(Span.Text(buf.toString(), style)); buf.clear()
            }
        }
        var i = 0
        loop@ while (i < text.length) {
            val c = text[i]
            val rest = text.substring(i)
            // Escaped character
            if (c == '\\' && i + 1 < text.length && !text[i + 1].isLetterOrDigit() && !text[i + 1].isWhitespace()) {
                buf.append(text[i + 1]); i += 2; continue
            }
            // Inline code
            if (c == '`') {
                val ticks = if (rest.startsWith("``")) 2 else 1
                val close = text.indexOf("`".repeat(ticks), i + ticks)
                if (close > i + ticks) {
                    flush()
                    out.add(Span.Text(text.substring(i + ticks, close).trim(), style.copy(code = true)))
                    i = close + ticks
                    continue
                }
            }
            if (c == '<') {
                val mmention = mention.find(rest)
                if (mmention != null) {
                    val m = mmention
                    flush()
                    val id = m.groupValues[2]
                    out.add(
                        when (m.groupValues[1]) {
                            "#" -> Span.ChannelMention(id, style)
                            "@&" -> Span.RoleMention(id, style)
                            else -> Span.UserMention(id, style)
                        }
                    )
                    i += m.value.length
                    continue
                }
                val mcustomEmoji = customEmoji.find(rest)
                if (mcustomEmoji != null) {
                    val m = mcustomEmoji
                    flush()
                    out.add(Span.Emoji(m.groupValues[2], m.groupValues[3], m.groupValues[1] == "a", style))
                    i += m.value.length
                    continue
                }
                val mstamp = timestamp.find(rest)
                if (mstamp != null) {
                    flush()
                    out.add(Span.Timestamp(mstamp.groupValues[1].toLong(), mstamp.groupValues[2].firstOrNull() ?: 'f', style))
                    i += mstamp.value.length
                    continue
                }
                val mcommand = command.find(rest)
                if (mcommand != null) {
                    flush()
                    out.add(Span.Command(mcommand.groupValues[1], style))
                    i += mcommand.value.length
                    continue
                }
                val mangleUrl = angleUrl.find(rest)

                if (mangleUrl != null) {
                    val m = mangleUrl
                    flush()
                    out.add(Span.Link(m.groupValues[1], m.groupValues[1], style))
                    i += m.value.length
                    continue
                }
            }
            if (c == '[') {
                val mmaskedLink = maskedLink.find(rest)
                if (mmaskedLink != null) {
                    val m = mmaskedLink
                    flush()
                    out.add(Span.Link(m.groupValues[2], m.groupValues[1], style))
                    i += m.value.length
                    continue
                }
            }
            if (c == 'h' && (rest.startsWith("https://") || rest.startsWith("http://"))) {
                val endRel = urlEnd.find(rest)?.range?.first ?: rest.length
                var url = rest.substring(0, endRel)
                while (url.isNotEmpty() && url.last() in ".,!?:;)'\"") url = url.dropLast(1)
                if (url.length > 8) {
                    flush()
                    out.add(Span.Link(url, url, style))
                    i += url.length
                    continue
                }
            }
            if (c == '@' && (rest.startsWith("@everyone") || rest.startsWith("@here"))) {
                flush()
                val t = if (rest.startsWith("@everyone")) "@everyone" else "@here"
                out.add(Span.Everyone(t, style))
                i += t.length
                continue
            }
            for (d in pairs) {
                if (!rest.startsWith(d)) continue
                // A single * or _ next to a doubled one belongs to the doubled one.
                if (d.length == 1 && rest.length > 1 && rest[1] == d[0]) continue
                val close = findClose(text, d, i + d.length)
                if (close < 0) continue
                val inner = text.substring(i + d.length, close)
                if (inner.isBlank() && d != "||") continue
                if (d == "_" && i > 0 && text[i - 1].isLetterOrDigit()) continue
                flush()
                val s = when (d) {
                    "**" -> style.copy(bold = true)
                    "__" -> style.copy(underline = true)
                    "~~" -> style.copy(strike = true)
                    "||" -> style.copy(spoiler = true)
                    else -> style.copy(italic = true)
                }
                out.addAll(inline(inner, s))
                i = close + d.length
                continue@loop
            }
            buf.append(c)
            i++
        }
        flush()
        return out
    }

    private fun findClose(text: String, d: String, from: Int): Int {
        var j = text.indexOf(d, from)
        while (j >= 0) {
            val doubled = d.length == 1 && j + 1 < text.length && text[j + 1] == d[0]
            val escaped = j > 0 && text[j - 1] == '\\'
            val spaceBefore = d.length == 1 && text[j - 1].isWhitespace()
            if (!doubled && !escaped && !spaceBefore) {
                // In a run like "***", close on its last stars so "***x***" is bold and italic.
                var k = j
                while (k + d.length < text.length && text[k + d.length] == d[0]) k++
                return k
            }
            j = text.indexOf(d, j + (if (doubled) 2 else 1))
        }
        return -1
    }
}
