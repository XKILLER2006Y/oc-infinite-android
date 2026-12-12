package ai.ocinfinity.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatMessageTest {
    @Test
    fun `a message without an id is dropped instead of given a fake one`() {
        val parsed = ChatMessage.fromJson(JSONObject().put("type", "user").put("text", "hi"))
        assertNull(parsed)
    }

    @Test
    fun `the error type is kept beside the message`() {
        val parsed = ChatMessage.fromJson(
            JSONObject()
                .put("type", "assistant")
                .put("id", "msg_1")
                .put("time", JSONObject().put("created", 1_000L))
                .put(
                    "error",
                    JSONObject()
                        .put("type", "provider.free-limit")
                        .put("message", "Free usage limit reached."),
                ),
        )
        assertEquals("provider.free-limit", parsed?.errorType)
        assertEquals("Free usage limit reached.", parsed?.error)
    }

    @Test
    fun `a plain assistant message has no error type`() {
        val parsed = ChatMessage.fromJson(
            JSONObject()
                .put("type", "assistant")
                .put("id", "msg_2")
                .put("time", JSONObject().put("created", 2_000L)),
        )
        assertNull(parsed?.errorType)
        assertNull(parsed?.error)
    }
}
