package ai.ocinfinity.mobile

import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One terminal attached to the engine's PTY service.
 *
 * Creating a PTY, minting a single-use ticket and opening the socket happen on
 * a background thread; the callbacks arrive there too, so the ViewModel hops
 * back to the main thread. Closing deletes the PTY so a shell does not leak.
 */
class EngineTerminal(
    private val api: Api,
    private val directory: String?,
    private val onText: (String) -> Unit,
    private val onState: (connected: Boolean, error: String?) -> Unit,
) {
    private val closed = AtomicBoolean(false)
    private var socket: WebSocket? = null
    private var ptyID: String? = null
    private val pending = StringBuilder()

    fun open() {
        Thread({ connect() }, "oc-terminal").apply { isDaemon = true }.start()
    }

    private fun connect() {
        try {
            val pty = api.createPty(directory)
            ptyID = pty.id
            val ticket = api.ptyConnectTicket(pty.id, directory)
            if (closed.get()) {
                api.deletePty(pty.id, directory)
                return
            }
            socket = api.ptySocket(pty.id, directory, ticket, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    onState(true, null)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    feed(text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val data = bytes.toByteArray()
                    // A 0x00 frame is the server's cursor note, not screen data.
                    if (data.isNotEmpty() && data[0] == 0.toByte()) return
                    feed(String(data, Charsets.UTF_8))
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (!closed.get()) onState(false, t.message ?: "The terminal dropped")
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    onState(false, null)
                }
            })
        } catch (e: Exception) {
            if (!closed.get()) onState(false, e.message ?: "Could not open a terminal")
        }
    }

    private fun feed(chunk: String) {
        pending.append(chunk)
        val (complete, rest) = TerminalText.splitPending(pending.toString())
        pending.setLength(0)
        pending.append(rest)
        if (complete.isNotEmpty()) onText(complete)
    }

    fun send(text: String) {
        val current = socket ?: return
        if (text.isEmpty()) return
        if (!current.send(text)) onState(false, "The terminal is not taking input")
    }

    fun resize(cols: Int, rows: Int) {
        val id = ptyID ?: return
        api.resizePty(id, directory, cols, rows)
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { socket?.close(1000, "closed") }
        socket = null
        val id = ptyID ?: return
        ptyID = null
        Thread({ api.deletePty(id, directory) }, "oc-terminal-close").apply { isDaemon = true }.start()
    }
}
