package io.github.idea90.cordial

import io.github.idea90.cordial.data.Markdown
import io.github.idea90.cordial.data.Markdown.Block
import io.github.idea90.cordial.data.Markdown.Span
import io.github.idea90.cordial.data.Markdown.Style
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
    @Test fun plainText() {
        assertEquals(listOf(Block.Paragraph(listOf(Span.Text("hello there")))), Markdown.parse("hello there"))
    }

    @Test fun boldItalic() {
        val spans = Markdown.inline("a **b** *c* d")
        assertEquals(
            listOf(
                Span.Text("a "),
                Span.Text("b", Style(bold = true)),
                Span.Text(" "),
                Span.Text("c", Style(italic = true)),
                Span.Text(" d"),
            ),
            spans,
        )
    }

    @Test fun nestedBoldItalic() {
        val spans = Markdown.inline("***x***")
        assertEquals(listOf(Span.Text("x", Style(bold = true, italic = true))), spans)
    }

    @Test fun unclosedStaysText() {
        assertEquals(listOf(Span.Text("2 * 3 = 6")), Markdown.inline("2 * 3 = 6"))
        assertEquals(listOf(Span.Text("snake_case_name")), Markdown.inline("snake_case_name"))
    }

    @Test fun mentionsAndEmoji() {
        val spans = Markdown.inline("hi <@123> in <#456> <:wave:789> <a:dance:1>")
        assertTrue(spans.contains(Span.UserMention("123")))
        assertTrue(spans.contains(Span.ChannelMention("456")))
        assertTrue(spans.contains(Span.Emoji("wave", "789", false)))
        assertTrue(spans.contains(Span.Emoji("dance", "1", true)))
    }

    @Test fun links() {
        val spans = Markdown.inline("see https://example.com/a?b=1. and [docs](https://x.org)")
        assertTrue(spans.contains(Span.Link("https://example.com/a?b=1", "https://example.com/a?b=1")))
        assertTrue(spans.contains(Span.Link("https://x.org", "docs")))
    }

    @Test fun codeBlock() {
        val blocks = Markdown.parse("before\n```kotlin\nval x = 1\n```\nafter")
        assertEquals(Block.Paragraph(listOf(Span.Text("before"))), blocks[0])
        assertEquals(Block.Code("kotlin", "val x = 1"), blocks[1])
        assertEquals(Block.Paragraph(listOf(Span.Text("after"))), blocks[2])
    }

    @Test fun inlineCodeKeepsStars() {
        assertEquals(listOf(Span.Text("**x**", Style(code = true))), Markdown.inline("`**x**`"))
    }

    @Test fun quote() {
        val blocks = Markdown.parse("> quoted\nnormal")
        assertEquals(Block.Quote(listOf(Span.Text("quoted"))), blocks[0])
        assertEquals(Block.Paragraph(listOf(Span.Text("normal"))), blocks[1])
    }

    @Test fun spoiler() {
        assertEquals(listOf(Span.Text("secret", Style(spoiler = true))), Markdown.inline("||secret||"))
    }

    @Test fun subtextListsTimestampsCommands() {
        val blocks = Markdown.parse("-# small\n- one\n* two")
        assertEquals(Block.Subtext(listOf(Span.Text("small"))), blocks[0])
        assertEquals(Block.Paragraph(listOf(Span.Text("\u2022 one\n\u2022 two"))), blocks[1])
        assertTrue(Markdown.inline("at <t:1700000000:R>").contains(Span.Timestamp(1700000000, 'R')))
        assertTrue(Markdown.inline("run </daily:123>").contains(Span.Command("daily")))
        assertTrue(Markdown.inline("[docs](<https://x.org>)").contains(Span.Link("https://x.org", "docs")))
    }
}
