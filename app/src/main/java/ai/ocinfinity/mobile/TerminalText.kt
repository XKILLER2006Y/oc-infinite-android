package ai.ocinfinity.mobile

/**
 * Turns a raw PTY stream into something a phone can read.
 *
 * A real terminal is a screen: cursor moves, clears, colours. Rendering that
 * faithfully is a different project. This keeps the text a person needs — the
 * output and the prompt — by dropping escape sequences, folding `\r` rewrites
 * (progress bars) and honouring backspace, then capping the buffer.
 */
object TerminalText {
    const val MAX_CHARS = 80_000

    /**
     * Splits off an escape sequence that was cut by a frame boundary, so the
     * next chunk can finish it instead of printing its tail as text.
     */
    fun splitPending(text: String): Pair<String, String> {
        val start = text.lastIndexOf('\u001B')
        if (start < 0) return text to ""
        val rest = text.substring(start)
        if (!isComplete(rest)) return text.substring(0, start) to rest
        return text to ""
    }

    private fun isComplete(sequence: String): Boolean {
        if (sequence.length < 2) return false
        return when (sequence[1]) {
            '[' -> sequence.drop(2).any { it.code in 0x40..0x7E }
            ']' -> sequence.contains('\u0007') ||
                sequence.windowed(2).any { it == "\u001B\\" }
            else -> sequence.length >= 2
        }
    }

    fun append(existing: String, chunk: String): String {
        if (chunk.isEmpty()) return existing
        val out = StringBuilder(existing.length + chunk.length)
        out.append(existing)
        var index = 0
        while (index < chunk.length) {
            val char = chunk[index]
            when {
                char == '\u001B' -> index = skipEscape(chunk, index)
                char == '\r' -> {
                    index++
                    // CRLF ends a line; a bare CR rewrites the line it is on.
                    if (index < chunk.length && chunk[index] == '\n') {
                        out.append('\n')
                        index++
                    } else {
                        out.setLength(out.lastIndexOf("\n") + 1)
                    }
                }
                char == '\b' -> {
                    if (out.isNotEmpty() && out.last() != '\n') out.setLength(out.length - 1)
                    index++
                }
                char == '\t' -> {
                    out.append("    ")
                    index++
                }
                char == '\n' -> {
                    out.append('\n')
                    index++
                }
                char.code < 0x20 -> index++
                else -> {
                    var end = index
                    while (end < chunk.length) {
                        val code = chunk[end]
                        if (code.code < 0x20 || code == '\u001B' || code == '\r') break
                        end++
                    }
                    out.append(chunk, index, end)
                    index = end
                }
            }
        }
        return cap(out)
    }

    private fun skipEscape(text: String, start: Int): Int {
        var index = start + 1
        if (index >= text.length) return index
        return when (text[index]) {
            '[' -> {
                index++
                while (index < text.length) {
                    val code = text[index].code
                    index++
                    if (code in 0x40..0x7E) break
                }
                index
            }
            ']' -> {
                index++
                while (index < text.length) {
                    if (text[index] == '\u0007') {
                        index++
                        break
                    }
                    if (text[index] == '\u001B' && index + 1 < text.length && text[index + 1] == '\\') {
                        index += 2
                        break
                    }
                    index++
                }
                index
            }
            '(', ')' -> (index + 2).coerceAtMost(text.length)
            else -> (index + 1).coerceAtMost(text.length)
        }
    }

    private fun cap(text: StringBuilder): String {
        if (text.length <= MAX_CHARS) return text.toString()
        val cut = text.length - MAX_CHARS
        var start = cut
        while (start < text.length && text[start] != '\n') start++
        if (start >= text.length) start = cut
        return text.substring(start)
    }
}
