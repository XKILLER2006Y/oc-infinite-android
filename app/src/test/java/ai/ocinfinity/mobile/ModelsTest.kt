package ai.ocinfinity.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract tests against payloads shaped like the real server response. The
 * client is a hand-written parser, so a renamed field is a silent empty screen
 * unless it is pinned here.
 */
class ModelsTest {
    @Test
    fun `session tokens count cache and reasoning`() {
        val session = SessionInfo.fromJson(
            JSONObject(
                """
                {
                  "id": "ses_1",
                  "title": "Fix the build",
                  "location": { "directory": "/data/user/0/app/files/workspace" },
                  "cost": 0.12,
                  "tokens": { "input": 1000, "output": 500, "reasoning": 200,
                              "cache": { "read": 150, "write": 50 } },
                  "model": { "id": "gpt-5", "providerID": "openai" },
                  "agent": "build",
                  "time": { "created": 10, "updated": 20, "busy": 30, "idle": 25 }
                }
                """.trimIndent(),
            ),
        )
        assertEquals(1200L, session.tokensIn)
        assertEquals(700L, session.tokensOut)
        assertEquals("openai", session.providerID)
        assertEquals("gpt-5", session.modelID)
        assertEquals("/data/user/0/app/files/workspace", session.directory)
        assertEquals("workspace", session.projectName)
        assertTrue(session.busy)
        assertFalse(session.archived)
    }

    @Test
    fun `assistant content keeps text reasoning and tools`() {
        val message = requireNotNull(
            ChatMessage.fromJson(
                JSONObject(
                    """
                    {
                      "id": "msg_1",
                      "type": "assistant",
                      "agent": "build",
                      "model": { "id": "gpt-5", "providerID": "openai" },
                      "content": [
                        { "type": "reasoning", "text": "think" },
                        { "type": "text", "text": "done" },
                        { "type": "tool", "id": "call_1", "name": "bash",
                          "state": { "status": "completed", "input": { "command": "ls -la" },
                                     "content": [ { "type": "text", "text": "a.txt" } ] } }
                      ],
                      "time": { "created": 10, "completed": 20 },
                      "cost": 0.01
                    }
                    """.trimIndent(),
                ),
            ),
        )
        assertEquals(Role.Assistant, message.role)
        assertTrue(message.completed)
        assertEquals(3, message.parts.size)
        assertEquals("think", (message.parts[0] as Part.Reasoning).text)
        assertEquals("done", (message.parts[1] as Part.Text).text)
        val tool = message.parts[2] as Part.Tool
        assertEquals("bash", tool.name)
        assertEquals("completed", tool.status)
        assertEquals("ls -la", tool.title)
        assertEquals("a.txt", tool.output)
    }

    @Test
    fun `running assistant is not marked complete`() {
        val message = requireNotNull(
            ChatMessage.fromJson(
                JSONObject(
                    """{ "id": "msg_2", "type": "assistant", "agent": "build",
                        "model": { "id": "m", "providerID": "p" },
                        "content": [ { "type": "text", "text": "partial" } ],
                        "time": { "created": 10 } }""",
                ),
            ),
        )
        assertFalse(message.completed)
    }

    @Test
    fun `user files come from the attachment list`() {
        val message = ChatMessage.fromJson(
            JSONObject(
                """{ "id": "msg_3", "type": "user", "text": "look",
                    "files": [ { "uri": "data:image/jpeg;base64,AA", "name": "photo.jpg" } ],
                    "time": { "created": 10 } }""",
            ),
        )
        assertEquals(listOf(FileRef("photo.jpg", null)), message?.files)
    }

    @Test
    fun `shell output is read from the nested output object`() {
        val message = ChatMessage.fromJson(
            JSONObject(
                """{ "id": "msg_4", "type": "shell", "command": "echo hi", "status": "exited",
                    "output": { "output": "hi\n", "cursor": 3, "size": 3, "truncated": false },
                    "time": { "created": 10, "completed": 20 } }""",
            ),
        )
        assertEquals(Role.System, message?.role)
        assertTrue(message!!.text.contains("echo hi"))
        assertTrue(message.text.contains("hi"))
        assertTrue(message.completed)
    }

    @Test
    fun `permission request keeps action and resources`() {
        val request = PermissionRequest.fromJson(
            JSONObject(
                """{ "id": "per_1", "sessionID": "ses_1", "action": "bash",
                    "resources": [ "rm -rf build" ], "message": "wants to run",
                    "source": { "type": "tool" } }""",
            ),
        )
        assertEquals("per_1", request.id)
        assertEquals("bash", request.action)
        assertEquals(listOf("rm -rf build"), request.resources)
        assertEquals("tool", request.source)
    }

    @Test
    fun `copy text is the answer, not the reasoning or tools`() {
        val message = ChatMessage.fromJson(
            JSONObject(
                """{ "id": "msg_copy", "type": "assistant", "content": [
                    { "type": "reasoning", "text": "weighing options" },
                    { "type": "text", "text": "first answer" },
                    { "type": "tool", "tool": "bash", "state": { "status": "completed" } },
                    { "type": "text", "text": "second answer" }
                  ], "time": { "created": 10, "completed": 20 } }""",
            ),
        )
        assertEquals("first answer\n\nsecond answer", message!!.copyText)
    }

    @Test
    fun `copy text for a user message is the prompt`() {
        val message = ChatMessage.fromJson(
            JSONObject("""{ "id": "msg_user", "type": "user", "text": "fix the build" }"""),
        )
        assertEquals("fix the build", message!!.copyText)
    }
}
