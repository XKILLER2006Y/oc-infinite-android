package ai.ocinfinity.mobile

/**
 * What the UI is showing right now, for code that runs without the ViewModel
 * (the engine service's event watcher). Plain volatile flags: the writer is the
 * main thread, the reader is a notification thread, and neither needs a lock
 * for a best-effort "is the user looking at this screen" check.
 */
object AppForeground {
    @Volatile
    var visible: Boolean = false
        private set

    /** The session on screen, so its own reply does not notify twice. */
    @Volatile
    var sessionID: String? = null

    fun enter(session: String?) {
        sessionID = session
        visible = true
    }

    fun leave() {
        visible = false
    }
}

/** Pure rules for the notifier so they can be tested without Android. */
object NotifyPolicy {
    /** Two idle events (session.status and the deprecated session.idle) within
     * this window are the same finish, not two answers. */
    const val REPEAT_WINDOW_MS = 8_000L

    fun shouldNotify(enabled: Boolean, visible: Boolean, lastNotifiedAt: Long?, now: Long): Boolean {
        if (!enabled || visible) return false
        if (lastNotifiedAt == null) return true
        return now - lastNotifiedAt >= REPEAT_WINDOW_MS
    }
}
