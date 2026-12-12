package ai.ocinfinity.mobile

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The page contract the transcript merge depends on: the server returns newest
 * first, and its cursors name the direction to walk. Swapping the two cursors
 * makes "load older" fetch newer rows and drop everything beyond one page.
 */
class MessagePageTest {
    private fun user(id: String, text: String) = JSONObject()
        .put("id", id)
        .put("type", "user")
        .put("text", text)
        .put("time", JSONObject().put("created", 1_700_000_000_000L))

    private fun page(
        vararg messages: JSONObject,
        previous: String? = null,
        next: String? = null,
    ): JSONObject {
        val cursor = JSONObject()
        if (previous != null) cursor.put("previous", previous)
        if (next != null) cursor.put("next", next)
        return JSONObject()
            .put("data", JSONArray().apply { messages.forEach { put(it) } })
            .put("cursor", cursor)
    }

    @Test
    fun `the newest page is flipped into transcript order`() {
        val parsed = MessagePage.fromJson(page(user("m2", "second"), user("m1", "first")))
        assertEquals(listOf("m1", "m2"), parsed.messages.map { it.id })
    }

    @Test
    fun `next walks older and previous walks newer`() {
        val parsed = MessagePage.fromJson(page(user("m1", "one"), previous = "NEWER", next = "OLDER"))
        assertEquals("OLDER", parsed.olderCursor)
        assertEquals("NEWER", parsed.newerCursor)
    }

    @Test
    fun `a page with no cursor has no history`() {
        val parsed = MessagePage.fromJson(page(user("m1", "one")))
        assertNull(parsed.olderCursor)
        assertNull(parsed.newerCursor)
    }
}
