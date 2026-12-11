package ai.ocinfinity.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock

/**
 * Keeps the embedded engine alive while the app is in the background.
 *
 * The engine is a child process of the app, so the app process needs a
 * foreground service to survive Android's memory management. The service owns
 * the visible notification, restarts a dead engine with backoff, and forwards
 * an explicit stop to [EngineRuntime].
 */
class EngineService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var watching = false
    private var backoffMs = 5_000L
    private var nextAttemptAt = 0L
    private var statusText = "Starting"

    private val watchdog = object : Runnable {
        override fun run() {
            if (!watching) return
            val now = SystemClock.elapsedRealtime()
            if (!EngineRuntime.running() && now >= nextAttemptAt) {
                val result = EngineRuntime.start(this@EngineService)
                if (result.isFailure) {
                    backoffMs = (backoffMs * 2).coerceAtMost(60_000L)
                    statusText = "Restarting after an error"
                } else {
                    backoffMs = 5_000L
                    statusText = "Running"
                }
                nextAttemptAt = SystemClock.elapsedRealtime() + backoffMs
                updateNotification()
            }
            handler.postDelayed(this, 5_000L)
        }
    }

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
            watching = false
            handler.removeCallbacks(watchdog)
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
        watching = true
        val result = EngineRuntime.start(this)
        statusText = if (result.isSuccess) "Running" else "Waiting for a retry"
        backoffMs = 5_000L
        nextAttemptAt = SystemClock.elapsedRealtime() + backoffMs
        handler.removeCallbacks(watchdog)
        handler.post(watchdog)
        updateNotification()
        return START_STICKY
    }

    override fun onDestroy() {
        watching = false
        handler.removeCallbacks(watchdog)
        // The engine is this process's child, so a destroyed service leaves a
        // stray server; stop it explicitly.
        EngineRuntime.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateNotification() {
        runCatching {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, EngineService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_engine)
            .setContentTitle("OC Infinite engine")
            .setContentText("127.0.0.1:${EngineRuntime.PORT} · $statusText")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_stop),
                    "Stop",
                    stop,
                ).build(),
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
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
