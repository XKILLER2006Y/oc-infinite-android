package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EngineLogTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `a small log is left alone`() {
        val file = tmp.newFile("engine.log")
        file.writeText("short\n")
        assertFalse(EngineLog.trim(file))
        assertEquals("short\n", file.readText())
    }

    @Test
    fun `a large log keeps the tail on a line boundary`() {
        val file = File(tmp.root, "engine.log")
        val line = "x".repeat(99) + "\n"
        val repeats = (EngineLog.LIMIT / line.length + 200).toInt()
        file.bufferedWriter().use { w -> repeat(repeats) { w.write(line) } }
        val before = file.length()
        assertTrue(before > EngineLog.LIMIT)

        assertTrue(EngineLog.trim(file))

        val after = file.readText()
        assertTrue("kept more than the cap", after.length <= EngineLog.KEEP)
        assertTrue("dropped everything", after.isNotEmpty())
        assertTrue("the kept text starts mid-line", after.startsWith("x"))
        assertTrue("a partial line survived", after.endsWith("\n"))
        assertTrue("the newest bytes were lost", after.lines().last { it.isNotEmpty() } == "x".repeat(99))
    }

    @Test
    fun `a tail without a newline is kept whole`() {
        val bytes = "no newline here".toByteArray()
        assertEquals(0, EngineLog.firstLineStart(bytes))
    }

    @Test
    fun `a newline late in the tail does not cost most of it`() {
        val bytes = ("a".repeat(EngineLog.KEEP - 2) + "\nz").toByteArray()
        // The only newline sits near the end, past the halfway mark: keeping from
        // there would throw away almost the whole window, so the cut stays at 0.
        assertEquals(0, EngineLog.firstLineStart(bytes))
    }
}
