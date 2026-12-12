package ai.ocinfinity.mobile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotifyPolicyTest {
    @Test
    fun `never notifies while the app is visible`() {
        assertFalse(NotifyPolicy.shouldNotify(enabled = true, visible = true, lastNotifiedAt = null, now = 1_000))
    }

    @Test
    fun `respects the notification switch`() {
        assertFalse(NotifyPolicy.shouldNotify(enabled = false, visible = false, lastNotifiedAt = null, now = 1_000))
    }

    @Test
    fun `first finish in the background notifies`() {
        assertTrue(NotifyPolicy.shouldNotify(enabled = true, visible = false, lastNotifiedAt = null, now = 1_000))
    }

    @Test
    fun `duplicate idle events inside the window collapse`() {
        val now = 20_000L
        val last = now - (NotifyPolicy.REPEAT_WINDOW_MS / 2)
        assertFalse(NotifyPolicy.shouldNotify(enabled = true, visible = false, lastNotifiedAt = last, now = now))
    }

    @Test
    fun `a later finish notifies again`() {
        val now = 40_000L
        val last = now - NotifyPolicy.REPEAT_WINDOW_MS - 1
        assertTrue(NotifyPolicy.shouldNotify(enabled = true, visible = false, lastNotifiedAt = last, now = now))
    }
}
