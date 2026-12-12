package ai.ocinfinity.mobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {
    @Test
    fun `plain text becomes one paragraph`() {
        val blocks = MarkdownParser.parse("hello there")
        assertEquals(1, blocks.size)
        assertEquals(MdBlock.Paragraph("hello there"), blocks[0])
    }

    @Test
    fun `fenced code keeps language and body`() {
        val blocks = MarkdownParser.parse("before\n```kotlin\nval x = 1\n```\nafter")
        assertEquals(3, blocks.size)
        assertEquals(MdBlock.Code("kotlin", "val x = 1"), blocks[1])
    }

    @Test
    fun `headings carry their level`() {
        val blocks = MarkdownParser.parse("## Setup")
        assertEquals(MdBlock.Heading(2, "Setup"), blocks[0])
    }

    @Test
    fun `bullets accept dashes and stars`() {
        val blocks = MarkdownParser.parse("- one\n* two")
        assertEquals(2, blocks.size)
        assertEquals(MdBlock.Bullet("one"), blocks[0])
        assertEquals(MdBlock.Bullet("two"), blocks[1])
    }

    @Test
    fun `numbered lists keep their number`() {
        val blocks = MarkdownParser.parse("1. first\n2. second")
        assertEquals(MdBlock.Ordered("1", "first"), blocks[0])
        assertEquals(MdBlock.Ordered("2", "second"), blocks[1])
    }

    @Test
    fun `indented bullets carry their depth`() {
        val blocks = MarkdownParser.parse("- top\n  - nested")
        assertEquals(MdBlock.Bullet("top", 0), blocks[0])
        assertEquals(MdBlock.Bullet("nested", 1), blocks[1])
    }

    @Test
    fun `a quote merges its lines and drops the marker`() {
        val blocks = MarkdownParser.parse("> first\n> second")
        assertEquals(1, blocks.size)
        assertEquals(MdBlock.Quote("first\nsecond"), blocks[0])
    }

    @Test
    fun `a horizontal rule is not a list item`() {
        val blocks = MarkdownParser.parse("above\n\n---\n\nbelow")
        assertEquals(3, blocks.size)
        assertEquals(MdBlock.Rule, blocks[1])
    }

    @Test
    fun `a table keeps header, alignment and rows`() {
        val blocks = MarkdownParser.parse(
            """
            | name | count |
            |:-----|------:|
            | a    | 1     |
            | b    | 2     |
            """.trimIndent(),
        )
        val table = blocks.single() as MdBlock.Table
        assertEquals(listOf("name", "count"), table.header)
        assertEquals(
            listOf(MdBlock.Table.Column.Start, MdBlock.Table.Column.End),
            table.align,
        )
        assertEquals(listOf(listOf("a", "1"), listOf("b", "2")), table.rows)
    }

    @Test
    fun `a table without a separator stays prose`() {
        val blocks = MarkdownParser.parse("| not | a table |")
        assertTrue(blocks.single() is MdBlock.Paragraph)
    }

    @Test
    fun `a row with missing cells does not throw`() {
        val blocks = MarkdownParser.parse("| a | b |\n|---|---|\n| only |")
        val table = blocks.single() as MdBlock.Table
        assertEquals(listOf("only"), table.rows.single())
    }

    @Test
    fun `tilde fences are code too`() {
        val blocks = MarkdownParser.parse("~~~ts\nlet x = 1\n~~~")
        assertEquals(MdBlock.Code("ts", "let x = 1"), blocks.single())
    }

    @Test
    fun `fence info keeps only the language`() {
        val blocks = MarkdownParser.parse("```kotlin title=Main\nval x = 1\n```")
        assertEquals("kotlin", (blocks.single() as MdBlock.Code).lang)
    }

    @Test
    fun `blank lines split paragraphs`() {
        val blocks = MarkdownParser.parse("one\n\ntwo")
        assertEquals(2, blocks.size)
    }

    @Test
    fun `soft wrapping stays inside one paragraph`() {
        val blocks = MarkdownParser.parse("line one\nline two")
        assertEquals(1, blocks.size)
        assertEquals("line one\nline two", (blocks[0] as MdBlock.Paragraph).text)
    }

    @Test
    fun `unclosed fence still renders its body`() {
        val blocks = MarkdownParser.parse("```sh\necho hi")
        assertEquals(1, blocks.size)
        assertTrue(blocks[0] is MdBlock.Code)
    }

    @Test
    fun `crlf input is normalised`() {
        val blocks = MarkdownParser.parse("a\r\n\r\nb")
        assertEquals(2, blocks.size)
    }

    @Test
    fun `empty input yields nothing`() {
        assertTrue(MarkdownParser.parse("   \n\n ").isEmpty())
    }
}
