package ai.ocinfinity.mobile

import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One terminal attached to the engine's PTY service.
 *
 * Creating a PTY, minting a single-use ticket and opening the socket happen on
 * a background thread; the callbacks arrive there too, so the ViewModel hops
 * back to the main thread. Closing deletes the PTY so a shell does not leak.
 *
 * The screen is measured before the PTY exists, and the user can type before
 * the socket is open, so the last requested size and any early keystrokes are
 * held and flushed on connect instead of being dropped.
 */
class EngineTerminal(
    private val api: Api,
    private val directory: String?,
    private val onText: (String) -> Unit,
    private val onState: (connected: Boolean, error: String?) -> Unit,
) {
    private val closed = AtomicBoolean(false)
    private val lock = Any()
    private val outbound = ArrayDeque<String>()
    @Volatile private var open = false
    @Volatile private var socket: WebSocket? = null
    @Volatile private var ptyID: String? = null
    private val utf8 = Utf8Stream()
    @Volatile private var pendingCols = 0
    @Volatile private var pendingRows = 0

    fun open() {
        Thread({ connect() }, "oc-terminal").apply { isDaemon = true }.start()
    }

    private fun connect() {
        try {
            val pty = api.createPty(directory)
            ptyID = pty.id
            applyPendingSize(pty.id)
            val ticket = api.ptyConnectTicket(pty.id, directory)
            if (closed.get()) {
                api.deletePty(pty.id, directory)
                return
            }
            socket = api.ptySocket(pty.id, directory, ticket, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    applyPendingSize(pty.id)
                    val queued = ArrayList<String>(outbound.size)
                    synchronized(lock) {
                        open = true
                        while (outbound.isNotEmpty()) queued.add(outbound.removeFirst())
                    }
                    queued.forEach { webSocket.send(it) }
                    onState(true, null)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    onText(text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val data = bytes.toByteArray()
                    // A 0x00 frame is the server's cursor note, not screen data.
                    if (data.isNotEmpty() && data[0] == 0.toByte()) return
                    val text = utf8.feed(data)
                    if (text.isNotEmpty()) onText(text)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    synchronized(lock) { open = false }
                    if (!closed.get()) onState(false, t.message ?: "The terminal dropped")
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    synchronized(lock) { open = false }
                    onState(false, null)
                }
            })
        } catch (e: Exception) {
            if (!closed.get()) onState(false, e.message ?: "Could not open a terminal")
        }
    }

    fun send(text: String) {
        if (text.isEmpty()) return
        val current = socket
        if (current != null && open) {
            if (!current.send(text)) onState(false, "The terminal is not taking input")
            return
        }
        synchronized(lock) {
            if (outbound.size >= 512) outbound.removeFirst()
            outbound.addLast(text)
        }
    }

    fun resize(cols: Int, rows: Int) {
        if (cols <= 0 || rows <= 0) return
        pendingCols = cols
        pendingRows = rows
        val id = ptyID ?: return
        api.resizePty(id, directory, cols, rows)
    }

    private fun applyPendingSize(id: String) {
        val cols = pendingCols
        val rows = pendingRows
        if (cols > 0 && rows > 0) api.resizePty(id, directory, cols, rows)
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        synchronized(lock) {
            open = false
            outbound.clear()
        }
        runCatching { socket?.close(1000, "closed") }
        socket = null
        val id = ptyID ?: return
        ptyID = null
        Thread({ api.deletePty(id, directory) }, "oc-terminal-close").apply { isDaemon = true }.start()
    }
}
