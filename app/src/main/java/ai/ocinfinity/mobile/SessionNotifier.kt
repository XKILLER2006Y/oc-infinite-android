package ai.ocinfinity.mobile

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Two small surfaces for work that finishes while the app is in the background:
 * "the agent answered" and "the agent needs a decision". Both open the session
 * they are about; neither ever carries a message body, a key or a token.
 */
class SessionNotifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun ensureChannels() {
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        system.createNotificationChannel(
            NotificationChannel(REPLIES, "Replies", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A run finished while the app was in the background"
                setShowBadge(true)
            },
        )
        system.createNotificationChannel(
            NotificationChannel(PERMISSIONS, "Permissions", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "The agent is waiting for an approval"
                setShowBadge(true)
            },
        )
    }

    fun notificationsEnabled(): Boolean = manager.areNotificationsEnabled()

    fun replyReady(sessionID: String, title: String) {
        ensureChannels()
        post(
            id = replyID(sessionID),
            channel = REPLIES,
            title = "Reply ready",
            body = title.ifBlank { "The agent finished a run." },
            sessionID = sessionID,
        )
    }

    fun permissionNeeded(sessionID: String, requestID: String, title: String, detail: String) {
        ensureChannels()
        post(
            id = permissionID(requestID),
            channel = PERMISSIONS,
            title = "Permission needed",
            body = listOf(title, detail).filter { it.isNotBlank() }.joinToString(" · ")
                .ifBlank { "The agent is waiting for an approval." },
            sessionID = sessionID,
        )
    }

    fun cancelReply(sessionID: String) {
        runCatching { manager.cancel(replyID(sessionID)) }
    }

    fun cancelPermission(requestID: String) {
        runCatching { manager.cancel(permissionID(requestID)) }
    }

    fun cancelAll() {
        runCatching { manager.cancelAll() }
    }

    private fun post(id: Int, channel: String, title: String, body: String, sessionID: String) {
        if (!notificationsEnabled()) return
        val open = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_SESSION, sessionID)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_engine)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setPriority(
                if (channel == PERMISSIONS) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT,
            )
            .build()
        runCatching { manager.notify(id, notification) }
    }

    companion object {
        private const val REPLIES = "session_replies"
        private const val PERMISSIONS = "session_permissions"

        fun replyID(sessionID: String): Int = 0x20000000 or (sessionID.hashCode() and 0x0FFFFFFF)
        fun permissionID(requestID: String): Int = 0x40000000 or (requestID.hashCode() and 0x0FFFFFFF)
    }
}
