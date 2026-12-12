package ai.ocinfinity.mobile

import android.content.Context
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Listens to the on-device engine while the app is out of the foreground and
 * turns two kinds of event into a notification: a session that stopped running,
 * and a permission request. It talks to loopback only, with the local
 * credential, and it never starts the engine; [EngineService] does.
 */
class EngineNotifier(private val context: Context) {
    private val notifier = SessionNotifier(context)
    private val stop = AtomicBoolean(false)
    private val running = HashSet<String>()
    private val lastReplyAt = HashMap<String, Long>()
    private var work: java.util.concurrent.ExecutorService? = null
    private var thread: Thread? = null

    fun start() {
        if (thread?.isAlive == true) return
        stop.set(false)
        notifier.ensureChannels()
        work = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "oc-notify").apply { isDaemon = true }
        }
        thread = Thread({ listen() }, "oc-events").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        stop.set(true)
        work?.shutdownNow()
        work = null
        thread?.interrupt()
        thread = null
    }

    private fun listen() {
        var backoff = 2_000L
        while (!stop.get() && EngineRuntime.running()) {
            val config = ServerConfig(
                id = EngineRuntime.LOCAL_URL,
                label = "On this phone",
                baseUrl = EngineRuntime.LOCAL_URL,
                token = Prefs(context).localToken,
            )
            val api = Api(config)
            val closed = CountDownLatch(1)
            val call = api.eventStream(
                onOpen = { backoff = 2_000L },
                onEvent = { event -> handle(event) },
                onClosed = { closed.countDown() },
            )
            runCatching { closed.await() }
            if (stop.get()) {
                call.cancel()
                return
            }
            // The engine is restarting; wait, then try again.
            runCatching { Thread.sleep(backoff) }
            backoff = (backoff * 2).coerceAtMost(30_000L)
        }
    }

    private fun handle(event: JSONObject) {
        val type = event.orEmpty("type")
        val data = event.objOrNull("data") ?: return
        when (type) {
            "permission.asked" -> {
                val sessionID = data.str("sessionID")?.takeIf { it.isNotBlank() } ?: return
                if (!shouldNotify()) return
                val requestID = data.str("id")?.takeIf { it.isNotBlank() } ?: sessionID
                val action = data.str("action").orEmpty()
                val detail = data.stringList("resources").firstOrNull().orEmpty()
                work?.execute {
                    notifier.permissionNeeded(
                        sessionID = sessionID,
                        requestID = requestID,
                        title = titleOf(sessionID).ifBlank { action },
                        detail = detail,
                    )
                }
            }

            // Another client (or this one, from the foreground) answered. A
            // stale "Permission needed" is worse than no notification.
            "permission.replied" -> {
                val requestID = data.str("requestID")?.takeIf { it.isNotBlank() } ?: return
                work?.execute { notifier.cancelPermission(requestID) }
            }

            "session.status" -> {
                val sessionID = data.str("sessionID")?.takeIf { it.isNotBlank() } ?: return
                when (data.objOrNull("status")?.str("type")) {
                    "busy" -> running.add(sessionID)
                    "idle" -> if (running.remove(sessionID)) reply(sessionID)
                }
            }

            // Older servers emit only this one; newer ones emit both, which the
            // dedupe window below collapses.
            "session.idle" -> {
                val sessionID = data.str("sessionID")?.takeIf { it.isNotBlank() } ?: return
                running.remove(sessionID)
                reply(sessionID)
            }
        }
    }

    private fun reply(sessionID: String) {
        if (!shouldNotify()) return
        val now = System.currentTimeMillis()
        if (!NotifyPolicy.shouldNotify(true, false, lastReplyAt[sessionID], now)) return
        lastReplyAt[sessionID] = now
        work?.execute { notifier.replyReady(sessionID, titleOf(sessionID)) }
    }

    private fun shouldNotify(): Boolean =
        !stop.get() && !AppForeground.visible && notifier.notificationsEnabled()

    /** Read on demand so a rename shows up in the next notification. */
    private fun titleOf(sessionID: String): String {
        val config = ServerConfig(
            id = EngineRuntime.LOCAL_URL,
            label = "On this phone",
            baseUrl = EngineRuntime.LOCAL_URL,
            token = Prefs(context).localToken,
        )
        return runCatching { Api(config).session(sessionID).title }.getOrNull().orEmpty()
    }
}

