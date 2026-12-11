package ai.ocinfinity.mobile

import android.content.Context
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

enum class EngineStatus { Unknown, NotInstalled, Stopped, Starting, Running, Error }

data class EngineState(
    val status: EngineStatus = EngineStatus.Unknown,
    val runtimeInstalled: Boolean = false,
    val detail: String? = null,
    val pid: Long? = null,
    val version: String? = null,
    val busy: Boolean = false,
)

/**
 * The engine is the real OpenCode Infinite CLI, running on this phone.
 *
 * Node ships inside the APK as a native library, so the engine runs under the
 * app's own uid with no Termux and no PC. This class starts, stops and probes
 * that process and exposes its state to the UI.
 */
class EngineManager(private val context: Context) {
    companion object {
        const val LOCAL_URL = EngineRuntime.LOCAL_URL
        const val PORT = EngineRuntime.PORT
    }

    private val prefs = Prefs(context)

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(700, TimeUnit.MILLISECONDS)
        .readTimeout(900, TimeUnit.MILLISECONDS)
        .callTimeout(1400, TimeUnit.MILLISECONDS)
        .build()

    /** Probes the loopback server with the local credential so version and pid are real. */
    fun probe(): EngineState {
        val runtime = EngineRuntime.available(context)
        return try {
            val request = Request.Builder()
                .url("$LOCAL_URL/api/info")
                .header("Authorization", Credentials.basic("opencode", prefs.localToken))
                .get()
                .build()
            probeClient.newCall(request).execute().use { response ->
                if (response.code == 401) {
                    EngineState(EngineStatus.Error, runtime, "Engine rejected this app's credential — stop and start it again")
                } else if (response.isSuccessful) {
                    val info = ServerInfo.fromJson(org.json.JSONObject(response.body?.string().orEmpty()))
                    EngineState(EngineStatus.Running, runtime, null, info.pid, info.version)
                } else {
                    EngineState(EngineStatus.Stopped, runtime, "Port answered with ${response.code}")
                }
            }
        } catch (e: Exception) {
            if (!runtime) {
                EngineState(EngineStatus.NotInstalled, false, "This build has no embedded Node runtime")
            } else if (EngineRuntime.running()) {
                // The process is up but the server has not answered yet.
                EngineState(EngineStatus.Starting, true, "Starting the engine")
            } else {
                EngineState(EngineStatus.Stopped, true, "Engine is not running")
            }
        }
    }

    fun restart(): EngineState {
        val result = EngineRuntime.restart(context)
        if (result.isFailure) {
            return EngineState(
                EngineStatus.Error,
                EngineRuntime.available(context),
                EngineRuntime.lastError ?: "Could not restart the engine",
            )
        }
        runCatching { EngineService.start(context) }
        return EngineState(EngineStatus.Starting, true, "Restarting engine")
    }

    fun start(): EngineState {
        val result = EngineRuntime.start(context)
        if (result.isFailure) {
            val detail = EngineRuntime.lastError ?: "Could not start the engine"
            return EngineState(EngineStatus.Error, EngineRuntime.available(context), detail)
        }
        // Background start restriction: the process is already running, so a
        // rejected notification must not turn a working engine into an error.
        runCatching { EngineService.start(context) }
        return EngineState(EngineStatus.Starting, true, "Starting engine")
    }

    fun stop(): EngineState {
        EngineService.stop(context)
        EngineRuntime.stop()
        return EngineState(EngineStatus.Stopped, true, "Stop requested")
    }

    fun logTail(lines: Int = 40): String = EngineRuntime.tail(context, lines)

    fun bundleInstalled(): Boolean = EngineRuntime.installed(context)

    fun toolchain(): Map<String, Boolean> = EngineRuntime.toolStatus(context)
}
