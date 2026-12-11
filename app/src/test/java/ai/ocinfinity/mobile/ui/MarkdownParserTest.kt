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
    fun `numbered lists lose their marker`() {
        val blocks = MarkdownParser.parse("1. first\n2. second")
        assertEquals(MdBlock.Bullet("first"), blocks[0])
        assertEquals(MdBlock.Bullet("second"), blocks[1])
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
