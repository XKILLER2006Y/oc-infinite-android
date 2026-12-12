package ai.ocinfinity.mobile

import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Proves the bionic PTY addon loads and can fork a real terminal process in
 * the app sandbox, which is the one thing a JS bundle cannot fake.
 */
@RunWith(AndroidJUnit4::class)
class PtyTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val client = OkHttpClient.Builder()
        .callTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private var ptyID: String? = null

    @Before
    fun setUp() {
        EngineService.stop(context)
        runCatching { context.stopService(android.content.Intent(context, EngineService::class.java)) }
        Thread.sleep(600)
        EngineRuntime.stop()
    }

    @After
    fun tearDown() {
        ptyID?.let { runCatching { request("/api/pty/$it", "DELETE") } }
        runCatching { EngineService.stop(context) }
        EngineRuntime.stop()
        File(context.filesDir, "pty-probe.txt").delete()
    }

    @Test
    fun aPseudoTerminalRunsACommand() {
        assumeTrue("embedded Node runtime not staged in this build", EngineRuntime.available(context))
        assumeTrue("this engine release has no PTY build", EngineRuntime.ptyPath(context) != null)
        assertTrue("engine failed to start: ${EngineRuntime.lastError}", EngineRuntime.start(context).isSuccess)
        waitFor("/api/info")

        val bash = File(EngineRuntime.binDir(context), "bash")
        val probe = File(context.filesDir, "pty-probe.txt")
        probe.delete()
        val location = "location%5Bdirectory%5D=${java.net.URLEncoder.encode(context.filesDir.absolutePath, "UTF-8")}"
        val created = request(
            "/api/pty?$location",
            "POST",
            JSONObject()
                .put("title", "pty probe")
                .put("command", bash.absolutePath)
                .put("args", org.json.JSONArray().put("-lc").put("echo oc-pty-ok > ${probe.absolutePath}"))
                .put("cwd", context.filesDir.absolutePath)
                .toString(),
        )
        assumeTrue(
            "the engine reported no PTY support: ${created.second.take(300)}",
            created.first != 503,
        )
        assertTrue("pty create failed: ${created.second.take(400)}", created.first == 200)
        val data = JSONObject(created.second).getJSONObject("data")
        ptyID = data.getString("id")
        assertEquals("running", data.optString("status"))

        val deadline = System.currentTimeMillis() + 30_000
        var exit: Int? = null
        while (System.currentTimeMillis() < deadline) {
            val info = request("/api/pty/$ptyID?$location")
            if (info.first == 200) {
                val pty = JSONObject(info.second).getJSONObject("data")
                if (pty.optString("status") == "exited") {
                    exit = pty.optInt("exitCode", -1)
                    break
                }
            }
            Thread.sleep(400)
        }
        assertEquals("pty process exit code", 0, exit ?: -1)
        assertTrue("the command did not run inside the pty", probe.isFile)
        assertEquals("oc-pty-ok", probe.readText().trim())
    }

    private fun request(path: String, method: String = "GET", body: String? = null): Pair<Int, String> {
        val builder = Request.Builder()
            .url("${EngineRuntime.LOCAL_URL}$path")
            .header("Authorization", Credentials.basic("opencode", Prefs(context).localToken))
            .header("Accept", "application/json")
        when (method) {
            "GET" -> builder.get()
            "DELETE" -> builder.delete()
            else -> builder.post((body ?: "{}").toRequestBody("application/json".toMediaType()))
        }
        return client.newCall(builder.build()).execute().use { response ->
            response.code to response.body?.string().orEmpty()
        }
    }

    private fun waitFor(path: String, timeoutMs: Long = 120_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        var last = "no answer"
        while (System.currentTimeMillis() < deadline) {
            val result = runCatching { request(path) }.getOrNull()
            if (result != null && result.first == 200) return
            if (result != null) last = "HTTP ${result.first}: ${result.second.take(300)}"
            Thread.sleep(600)
        }
        throw AssertionError("engine never answered $path ($last)\n${EngineRuntime.tail(context, 40)}")
    }
}
