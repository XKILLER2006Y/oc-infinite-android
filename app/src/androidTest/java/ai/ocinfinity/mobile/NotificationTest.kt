package ai.ocinfinity.mobile

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import android.service.notification.StatusBarNotification
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The background surfaces are only useful if Android actually posts them and
 * the channel survives; this checks the notification object the user would see.
 */
@RunWith(AndroidJUnit4::class)
class NotificationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val sessionID = "ses_notify_probe"
    private val manager: NotificationManager
        get() = context.getSystemService(NotificationManager::class.java)

    @Before
    fun grantNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                InstrumentationRegistry.getInstrumentation().uiAutomation
                    .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    @Test
    fun replyNotificationLandsInTheRepliesChannel() {
        val notifier = SessionNotifier(context)
        notifier.ensureChannels()
        assumeTrue("notifications are disabled on this device", notifier.notificationsEnabled())
        notifier.replyReady(sessionID, "Refactor the parser")
        val id = SessionNotifier.replyID(sessionID)
        val posted = waitFor(id)
        assertEquals(
            "Reply ready",
            posted.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
        )
        assertEquals("Refactor the parser", posted.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertTrue(posted.notification.channelId.startsWith("session_replies"))
        notifier.cancelReply(sessionID)
        assertTrue(waitUntilGone(id))
    }

    @Test
    fun permissionNotificationLandsInThePermissionsChannel() {
        val notifier = SessionNotifier(context)
        notifier.ensureChannels()
        assumeTrue("notifications are disabled on this device", notifier.notificationsEnabled())
        notifier.permissionNeeded(sessionID, "per_notify_probe", "Run command", "rm -rf build")
        val id = SessionNotifier.permissionID("per_notify_probe")
        val posted = waitFor(id)
        val text = posted.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue("body names the request: $text", text.contains("Run command"))
        assertTrue("body names the resource: $text", text.contains("rm -rf build"))
        assertEquals("session_permissions", posted.notification.channelId)
        notifier.cancelAll()
    }

    private fun waitFor(id: Int): StatusBarNotification {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            manager.activeNotifications.firstOrNull { it.id == id }?.let { return it }
            Thread.sleep(150)
        }
        throw AssertionError("notification $id was never posted")
    }

    private fun waitUntilGone(id: Int): Boolean {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            if (manager.activeNotifications.none { it.id == id }) return true
            Thread.sleep(150)
        }
        return false
    }
}

