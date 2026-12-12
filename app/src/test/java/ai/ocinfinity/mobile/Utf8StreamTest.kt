package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Utf8StreamTest {

    @Test
    fun `a character split across frames survives`() {
        val stream = Utf8Stream()
        val bytes = "héllo 🚀 ok".toByteArray(Charsets.UTF_8)
        val out = StringBuilder()
        for (byte in bytes) {
            out.append(stream.feed(byteArrayOf(byte)))
        }
        assertEquals("héllo 🚀 ok", out.toString())
    }

    @Test
    fun `frames that end on boundaries decode in order`() {
        val stream = Utf8Stream()
        assertEquals("ab", stream.feed("ab".toByteArray()))
        assertEquals("cd", stream.feed("cd".toByteArray()))
    }

    @Test
    fun `invalid bytes become one replacement and decoding continues`() {
        val stream = Utf8Stream()
        val text = stream.feed(byteArrayOf(0xFF.toByte(), 'A'.code.toByte()))
        assertTrue("replacement missing: $text", text.contains('\uFFFD'))
        assertTrue("decoder stopped: $text", text.endsWith("A"))
    }
}
