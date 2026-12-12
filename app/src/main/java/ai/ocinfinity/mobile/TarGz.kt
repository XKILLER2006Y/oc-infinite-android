package ai.ocinfinity.mobile

import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * A small tar.gz reader, because the engine update ships the same tarball the
 * desktop build produces and Android has no tar command in the app sandbox.
 *
 * It handles the POSIX ustar headers that `tar -czf` writes, plus GNU long
 * names and pax headers (which are skipped). It refuses absolute paths and
 * `..` segments, so a hostile archive cannot write outside the target.
 */
object TarGz {
    private const val BLOCK = 512

    fun extract(gzip: InputStream, target: File, skip: (String) -> Boolean = { false }): Int =
        GZIPInputStream(gzip).use { stream -> extractTar(stream, target, skip) }

    private fun extractTar(stream: InputStream, target: File, skip: (String) -> Boolean): Int {
        val header = ByteArray(BLOCK)
        var written = 0
        var pendingName: String? = null

        while (true) {
            if (!readFully(stream, header)) break
            if (header.all { it == 0.toByte() }) break

            val rawName = pendingName ?: field(header, 0, 100)
            pendingName = null
            val size = sizeOf(header)
            val type = header[156].toInt().toChar()

            when (type) {
                // GNU long name: the next file's name lives in this block.
                'L' -> {
                    pendingName = readString(stream, size)
                    continue
                }
                'x', 'g', 'K' -> {
                    skipExactly(stream, padded(size))
                    continue
                }
            }

            val path = safePath(target, rawName)
            if (path == null || skip(rawName.removePrefix("./"))) {
                skipExactly(stream, padded(size))
                continue
            }

            if (type == '5') {
                path.mkdirs()
                skipExactly(stream, padded(size))
                continue
            }

            path.parentFile?.mkdirs()
            copyExactly(stream, path, size)
            skipExactly(stream, padded(size) - size)
            written++
        }
        return written
    }

    private fun safePath(target: File, name: String): File? {
        val clean = name.removePrefix("./")
        if (clean.isBlank()) return null
        if (clean.startsWith("/") || clean.startsWith("\\")) return null
        if (clean.contains('\u0000')) return null
        val parts = clean.split('/', '\\').filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        return File(target, parts.joinToString(File.separator))
    }

    private fun sizeOf(header: ByteArray): Long {
        // Base-256 for entries over 8 GB, octal otherwise; both appear in the
        // wild, and neither is worth a dependency.
        if (header[124].toInt() and 0x80 != 0) {
            var value = 0L
            for (index in 125 until 136) {
                value = (value shl 8) or (header[index].toLong() and 0xFF)
            }
            return value
        }
        return numeric(header, 124, 12)
    }

    private fun numeric(header: ByteArray, offset: Int, length: Int): Long {
        var value = 0L
        for (index in offset until offset + length) {
            val byte = header[index].toInt() and 0xFF
            if (byte == 0 || byte == ' '.code) continue
            if (byte < '0'.code || byte > '7'.code) continue
            value = value * 8 + (byte - '0'.code)
        }
        return value
    }

    private fun field(header: ByteArray, offset: Int, length: Int): String {
        var end = offset
        while (end < offset + length && header[end] != 0.toByte()) end++
        return String(header, offset, end - offset, Charsets.UTF_8)
    }

    private fun readFully(stream: InputStream, buffer: ByteArray): Boolean {
        var read = 0
        while (read < buffer.size) {
            val count = stream.read(buffer, read, buffer.size - read)
            if (count < 0) {
                if (read == 0) return false
                throw EOFException("tar header was cut short")
            }
            read += count
        }
        return true
    }

    private fun readString(stream: InputStream, size: Long): String {
        if (size <= 0 || size > 1_048_576) return ""
        val bytes = ByteArray(size.toInt())
        var read = 0
        while (read < bytes.size) {
            val count = stream.read(bytes, read, bytes.size - read)
            if (count < 0) throw EOFException("tar long name was cut short")
            read += count
        }
        skipExactly(stream, padded(size) - size)
        return String(bytes, Charsets.UTF_8).trimEnd('\u0000')
    }

    private fun copyExactly(stream: InputStream, target: File, size: Long) {
        target.outputStream().use { output ->
            var remaining = size
            val buffer = ByteArray(64 * 1024)
            while (remaining > 0) {
                val count = stream.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (count < 0) throw EOFException("tar entry was cut short")
                output.write(buffer, 0, count)
                remaining -= count
            }
        }
    }

    private fun skipExactly(stream: InputStream, count: Long) {
        var remaining = count
        val scratch = ByteArray(8 * 1024)
        while (remaining > 0) {
            val read = stream.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
            if (read < 0) throw EOFException("tar stream was cut short")
            remaining -= read
        }
    }

    private fun padded(size: Long): Long = (size + BLOCK - 1) / BLOCK * BLOCK
}
