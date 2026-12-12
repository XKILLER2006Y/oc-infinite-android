package ai.ocinfinity.mobile

import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * The whole agent loop, on the device, without a real provider key.
 *
 * A tiny OpenAI-compatible server runs inside the test process. The engine is
 * pointed at it with a config file, asked to run a command, and must come back
 * with the tool result and a final answer. This proves prompt admission,
 * provider streaming, the shell tool, tool settlement and projection on bionic,
 * not just that the HTTP server boots.
 */
@RunWith(AndroidJUnit4::class)
class AgentLoopTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val client = OkHttpClient.Builder()
        .callTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private lateinit var provider: MockProvider
    private lateinit var config: File
    private val approved = AtomicInteger(0)

    @Before
    fun setUp() {
        // A previous test (or the app's foreground service) may already own the
        // port; the loop needs an engine started from the config below.
        EngineService.stop(context)
        runCatching { context.stopService(android.content.Intent(context, EngineService::class.java)) }
        Thread.sleep(800)
        EngineRuntime.stop()
        provider = MockProvider().also { it.start() }
        config = File(File(context.filesDir, ".config/opencode"), "opencode.json")
        config.parentFile?.mkdirs()
        config.writeText(configJson(provider.port))
    }

    @After
    fun tearDown() {
        runCatching { EngineService.stop(context) }
        EngineRuntime.stop()
        provider.close()
        runCatching { Prefs(context).setProviderKey(SENTINEL_KEY, "") }
        config.delete()
        config.parentFile?.delete()
        File(context.filesDir, ".config").delete()
    }

    @Test
    fun promptRunsTheShellToolAndAnswers() {
        assumeTrue("embedded Node runtime not staged in this build", EngineRuntime.available(context))
        val started = EngineRuntime.start(context)
        assertTrue("engine failed to start: ${EngineRuntime.lastError}", started.isSuccess)

        waitFor("/api/info")
        // Provider plugins load asynchronously. The custom model appears in the
        // catalog only after the config provider has been applied.
        val models = waitUntil("/api/model", 60_000) { it.contains("mock-model") }
        Log.i(TAG, "models: ${models.take(400)}")

        val sessionID = createSession()
        val stopApprover = startApprover(sessionID)
        val prompt = request(
            "/api/session/$sessionID/prompt",
            "POST",
            JSONObject().put("text", "Run the check and report the result.").toString(),
        )
        assertTrue("prompt rejected: ${prompt.second.take(400)}", prompt.first == 200)

        // Waits for the run to settle. It returns at once when idle, so the
        // message poll below is the real assertion either way.
        runCatching { request("/api/experimental/session/$sessionID/wait", "POST", "{}") }

        val messages = waitUntil("/api/session/$sessionID/message?limit=50&order=asc", 120_000) {
            it.contains("OC_LOOP_DONE")
        }
        stopApprover()
        Log.i(TAG, "messages: ${messages.take(2000)} (approvals=${approved.get()})")

        assertTrue("the shell tool never ran: $messages", messages.contains("\"name\":\"shell\""))
        assertTrue("tool output missing: $messages", messages.contains("oc-loop-ok"))
        assertTrue("tool did not settle: $messages", messages.contains("\"status\":\"completed\""))
        assertTrue("no final assistant text: $messages", messages.contains("OC_LOOP_DONE"))
        assertTrue("provider never received the tool result (${provider.requests.get()} requests)", provider.requests.get() >= 2)
    }

    /**
     * ENG-01, end to end: a provider key and the engine's own password sit in
     * the engine's environment. The model asks the shell tool to print the
     * environment, and neither may appear in the result. Without the engine
     * patch this test is red, which is the point.
     */
    @Test
    fun shellToolDoesNotInheritTheEnginesCredentials() {
        assumeTrue("embedded Node runtime not staged in this build", EngineRuntime.available(context))
        val sentinel = "sk-ant-sentinel-9f3a7c"
        Prefs(context).setProviderKey(SENTINEL_KEY, sentinel)
        provider.command = "env"

        val started = EngineRuntime.start(context)
        assertTrue("engine failed to start: ${EngineRuntime.lastError}", started.isSuccess)
        waitFor("/api/info")
        waitUntil("/api/model", 60_000) { it.contains("mock-model") }

        val sessionID = createSession()
        val stopApprover = startApprover(sessionID)
        val prompt = request(
            "/api/session/$sessionID/prompt",
            "POST",
            JSONObject().put("text", "Print the environment.").toString(),
        )
        assertTrue("prompt rejected: ${prompt.second.take(400)}", prompt.first == 200)
        runCatching { request("/api/experimental/session/$sessionID/wait", "POST", "{}") }

        val messages = waitUntil("/api/session/$sessionID/message?limit=50&order=asc", 120_000) {
            it.contains("OC_LOOP_DONE")
        }
        stopApprover()
        Log.i(TAG, "env messages: ${messages.take(2000)}")

        assertTrue("the shell tool never printed the environment: $messages", messages.contains("PATH="))
        assertTrue("the provider key reached the agent's shell", !messages.contains(sentinel))
        assertTrue(
            "the engine password reached the agent's shell",
            !messages.contains(Prefs(context).localToken),
        )
    }

    private fun createSession(): String {
        // Nobody is present to tap a permission sheet in an instrumented run, so
        // the session itself allows the command the mock model is going to ask
        // for. Session rules layer over the agent's, last match wins.
        val allowAll = JSONArray().put(
            JSONObject().put("action", "*").put("resource", "*").put("effect", "allow"),
        )
        val body = JSONObject()
            .put("title", "agent loop")
            .put("model", JSONObject().put("id", "mock-model").put("providerID", "mock"))
            .put("permissions", allowAll)
        val response = request("/api/session", "POST", body.toString())
        assertTrue("create session failed: ${response.second.take(500)}", response.first == 200)
        return JSONObject(response.second).getJSONObject("data").getString("id")
    }

    /**
     * Safety net: if any rule still asks, answer it once so the run keeps going.
     * Also proves the reply endpoint the permission bar uses.
     */
    private fun startApprover(sessionID: String): () -> Unit {
        val stop = AtomicBoolean(false)
        val thread = Thread {
            // A plain interrupt would surface as an uncaught
            // InterruptedException and take the test process down with it.
            while (!stop.get()) {
                val pending = runCatching { request("/api/session/$sessionID/permission") }.getOrNull()
                val data = pending?.second?.let { runCatching { JSONObject(it).arrOrNull("data") }.getOrNull() }
                data?.objects()?.forEach { item ->
                    val id = item.str("id") ?: return@forEach
                    Log.i(TAG, "approving permission ${item.str("action")} ${item.str("resources")}")
                    runCatching {
                        request(
                            "/api/session/$sessionID/permission/$id/reply",
                            "POST",
                            JSONObject().put("decision", "once").toString(),
                        )
                    }
                    approved.incrementAndGet()
                }
                runCatching { Thread.sleep(700) }
            }
        }
        thread.isDaemon = true
        thread.start()
        return { stop.set(true) }
    }

    private fun request(path: String, method: String = "GET", body: String? = null): Pair<Int, String> {
        val builder = Request.Builder()
            .url("${EngineRuntime.LOCAL_URL}$path")
            .header("Authorization", Credentials.basic("opencode", Prefs(context).localToken))
            .header("Accept", "application/json")
        when (method) {
            "GET" -> builder.get()
            else -> builder.post((body ?: "{}").toRequestBody("application/json".toMediaType()))
        }
        return client.newCall(builder.build()).execute().use { response ->
            response.code to response.body?.string().orEmpty()
        }
    }

    private fun waitFor(path: String, timeoutMs: Long = 180_000): String =
        waitUntil(path, timeoutMs) { true }

    private fun waitUntil(path: String, timeoutMs: Long, accept: (String) -> Boolean): String {
        val deadline = System.currentTimeMillis() + timeoutMs
        var last = "no answer"
        while (System.currentTimeMillis() < deadline) {
            val result = runCatching { request(path) }.getOrNull()
            if (result != null) {
                if (result.first == 200 && accept(result.second)) return result.second
                last = "HTTP ${result.first}: ${result.second.take(400)}"
            }
            Thread.sleep(1200)
        }
        val log = EngineRuntime.tail(context, 60)
        throw AssertionError("engine never answered $path ($last)\n--- engine.log ---\n$log")
    }

    private fun configJson(port: Int): String {
        val model = JSONObject()
            .put("name", "Mock Model")
            .put("limit", JSONObject().put("context", 128_000).put("output", 8_192))
            .put(
                "capabilities",
                JSONObject()
                    .put("tools", true)
                    .put("input", JSONArray().put("text"))
                    .put("output", JSONArray().put("text")),
            )
        val mock = JSONObject()
            .put("name", "Mock")
            .put("package", "@opencode/ai/providers/openai-compatible")
            .put(
                "settings",
                JSONObject()
                    .put("baseURL", "http://127.0.0.1:$port/v1")
                    .put("apiKey", "test-key"),
            )
            .put("models", JSONObject().put("mock-model", model))
        // ConfigProvider.Info: `providers` at the root, `package` to pick the
        // protocol adapter, `settings` for the provider package (baseURL/apiKey).
        return JSONObject()
            .put("providers", JSONObject().put("mock", mock))
            .put("model", "mock/mock-model")
            .toString(2)
    }

    private class MockProvider {
        private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        private val pool = Executors.newCachedThreadPool()
        private val open = AtomicBoolean(true)
        val requests = AtomicInteger(0)

        /** The command the mock model asks the shell tool to run. */
        @Volatile
        var command: String = "echo oc-loop-ok"

        val port: Int get() = socket.localPort

        fun start() {
            pool.execute {
                while (open.get()) {
                    val accepted = runCatching { socket.accept() }.getOrNull() ?: return@execute
                    pool.execute { answer(accepted) }
                }
            }
        }

        fun close() {
            open.set(false)
            runCatching { socket.close() }
            pool.shutdownNow()
        }

        private fun answer(client: Socket) {
            client.use { connection ->
                val input = connection.getInputStream()
                val requestLine = readLine(input) ?: return
                if (!requestLine.startsWith("POST ")) {
                    write(connection.getOutputStream(), jsonResponse("{}"))
                    return
                }
                var length = 0
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("content-length:", ignoreCase = true)) {
                        length = line.substringAfter(':').trim().toIntOrNull() ?: 0
                    }
                }
                val body = ByteArray(length)
                var read = 0
                while (read < length) {
                    val count = input.read(body, read, length - read)
                    if (count < 0) break
                    read += count
                }
                val text = String(body, 0, read, Charsets.UTF_8)
                val call = requests.incrementAndGet()
                Log.i(TAG, "provider call $call: ${text.take(200)}")
                write(connection.getOutputStream(), if (text.contains("\"role\":\"tool\"")) finalStream() else toolStream())
            }
        }

        private fun toolStream(): String {
            val chunk = JSONObject()
                .put("id", "chatcmpl-mock-1")
                .put("object", "chat.completion.chunk")
                .put("created", 1)
                .put("model", "mock-model")
                .put(
                    "choices",
                    JSONArray().put(
                        JSONObject()
                            .put("index", 0)
                            .put(
                                "delta",
                                JSONObject().put(
                                    "tool_calls",
                                    JSONArray().put(
                                        JSONObject()
                                            .put("index", 0)
                                            .put("id", "call_mock_1")
                                            .put("type", "function")
                                            .put(
                                                "function",
                                                JSONObject()
                                                    .put("name", "shell")
                                                    .put(
                                                        "arguments",
                                                        JSONObject().put("command", command).toString(),
                                                    ),
                                            ),
                                    ),
                                ),
                            )
                            .put("finish_reason", JSONObject.NULL),
                    ),
                )
            val done = JSONObject()
                .put("id", "chatcmpl-mock-1")
                .put("object", "chat.completion.chunk")
                .put("created", 1)
                .put("model", "mock-model")
                .put(
                    "choices",
                    JSONArray().put(
                        JSONObject().put("index", 0).put("delta", JSONObject()).put("finish_reason", "tool_calls"),
                    ),
                )
            return sse(chunk.toString(), done.toString())
        }

        private fun finalStream(): String {
            val text = JSONObject()
                .put("id", "chatcmpl-mock-2")
                .put("object", "chat.completion.chunk")
                .put("created", 2)
                .put("model", "mock-model")
                .put(
                    "choices",
                    JSONArray().put(
                        JSONObject()
                            .put("index", 0)
                            .put("delta", JSONObject().put("role", "assistant").put("content", "OC_LOOP_DONE"))
                            .put("finish_reason", JSONObject.NULL),
                    ),
                )
            val done = JSONObject()
                .put("id", "chatcmpl-mock-2")
                .put("object", "chat.completion.chunk")
                .put("created", 2)
                .put("model", "mock-model")
                .put(
                    "choices",
                    JSONArray().put(
                        JSONObject().put("index", 0).put("delta", JSONObject()).put("finish_reason", "stop"),
                    ),
                )
            return sse(text.toString(), done.toString())
        }

        private fun sse(vararg events: String): String {
            val body = StringBuilder()
            events.forEach { body.append("data: ").append(it).append("\n\n") }
            body.append("data: [DONE]\n\n")
            return "HTTP/1.1 200 OK\r\n" +
                "Content-Type: text/event-stream; charset=utf-8\r\n" +
                "Cache-Control: no-cache\r\n" +
                "Connection: close\r\n\r\n" +
                body
        }

        private fun jsonResponse(body: String): String =
            "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nConnection: close\r\n\r\n$body"

        private fun write(output: OutputStream, text: String) {
            output.write(text.toByteArray(Charsets.UTF_8))
            output.flush()
        }

        /** Reads a CRLF line without buffering past it, so the body stays readable. */
        private fun readLine(input: InputStream): String? {
            val line = StringBuilder()
            while (true) {
                val byte = input.read()
                if (byte < 0) return if (line.isEmpty()) null else line.toString()
                if (byte == '\n'.code) return line.toString().trimEnd('\r')
                line.append(byte.toChar())
            }
        }
    }

    companion object {
        private const val TAG = "AgentLoopTest"
        private const val SENTINEL_KEY = "ANTHROPIC_API_KEY"
    }
}
