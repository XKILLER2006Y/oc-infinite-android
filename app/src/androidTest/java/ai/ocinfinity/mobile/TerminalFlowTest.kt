package ai.ocinfinity.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The terminal path end to end: EngineTerminal opens the WebSocket, the engine
 * forks bash in a PTY, and the escape sequences it prints land on the screen
 * model as a cleared grid with text at row 0 - the part line folding broke.
 */
@RunWith(AndroidJUnit4::class)
class TerminalFlowTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var terminal: EngineTerminal? = null

    @Before
    fun setUp() {
        EngineService.stop(context)
        runCatching { context.stopService(android.content.Intent(context, EngineService::class.java)) }
        Thread.sleep(600)
        EngineRuntime.stop()
    }

    @After
    fun tearDown() {
        terminal?.close()
        terminal = null
        runCatching { EngineService.stop(context) }
        EngineRuntime.stop()
    }

    @Test
    fun escapeSequencesLandOnTheScreenModel() {
        assumeTrue("embedded Node runtime not staged in this build", EngineRuntime.available(context))
        assumeTrue("this engine release has no PTY build", EngineRuntime.ptyPath(context) != null)
        assertTrue("engine failed to start: ${EngineRuntime.lastError}", EngineRuntime.start(context).isSuccess)
        awaitEngine()

        val api = Api(
            ServerConfig(
                id = "local",
                label = "local",
                baseUrl = "http://127.0.0.1:${EngineRuntime.PORT}",
                token = Prefs(context).localToken,
            ),
        )
        val model = TerminalModel(80, 24)
        val connected = CountDownLatch(1)
        val painted = CountDownLatch(1)
        val sized = CountDownLatch(1)
        val failure = arrayOfNulls<String>(1)

        val engine = EngineTerminal(
            api = api,
            directory = null,
            onText = { chunk ->
                synchronized(model) {
                    model.feed(chunk)
                    if (model.rowText(0).contains("OC_VT_OK")) painted.countDown()
                    if (model.bufferText().contains("30 100")) sized.countDown()
                }
            },
            onState = { isConnected, error ->
                if (isConnected) connected.countDown()
                if (error != null) {
                    failure[0] = error
                    connected.countDown()
                }
            },
        )
        terminal = engine
        engine.open()

        assertTrue("terminal never connected: ${failure[0]}", connected.await(60, TimeUnit.SECONDS))
        assertTrue("terminal reported: ${failure[0]}", failure[0] == null)

        engine.send("printf '\\033[2J\\033[1;1HOC_VT_OK\\n'\r")
        assertTrue("the screen never showed the output", painted.await(60, TimeUnit.SECONDS))
        assertEquals("OC_VT_OK", synchronized(model) { model.rowText(0) }.trim())

        // A resize must reach the PTY and leave the picture alone.
        engine.resize(100, 30)
        Thread.sleep(500)
        assertEquals("OC_VT_OK", synchronized(model) { model.rowText(0) }.trim())

        // Not just the model: the shell's terminal must actually be 30x100.
        engine.send("stty size\r")
        assertTrue(
            "the pty never reported 30 100; resize did not reach the shell",
            sized.await(30, TimeUnit.SECONDS),
        )

        // Scrolling is end-to-end: a real shell prints more than a screen, the
        // rows that leave the top land in history, and ED 3 empties it again.
        engine.send("i=0; while [ \$i -lt 40 ]; do i=$((i+1)); echo \$i; done\r")
        // Wait for the output itself, not for one scrolled row: the first row
        // can leave the screen before the loop has finished printing.
        val scrolled = awaitTranscript(model) { lines ->
            lines.any { it == "40" } && lines.any { it == "1" }
        }
        val transcript = synchronized(model) { model.transcriptText() }
        assertTrue("the last line is missing from the transcript:\n$transcript", scrolled)

        engine.send("printf '\\033[3J'\r")
        val cleared = awaitHistory(model, atLeast = 0, empty = true)
        assertTrue("ED 3 did not clear scrollback", cleared)

        // The soft keyboard's backspace must send DEL (0x7f), not BS (0x08) or
        // nothing. If the byte never arrives, the shell runs `echo abcd` and
        // the buffer contains "abcd"; a working delete leaves only "abc".
        engine.send("echo abcd")
        engine.send("\u007f")
        engine.send("\r")
        val deleted = awaitBuffer(model) { it.contains("abc") && !it.contains("abcd") }
        assertTrue(
            "backspace never reached the shell; buffer:\n${synchronized(model) { model.bufferText() }}",
            deleted,
        )
    }

    private fun awaitBuffer(model: TerminalModel, predicate: (String) -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            if (synchronized(model) { predicate(model.bufferText()) }) return true
            Thread.sleep(200)
        }
        return false
    }

    /** Waits for the screen plus scrollback to hold the lines the shell printed. */
    private fun awaitTranscript(model: TerminalModel, predicate: (List<String>) -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < deadline) {
            val lines = synchronized(model) {
                model.transcriptText().lineSequence().map { it.trim() }.toList()
            }
            if (predicate(lines)) return true
            Thread.sleep(200)
        }
        return false
    }

    private fun awaitHistory(model: TerminalModel, atLeast: Int, empty: Boolean = false): Boolean {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            val size = synchronized(model) { model.historySize }
            if (empty && size == 0) return true
            if (!empty && size >= atLeast) return true
            Thread.sleep(200)
        }
        return false
    }

    /**
     * `EngineRuntime.start` returns as soon as the process survives its first
     * 900 ms, which is before Node has bound the port. Connect only once the
     * server answers, or the WebSocket fails with "connection refused" on a
     * slow device.
     */
    private fun awaitEngine(timeoutMs: Long = 180_000) {
        val client = OkHttpClient.Builder()
            .callTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
        val token = Prefs(context).localToken
        val deadline = System.currentTimeMillis() + timeoutMs
        var last = "no answer"
        while (System.currentTimeMillis() < deadline) {
            val code = runCatching {
                val call = Request.Builder()
                    .url("${EngineRuntime.LOCAL_URL}/api/info")
                    .header("Authorization", Credentials.basic("opencode", token))
                    .get()
                    .build()
                client.newCall(call).execute().use { it.code }
            }.getOrNull()
            if (code == 200) return
            last = code?.let { "HTTP $it" } ?: "connection refused"
            Thread.sleep(1_200)
        }
        throw AssertionError(
            "engine never answered /api/info ($last)\n--- engine.log ---\n" +
                EngineRuntime.tail(context, 40),
        )
    }
}
