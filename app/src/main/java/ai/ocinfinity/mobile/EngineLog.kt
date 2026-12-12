package ai.ocinfinity.mobile

import java.io.File
import java.io.RandomAccessFile

/**
 * Keeps `engine.log` bounded while the engine runs, not only when it starts.
 *
 * The engine writes to stdout for its whole life, and a long-running session can
 * fill the disk between restarts. The pump appends as usual and, once the file
 * passes [LIMIT], keeps only the most recent [KEEP] bytes. The cut lands after
 * the first newline in that window so the oldest line is not half a line.
 */
object EngineLog {
    /** Rotate at start above this size. */
    const val LIMIT = 2_000_000L

    /** How much of the tail to keep when the file is trimmed in place. */
    const val KEEP = 1_000_000

    /** Index just past the first newline in the leading half, or 0. */
    fun firstLineStart(bytes: ByteArray): Int {
        val newline = bytes.indexOf('\n'.code.toByte())
        return if (newline >= 0 && newline < bytes.size / 2) newline + 1 else 0
    }

    /**
     * Truncate [file] to its last [KEEP] bytes, starting at a line boundary.
     * Returns true when it wrote, false when the file was already small enough.
     */
    fun trim(file: File): Boolean {
        val size = file.length()
        if (size <= LIMIT) return false
        val keep = minOf(KEEP.toLong(), size).toInt()
        val tail = ByteArray(keep)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(size - keep)
            raf.readFully(tail)
        }
        val kept = tail.copyOfRange(firstLineStart(tail), tail.size)
        file.writeBytes(kept)
        return true
    }
}
