package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalRunsTest {

    @Test
    fun `a uniform row is one run padded to width`() {
        val screen = TerminalModel(6, 2)
        screen.feed("ab")
        val runs = TerminalRuns.rows(screen)[0]
        assertEquals(1, runs.size)
        assertEquals("ab    ", runs[0].text)
        assertEquals(-1, runs[0].fg)
    }

    @Test
    fun `a colour change starts a new run`() {
        val screen = TerminalModel(4, 1)
        screen.feed("a\u001b[32mb")
        val runs = TerminalRuns.rows(screen)[0]
        assertEquals(3, runs.size)
        assertEquals("a", runs[0].text)
        assertEquals("b", runs[1].text)
        assertEquals(2, runs[1].fg)
        assertEquals("  ", runs[2].text)
    }

    @Test
    fun `history rows keep their colour`() {
        val screen = TerminalModel(4, 1)
        screen.feed("\u001b[31ma\r\nb")
        val runs = TerminalRuns.historyRow(screen, 0)
        assertEquals(2, runs.size)
        assertEquals("a", runs[0].text)
        assertEquals(1, runs[0].fg)
        assertEquals("   ", runs[1].text)
        assertEquals(-1, runs[1].fg)
    }
}
