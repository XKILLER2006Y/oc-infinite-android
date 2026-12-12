package ai.ocinfinity.mobile

/**
 * A hidden text field is the only way to get a soft keyboard into a Compose
 * terminal. The field keeps one zero-width sentinel so a deletion has something
 * to delete: when the platform removes it, the terminal must receive DEL.
 * Everything else is forwarded as typed.
 */
object TerminalInput {
    const val SENTINEL = "\u200B"

    data class Edit(val value: String, val send: String?)

    fun diff(current: String, next: String): Edit {
        if (next == current) return Edit(current, null)
        val deleted = current.length - next.length
        if (deleted > 0 && next.isEmpty()) {
            return Edit(SENTINEL, "\u007f".repeat(deleted.coerceAtMost(8)))
        }
        val added = if (next.startsWith(current)) {
            next.substring(current.length)
        } else {
            next.replace(SENTINEL, "")
        }
        return Edit(SENTINEL, added.ifEmpty { null })
    }
}
