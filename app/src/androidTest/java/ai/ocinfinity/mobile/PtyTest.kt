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
        EngineRuntime.stop()
        // 1.9.3: this used to sleep 600 ms *before* the stop, so there was no
        // wait after it. `start()` probes the port and adopts what it finds, so
        // a child that had not finished dying was adopted as ours and returned
        // success; /api/info then timed out for the full two minutes with the
        // engine's banner as the only log line. Wait for the port to close.
        awaitPortClosed()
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
        // The full engine boots on a loaded CI emulator; two minutes was tight
        // enough that emulator-36 lost the race once. The death check inside
        // waitFor is what stops that being an opaque timeout.
        waitFor("/api/info", 240_000)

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
        assertTrue(
            "pty create failed: ${created.second.take(400)}\n--- pty probe ---\n${ptyProbe()}\n--- engine.log ---\n${EngineRuntime.tail(context, 60)}",
            created.first == 200,
        )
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

    /** A direct require/spawn, so a broken addon says why in the test report. */
    private fun ptyProbe(): String {
        val bash = File(EngineRuntime.binDir(context), "bash")
        val env = EngineEnv.build(
            home = context.filesDir.absolutePath,
            nativeDir = context.applicationInfo.nativeLibraryDir,
            cacheDir = context.cacheDir.absolutePath,
            password = Prefs(context).localToken,
            certificate = null,
            providerKeys = emptyMap(),
            shell = bash.absolutePath,
            ptyPath = EngineRuntime.ptyPath(context),
        )
        val script = "try{" +
            "const p=require(process.env.OPENCODE_NODE_PTY_PATH);" +
            "const t=p.spawn(process.env.HOME+'/bin/bash',['-lc','echo probe-ok'],{});" +
            "t.onData(()=>{});" +
            "setTimeout(()=>{console.log('PROBE_OK');process.exit(0)},1200)" +
            "}catch(e){console.error('PROBE_FAIL',e&&e.stack||e);process.exit(7)}"
        val builder = ProcessBuilder(EngineRuntime.nativeBinary(context).absolutePath, "-e", script)
            .redirectErrorStream(true)
        env.forEach { (name, value) -> builder.environment()[name] = value }
        val process = builder.start()
        val output = runCatching { process.inputStream.bufferedReader().readText() }.getOrDefault("")
        process.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)
        return "exit=${process.exitValue()}\n${output.takeLast(1500)}"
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
        val started = System.currentTimeMillis()
        val deadline = started + timeoutMs
        var last = "no answer"
        while (System.currentTimeMillis() < deadline) {
            val result = runCatching { request(path) }
            val response = result.getOrNull()
            if (response != null && response.first == 200) return
            last = if (response != null) {
                "HTTP ${response.first}: ${response.second.take(300)}"
            } else {
                "no answer: ${result.exceptionOrNull()?.message ?: "unknown"}"
            }
            // A dead engine never answers. Waiting out the whole window hides the
            // reason behind the timeout, so after a grace period the test fails
            // the moment the process is gone and nothing is listening. A slow
            // boot on a loaded emulator is still given the full window - the
            // grace is what stops the spawn race from reading as a death.
            val elapsed = System.currentTimeMillis() - started
            if (elapsed > 15_000 && !EngineRuntime.running() && !portOpen()) {
                throw AssertionError(
                    "engine died before it answered $path ($last)\n${engineFacts()}\n${EngineRuntime.tail(context, 40)}",
                )
            }
            Thread.sleep(600)
        }
        throw AssertionError(
            "engine never answered $path ($last)\n${engineFacts()}\n${EngineRuntime.tail(context, 40)}",
        )
    }

    /** Enough to tell a dead engine from one that is up and not answering. */
    private fun engineFacts(): String {
        val tcp = runCatching {
            java.net.Socket().use { socket ->
                socket.connect(java.net.InetSocketAddress("127.0.0.1", 4096), 800)
                "accepting"
            }
        }.getOrElse { "refused: ${it.javaClass.simpleName}" }
        return "running=${EngineRuntime.running()} port4096=$tcp lastError=${EngineRuntime.lastError}"
    }

    /** `start()` adopts whatever answers the port, so a dying child has to be gone first. */
    private fun awaitPortClosed(timeoutMs: Long = 10_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && portOpen()) Thread.sleep(150)
    }

    private fun portOpen(): Boolean = runCatching {
        java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", 4096), 300) }
    }.isSuccess
}
