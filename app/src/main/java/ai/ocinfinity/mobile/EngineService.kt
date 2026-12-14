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
import java.util.concurrent.Executors

/**
 * Keeps the embedded engine alive while the app is in the background.
 *
 * The engine is a child process of the app, so the app process needs a
 * foreground service to survive Android's memory management. The service owns
 * the visible notification, restarts a dead engine with backoff, and forwards
 * an explicit stop to [EngineRuntime].
 *
 * Engine work never runs on the main thread: installing the bundle copies tens
 * of megabytes and stopping waits on a process, and either would trip the
 * input-dispatch watchdog in [onStartCommand] or in the watchdog itself.
 */
class EngineService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "oc-engine").apply { isDaemon = true }
    }
    private val notifier by lazy { EngineNotifier(applicationContext) }

    private var watching = false
    private var backoffMs = 5_000L
    private var nextAttemptAt = 0L
    private var startInFlight = false
    private var routeCheckAt = 0L
    /** When the current stop was requested, so a later start can outrank it. */
    private var stopRequestedAt = 0L
    private var routeCheckInFlight = false
    private var lastPublished: String? = null

    /** What the last route action answered; shown in the notification briefly. */
    @Volatile
    private var routeNote = ""

    private val clearRouteNote = Runnable {
        routeNote = ""
        updateNotification(force = true)
    }

    @Volatile
    private var statusText = "Starting"

    @Volatile
    private var stopping = false

    private val watchdog = object : Runnable {
        override fun run() {
            if (!watching) return
            if (!EngineRuntime.running()) {
                if (statusText == "Running") {
                    statusText = "Restarting"
                    updateNotification()
                }
                if (!startInFlight && SystemClock.elapsedRealtime() >= nextAttemptAt) {
                    startEngine()
                }
            } else {
                checkRouteEngine()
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
            stopping = true
            watching = false
            handler.removeCallbacks(watchdog)
            notifier.stop()
            // Carry the moment the stop was *requested*. Arrival is not intent:
            // this intent is delivered on the main thread and the stop runs on
            // the worker, so a start that happened in between must win.
            val requestedAt = intent.getLongExtra(EXTRA_STOP_AT, 0L)
                .takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
            stopRequestedAt = requestedAt
            worker.execute { EngineRuntime.stopIfRequestedBefore(requestedAt) }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        // Change IP and Fix from the notification (or a tile that routed here).
        // When the engine is not being watched, do the work anyway and leave a
        // receipt, then stop: this service is not a general-purpose worker.
        InfiniteActions.parse(intent?.action)?.let { act ->
            val context = applicationContext
            val supervised = watching
            worker.execute {
                val text = runCatching { InfiniteActions.run(context, act) }
                    .getOrElse { "The route engine did not answer" }
                handler.post {
                    if (supervised) {
                        routeNote = text
                        updateNotification(force = true)
                        handler.removeCallbacks(clearRouteNote)
                        handler.postDelayed(clearRouteNote, 10_000L)
                    } else {
                        notifier.stop()
                        SessionNotifier(context).routeResult(text)
                        stopSelf()
                    }
                }
            }
            return if (supervised) START_STICKY else START_NOT_STICKY
        }

        startInForeground()
        // Also runs for a system restart (null intent) so a killed process
        // brings its engine back instead of leaving a dead notification.
        stopping = false
        watching = true
        if (!startInFlight) startEngine()

        handler.removeCallbacks(watchdog)
        handler.postDelayed(watchdog, 5_000L)
        return START_STICKY
    }

    override fun onDestroy() {
        watching = false
        handler.removeCallbacks(watchdog)
        notifier.stop()
        // The engine is this process's child, so a destroyed service leaves a
        // stray server; stop it explicitly. When a stop was requested, use that
        // moment: a start that happened after it must survive this teardown.
        val requestedAt = stopRequestedAt.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
        worker.execute { EngineRuntime.stopIfRequestedBefore(requestedAt) }
        worker.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startEngine() {
        if (startInFlight) return
        startInFlight = true
        worker.execute {
            val result = EngineRuntime.start(this)
            handler.post {
                startInFlight = false
                // The user asked to stop while this start was queued. The stop
                // below still runs, but do not flash the notification back on.
                if (stopping) return@post
                if (result.isSuccess) {
                    backoffMs = 5_000L
                    statusText = "Running"
                    notifier.start()
                } else {
                    backoffMs = (backoffMs * 2).coerceAtMost(60_000L)
                    statusText = "Restarting after an error"
                }
                nextAttemptAt = SystemClock.elapsedRealtime() + backoffMs
                updateNotification()
            }
        }
    }

    /**
     * The route engine is a separate process and owns rotation. If it dies the
     * engine keeps running, but every free limit from then on is silent. Check
     * it on the worker - health is a loopback call - and start it again; the
     * engine's proxy environment already points at the gate, so only the
     * daemon needs to come back.
     */
    private fun checkRouteEngine() {
        if (routeCheckInFlight || SystemClock.elapsedRealtime() < routeCheckAt) return
        routeCheckAt = SystemClock.elapsedRealtime() + 30_000L
        val context = applicationContext
        routeCheckInFlight = true
        worker.execute {
            if (InfiniteDaemon.available(context) && !InfiniteDaemon.health(context)) {
                InfiniteDaemon.start(context)
            }
            handler.post { routeCheckInFlight = false }
        }
    }

    private fun startInForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(force: Boolean = false) {
        val text = statusText
        if (!force && text == lastPublished) return
        lastPublished = text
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
        val newIp = PendingIntent.getService(
            this,
            2,
            Intent(this, EngineService::class.java).setAction(InfiniteActions.ACTION_NEW_IP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val note = routeNote
        val detail = if (note.isNotBlank()) note else "127.0.0.1:${EngineRuntime.PORT} · $statusText"
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_engine)
            .setContentTitle("OC Infinite engine")
            .setContentText(detail)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_route),
                    "New IP",
                    newIp,
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_stop),
                    "Stop",
                    stop,
                ).build(),
            )
        if (note.isNotBlank()) {
            builder.setStyle(Notification.BigTextStyle().bigText(note))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    companion object {
        const val ACTION_START = "ai.ocinfinity.mobile.engine.START"
        const val ACTION_STOP = "ai.ocinfinity.mobile.engine.STOP"
        const val EXTRA_STOP_AT = "ai.ocinfinity.mobile.engine.STOP_AT"
        private const val CHANNEL = "engine"
        private const val NOTIFICATION_ID = 41

        fun start(context: Context) {
            context.startForegroundService(Intent(context, EngineService::class.java).setAction(ACTION_START))
        }

        fun stop(context: Context) {
            runCatching {
                // The request time travels with the intent: delivery is on the
                // main thread and the stop runs on the worker, so arrival order
                // says nothing about which one was asked for last.
                context.startService(
                    Intent(context, EngineService::class.java)
                        .setAction(ACTION_STOP)
                        .putExtra(EXTRA_STOP_AT, SystemClock.elapsedRealtime()),
                )
            }.onFailure {
                context.stopService(Intent(context, EngineService::class.java))
            }
        }
    }
}
