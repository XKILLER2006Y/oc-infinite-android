package ai.ocinfinity.mobile

import android.content.Context
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * Runs the OpenCode engine inside the app's own process tree.
 *
 * Node ships as `libnode_exec.so` in the APK's native library directory, which
 * is the one place Android still lets an app exec from. The engine bundle is
 * copied out of assets on install and replaced when its stamped version
 * changes, so an app update also updates the engine. bash, ripgrep and git ship
 * the same way and are linked into `$HOME/bin`, so the agent's shell, grep and
 * git tools work on the phone. No Termux, no Linux userland, no PC.
 */
object EngineRuntime {
    const val PORT = 4096
    const val LOCAL_URL = "http://127.0.0.1:4096"
    private const val LOG_LIMIT = EngineLog.LIMIT

    @Volatile
    private var process: Process? = null

    /**
     * When the last [start] began, on the elapsed-realtime clock. A stop carries
     * the moment it was *requested*, not the moment it arrived: Android delivers
     * a service intent on the main thread and the stop runs on the service
     * worker, so a stop requested before a start could land after it and kill the
     * engine it had just brought up (`Long monitor contention ... at
     * EngineRuntime.start ... in EngineRuntime.stop() for 1.047s`, run 49271611143,
     * and again on emulator-34 in 49276061079).
     */
    @Volatile
    private var lastStartAt = 0L

    /** A stop requested at [requestedAt] does nothing once a start came later. */
    fun stopIsPointless(startedAt: Long, requestedAt: Long): Boolean = startedAt > requestedAt

    /** An engine we did not spawn but that answers with this app's credential. */
    @Volatile
    private var adoptedPid: Long? = null

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    var toolchainError: String? = null
        private set

    /** Why the route engine did not start, when it did not. Chat still works. */
    @Volatile
    var infiniteError: String? = null
        private set

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(500, TimeUnit.MILLISECONDS)
            .readTimeout(900, TimeUnit.MILLISECONDS)
            .callTimeout(1_500, TimeUnit.MILLISECONDS)
            .build()
    }

    fun nativeBinary(context: Context): File =
        File(context.applicationInfo.nativeLibraryDir, "libnode_exec.so")

    fun available(context: Context): Boolean = nativeBinary(context).let { it.isFile && it.canExecute() }

    fun entry(context: Context): File = File(File(context.filesDir, "engine"), "opencode.mjs")

    fun installed(context: Context): Boolean = entry(context).isFile

    fun logFile(context: Context): File = File(context.filesDir, "engine.log")

    fun workspace(context: Context): File = File(context.filesDir, "workspace").apply { mkdirs() }

    fun binDir(context: Context): File = File(context.filesDir, "bin").apply { mkdirs() }

    /** OpenSSL has no system trust store on Android, so the app ships its own. */
    fun certificate(context: Context): File = File(context.filesDir, "cacert.pem")

    fun running(): Boolean = process?.let { it.isAlive } == true || adoptedPid != null

    /** The bundle tag the APK shipped, e.g. `engine-v0.1.0`. */
    fun bundleVersion(context: Context): String? =
        runCatching { File(File(context.filesDir, "engine"), "VERSION").readText().trim() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }

    /** The bundle's PTY wrapper, when this engine release carries one. */
    fun ptyPath(context: Context): String? =
        File(File(context.filesDir, "engine/pty"), "index.js")
            .takeIf { it.isFile }
            ?.parentFile
            ?.absolutePath

    /** What the agent's tools can actually execute right now. */
    fun toolStatus(context: Context): Map<String, Boolean> {
        val bin = binDir(context)
        return linkedMapOf(
            "node" to nativeBinary(context).canExecute(),
            "bash" to File(bin, "bash").canExecute(),
            "rg" to File(bin, "rg").canExecute(),
            "git" to File(bin, "git").canExecute(),
            "git-remote-https" to File(bin, "git-remote-https").canExecute(),
            // The WARP tunnel; optional for chat, required for that route.
            "wireproxy" to File(bin, "wireproxy").canExecute(),
        )
    }

    @Synchronized
    fun start(context: Context): Result<Unit> {
        lastError = null
        // Any stop requested before this moment is now pointless.
        lastStartAt = android.os.SystemClock.elapsedRealtime()
        val current = process
        if (current != null && current.isAlive) {
            // An engine that is already up did not start the route engine. A
            // daemon that is down would leave the app with no route while this
            // says success.
            ensureRouteEngine(context)
            return Result.success(Unit)
        }

        if (!available(context)) {
            lastError = "This build has no embedded Node runtime"
            return Result.failure(IllegalStateException(lastError))
        }

        // The route engine has to be up before Node starts: the engine reads
        // its proxy environment once, at startup.
        infiniteError = InfiniteDaemon.start(context).exceptionOrNull()?.message
        val gate = if (infiniteError == null && InfiniteDaemon.gateReady(context)) {
            InfiniteDaemon.GATE
        } else {
            null
        }

        return try {
            // Check the port before touching the bundle. An engine adopted from
            // a previous app process is still reading its files, so replacing
            // the tree under it breaks lazy loads and reads as a random crash.
            when (val port = portStatus(context)) {
                is Port.Ours -> {
                    adoptedPid = port.pid
                    port.pid?.let { rememberPid(context, it) }
                    ensureRouteEngine(context)
                    return Result.success(Unit)
                }

                is Port.Stale -> {
                    // It answers HTTP but rejects this app's password: almost
                    // always our own engine from before a token reset.
                    val pid = port.pid ?: readPid(context)
                    if (pid == null || !reclaim(context, pid)) {
                        lastError = "An engine on port $PORT is using a different credential and could not be stopped. Force-stop this app and start it again."
                        return Result.failure(IllegalStateException(lastError))
                    }
                }

                Port.Foreign -> {
                    lastError = "Port $PORT is already in use by another process. Stop it and try again."
                    return Result.failure(IllegalStateException(lastError))
                }

                Port.Free -> Unit
            }

            install(context)
            if (!installed(context)) {
                lastError = "The engine bundle is missing from this build"
                return Result.failure(IllegalStateException(lastError))
            }
            rotateLog(context)

            val native = context.applicationInfo.nativeLibraryDir
            val home = context.filesDir.absolutePath
            val shell = if (File(binDir(context), "bash").canExecute()) {
                "$home/bin/bash"
            } else {
                Toolchain.systemSh()
            }
            val builder = ProcessBuilder(
                nativeBinary(context).absolutePath,
                entry(context).absolutePath,
                "serve",
                "--hostname",
                "127.0.0.1",
                "--port",
                PORT.toString(),
            )
                .directory(workspace(context))
                .redirectErrorStream(true)

            EngineEnv.build(
                home = home,
                nativeDir = native,
                cacheDir = context.cacheDir.absolutePath,
                password = Prefs(context).localToken,
                certificate = certificate(context).takeIf { it.isFile }?.absolutePath,
                providerKeys = Prefs(context).providerKeys,
                shell = shell,
                ptyPath = ptyPath(context),
                infiniteGate = gate,
                autoJb = EngineEnv.autoJbFile(home),
            ).forEach { (name, value) -> builder.environment()[name] = value }

            val started = builder.start()
            process = started
            rememberPid(context, childPid())
            pumpLog(context, started)

            // A missing library or a bad bundle dies in under a second. Surface
            // that as an error instead of letting the UI poll for six minutes.
            if (started.waitFor(900, TimeUnit.MILLISECONDS)) {
                process = null
                Thread.sleep(150) // let the pump finish the last bytes it read
                lastError = tail(context).ifBlank { "The engine exited with code ${started.exitValue()}" }
                return Result.failure(IllegalStateException(lastError))
            }
            Result.success(Unit)
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            Result.failure(e)
        }
    }

    /** Stop, breathe, start again. Used after a provider-key change. */
    fun restart(context: Context): Result<Unit> {
        stop()
        val deadline = System.currentTimeMillis() + 2_500
        while (System.currentTimeMillis() < deadline && portStatus(context) !is Port.Free) {
            Thread.sleep(120)
        }
        return start(context)
    }

    @Synchronized
    /**
     * Stops the engine unless a start happened after the stop was requested.
     * [requestedAt] is when the person (or a test) asked, carried through the
     * service intent - not when this line runs.
     */
    fun stopIfRequestedBefore(requestedAt: Long) {
        if (stopIsPointless(lastStartAt, requestedAt)) return
        stop()
    }

    @Synchronized
    fun stop() {
        process?.let { running ->
            running.destroy()
            // A start that follows this return must not adopt a corpse: the
            // engine answers HTTP for a moment while it dies, so an unwaited
            // SIGKILL left `start` reporting success from a socket that was
            // closing - and, because the adopt path used to skip the route
            // engine, no daemon behind it (run 49281853306, `route engine not
            // running: null`).
            if (!running.waitFor(3, TimeUnit.SECONDS)) {
                running.destroyForcibly()
                running.waitFor(3, TimeUnit.SECONDS)
            }
        }
        process = null
        adoptedPid?.let { pid ->
            // Same uid, so toybox can signal the orphan. It is the engine this
            // app started before Android killed the app process.
            killPid(pid)
        }
        adoptedPid = null
        // The engine is what the gate is for. Stopping the app's engine stops
        // the route engine too, so nothing keeps a tunnel open in the
        // background.
        InfiniteDaemon.stop()
    }

    /**
     * An engine that was already running skipped the route engine start, so a
     * daemon that is down leaves the app with no route while [start] reports
     * success. Bring it up and keep the reason when it cannot come up.
     *
     * The engine reads its proxy environment once, at spawn, so a daemon started
     * after it only serves the next engine. That is still less of a lie than a
     * start that says yes with no route engine behind it, and the watchdog
     * restarts the engine when it goes away.
     */
    private fun ensureRouteEngine(context: Context) {
        if (InfiniteDaemon.health(context)) return
        // Adoption happens before the engine answers, so give the daemon the
        // whole start budget rather than one probe of a machine that is still
        // booting.
        infiniteError = InfiniteDaemon.start(context).exceptionOrNull()?.message
    }

    private fun killPid(pid: Long) {
        runCatching {
            val kill = ProcessBuilder(Toolchain.systemKill(), "-TERM", pid.toString())
                .redirectErrorStream(true)
                .start()
            kill.waitFor(1_500, TimeUnit.MILLISECONDS)
        }
    }

    /** Signals a recorded engine and waits for the port to come back free. */
    @Synchronized
    private fun reclaim(context: Context, pid: Long): Boolean {
        if (pid <= 0 || pid == android.os.Process.myPid().toLong()) return false
        // Never signal a recycled pid that is not the engine we started.
        val cmdline = runCatching { File("/proc/$pid/cmdline").readText() }.getOrNull() ?: return false
        if (!cmdline.contains("opencode.mjs")) return false
        killPid(pid)
        val deadline = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < deadline) {
            if (portStatus(context) is Port.Free) return true
            Thread.sleep(120)
        }
        return portStatus(context) is Port.Free
    }

    private fun pidFile(context: Context): File = File(context.filesDir, "engine.pid")

    /**
     * The engine is our direct child, and `java.lang.Process` on Android does
     * not expose its pid. `/proc` does, for a process in our own uid.
     */
    private fun childPid(): Long? {
        val self = android.os.Process.myPid()
        val children = runCatching { File("/proc/$self/task/$self/children").readText().trim() }.getOrNull()
        if (children.isNullOrBlank()) return null
        return children.split(' ')
            .mapNotNull { it.toLongOrNull() }
            .firstOrNull { pid ->
                runCatching { File("/proc/$pid/cmdline").readText() }
                    .getOrNull()?.contains("opencode.mjs") == true
            }
    }

    private fun rememberPid(context: Context, pid: Long?) {
        if (pid == null) return
        runCatching { pidFile(context).writeText(pid.toString()) }
    }

    private fun readPid(context: Context): Long? =
        runCatching { pidFile(context).readText().trim().toLong() }.getOrNull()?.takeIf { it > 0 }

    fun tail(context: Context, lines: Int = 24): String {
        val log = logFile(context)
        if (!log.isFile) return ""
        return try {
            log.readLines().takeLast(lines).joinToString("\n").takeLast(4000)
        } catch (e: Exception) {
            ""
        }
    }

    /** Engine bundle, CA store, and the exec links the shell tool needs. */
    fun install(context: Context) {
        installAssets(context)
        prepareToolchain(context)
    }

    /**
     * Symlinks the shipped binaries into `$HOME/bin`. A missing link is not
     * fatal: chat still works, and the shell falls back to toybox sh. The
     * missing names are kept in [toolchainError] so Settings can explain it.
     */
    private fun prepareToolchain(context: Context) {
        val native = File(context.applicationInfo.nativeLibraryDir)
        val bin = binDir(context)
        File(context.filesDir, "git-templates").mkdirs()
        val missing = mutableListOf<String>()
        Toolchain.LINKS.forEach { (name, target) ->
            if (!link(native, bin, name, target)) missing += name
        }
        // Optional: the WARP tunnel. Linked when this build carries it; a build
        // without it still chats, and WARP says the tunnel is missing.
        Toolchain.OPTIONAL.forEach { (name, target) -> link(native, bin, name, target) }
        toolchainError = missing.takeIf { it.isNotEmpty() }
            ?.joinToString(", ", prefix = "Missing tool links: ")
    }

    /** Returns false when the APK does not carry the binary or the link failed. */
    private fun link(native: File, bin: File, name: String, target: String): Boolean {
        val resolved = if (Toolchain.isSystemLink(target)) File(target) else File(native, target)
        if (!resolved.isFile) return false
        val link = File(bin, name)
        val current = runCatching { Files.readSymbolicLink(link.toPath()).toString() }.getOrNull()
        if (current == resolved.path && link.canExecute()) return true
        return runCatching {
            Files.deleteIfExists(link.toPath())
            Files.createSymbolicLink(link.toPath(), resolved.toPath())
            true
        }.getOrElse { false }
    }

    private fun rotateLog(context: Context) {
        val log = logFile(context)
        if (log.isFile && log.length() > LOG_LIMIT) {
            val old = File(log.parentFile, "engine.log.1")
            old.delete()
            log.renameTo(old)
        }
    }

    /**
     * Drains the engine's stdout into `engine.log` and trims it in place when it
     * passes the cap. A direct redirect would let a long-running engine grow the
     * file until the disk notices; this way the newest ~1 MB is always what is
     * on disk.
     */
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
                                // The stream's position is stale after truncation,
                                // so close it, trim, and append from a fresh one.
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
                // The process died or the file went away; the caller reports it.
            }
        }, "engine-log")
        thread.isDaemon = true
        thread.start()
    }

    /**
     * Copies the engine bundle when it is missing or when the APK ships a new
     * stamped version. The copy lands in `engine.tmp` and only replaces the
     * live bundle after `opencode.mjs` is present, so an interrupted install
     * can never leave a half-written engine.
     */
    private fun installAssets(context: Context) {
        val dir = File(context.filesDir, "engine")
        val wanted = assetText(context, "engine/VERSION")
        val installedVersion = runCatching { File(dir, "VERSION").readText().trim() }.getOrNull()
        // `.bundled` records which APK copy this install descends from. An
        // engine downloaded by the updater keeps it, so a new APK can ship a
        // different bundle without silently replacing the newer downloaded one.
        val marker = File(dir, ".bundled")
        val bundledInstalled = runCatching { marker.readText().trim() }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: installedVersion
        val healthy = entry(context).isFile && entry(context).length() > 1_000_000L
        // A downloaded engine is an override; only a still-bundled copy is
        // replaced when the APK ships a different bundle.
        val overridden = !installedVersion.isNullOrBlank() &&
            !bundledInstalled.isNullOrBlank() &&
            installedVersion != bundledInstalled

        if (!healthy || (wanted != null && wanted != bundledInstalled && !overridden)) {
            val tmp = File(context.filesDir, "engine.tmp")
            tmp.deleteRecursively()
            copyAsset(context, "engine", tmp)
            if (wanted != null) File(tmp, ".bundled").writeText(wanted)
            if (File(tmp, "opencode.mjs").isFile) {
                val aside = File(context.filesDir, "engine.old")
                aside.deleteRecursively()
                if (dir.exists() && dir.renameTo(aside)) {
                    if (tmp.renameTo(dir)) {
                        aside.deleteRecursively()
                    } else {
                        // Put the live bundle back rather than leaving none.
                        aside.renameTo(dir)
                        tmp.copyRecursively(dir, overwrite = true)
                        tmp.deleteRecursively()
                    }
                } else {
                    // First install: there is no live tree to preserve.
                    if (!tmp.renameTo(dir)) {
                        tmp.copyRecursively(dir, overwrite = true)
                        tmp.deleteRecursively()
                    }
                }
            } else {
                tmp.deleteRecursively()
            }
        }

        val cert = certificate(context)
        if (!cert.isFile || cert.length() == 0L) copyCertificate(context)
    }

    private fun copyCertificate(context: Context) {
        runCatching {
            context.assets.open("cacert.pem").use { input ->
                certificate(context).outputStream().use { output -> input.copyTo(output) }
            }
        }
    }

    private fun assetText(context: Context, path: String): String? = runCatching {
        context.assets.open(path).bufferedReader().use { it.readText().trim() }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Copies an asset directory tree (or a single asset) to disk. */
    private fun copyAsset(context: Context, path: String, target: File) {
        val children = context.assets.list(path).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            runCatching {
                context.assets.open(path).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
            return
        }
        target.mkdirs()
        children.forEach { child -> copyAsset(context, "$path/$child", File(target, child)) }
    }

    private sealed interface Port {
        data object Free : Port
        data class Ours(val pid: Long?) : Port
        data class Stale(val pid: Long?) : Port
        data object Foreign : Port
    }

    /**
     * Distinguishes "no server", "our engine" (a real `/api/info` answer with
     * this app's credential) and "something else on the port".
     */
    private fun portStatus(context: Context): Port = try {
        val request = Request.Builder()
            .url("$LOCAL_URL/api/info")
            .header("Authorization", Credentials.basic("opencode", Prefs(context).localToken))
            .get()
            .build()
        probeClient.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
                val pid = runCatching {
                    JSONObject(response.body?.string().orEmpty()).optLong("pid").takeIf { it > 0 }
                }.getOrNull()
                Port.Ours(pid)
            } else if (response.code == 401 || response.code == 403) {
                // It speaks HTTP but refuses this app's password. That is our
                // engine after a token reset, not a foreign server.
                Port.Stale(readPid(context))
            } else {
                Port.Foreign
            }
        }
    } catch (e: java.net.ConnectException) {
        Port.Free
    } catch (e: java.net.SocketTimeoutException) {
        // The port answers too slowly to prove it is ours; do not spawn a
        // second server on top of it.
        Port.Foreign
    } catch (e: Exception) {
        Port.Free
    }
}
