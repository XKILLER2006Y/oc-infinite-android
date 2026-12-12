package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalTextTest {
    @Test
    fun `colour codes never reach the screen`() {
        assertEquals("hello", TerminalText.append("", "\u001B[31mhello\u001B[0m"))
        assertEquals("a b", TerminalText.append("", "a\u001B[1;32m \u001B[mb"))
    }

    @Test
    fun `osc titles are dropped whole`() {
        assertEquals("ok", TerminalText.append("", "\u001B]0;window title\u0007ok"))
    }

    @Test
    fun `a carriage return rewrites the current line`() {
        assertEquals("100%\n", TerminalText.append("", "0%\r50%\r100%\n"))
        assertEquals("done\n", TerminalText.append("", "progress...\rdone\n"))
    }

    @Test
    fun `crlf is a newline, not a rewrite`() {
        assertEquals("a\nb", TerminalText.append("", "a\r\nb"))
    }

    @Test
    fun `backspace deletes one character`() {
        assertEquals("cd", TerminalText.append("", "ab\b\bcd"))
        assertEquals("line\nx", TerminalText.append("line\n", "\b x".replace(" ", "")))
    }

    @Test
    fun `tabs become four spaces`() {
        assertEquals("a    b", TerminalText.append("", "a\tb"))
    }

    @Test
    fun `an escape split across frames is held back`() {
        val (complete, rest) = TerminalText.splitPending("abc\u001B[3")
        assertEquals("abc", complete)
        assertEquals("\u001B[3", rest)

        val (whole, none) = TerminalText.splitPending("abc\u001B[31m")
        assertEquals("abc\u001B[31m", whole)
        assertEquals("", none)
    }

    @Test
    fun `the buffer keeps the newest output`() {
        val long = "x".repeat(TerminalText.MAX_CHARS + 5_000)
        val capped = TerminalText.append("", long)
        assertTrue(capped.length <= TerminalText.MAX_CHARS)
        assertEquals("x", capped.takeLast(1))
        // A trim starts at a line boundary when one exists nearby.
        val lines = TerminalText.append("", "a\n" + "y".repeat(TerminalText.MAX_CHARS + 100))
        assertTrue(lines.length <= TerminalText.MAX_CHARS)
    }
}
