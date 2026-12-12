package ai.ocinfinity.mobile

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The whole point of this build: the engine runs on the device itself.
 *
 * No Termux is installed on the emulator and nothing is forwarded from a host.
 * If this test passes, a phone with the same APK boots the real OpenCode server
 * from its own native library directory and serves authenticated HTTP.
 */
@RunWith(AndroidJUnit4::class)
class EngineBootTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val client = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun request(path: String): Pair<Int, String> {
        val token = Prefs(context).localToken
        val call = Request.Builder()
            .url("${EngineRuntime.LOCAL_URL}$path")
            .header("Authorization", Credentials.basic("opencode", token))
            .get()
            .build()
        return client.newCall(call).execute().use { response ->
            response.code to response.body?.string().orEmpty()
        }
    }

    private fun waitFor(path: String, timeoutMs: Long = 180_000): String {
        val deadline = System.currentTimeMillis() + timeoutMs
        var last = "no answer"
        while (System.currentTimeMillis() < deadline) {
            val result = runCatching { request(path) }.getOrNull()
            if (result != null && result.first == 200) return result.second
            if (result != null) last = "HTTP ${result.first}: ${result.second.take(400)}"
            Thread.sleep(1200)
        }
        val log = EngineRuntime.tail(context, 40)
        throw AssertionError("engine never answered $path ($last)\n--- engine.log ---\n$log")
    }

    @Test
    fun bundledEngineIsComplete() {
        assumeTrue("embedded Node runtime not staged in this build", EngineRuntime.available(context))
        EngineRuntime.start(context).let { started ->
            // Starting also unpacks the bundle and the CA store.
            assertTrue("could not start: ${EngineRuntime.lastError}", started.isSuccess)
        }
        try {
            val entry = EngineRuntime.entry(context)
            assertTrue("engine entry missing", entry.isFile)
            assertTrue("engine entry is suspiciously small: ${entry.length()}", entry.length() > 1_000_000)

            val assets = File(entry.parentFile, "assets")
            assertTrue("bundled engine assets missing", assets.isDirectory)
            assertTrue(
                "bundled engine assets empty",
                (assets.walkTopDown().filter { it.isFile }.count()) > 10,
            )

            val cert = EngineRuntime.certificate(context)
            assertTrue("CA bundle missing", cert.isFile)
            assertTrue("CA bundle looks empty", cert.readText().contains("BEGIN CERTIFICATE"))
        } finally {
            EngineRuntime.stop()
        }
    }

    @Test
    fun engineServesTheRealApiOnDevice() {
        assumeTrue("embedded Node runtime not staged in this build", EngineRuntime.available(context))
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val start = EngineRuntime.start(context)
        assertTrue("engine failed to start: ${EngineRuntime.lastError}", start.isSuccess)
        try {
            val info = waitFor("/api/info")
            val readyMs = android.os.SystemClock.elapsedRealtime() - startedAt
            Log.i(TAG, "engine ready in $readyMs ms")
            // A budget, not a benchmark: the first start unpacks the bundle on a
            // cold emulator, so the number is generous. It exists to catch a
            // regression from seconds to minutes, and it puts the real cold-start
            // time in the device evidence.
            assertTrue("engine took $readyMs ms to answer /api/info", readyMs < 90_000)
            Log.i(TAG, "info: $info")
            assertTrue("unexpected /api/info payload: $info", info.contains("\"version\""))
            assertTrue("no loopback url in $info", info.contains("127.0.0.1") || info.contains("localhost"))

            val sessions = waitFor("/api/session?limit=1")
            Log.i(TAG, "sessions: ${sessions.take(300)}")
            assertTrue("unexpected /api/session payload: ${sessions.take(300)}", sessions.contains("\"data\""))

            // A write proves the server's storage layer works on bionic, not just HTTP.
            val token = Prefs(context).localToken
            val create = Request.Builder()
                .url("${EngineRuntime.LOCAL_URL}/api/session")
                .header("Authorization", Credentials.basic("opencode", token))
                .post("{}".toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(create).execute().use { response ->
                val body = response.body?.string().orEmpty()
                Log.i(TAG, "create session -> ${response.code} ${body.take(300)}")
                assertEquals("create session: $body", 200, response.code)
            }
        } finally {
            EngineRuntime.stop()
        }
    }

    companion object {
        private const val TAG = "EngineBootTest"
    }
}
