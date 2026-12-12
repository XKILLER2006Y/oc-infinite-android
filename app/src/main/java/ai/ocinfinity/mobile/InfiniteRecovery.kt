package ai.ocinfinity.mobile

/**
 * When a chat has stopped on the free limit, and when asking the route engine to
 * recover it is still worth doing.
 *
 * The route engine's watcher sees the engine's event stream and recovers on its
 * own. This rule exists for the Android case where that stream was not being
 * read: the app process was frozen, the stream was reconnecting, or the limit
 * landed just before the app was killed. The app then sees the error on the
 * message it refetches and hands the chat to the same watcher, which owns the
 * rotation and the lock. Keeping the rule pure makes it testable without a real
 * limit, and keeps the UI from inventing a second rotator.
 */
object InfiniteRecovery {
    /** The engine's own error type for a spent free allowance. */
    const val LIMIT_TYPE = "provider.free-limit"

    /** The text the engine writes beside that type. */
    private const val LIMIT_TEXT = "free usage limit"

    /** A chat is not asked about again inside this window. */
    const val RETRY_AFTER_MS = 30 * 60 * 1000L

    /**
     * How old a limit error can be and still be recovered automatically. The
     * watcher already handles a live event; this path exists for a limit that
     * landed while Android had this process frozen, so a chat left overnight is
     * not rotated for on every launch.
     */
    const val MAX_AGE_MS = 30 * 60 * 1000L

    /** Same-chat failures are told apart by the message they wrote. */
    fun key(sessionID: String, messageID: String): String = "$sessionID:$messageID"

    /**
     * The newest message is a failed step on the free allowance. Only the last
     * message counts: a newer prompt or a resumed answer means the chat already
     * moved on, and rotating for it would be a rotation nobody asked for.
     */
    fun isFreeLimit(message: ChatMessage?): Boolean {
        if (message == null || message.role != Role.Assistant) return false
        if (message.errorType == LIMIT_TYPE) return true
        return message.error?.contains(LIMIT_TEXT, ignoreCase = true) == true
    }

    /** A failure recent enough that the chat has not plainly moved on. */
    fun isRecent(created: Long, now: Long): Boolean = created > 0L && now - created <= MAX_AGE_MS

    /** True when this failure has not been handed to the engine recently. */
    fun due(stamps: Map<String, Long>, key: String, now: Long): Boolean {
        val at = stamps[key] ?: return true
        return now - at >= RETRY_AFTER_MS
    }
}
