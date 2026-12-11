package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FmtTest {
    @Test
    fun `money hides zero and rounds small amounts`() {
        assertEquals("", Fmt.money(0.0))
        assertEquals("<\$0.01", Fmt.money(0.004))
        assertEquals("\$1.25", Fmt.money(1.25))
    }

    @Test
    fun `tokens compact`() {
        assertEquals("", Fmt.tokens(0))
        assertEquals("999", Fmt.tokens(999))
        assertEquals("1.5k", Fmt.tokens(1_500))
        assertEquals("2.0M", Fmt.tokens(2_000_000))
    }

    @Test
    fun `duration covers ms seconds minutes`() {
        assertEquals("250ms", Fmt.duration(250))
        assertEquals("1.5s", Fmt.duration(1_500))
        assertEquals("2m 5s", Fmt.duration(125_000))
    }

    @Test
    fun `relative times stay short`() {
        val now = System.currentTimeMillis()
        assertEquals("now", Fmt.relative(now - 5_000))
        assertEquals("5m", Fmt.relative(now - 5 * 60_000))
        assertEquals("2h", Fmt.relative(now - 2 * 3_600_000))
        assertTrue(Fmt.relative(now - 2 * 86_400_000L).endsWith("d"))
        assertEquals("", Fmt.relative(0))
    }
}
