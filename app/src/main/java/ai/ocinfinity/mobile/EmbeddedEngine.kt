package ai.ocinfinity.mobile

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Runs the OpenCode engine inside the app's own process tree.
 *
 * Node ships as `libnode_exec.so` in the APK's native library directory, which
 * is the one place Android still lets an app exec from. The engine bundle is
 * copied out of assets on first run and served from the app's private storage.
 * No Termux, no Linux userland, no PC.
 */
object EngineRuntime {
    const val PORT = 4096
    const val LOCAL_URL = "http://127.0.0.1:4096"

    @Volatile
    private var process: Process? = null

    @Volatile
    var lastError: String? = null
        private set

    fun nativeBinary(context: Context): File =
        File(context.applicationInfo.nativeLibraryDir, "libnode_exec.so")

    fun available(context: Context): Boolean = nativeBinary(context).let { it.isFile && it.canExecute() }

    fun entry(context: Context): File = File(File(context.filesDir, "engine"), "opencode.mjs")

    fun installed(context: Context): Boolean = entry(context).isFile

    fun logFile(context: Context): File = File(context.filesDir, "engine.log")

    fun workspace(context: Context): File = File(context.filesDir, "workspace").apply { mkdirs() }

    /** OpenSSL has no system trust store on Android, so the app ships its own. */
    fun certificate(context: Context): File = File(context.filesDir, "cacert.pem")

    fun running(): Boolean = process?.let { it.isAlive } == true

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
            installAssets(context)
            if (!installed(context)) {
                lastError = "The engine bundle is missing from this build"
                return Result.failure(IllegalStateException(lastError))
            }
            logFile(context).delete()

            val native = context.applicationInfo.nativeLibraryDir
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

            val env = builder.environment()
            env["HOME"] = context.filesDir.absolutePath
            env["TMPDIR"] = context.cacheDir.absolutePath
            env["XDG_CACHE_HOME"] = File(context.cacheDir, "xdg").apply { mkdirs() }.absolutePath
            env["OPENCODE_PASSWORD"] = Prefs(context).localToken
            env["LD_LIBRARY_PATH"] = native
            env["PATH"] = "/system/bin:/system/xbin"
            // The Termux Node was built with OpenSSL, whose default CA path is
            // the Termux prefix and does not exist here. Point it at the bundle.
            certificate(context).takeIf { it.isFile }?.let {
                env["SSL_CERT_FILE"] = it.absolutePath
                env["SSL_CERT_DIR"] = it.parentFile.absolutePath
            }
            Prefs(context).providerKeys.forEach { (name, value) ->
                if (value.isNotBlank()) env[name] = value
            }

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

    @Synchronized
    fun stop() {
        process?.let { running ->
            running.destroy()
            if (!running.waitFor(3, TimeUnit.SECONDS)) running.destroyForcibly()
        }
        process = null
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

    private fun installAssets(context: Context) {
        if (!installed(context)) copyAsset(context, "engine", File(context.filesDir, "engine"))
        val cert = certificate(context)
        if (!cert.isFile) {
            runCatching {
                context.assets.open("cacert.pem").use { input ->
                    cert.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
    }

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
}
