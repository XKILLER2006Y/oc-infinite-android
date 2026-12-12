package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalInputTest {
    private val sentinel = TerminalInput.SENTINEL

    @Test
    fun `typing after the sentinel sends only the new text`() {
        val edit = TerminalInput.diff(sentinel, sentinel + "ls")
        assertEquals("ls", edit.send)
        assertEquals(sentinel, edit.value)
    }

    @Test
    fun `a character inserted before the sentinel still reaches the shell`() {
        val edit = TerminalInput.diff(sentinel, "a" + sentinel)
        assertEquals("a", edit.send)
        assertEquals(sentinel, edit.value)
    }

    @Test
    fun `deleting the sentinel sends del and keeps the field armed`() {
        val edit = TerminalInput.diff(sentinel, "")
        assertEquals("\u007f", edit.send)
        assertEquals(sentinel, edit.value)
    }

    @Test
    fun `an unchanged field sends nothing`() {
        assertNull(TerminalInput.diff(sentinel, sentinel).send)
    }

    @Test
    fun `a replacement from the ime is forwarded without the sentinel`() {
        val edit = TerminalInput.diff(sentinel, "git status")
        assertEquals("git status", edit.send)
        assertEquals(sentinel, edit.value)
    }
}
