package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two notification families shared an id range: a reply for one session
 * could replace an unrelated permission request.
 */
class NotifyIdTest {
    @Test
    fun `reply and permission ids never collide`() {
        val replies = listOf("ses_a", "ses_b", "session-1").map { SessionNotifier.replyID(it) }
        val permissions = listOf("req_a", "req_b", "permission-1").map { SessionNotifier.permissionID(it) }

        assertEquals(replies.size, replies.toSet().size)
        assertEquals(permissions.size, permissions.toSet().size)
        assertTrue(replies.intersect(permissions.toSet()).isEmpty())
    }

    @Test
    fun `ids are positive`() {
        assertTrue(SessionNotifier.replyID("ses_a") > 0)
        assertTrue(SessionNotifier.permissionID("req_a") > 0)
    }
}
