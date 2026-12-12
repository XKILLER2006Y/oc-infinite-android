package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiInputTest {
    @Test
    fun `pairing link is split into base and code`() {
        val parsed = Api.parsePairingInput("http://192.168.1.9:4096/auth/connect/AB12CD")
        assertEquals("http://192.168.1.9:4096", parsed?.first)
        assertEquals("AB12CD", parsed?.second)
    }

    @Test
    fun `pairing link tolerates query and hash`() {
        val parsed = Api.parsePairingInput("https://host:4096/auth/connect/CODE?x=1#frag")
        assertEquals("CODE", parsed?.second)
    }

    @Test
    fun `pairing input rejects plain addresses`() {
        assertNull(Api.parsePairingInput("192.168.1.9:4096"))
        assertNull(Api.parsePairingInput(""))
    }

    @Test
    fun `base url gets a scheme when missing`() {
        assertEquals("http://192.168.1.9:4096", Api.normalizeBaseUrl("192.168.1.9:4096"))
    }

    @Test
    fun `loopback detection covers local forms only`() {
        assertTrue(Api.isLoopback("127.0.0.1:4096"))
        assertTrue(Api.isLoopback("http://localhost:4096"))
        assertTrue(Api.isLoopback("http://[::1]:4096"))
        assertTrue(!Api.isLoopback("192.168.1.9:4096"))
        assertTrue(Api.isLoopback("http://127.0.0.10:4096"))
        assertTrue(!Api.isLoopback("http://128.0.0.1:4096"))
        assertTrue(!Api.isLoopback("http://dev.localhost:4096"))
    }

    @Test
    fun `base url keeps https and drops trailing slash`() {
        assertEquals("https://host:4096", Api.normalizeBaseUrl("https://host:4096/"))
    }

    @Test
    fun `base url of blanks is blank`() {
        assertEquals("", Api.normalizeBaseUrl("   "))
    }

    @Test
    fun `server host strips scheme and slash`() {
        assertEquals("10.0.0.5:4096", ServerConfig("id", "label", "http://10.0.0.5:4096/", "").host)
    }

    @Test
    fun `message query stays inside the server limit and asks newest first`() {
        assertEquals("limit=200&order=desc", Api.messagesQuery(500))
        assertEquals("limit=1&order=desc", Api.messagesQuery(0))
        assertEquals("limit=75&order=desc", Api.messagesQuery(75))
    }

    @Test
    fun `cursor page drops order because the cursor carries it`() {
        assertEquals("limit=200&cursor=abc123", Api.messagesQuery(200, "abc123"))
        assertEquals("limit=50&cursor=a%2Bb%3D", Api.messagesQuery(50, "a+b="))
        // A blank cursor is the first page.
        assertEquals("limit=75&order=desc", Api.messagesQuery(75, "  "))
    }

    @Test
    fun `merging a poll keeps the older prefix and swaps the tail`() {
        val a = message("a", 1)
        val b = message("b", 2)
        val c = message("c", 3)
        val d = message("d", 4)
        assertEquals(listOf(a, b, c, d), Api.mergeOlder(listOf(a, b, c), listOf(c, d)))
        assertEquals(listOf(c, d), Api.mergeOlder(emptyList(), listOf(c, d)))
        assertEquals(listOf(a, b, c, d), Api.mergeOlder(listOf(a, b), listOf(c, d)))
        assertEquals(listOf(c, d), Api.mergeOlder(listOf(c, d), emptyList()))
    }

    private fun message(id: String, created: Long) = ChatMessage(
        id = id,
        role = Role.User,
        text = id,
        files = emptyList(),
        parts = emptyList(),
        created = created,
        completed = true,
        error = null,
        cost = 0.0,
    )

    @Test
    fun `session query hides archived sessions and keeps search`() {
        assertEquals("limit=80&order=desc&archived=false", Api.sessionsQuery(80, null))
        assertEquals("limit=200&order=desc&archived=false", Api.sessionsQuery(500, ""))
        assertTrue(Api.sessionsQuery(20, "fix build").endsWith("&search=fix+build"))
    }
}
