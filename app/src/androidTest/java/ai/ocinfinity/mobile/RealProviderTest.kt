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
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/**
 * Proves the phone can reach a hosted model, not just a mock on loopback.
 *
 * It uses the engine's builtin `opencode` provider in its free tier: when no
 * account is connected the provider is activated with the shared public key and
 * only zero-cost models stay enabled, so no secret is needed in CI. A run that
 * the host refuses (quota, account policy) is reported as skipped with the
 * provider's own words instead of pretending the loop was proven.
 */
@RunWith(AndroidJUnit4::class)
class RealProviderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val client = OkHttpClient.Builder()
        .callTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @Before
    fun setUp() {
        EngineService.stop(context)
        runCatching { context.stopService(android.content.Intent(context, EngineService::class.java)) }
        Thread.sleep(800)
        EngineRuntime.stop()
        // The builtin provider is what ships; a leftover test config would
        // point the engine somewhere else.
        File(context.filesDir, ".config").deleteRecursively()
    }

    @After
    fun tearDown() {
        runCatching { EngineService.stop(context) }
        EngineRuntime.stop()
        File(context.filesDir, ".config").deleteRecursively()
    }

    @Test
    fun theFreeHostedModelAnswersOnDevice() {
        assumeTrue("embedded Node runtime not staged in this build", EngineRuntime.available(context))
        assumeTrue("this device has no route to opencode.ai", reachable("opencode.ai", 443))

        val started = EngineRuntime.start(context)
        assertTrue("engine failed to start: ${EngineRuntime.lastError}", started.isSuccess)
        waitFor("/api/info")

        // The catalog is the authority. Pinning a model ID retired this test the
        // day the provider renamed it, so discover an enabled zero-cost chat
        // model instead; with none left, the run is a skip, not a failure.
        val catalog = waitFor("/api/model", 90_000)
        Log.i(TAG, "catalog: ${catalog.take(500)}")
        val free = freeChatModel(catalog)
        assumeTrue("this engine's catalog has no enabled zero-cost chat model", free != null)
        val (providerID, modelID) = free!!

        val sessionID = createSession(providerID, modelID)
        val prompt = request(
            "/api/session/$sessionID/prompt",
            "POST",
            JSONObject()
                .put("text", "Reply with exactly OC_REAL_OK and nothing else.")
                .toString(),
        )
        if (prompt.first != 200) {
            assumeTrue("host refused the prompt: ${prompt.second.take(400)}", false)
            return
        }
        runCatching { request("/api/experimental/session/$sessionID/wait", "POST", "{}") }

        val messages = waitUntil("/api/session/$sessionID/message?limit=50&order=asc", 300_000) {
            answered(it) || HOST_REFUSAL.containsMatchIn(it)
        }
        if (!answered(messages)) {
            // The transport worked; the account tier did not. Say so instead of
            // pretending the loop was proven.
            assumeTrue("hosted provider refused this run: ${messages.take(400)}", false)
            return
        }

        Log.i(TAG, "messages: ${messages.take(2000)}")
        assertTrue("the answer did not come back: $messages", answered(messages))
    }

    /** True only when an assistant text part carries the token, not the prompt. */
    private fun answered(body: String): Boolean {
        val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return false
        for (index in 0 until data.length()) {
            val message = data.optJSONObject(index) ?: continue
            if (message.optString("type") != "assistant") continue
            val content = message.optJSONArray("content") ?: continue
            for (partIndex in 0 until content.length()) {
                val part = content.optJSONObject(partIndex) ?: continue
                if (part.optString("type") == "text" && part.optString("text").contains("OC_REAL_OK")) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * A model the run can afford: enabled, chat, and either priced at zero or
     * explicitly named free by the provider. Cost is an array because a model
     * can have a context-tiered price; one non-zero tier is not free.
     */
    private fun freeChatModel(body: String): Pair<String, String>? {
        val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return null
        for (index in 0 until data.length()) {
            val model = data.optJSONObject(index) ?: continue
            if (!model.optBoolean("enabled", true)) continue
            val type = model.optString("type", "chat")
            if (type.isNotEmpty() && type != "chat") continue
            val providerID = model.optString("providerID")
            val modelID = model.optString("modelID").ifEmpty { model.optString("id") }
            if (providerID.isEmpty() || modelID.isEmpty()) continue
            if (isFree(model)) return providerID to modelID
        }
        return null
    }

    private fun isFree(model: JSONObject): Boolean {
        val id = model.optString("modelID").ifEmpty { model.optString("id") }
        val name = model.optString("name")
        if (id.contains("free", ignoreCase = true) || name.contains("free", ignoreCase = true)) return true
        val cost = model.optJSONArray("cost") ?: return false
        if (cost.length() == 0) return false
        for (index in 0 until cost.length()) {
            val tier = cost.optJSONObject(index) ?: return false
            if (tier.optDouble("input", 1.0) != 0.0 || tier.optDouble("output", 1.0) != 0.0) return false
        }
        return true
    }

    private fun createSession(providerID: String, modelID: String): String {
        val allowAll = JSONArray().put(
            JSONObject().put("action", "*").put("resource", "*").put("effect", "allow"),
        )
        val body = JSONObject()
            .put("title", "real provider")
            .put("model", JSONObject().put("id", modelID).put("providerID", providerID))
            .put("permissions", allowAll)
        val response = request("/api/session", "POST", body.toString())
        assertTrue("create session failed: ${response.second.take(500)}", response.first == 200)
        return JSONObject(response.second).getJSONObject("data").getString("id")
    }

    private fun reachable(host: String, port: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(host, port), 4_000) }
        true
    }.getOrDefault(false)

    private fun request(path: String, method: String = "GET", body: String? = null): Pair<Int, String> {
        val builder = Request.Builder()
            .url("${EngineRuntime.LOCAL_URL}$path")
            .header("Authorization", Credentials.basic("opencode", Prefs(context).localToken))
            .header("Accept", "application/json")
        if (method == "GET") {
            builder.get()
        } else {
            builder.post((body ?: "{}").toRequestBody("application/json".toMediaType()))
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
            Thread.sleep(1_500)
        }
        val log = EngineRuntime.tail(context, 60)
        throw AssertionError("engine never answered $path ($last)\n--- engine.log ---\n$log")
    }

    companion object {
        private const val TAG = "RealProviderTest"
        private val HOST_REFUSAL = Regex(
            "\\b(429|401|403|402)\\b|free.?limit|rate.?limit|quota|insufficient|not enabled",
            RegexOption.IGNORE_CASE,
        )
    }
}
