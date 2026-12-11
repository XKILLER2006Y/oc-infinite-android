package ai.ocinfinity.mobile

import android.content.Context
import android.content.Intent
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

enum class EngineStatus { Unknown, NotInstalled, Stopped, Starting, Running, Error }

data class EngineState(
    val status: EngineStatus = EngineStatus.Unknown,
    val termuxInstalled: Boolean = false,
    val detail: String? = null,
    val pid: Long? = null,
    val version: String? = null,
    val busy: Boolean = false,
)

/**
 * The engine is the real OpenCode Infinite CLI, running on this phone.
 *
 * Android cannot execute a glibc build, so the engine runs under Termux' Node
 * runtime. This class installs, starts, stops and probes that process. The app
 * itself never needs a PC: the default server is 127.0.0.1.
 */
class EngineManager(private val context: Context) {
    companion object {
        const val TERMUX_PACKAGE = "com.termux"
        const val TERMUX_RUN_COMMAND = "com.termux.RUN_COMMAND"
        const val LOCAL_URL = "http://127.0.0.1:4096"
        const val PORT = 4096

        /** Release asset produced by the `engine` CI workflow. */
        const val BUNDLE_URL =
            "https://github.com/XKILLER2006Y/oc-infinite-android/releases/latest/download/oc-engine-android-arm64.tar.gz"

        private const val HOME = "/data/data/com.termux/files/home"
        private const val PREFIX = "/data/data/com.termux/files/usr"
        private const val ENGINE_DIR = "$HOME/.oc-infinite"
    }

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(700, TimeUnit.MILLISECONDS)
        .readTimeout(900, TimeUnit.MILLISECONDS)
        .callTimeout(1400, TimeUnit.MILLISECONDS)
        .build()

    fun hasTermux(): Boolean = try {
        context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
        true
    } catch (e: Exception) {
        false
    }

    /** Probes the loopback server. A 401 still means the engine is up. */
    fun probe(): EngineState {
        val termux = hasTermux()
        return try {
            val request = Request.Builder().url("$LOCAL_URL/api/info").get().build()
            probeClient.newCall(request).execute().use { response ->
                if (response.code == 401) {
                    EngineState(EngineStatus.Running, termux, "Engine is up, token required")
                } else if (response.isSuccessful) {
                    val info = ServerInfo.fromJson(org.json.JSONObject(response.body?.string().orEmpty()))
                    EngineState(EngineStatus.Running, termux, null, info.pid, info.version)
                } else {
                    EngineState(EngineStatus.Stopped, termux, "Port answered with ${response.code}")
                }
            }
        } catch (e: Exception) {
            if (!termux) {
                EngineState(EngineStatus.NotInstalled, false, "Termux is not installed")
            } else {
                EngineState(EngineStatus.Stopped, true, "Engine is not running")
            }
        }
    }

    fun start(): EngineState {
        if (!hasTermux()) {
            return EngineState(EngineStatus.NotInstalled, false, "Install Termux first")
        }
        return try {
            runInTermux(BOOTSTRAP)
            EngineState(EngineStatus.Starting, true, "Starting engine")
        } catch (e: SecurityException) {
            EngineState(EngineStatus.Error, true, "Allow external commands in Termux (termux.properties: allow-external-apps=true)")
        } catch (e: Exception) {
            EngineState(EngineStatus.Error, true, e.message ?: "Could not start Termux")
        }
    }

    fun stop(): EngineState {
        return try {
            runInTermux("pkill -f 'opencode.*serve' >/dev/null 2>&1; echo stopped")
            EngineState(EngineStatus.Stopped, hasTermux(), "Stop requested")
        } catch (e: Exception) {
            EngineState(EngineStatus.Error, hasTermux(), e.message ?: "Could not stop the engine")
        }
    }

    fun openTermux(): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }

    fun installTermux(): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://f-droid.org/packages/com.termux/"))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun bootstrapScript(): String = BOOTSTRAP

    private fun runInTermux(script: String) {
        val intent = Intent().apply {
            setClassName(TERMUX_PACKAGE, "com.termux.app.RunCommandService")
            action = TERMUX_RUN_COMMAND
            putExtra("com.termux.RUN_COMMAND_PATH", "$PREFIX/bin/bash")
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", script))
            putExtra("com.termux.RUN_COMMAND_WORKDIR", HOME)
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            putExtra("com.termux.RUN_COMMAND_SESSION_NAME", "oc-infinite")
        }
        context.startService(intent)
    }

    private val BOOTSTRAP: String
        get() = """
            set -u
            mkdir -p "$ENGINE_DIR"
            LOG="$ENGINE_DIR/engine.log"
            exec >>"\$LOG" 2>&1
            echo "=== \$(date) start ==="

            if [ ! -x "$PREFIX/bin/node" ]; then
              pkg install -y nodejs-lts || { echo "node install failed"; exit 1; }
            fi

            if [ ! -f "$ENGINE_DIR/app/opencode.js" ]; then
              echo "downloading engine bundle"
              pkg install -y curl tar >/dev/null 2>&1
              rm -rf "$ENGINE_DIR/app" "$ENGINE_DIR/bundle.tar.gz"
              curl -L --fail -o "$ENGINE_DIR/bundle.tar.gz" "$BUNDLE_URL" || { echo "bundle download failed"; exit 1; }
              mkdir -p "$ENGINE_DIR/app"
              tar -xzf "$ENGINE_DIR/bundle.tar.gz" -C "$ENGINE_DIR/app" || { echo "bundle extract failed"; exit 1; }
            fi

            cd "$ENGINE_DIR/app"
            if pgrep -f "opencode.js serve" >/dev/null 2>&1; then
              echo "engine already running"
              exit 0
            fi
            echo "starting engine on 127.0.0.1:$PORT"
            exec node ./opencode.js serve --hostname 127.0.0.1 --port $PORT
        """.trimIndent()
}
