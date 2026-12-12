package ai.ocinfinity.mobile

import android.os.Environment
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * The point of all-files access is that the *engine* can run POSIX tools in a
 * real folder on shared storage, not just that the app can read it. This grants
 * the appop, then has the engine write a file in /sdcard/Download through its
 * own shell service and checks the bytes on disk.
 */
@RunWith(AndroidJUnit4::class)
class StorageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val client = OkHttpClient.Builder()
        .callTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private lateinit var directory: File
    private var sessionID: String? = null

    @Before
    fun setUp() {
        directory = File(Environment.getExternalStorageDirectory(), "Download/oc-storage-probe")
        grantAllFiles()
    }

    @After
    fun tearDown() {
        sessionID?.let { runCatching { request("/api/session/$it", "DELETE") } }
        EngineRuntime.stop()
        directory.deleteRecursively()
    }

    @Test
    fun theEngineWritesIntoSharedStorage() {
        assumeTrue(EngineRuntime.available(context))
        assumeTrue(
            "all-files access could not be granted on this emulator",
            StorageAccess.hasAllFiles(context),
        )
        assertTrue("could not create ${directory.absolutePath}", directory.mkdirs() || directory.isDirectory)

        assertTrue(EngineRuntime.start(context).isSuccess)
        waitFor("/api/info")

        val location = "location%5Bdirectory%5D=${URLEncoder.encode(directory.absolutePath, "UTF-8")}"
        val created = request(
            "/api/session",
            "POST",
            JSONObject()
                .put("title", "storage probe")
                .put("location", JSONObject().put("directory", directory.absolutePath))
                .toString(),
        )
        assertTrue("session create failed: ${created.second.take(400)}", created.first == 200)
        sessionID = JSONObject(created.second).getJSONObject("data").getString("id")

        val shell = request(
            "/api/shell?$location",
            "POST",
            JSONObject()
                .put("command", "echo oc-storage-ok > probe.txt")
                .put("cwd", directory.absolutePath)
                .toString(),
        )
        assertTrue("shell create failed: ${shell.second.take(400)}", shell.first == 200)
        val shellID = JSONObject(shell.second).getJSONObject("data").getString("id")

        val deadline = System.currentTimeMillis() + 20_000
        var status = ""
        while (System.currentTimeMillis() < deadline) {
            val info = request("/api/shell/$shellID?$location")
            if (info.first == 200) {
                val data = JSONObject(info.second).getJSONObject("data")
                status = data.optString("status")
                if (status == "exited") {
                    assertEquals("exit code", 0, data.optInt("exit", -1))
                    break
                }
            }
            Thread.sleep(300)
        }
        assertEquals("command never exited", "exited", status)

        val probe = File(directory, "probe.txt")
        assertTrue("engine did not write ${probe.absolutePath}", probe.isFile)
        assertEquals("oc-storage-ok", probe.readText().trim())
    }

    private fun grantAllFiles() {
        runCatching {
            val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("appops set ${context.packageName} MANAGE_EXTERNAL_STORAGE allow")
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
            Thread.sleep(700)
        }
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

    private fun waitFor(path: String, timeoutMs: Long = 180_000): String {
        val deadline = System.currentTimeMillis() + timeoutMs
        var last = "no answer"
        while (System.currentTimeMillis() < deadline) {
            val result = runCatching { request(path) }.getOrNull()
            if (result != null) {
                if (result.first == 200) return result.second
                last = "HTTP ${result.first}: ${result.second.take(300)}"
            }
            Thread.sleep(600)
        }
        throw AssertionError("engine never answered $path ($last)\n${EngineRuntime.tail(context, 40)}")
    }
}
