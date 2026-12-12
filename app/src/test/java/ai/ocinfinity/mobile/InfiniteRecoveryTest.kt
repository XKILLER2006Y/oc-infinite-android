package ai.ocinfinity.mobile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InfiniteRecoveryTest {
    private fun message(
        type: String? = null,
        error: String? = null,
        created: Long = 1_000L,
        role: Role = Role.Assistant,
    ) = ChatMessage(
        id = "msg_1",
        role = role,
        text = "",
        files = emptyList(),
        parts = emptyList(),
        created = created,
        completed = false,
        error = error,
        errorType = type,
        cost = 0.0,
    )

    @Test
    fun `the engine's error type is a free limit`() {
        assertTrue(InfiniteRecovery.isFreeLimit(message(type = "provider.free-limit", error = "anything")))
    }

    @Test
    fun `the engine's message is recognised without a type`() {
        assertTrue(
            InfiniteRecovery.isFreeLimit(
                message(error = "Free usage limit reached. Try again later."),
            ),
        )
    }

    @Test
    fun `another failure is not a free limit`() {
        assertFalse(
            InfiniteRecovery.isFreeLimit(
                message(type = "provider.rate-limit", error = "Rate limit exceeded"),
            ),
        )
    }

    @Test
    fun `a user prompt is never a free limit`() {
        assertFalse(
            InfiniteRecovery.isFreeLimit(
                message(error = "Free usage limit reached.", role = Role.User),
            ),
        )
    }

    @Test
    fun `a chat is not recovered twice inside the retry window`() {
        val key = InfiniteRecovery.key("ses_1", "msg_1")
        val stamps = mapOf(key to 10_000L)
        assertFalse(InfiniteRecovery.due(stamps, key, 10_000L + InfiniteRecovery.RETRY_AFTER_MS - 1))
        assertTrue(InfiniteRecovery.due(stamps, key, 10_000L + InfiniteRecovery.RETRY_AFTER_MS))
    }

    @Test
    fun `an unrelated chat is always due`() {
        assertTrue(
            InfiniteRecovery.due(
                mapOf(InfiniteRecovery.key("ses_1", "msg_1") to 10_000L),
                InfiniteRecovery.key("ses_1", "msg_2"),
                10_000L,
            ),
        )
    }

    @Test
    fun `an older failure is left for a manual rotation`() {
        val now = 100_000_000L
        assertTrue(InfiniteRecovery.isRecent(now - InfiniteRecovery.MAX_AGE_MS, now))
        assertFalse(InfiniteRecovery.isRecent(now - InfiniteRecovery.MAX_AGE_MS - 1, now))
        assertFalse(InfiniteRecovery.isRecent(0L, now))
    }
}
