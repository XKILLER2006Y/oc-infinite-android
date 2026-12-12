package ai.ocinfinity.mobile

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Decodes UTF-8 that arrives in frames.
 *
 * A WebSocket frame boundary can land in the middle of a multi-byte character;
 * decoding each frame on its own would turn that character into `U+FFFD`. This
 * keeps the trailing partial sequence and finishes it on the next frame.
 */
class Utf8Stream {
    private val decoder = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)

    private var pending = ByteArray(0)

    fun feed(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val input = if (pending.isEmpty()) bytes else pending + bytes
        val buffer = ByteBuffer.wrap(input)
        val chars = CharBuffer.allocate(input.size + 2)
        decoder.decode(buffer, chars, false)
        chars.flip()
        pending = if (buffer.hasRemaining()) {
            ByteArray(buffer.remaining()).also { buffer.get(it) }
        } else {
            ByteArray(0)
        }
        return chars.toString()
    }

    fun reset() {
        pending = ByteArray(0)
        decoder.reset()
    }
}
