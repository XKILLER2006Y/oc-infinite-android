package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pairing links arrive from outside the app, so the parser is the first gate:
 * a web page must never be able to turn an arbitrary URL into a pairing.
 */
class PairingInputTest {
    @Test
    fun `a pairing link splits into base and code`() {
        val parsed = Api.parsePairingInput("http://192.168.1.9:4096/auth/connect/ABC123?x=1")
        assertEquals("http://192.168.1.9:4096" to "ABC123", parsed)
    }

    @Test
    fun `an ordinary page is not a pairing input`() {
        assertNull(Api.parsePairingInput("http://192.168.1.9:4096/session/123"))
        assertNull(Api.parsePairingInput("https://example.com/"))
        assertNull(Api.parsePairingInput(""))
    }

    @Test
    fun `loopback is more than three literals`() {
        assertTrue(Api.isLoopback("http://127.0.0.2:4096"))
        assertTrue(Api.isLoopback("HTTP://LOCALHOST:4096"))
        assertTrue(Api.isLoopback("http://[0:0:0:0:0:0:0:1]:4096"))
        assertFalse(Api.isLoopback("http://dev.localhost"))
        assertFalse(Api.isLoopback("http://192.168.1.9:4096"))
    }

    @Test
    fun `cleartext risk is plain http off loopback`() {
        assertTrue(Api.cleartextRisk("192.168.1.9:4096"))
        assertTrue(Api.cleartextRisk("http://10.0.0.5:4096"))
        assertFalse(Api.cleartextRisk("http://127.0.0.1:4096"))
        assertFalse(Api.cleartextRisk("http://localhost:4096"))
        assertFalse(Api.cleartextRisk("https://example.com"))
    }
}
