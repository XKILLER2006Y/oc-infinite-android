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
        val failure = arrayOfNulls<String>(1)

        val engine = EngineTerminal(
            api = api,
            directory = null,
            onText = { chunk ->
                synchronized(model) {
                    model.feed(chunk)
                    if (model.rowText(0).contains("OC_VT_OK")) painted.countDown()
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
