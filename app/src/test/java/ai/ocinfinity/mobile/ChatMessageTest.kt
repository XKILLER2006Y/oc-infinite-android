package ai.ocinfinity.mobile

import org.json.JSONObject
import org.junit.Assert.assertNull
import org.junit.Test

class ChatMessageTest {
    @Test
    fun `a message without an id is dropped instead of given a fake one`() {
        val parsed = ChatMessage.fromJson(JSONObject().put("type", "user").put("text", "hi"))
        assertNull(parsed)
    }
}
