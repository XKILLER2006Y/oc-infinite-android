package ai.ocinfinity.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Keeps the embedded engine alive while the app is in the background.
 *
 * The engine is a child process of the app, so the app process needs a
 * foreground service to survive Android's memory management. The service owns
 * the visible notification and forwards start/stop to [EngineRuntime].
 */
class EngineService : Service() {
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Engine", NotificationManager.IMPORTANCE_LOW).apply {
                description = "The on-device OpenCode engine"
                setShowBadge(false)
            },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            EngineRuntime.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, buildNotification())
        }
        // Also runs for a system restart (null intent) so a killed process
        // brings its engine back instead of leaving a dead notification.
        EngineRuntime.start(this)
        return START_STICKY
    }

    override fun onDestroy() {
        EngineRuntime.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_engine)
            .setContentTitle("OC Infinite engine")
            .setContentText("127.0.0.1:${EngineRuntime.PORT} · running on this phone")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_START = "ai.ocinfinity.mobile.engine.START"
        const val ACTION_STOP = "ai.ocinfinity.mobile.engine.STOP"
        private const val CHANNEL = "engine"
        private const val NOTIFICATION_ID = 41

        fun start(context: Context) {
            context.startForegroundService(Intent(context, EngineService::class.java).setAction(ACTION_START))
        }

        fun stop(context: Context) {
            runCatching {
                context.startService(Intent(context, EngineService::class.java).setAction(ACTION_STOP))
            }.onFailure {
                context.stopService(Intent(context, EngineService::class.java))
            }
        }
    }
}
