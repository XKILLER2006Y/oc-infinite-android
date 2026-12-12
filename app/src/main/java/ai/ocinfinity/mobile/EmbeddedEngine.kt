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
    private const val LOG_LIMIT = 2_000_000L

    @Volatile
    private var process: Process? = null

    /** An engine we did not spawn but that answers with this app's credential. */
    @Volatile
    private var adoptedPid: Long? = null

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    var toolchainError: String? = null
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
        )
    }

    @Synchronized
    fun start(context: Context): Result<Unit> {
        lastError = null
        val current = process
        if (current != null && current.isAlive) return Result.success(Unit)

        if (!available(context)) {
            lastError = "This build has no embedded Node runtime"
            return Result.failure(IllegalStateException(lastError))
        }

        return try {
            install(context)
            if (!installed(context)) {
                lastError = "The engine bundle is missing from this build"
                return Result.failure(IllegalStateException(lastError))
            }

            // A previous app process can leave the engine running. Adopt it
            // instead of spawning a second server that cannot bind the port.
            when (val port = portStatus(context)) {
                is Port.Ours -> {
                    adoptedPid = port.pid
                    return Result.success(Unit)
                }

                Port.Foreign -> {
                    lastError = "Port $PORT is already in use by another process. Stop it and try again."
                    return Result.failure(IllegalStateException(lastError))
                }

                Port.Free -> Unit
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
                .redirectOutput(ProcessBuilder.Redirect.appendTo(logFile(context)))

            EngineEnv.build(
                home = home,
                nativeDir = native,
                cacheDir = context.cacheDir.absolutePath,
                password = Prefs(context).localToken,
                certificate = certificate(context).takeIf { it.isFile }?.absolutePath,
                providerKeys = Prefs(context).providerKeys,
                shell = shell,
                ptyPath = ptyPath(context),
            ).forEach { (name, value) -> builder.environment()[name] = value }

            val started = builder.start()
            process = started

            // A missing library or a bad bundle dies in under a second. Surface
            // that as an error instead of letting the UI poll for six minutes.
            if (started.waitFor(900, TimeUnit.MILLISECONDS)) {
                process = null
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
    fun stop() {
        process?.let { running ->
            running.destroy()
            if (!running.waitFor(3, TimeUnit.SECONDS)) running.destroyForcibly()
        }
        process = null
        adoptedPid?.let { pid ->
            // Same uid, so toybox can signal the orphan. It is the engine this
            // app started before Android killed the app process.
            runCatching {
                val kill = ProcessBuilder(Toolchain.systemKill(), "-TERM", pid.toString())
                    .redirectErrorStream(true)
                    .start()
                kill.waitFor(1_500, TimeUnit.MILLISECONDS)
            }
        }
        adoptedPid = null
    }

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
            val resolved = if (Toolchain.isSystemLink(target)) File(target) else File(native, target)
            if (!resolved.isFile) {
                missing += name
                return@forEach
            }
            val link = File(bin, name)
            val current = runCatching { Files.readSymbolicLink(link.toPath()).toString() }.getOrNull()
            if (current == resolved.path && link.canExecute()) return@forEach
            runCatching {
                Files.deleteIfExists(link.toPath())
                Files.createSymbolicLink(link.toPath(), resolved.toPath())
            }.onFailure { missing += name }
        }
        toolchainError = missing.takeIf { it.isNotEmpty() }
            ?.joinToString(", ", prefix = "Missing tool links: ")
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
                dir.deleteRecursively()
                if (!tmp.renameTo(dir)) {
                    tmp.copyRecursively(dir, overwrite = true)
                    tmp.deleteRecursively()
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
