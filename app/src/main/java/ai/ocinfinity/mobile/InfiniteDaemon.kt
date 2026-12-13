package ai.ocinfinity.mobile

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/**
 * The phone's own route engine: `infinite-core`, the same crate the desktop app
 * links, running as a daemon next to the Node engine.
 *
 * The daemon owns the loopback proxy gate (port 18120) the engine points at, the
 * modes (WARP through the bundled `wireproxy`, Psiphon, Lantern, Tor, a custom
 * proxy, or none), the IP watch that sees a free-limit answer and rotates, and
 * the session resume. The app talks to it over a small JSON API on loopback.
 *
 * It is a separate process so a stuck tunnel or a rotation that takes minutes
 * cannot stall the UI or the engine process.
 */
object InfiniteDaemon {
    const val PORT = 18121
    const val GATE = "http://127.0.0.1:18120"
    const val BINARY = "liboc_infinite_exec.so"

    private const val START_TIMEOUT_MS = 12_000L
    private const val GATE_TIMEOUT_MS = 8_000L

    private val JSON = "application/json; charset=utf-8".toMediaType()

    /** Short calls: health, state, stop. */
    private val shortClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(700, TimeUnit.MILLISECONDS)
            .readTimeout(1_500, TimeUnit.MILLISECONDS)
            .callTimeout(2_500, TimeUnit.MILLISECONDS)
            .build()
    }

    /** Mode switches and New IP run for minutes by design. */
    private val longClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    /** A list download: the daemon allows 10 s and caps the body at 2 MB. */
    private val listClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var process: Process? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var authToken: String? = null

    @Volatile
    var lastError: String? = null
        private set

    fun binary(context: Context): File = File(context.applicationInfo.nativeLibraryDir, BINARY)

    fun available(context: Context): Boolean = binary(context).let { it.isFile && it.canExecute() }

    fun running(): Boolean = process?.isAlive == true

    fun logFile(context: Context): File = File(context.filesDir, "infinite.log")

    private fun token(context: Context): String = Prefs(context).infiniteToken

    private fun url(path: String): String = "http://127.0.0.1:$PORT$path"

    private fun request(app: Context, path: String): Request.Builder =
        Request.Builder()
            .url(url(path))
            .header("Authorization", "Bearer ${token(app)}")

    // ---------------- process ----------------

    /**
     * Starts the daemon unless it already answers. Safe to call on every engine
     * start: an engine adopted from a previous app process brings its daemon
     * with it.
     */
    @Synchronized
    fun start(context: Context): Result<Unit> {
        lastError = null
        appContext = context.applicationContext
        authToken = token(context)
        if (health(context)) return Result.success(Unit)
        if (!available(context)) {
            lastError = "This build has no route engine"
            return Result.failure(IllegalStateException(lastError))
        }
        return try {
            val home = context.filesDir.absolutePath
            val native = context.applicationInfo.nativeLibraryDir
            val env = linkedMapOf(
                "HOME" to home,
                "PATH" to "$home/bin:/system/bin:/system/xbin",
                "TMPDIR" to context.cacheDir.absolutePath,
                "LD_LIBRARY_PATH" to native,
                "OC_HOME" to home,
                "OC_ENGINE_PORT" to EngineRuntime.PORT.toString(),
                "OC_ENGINE_URL" to EngineRuntime.LOCAL_URL,
                "OC_ENGINE_TOKEN" to Prefs(context).localToken,
                "OC_INFINITE_TOKEN" to token(context),
                "OC_INFINITE_PORT" to PORT.toString(),
            )
            EngineRuntime.certificate(context).takeIf { it.isFile }?.let {
                env["SSL_CERT_FILE"] = it.absolutePath
                env["SSL_CERT_DIR"] = it.parentFile?.absolutePath.orEmpty()
            }

            val builder = ProcessBuilder(binary(context).absolutePath)
                .directory(context.filesDir)
                .redirectErrorStream(true)
            env.forEach { (name, value) -> builder.environment()[name] = value }

            val started = builder.start()
            process = started
            pumpLog(context, started)

            if (!awaitHealth(context, START_TIMEOUT_MS)) {
                val detail = tail(context).ifBlank { "The route engine did not answer on port $PORT" }
                lastError = detail
                stop()
                return Result.failure(IllegalStateException(detail))
            }
            if (!awaitGate(GATE_TIMEOUT_MS)) {
                // A daemon without its gate would send the engine's traffic
                // through a dead proxy: report it instead of hiding it.
                lastError = "The route engine is up but its proxy gate is not"
                return Result.failure(IllegalStateException(lastError))
            }
            Result.success(Unit)
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            Result.failure(e)
        }
    }

    @Synchronized
    fun stop() {
        val app = appContext
        val bearer = authToken
        if (app != null && bearer != null && process?.isAlive == true) {
            runCatching {
                val request = Request.Builder()
                    .url(url("/shutdown"))
                    .header("Authorization", "Bearer $bearer")
                    .post(JSONObject().toString().toRequestBody(JSON))
                    .build()
                shortClient.newCall(request).execute().use { }
            }
        }
        val running = process
        if (running != null) {
            if (!running.waitFor(2, TimeUnit.SECONDS)) running.destroy()
            if (running.isAlive && !running.waitFor(1, TimeUnit.SECONDS)) running.destroyForcibly()
        }
        process = null
    }

    fun restart(context: Context): Result<Unit> {
        stop()
        return start(context)
    }

    private fun pumpLog(context: Context, started: Process) {
        val log = logFile(context)
        val thread = Thread({
            try {
                var out = java.io.FileOutputStream(log, true)
                try {
                    val buffer = ByteArray(8 * 1024)
                    started.inputStream.use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            out.flush()
                            if (log.length() > EngineLog.LIMIT) {
                                out.close()
                                EngineLog.trim(log)
                                out = java.io.FileOutputStream(log, true)
                            }
                        }
                    }
                } finally {
                    runCatching { out.close() }
                }
            } catch (_: Exception) {
                // The daemon exited; the caller reports it.
            }
        }, "infinite-log")
        thread.isDaemon = true
        thread.start()
    }

    fun tail(context: Context, lines: Int = 24): String = runCatching {
        val log = logFile(context)
        if (!log.isFile) "" else log.readLines().takeLast(lines).joinToString("\n").takeLast(4000)
    }.getOrElse { "" }

    // ---------------- API ----------------

    fun health(context: Context): Boolean = runCatching {
        shortClient.newCall(request(context, "/health").get().build()).execute().use { response ->
            response.isSuccessful
        }
    }.getOrElse { false }

    /** A daemon whose gate is bound: the engine may be started against it. */
    fun gateReady(context: Context): Boolean = runCatching {
        shortClient.newCall(request(context, "/health").get().build()).execute().use { response ->
            response.isSuccessful && JSONObject(response.body?.string().orEmpty()).optBoolean("gate")
        }
    }.getOrElse { false }

    private fun awaitHealth(context: Context, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (!running()) return false
            if (health(context)) return true
            Thread.sleep(120)
        }
        return false
    }

    private fun awaitGate(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (gateOpen()) return true
            Thread.sleep(120)
        }
        return false
    }

    /** The gate is loopback-only, so a plain socket is enough. */
    private fun gateOpen(): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", 18120), 200)
        }
        true
    }.getOrElse { false }

    fun state(context: Context): InfiniteState {
        val available = available(context)
        return runCatching {
            shortClient.newCall(request(context, "/state").get().build()).execute().use { response ->
                val body = JSONObject(response.body?.string().orEmpty())
                if (!response.isSuccessful || !body.optBoolean("ok", true)) {
                    return InfiniteState(available, running(), detail = body.optString("message"))
                }
                InfiniteState.fromJson(body, available = available, running = true)
            }
        }.getOrElse {
            InfiniteState(
                available = available,
                running = running(),
                detail = if (available) "The route engine is not answering" else "This build has no route engine",
            )
        }
    }

    /** `POST /mode`: AUTO, WARP, PSIPHON, LANTERN, TOR, PROXY, SOCKS or NONE. */
    fun setMode(context: Context, mode: String): JSONObject =
        post(context, "/mode", JSONObject().put("mode", mode), longClient)

    /** `POST /new-ip`: rotates the route in use and tests the new address. */
    fun newIp(context: Context): JSONObject = post(context, "/new-ip", JSONObject(), longClient)

    /**
     * `POST /recover`: hand the watcher a chat that stopped on the free limit.
     * The endpoint is idempotent for a chat already rotating, and it never
     * rotates from the UI: the daemon owns the lock, the pending set and the
     * continue message.
     */
    fun recover(context: Context, sessionID: String): Boolean =
        post(context, "/recover", JSONObject().put("sessionID", sessionID), shortClient)
            .optBoolean("accepted")

    /**
     * `POST /fix`: the connection doctor. It checks the exit address and only
     * rebuilds the route when nothing answers, so a working tunnel is not
     * given a new address for no reason.
     */
    fun fix(context: Context): JSONObject = post(context, "/fix", JSONObject(), longClient)

    /** `POST /fetch-list`: download a proxy list from a URL the person pasted. */
    fun fetchList(context: Context, url: String): JSONObject =
        post(context, "/fetch-list", JSONObject().put("url", url), listClient)

    /** `GET /agents-md`: the Auto JB instruction set and its presets. */
    fun agentsMd(context: Context): AgentsMdState =
        AgentsMdState.fromJson(get(context, "/agents-md"))

    /**
     * `POST /agents-md`: one action at a time, the same set the desktop dialog
     * runs. Every call answers the whole state, so the panel never keeps its own
     * copy of what the daemon owns.
     */
    fun agentsMdAction(context: Context, body: JSONObject): AgentsMdState =
        AgentsMdState.fromJson(post(context, "/agents-md", body, shortClient))

    fun setAutoJbEnabled(context: Context, on: Boolean): AgentsMdState =
        agentsMdAction(context, JSONObject().put("action", "enabled").put("value", on))

    fun setAutoJbContent(context: Context, content: String): AgentsMdState =
        agentsMdAction(context, JSONObject().put("action", "content").put("content", content))

    fun resetAutoJb(context: Context): AgentsMdState =
        agentsMdAction(context, JSONObject().put("action", "reset"))

    fun selectAutoJbPreset(context: Context, id: String): AgentsMdState =
        agentsMdAction(context, JSONObject().put("action", "preset").put("value", id))

    fun saveAutoJbPreset(context: Context, name: String, content: String): AgentsMdState =
        agentsMdAction(
            context,
            JSONObject().put("action", "save").put("name", name).put("content", content),
        )

    fun deleteAutoJbPreset(context: Context, id: String): AgentsMdState =
        agentsMdAction(context, JSONObject().put("action", "delete").put("value", id))

    /** `GET /providers`: DeepAI and OmniRoute, the free lanes the desktop ships. */
    fun providers(context: Context): ProviderStatus =
        ProviderStatus.fromJson(get(context, "/providers"))

    /** `POST /providers`: the keys the two lanes use. Empty fields stay as they were. */
    fun saveProviders(
        context: Context,
        deepaiKey: String,
        omnirouteUrl: String,
        omnirouteKey: String,
    ): JSONObject = post(
        context,
        "/providers",
        JSONObject()
            .put("deepaiKey", deepaiKey)
            .put("omnirouteUrl", omnirouteUrl)
            .put("omnirouteKey", omnirouteKey),
        listClient,
    )

    /** `GET /diagnostics`: state, options, history and the status lines. */
    fun diagnostics(context: Context): JSONObject = get(context, "/diagnostics")

    /** `POST /options`: merge the given keys into the saved options. */
    fun setOptions(context: Context, patch: JSONObject): JSONObject =
        post(context, "/options", patch, shortClient)

    /** `POST /stop`: cancels a rotation or a switch in flight. */
    fun stopAction(context: Context): JSONObject = post(context, "/stop", JSONObject(), shortClient)

    /** `POST /clear-burned`: forgets the addresses already handed out. */
    fun clearBurned(context: Context): JSONObject =
        post(context, "/clear-burned", JSONObject(), shortClient)

    private fun get(context: Context, path: String, client: OkHttpClient = listClient): JSONObject {
        val request = request(context, path).get().build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                runCatching { JSONObject(text) }.getOrElse {
                    JSONObject().put("ok", false).put("message", "The route engine sent no answer")
                }
            }
        }.getOrElse {
            JSONObject().put("ok", false).put("message", it.message ?: it.javaClass.simpleName)
        }
    }

    private fun post(
        context: Context,
        path: String,
        body: JSONObject,
        client: OkHttpClient = shortClient,
    ): JSONObject {
        val request = request(context, path)
            .post(body.toString().toRequestBody(JSON))
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                runCatching { JSONObject(text) }.getOrElse {
                    JSONObject().put("ok", false).put("message", "The route engine sent no answer")
                }
            }
        }.getOrElse {
            JSONObject().put("ok", false).put("message", it.message ?: it.javaClass.simpleName)
        }
    }
}

/**
 * What the Infinite panel shows. `available` is the build, `running` the daemon,
 * `gate` the proxy the engine is pointed at, `mode`/`ip` the route in use.
 */
data class TokenStats(
    val input: Long = 0,
    val output: Long = 0,
    val reasoning: Long = 0,
    val cacheRead: Long = 0,
    val total: Long = 0,
)

/** The daemon's `tokens`: every chat so far, and the ones on the address in use. */
data class TokenTotals(
    val allTime: TokenStats = TokenStats(),
    val ipTokens: TokenStats = TokenStats(),
    val ipCount: Int = 0,
)

/** One line of the daemon's change history: what was asked, and what answered. */
data class RouteChange(
    val at: Long = 0L,
    val mode: String = "NONE",
    val ok: Boolean = false,
    val ip: String? = null,
)

/** A saved or bundled Auto JB instruction set. The content is fetched on use. */
data class InstructionPreset(
    val id: String,
    val name: String,
    val length: Int = 0,
)

/**
 * Auto JB: the instruction set every request carries while it is on. `file` is
 * the path the engine reads; the daemon rewrites it on every change.
 */
data class AgentsMdState(
    val ok: Boolean = true,
    val message: String = "",
    val enabled: Boolean = false,
    val custom: Boolean = false,
    val content: String = "",
    val default: String = "",
    val max: Int = 750000,
    val maxPresets: Int = 20,
    val file: String = "",
    val localFolder: String = "",
    val active: String = "default",
    val bundled: List<InstructionPreset> = emptyList(),
    val presets: List<InstructionPreset> = emptyList(),
) {
    companion object {
        fun fromJson(body: JSONObject): AgentsMdState = AgentsMdState(
            ok = body.optBoolean("ok", true),
            message = body.optString("message"),
            enabled = body.optBoolean("enabled"),
            custom = body.optBoolean("custom"),
            content = body.optString("content"),
            default = body.optString("default"),
            max = body.optInt("max", 750000),
            maxPresets = body.optInt("maxPresets", 20),
            file = body.optString("file"),
            localFolder = body.optString("localFolder"),
            active = body.optString("active").ifBlank { "default" },
            bundled = presets(body.optJSONArray("bundled")),
            presets = presets(body.optJSONArray("presets")),
        )

        private fun presets(array: JSONArray?): List<InstructionPreset> {
            if (array == null) return emptyList()
            return (0 until array.length()).mapNotNull { index ->
                val entry = array.optJSONObject(index) ?: return@mapNotNull null
                val id = entry.optString("id")
                if (id.isBlank()) return@mapNotNull null
                InstructionPreset(
                    id = id,
                    name = entry.optString("name").ifBlank { id.substringAfter(':') },
                    length = entry.optInt("length"),
                )
            }
        }
    }
}

/** The two free provider lanes the desktop writes into opencode.json. */
data class ProviderStatus(
    val deepai: Boolean = false,
    val deepaiKey: Boolean = false,
    val omniroute: Boolean = false,
    val omnirouteKey: Boolean = false,
    val omnirouteUrl: String = "",
) {
    companion object {
        fun fromJson(body: JSONObject): ProviderStatus = ProviderStatus(
            deepai = body.optBoolean("deepai"),
            deepaiKey = body.optBoolean("deepaiKey"),
            omniroute = body.optBoolean("omniroute"),
            omnirouteKey = body.optBoolean("omnirouteKey"),
            omnirouteUrl = body.optString("omnirouteUrl"),
        )
    }
}

data class InfiniteState(
    val available: Boolean = false,
    val running: Boolean = false,
    val mode: String = "NONE",
    val ip: String? = null,
    val auto: Boolean = true,
    val autoRoute: Boolean = false,
    val fast: Boolean = false,
    val country: String = "",
    val custom: String = "",
    val socks: String = "",
    val rotateUrl: String = "",
    val warpEngine: String = "",
    val warpStable: Boolean = false,
    val attempts: Int = 0,
    val rotateForever: Boolean = false,
    val autoResumeGoal: Boolean = false,
    val burned: Int = 0,
    val rotating: Boolean = false,
    val recovering: Boolean = false,
    val engine: Boolean = false,
    val note: String = "",
    val warpReady: Boolean = false,
    val busy: Boolean = false,
    val tokens: TokenTotals = TokenTotals(),
    val history: List<RouteChange> = emptyList(),
    val detail: String? = null,
) {
    companion object {
        /**
         * Reads `/state`. Kept out of the HTTP call so the field mapping can be
         * tested without a daemon, and so an `undefined` sentinel never leaks
         * into the panel as a mode or an address.
         */
        fun fromJson(body: JSONObject, available: Boolean, running: Boolean): InfiniteState {
            val warp = body.optJSONObject("warp")
            val tokens = body.optJSONObject("tokens")
            return InfiniteState(
                available = available,
                running = running,
                mode = body.optString("mode").takeIf { it.isNotBlank() && !it.startsWith("{") } ?: "NONE",
                ip = body.optString("ip").takeIf { it.isNotBlank() && !it.startsWith("{") },
                auto = body.optBoolean("auto", true),
                autoRoute = body.optBoolean("autoRoute"),
                fast = body.optBoolean("fast"),
                country = body.optString("country"),
                custom = body.optString("custom"),
                socks = body.optString("socks"),
                rotateUrl = body.optString("rotateUrl"),
                warpEngine = body.optString("warpEngine"),
                warpStable = body.optBoolean("warpStable"),
                attempts = body.optInt("attempts"),
                rotateForever = body.optBoolean("rotateForever"),
                autoResumeGoal = body.optBoolean("autoResumeGoal"),
                burned = body.optInt("burned"),
                rotating = body.optBoolean("rotating"),
                recovering = body.optBoolean("recovering"),
                engine = body.optBoolean("engine"),
                note = body.optString("note"),
                // `available()` is a bare JSON boolean; a failure is an object.
                warpReady = body.optBoolean("warp", false) || warp?.optBoolean("ok") == true,
                tokens = TokenTotals(
                    allTime = counts(tokens?.optJSONObject("allTime")),
                    ipTokens = counts(tokens?.optJSONObject("ipTokens")),
                    ipCount = tokens?.optInt("ipCount") ?: 0,
                ),
                history = changes(body.optJSONArray("history")),
                detail = null,
            )
        }

        private fun changes(array: JSONArray?): List<RouteChange> {
            if (array == null) return emptyList()
            return (0 until array.length()).mapNotNull { index ->
                val entry = array.optJSONObject(index) ?: return@mapNotNull null
                RouteChange(
                    at = entry.optLong("at", 0L),
                    mode = entry.optString("mode").ifBlank { "NONE" },
                    ok = entry.optBoolean("ok"),
                    ip = entry.optString("ip").takeIf { it.isNotBlank() },
                )
            }
        }

        private fun counts(json: JSONObject?): TokenStats = TokenStats(
            input = json?.optLong("input", 0L) ?: 0L,
            output = json?.optLong("output", 0L) ?: 0L,
            reasoning = json?.optLong("reasoning", 0L) ?: 0L,
            cacheRead = json?.optLong("cacheRead", 0L) ?: 0L,
            total = json?.optLong("total", 0L) ?: 0L,
        )
    }
}
