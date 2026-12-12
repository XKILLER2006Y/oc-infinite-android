package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalModelTest {

    private fun model(cols: Int = 10, rows: Int = 3) = TerminalModel(cols, rows)

    @Test
    fun `text and newlines fill the grid`() {
        val screen = model()
        screen.feed("hi\r\nthere")
        assertEquals("hi", screen.rowText(0))
        assertEquals("there", screen.rowText(1))
        assertEquals(1, screen.cursorRow)
        assertEquals(5, screen.cursorCol)
    }

    @Test
    fun `carriage return rewrites the line instead of appending`() {
        val screen = model()
        screen.feed("abc\rXY")
        assertEquals("XYc", screen.rowText(0))
    }

    @Test
    fun `cursor addressing is one based`() {
        val screen = model()
        screen.feed("\u001b[2;3HX")
        assertEquals("  X", screen.rowText(1))
        assertEquals(1, screen.cursorRow)
        assertEquals(3, screen.cursorCol)
    }

    @Test
    fun `erase display clears everything and homes`() {
        val screen = model()
        screen.feed("abc\r\nxyz\u001b[2J\u001b[HQ")
        assertEquals("Q", screen.rowText(0))
        assertEquals("", screen.rowText(1))
    }

    @Test
    fun `erase line from the cursor keeps the prefix`() {
        val screen = model()
        screen.feed("abcd\u001b[2D\u001b[K")
        assertEquals("ab", screen.rowText(0))
    }

    @Test
    fun `sgr colour and weight survive until reset`() {
        val screen = model()
        screen.feed("\u001b[1;31mhi\u001b[0m!")
        val runs = TerminalRuns.rows(screen)[0]
        assertEquals("hi", runs[0].text)
        assertEquals(1, runs[0].fg)
        assertEquals(TerminalCell.BOLD, runs[0].flags and TerminalCell.BOLD)
        assertTrue(runs[1].text.startsWith("!"))
        assertEquals(-1, runs[1].fg)
        assertEquals(0, runs[1].flags)
    }

    @Test
    fun `palette and true colour are encoded`() {
        val screen = model()
        screen.feed("\u001b[38;5;196mX")
        assertEquals(196, screen.cell(0, 0).fg)
        screen.feed("\u001b[38;2;1;2;3mY")
        assertEquals(TerminalModel.TRUE_COLOR or 0x010203, screen.cell(0, 1).fg)
        screen.feed("\u001b[44mZ")
        assertEquals(4, screen.cell(0, 2).bg)
    }

    @Test
    fun `background resets to default`() {
        val screen = model()
        screen.feed("\u001b[44m \u001b[0mX")
        assertEquals(4, screen.cell(0, 0).bg)
        assertEquals(-1, screen.cell(0, 1).bg)
    }

    @Test
    fun `scroll region keeps lines outside it still`() {
        val screen = model(rows = 4)
        screen.feed("1\r\n2\r\n3\r\n4")
        screen.feed("\u001b[2;3r")
        screen.feed("\u001b[3;1H\n")
        assertEquals("1", screen.rowText(0))
        assertEquals("3", screen.rowText(1))
        assertEquals("", screen.rowText(2))
        assertEquals("4", screen.rowText(3))
    }

    @Test
    fun `alternate screen preserves the normal buffer`() {
        val screen = model()
        screen.feed("main")
        screen.feed("\u001b[?1049h")
        screen.feed("\u001b[H")
        screen.feed("alt")
        assertEquals("alt", screen.rowText(0))
        screen.feed("\u001b[?1049l")
        assertEquals("main", screen.rowText(0))
    }

    @Test
    fun `wide characters take two cells`() {
        val screen = model()
        screen.feed("あX")
        assertEquals("あX", screen.rowText(0))
        assertTrue(screen.cell(0, 1).continuation)
        assertEquals(3, screen.cursorCol)
    }

    @Test
    fun `writing past the last column wraps`() {
        val screen = TerminalModel(5, 2)
        screen.feed("abcdef")
        assertEquals("abcde", screen.rowText(0))
        assertEquals("f", screen.rowText(1))
    }

    @Test
    fun `tab stops are every eight columns`() {
        val screen = TerminalModel(20, 2)
        screen.feed("\tX")
        assertEquals("        X", screen.rowText(0))
    }

    @Test
    fun `an escape split across chunks still parses`() {
        val screen = model()
        screen.feed("\u001b[3")
        screen.feed("1mX")
        assertEquals(1, screen.cell(0, 0).fg)
    }

    @Test
    fun `cursor position reports answer`() {
        val screen = model()
        screen.feed("\u001b[6n")
        assertEquals("\u001b[1;1R", screen.takeResponses())
        screen.feed("abc\u001b[6n")
        assertEquals("\u001b[1;4R", screen.takeResponses())
        assertEquals("", screen.takeResponses())
    }

    @Test
    fun `backspace moves the cursor without erasing`() {
        val screen = model()
        screen.feed("ab\bX")
        assertEquals("aX", screen.rowText(0))
    }

    @Test
    fun `insert and delete characters shift the row`() {
        val screen = TerminalModel(8, 2)
        screen.feed("abc\u001b[1;1H\u001b[2@")
        assertEquals("  abc", screen.rowText(0))
        screen.feed("\u001b[2P")
        assertEquals("abc", screen.rowText(0))
    }

    @Test
    fun `insert and delete lines stay inside the scroll region`() {
        val screen = TerminalModel(5, 4)
        screen.feed("1\r\n2\r\n3\r\n4")
        screen.feed("\u001b[2;1H\u001b[L")
        assertEquals("1", screen.rowText(0))
        assertEquals("", screen.rowText(1))
        assertEquals("2", screen.rowText(2))
        assertEquals("3", screen.rowText(3))
        screen.feed("\u001b[2M")
        assertEquals("3", screen.rowText(1))
    }

    @Test
    fun `dec line drawing maps box characters`() {
        val screen = model()
        screen.feed("\u001b(0qx\u001b(BZ")
        assertEquals("─│Z", screen.rowText(0))
    }

    @Test
    fun `resize keeps content and clamps the cursor`() {
        val screen = TerminalModel(10, 3)
        screen.feed("hello\r\nworld")
        screen.resize(20, 5)
        assertEquals(20, screen.cols)
        assertEquals(5, screen.rows)
        assertEquals("hello", screen.rowText(0))
        assertEquals("world", screen.rowText(1))
        screen.resize(3, 2)
        assertEquals("hel", screen.rowText(0))
        assertEquals(2, screen.cursorCol)
    }

    @Test
    fun `title comes from osc`() {
        val screen = model()
        screen.feed("\u001b]0;my title\u0007")
        assertEquals("my title", screen.title)
        screen.reset()
        assertNull(screen.title)
    }

    @Test
    fun `modes are tracked`() {
        val screen = model()
        screen.feed("\u001b[?2004h")
        assertTrue(screen.bracketedPaste)
        screen.feed("\u001b[?2004l")
        assertFalse(screen.bracketedPaste)
        screen.feed("\u001b[?1h")
        assertTrue(screen.applicationCursor)
        screen.feed("\u001b[?25l")
        assertFalse(screen.cursorVisible)
    }

    @Test
    fun `erase characters blanks a range`() {
        val screen = TerminalModel(8, 2)
        screen.feed("abcde\u001b[1;2H\u001b[2X")
        assertEquals("a  de", screen.rowText(0))
    }

    @Test
    fun `combining marks attach to the previous cell`() {
        val screen = model()
        screen.feed("e\u0301")
        assertEquals("e\u0301", screen.rowText(0))
        assertEquals(1, screen.cursorCol)
    }

    @Test
    fun `reset clears the screen`() {
        val screen = model()
        screen.feed("something\u001b[31mred")
        screen.reset()
        assertEquals("", screen.rowText(0))
        assertEquals(0, screen.cursorRow)
        assertEquals(0, screen.cursorCol)
    }

    @Test
    fun `buffer text joins rows without trailing blanks`() {
        val screen = model()
        screen.feed("a\r\nb")
        assertEquals("a\nb", screen.bufferText())
    }

    @Test
    fun `scrolling off the top keeps history`() {
        val screen = model(4, 2)
        screen.feed("a\r\nb\r\nc")
        assertEquals(1, screen.historySize)
        assertEquals("a", historyText(screen, 0))
        assertEquals("b", screen.rowText(0))
        assertEquals("c", screen.rowText(1))
    }

    @Test
    fun `a scroll region does not fill history`() {
        val screen = model(4, 4)
        screen.feed("\u001b[2;3r")
        screen.feed("\u001b[3;1H\n\n")
        assertEquals(0, screen.historySize)
    }

    @Test
    fun `erase scrollback empties history`() {
        val screen = model(4, 2)
        screen.feed("a\r\nb\r\nc")
        assertEquals(1, screen.historySize)
        screen.feed("\u001b[3J")
        assertEquals(0, screen.historySize)
    }

    @Test
    fun `history is capped`() {
        val screen = model(4, 1)
        val text = buildString {
            repeat(TerminalModel.HISTORY_LIMIT + 25) { append("x\r\n") }
        }
        screen.feed(text)
        assertEquals(TerminalModel.HISTORY_LIMIT, screen.historySize)
    }

    @Test
    fun `transcript includes history and the live screen`() {
        val screen = model(4, 2)
        screen.feed("a\r\nb\r\nc")
        assertEquals("a\nb\nc", screen.transcriptText())
    }

    @Test
    fun `transcript keeps interior blank lines and drops trailing ones`() {
        val screen = model(4, 4)
        screen.feed("a\r\n\r\nb")
        assertEquals("a\n\nb", screen.transcriptText())
    }

    @Test
    fun `font size is clamped to a readable range`() {
        assertEquals(TerminalModel.MIN_FONT_SP, TerminalModel.clampFont(1))
        assertEquals(TerminalModel.MAX_FONT_SP, TerminalModel.clampFont(99))
        assertEquals(14, TerminalModel.clampFont(14))
    }

    @Test
    fun `shrinking rows keeps the cursor and pushes the top into history`() {
        val screen = model(4, 4)
        screen.feed("a\r\nb\r\nc\r\nd")
        screen.resize(4, 2)
        // Cursor is on the last row (3), so the first two rows scroll off.
        assertEquals(2, screen.historySize)
        assertEquals("a", historyText(screen, 0))
        assertEquals("b", historyText(screen, 1))
        assertEquals("c", screen.rowText(0))
        assertEquals("d", screen.rowText(1))
        assertEquals(1, screen.cursorRow)
    }

    @Test
    fun `shrinking below the cursor trims the bottom when there is room`() {
        val screen = model(4, 4)
        screen.feed("\u001b[1;1Ha\r\nb")
        screen.resize(4, 2)
        assertEquals(0, screen.historySize)
        assertEquals("a", screen.rowText(0))
        assertEquals("b", screen.rowText(1))
    }

    @Test
    fun `the alt screen never fills history on resize`() {
        val screen = model(4, 4)
        screen.feed("\u001b[?1049h\u001b[4;1Hx")
        screen.resize(4, 2)
        assertEquals(0, screen.historySize)
    }

    @Test
    fun `the alt screen never fills history while scrolling`() {
        val screen = model(8, 2)
        screen.feed("one\r\ntwo")
        screen.feed("\u001b[?1049h")
        repeat(6) { screen.feed("alt\r\n") }
        assertEquals(0, screen.historySize)
        screen.feed("\u001b[?1049l")
        assertEquals(0, screen.historySize)
    }

    @Test
    fun `erase scrollback keeps the visible screen`() {
        val screen = model(8, 2)
        screen.feed("a\r\nb\r\nc")
        assertEquals(1, screen.historySize)
        screen.feed("\u001b[3J")
        assertEquals(0, screen.historySize)
        assertEquals("b", screen.rowText(0))
        assertEquals("c", screen.rowText(1))
    }

    @Test
    fun `history is capped by cells at the widest grid`() {
        val screen = model(TerminalModel.MAX_COLS, 1)
        val text = buildString {
            repeat(TerminalModel.HISTORY_LIMIT + 25) { append("x\r\n") }
        }
        screen.feed(text)
        assertEquals(TerminalModel.MAX_HISTORY_CELLS / TerminalModel.MAX_COLS, screen.historySize)
    }

    private fun historyText(screen: TerminalModel, row: Int): String {
        val out = StringBuilder()
        for (cell in screen.historyRow(row)) {
            if (cell.continuation) continue
            out.append(cell.text.ifEmpty { " " })
        }
        return out.toString().trimEnd()
    }
}
