package ai.ocinfinity.mobile

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The engine is a Node bundle, not app code, so it can move without an APK
 * release. This checks this project's public releases for a newer `engine-v*`
 * tag, downloads the tarball, verifies it unpacks into a real bundle and swaps
 * it in atomically. The bundled copy stays the floor: if anything about the
 * download is wrong, the old engine is still there.
 */
object EngineUpdater {
    data class Release(val tag: String, val url: String, val size: Long)

    private const val API =
        "https://api.github.com/repos/XKILLER2006Y/oc-infinite-android/releases?per_page=30"
    private const val ASSET = "oc-engine-android-arm64.tar.gz"
    private const val USER_AGENT = "OC-Infinite-Android"
    private const val MIN_ENTRY_BYTES = 1_000_000L

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.MINUTES)
            .followRedirects(true)
            .build()
    }

    /** `engine-v0.1.2` or `v0.1.2` to a comparable numeric list. */
    fun version(tag: String): List<Int>? {
        val trimmed = tag.trim().removePrefix("engine-").removePrefix("v")
        val parts = trimmed.split('.', '-')
        val numbers = parts.takeWhile { part -> part.isNotEmpty() && part.all(Char::isDigit) }
            .mapNotNull { it.toIntOrNull() }
        return numbers.takeIf { it.isNotEmpty() }
    }

    fun compare(left: List<Int>, right: List<Int>): Int {
        val size = maxOf(left.size, right.size)
        for (index in 0 until size) {
            val a = left.getOrElse(index) { 0 }
            val b = right.getOrElse(index) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return 0
    }

    /**
     * Pure release parsing so it can be tested without a network. Only
     * `engine-v*` tags count; the app and runtime channels share the repo.
     */
    fun releases(json: String): List<Release> {
        val array = JSONArray(json)
        val found = ArrayList<Release>()
        for (index in 0 until array.length()) {
            val release = array.optJSONObject(index) ?: continue
            val tag = release.optString("tag_name")
            if (!tag.startsWith("engine-")) continue
            val assets = release.optJSONArray("assets") ?: continue
            val candidates = ArrayList<Pair<String, org.json.JSONObject>>()
            for (assetIndex in 0 until assets.length()) {
                val asset = assets.optJSONObject(assetIndex) ?: continue
                val name = asset.optString("name")
                // Only the arm64 bundle is installable. A prefix match would
                // also accept x86_64 builds and .sha256 sidecars, and install
                // whichever GitHub happened to list first.
                if (name == ASSET) {
                    candidates += name to asset
                }
            }
            val chosen = candidates.firstOrNull() ?: continue
            val url = chosen.second.optString("browser_download_url")
            if (url.isBlank()) continue
            found += Release(tag, url, chosen.second.optLong("size", 0L))
        }
        return found
    }

    fun newest(releases: List<Release>, current: List<Int>?): Release? {
        var best: Release? = null
        var bestVersion: List<Int>? = null
        for (release in releases) {
            val version = version(release.tag) ?: continue
            val previous = bestVersion
            if (previous == null || compare(version, previous) > 0) {
                best = release
                bestVersion = version
            }
        }
        val winner = best ?: return null
        if (current != null && compare(bestVersion ?: return null, current) <= 0) return null
        return winner
    }

    fun fetch(): List<Release> {
        val request = Request.Builder()
            .url(API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub answered HTTP ${response.code}")
            return releases(response.body?.string().orEmpty())
        }
    }

    /** The newest engine newer than what is installed, or null for up to date. */
    fun check(installed: String?): Release? = newest(fetch(), installed?.let { version(it) })

    fun install(context: Context, release: Release): Result<String> {
        val download = File(context.filesDir, "engine.download")
        val stage = File(context.filesDir, "engine.stage")
        val dir = File(context.filesDir, "engine")
        val aside = File(context.filesDir, "engine.old")
        var swapped = false
        return try {
            download.delete()
            stage.deleteRecursively()
            aside.deleteRecursively()

            val request = Request.Builder()
                .url(release.url)
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Download failed: HTTP ${response.code}")
                val body = response.body ?: throw IOException("The download had no body")
                body.byteStream().use { input ->
                    download.outputStream().use { output -> input.copyTo(output) }
                }
            }
            if (release.size > 0 && download.length() != release.size) {
                throw IOException("Download was cut short: ${download.length()} of ${release.size} bytes")
            }

            // The glibc addons in the desktop bundle cannot load on bionic, and
            // the bundle already falls back to its JS paths without them. The
            // bionic PTY build is the exception and must survive.
            download.inputStream().use { input ->
                TarGz.extract(input, stage) { name ->
                    (name.startsWith("opencode-pty/")) ||
                        (name.endsWith(".node") && !name.startsWith("pty/") &&
                            !name.startsWith("assets/@lydell/node-pty-linux-arm64/"))
                }
            }
            val entry = File(stage, "opencode.mjs")
            if (!entry.isFile || entry.length() < MIN_ENTRY_BYTES) {
                throw IOException("The downloaded bundle has no usable engine entry")
            }

            // Remember which bundled version this install descends from so the
            // next app launch does not overwrite the update with the APK copy.
            val bundled = runCatching { File(dir, ".bundled").readText().trim() }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: EngineRuntime.bundleVersion(context)
            File(stage, "VERSION").writeText(release.tag)
            if (bundled != null) File(stage, ".bundled").writeText(bundled)

            if (!swapIn(dir, stage, aside)) {
                throw IOException("Could not put the new engine in place")
            }
            swapped = true

            val restarted = EngineRuntime.restart(context)
            if (restarted.isFailure) {
                val reason = EngineRuntime.lastError ?: restarted.exceptionOrNull()?.message
                // The new bundle never answered. Put the old tree back before
                // reporting, or one bad release leaves no engine at all.
                val restored = restore(dir, aside)
                if (restored) {
                    swapped = false
                    EngineRuntime.restart(context)
                }
                return Result.failure(
                    IllegalStateException(
                        if (restored) {
                            "Engine ${release.tag} did not start ($reason); the previous bundle is back."
                        } else {
                            "Engine ${release.tag} did not start ($reason), and the previous bundle could not be restored."
                        },
                    ),
                )
            }
            aside.deleteRecursively()
            swapped = false
            download.delete()
            Result.success(release.tag)
        } catch (e: Exception) {
            if (swapped) runCatching { restore(dir, aside) }
            download.delete()
            stage.deleteRecursively()
            Result.failure(e)
        }
    }

    /**
     * Moves the staged bundle over the live one, keeping the old tree in
     * [aside] so a failed boot can be undone. False means the live tree is
     * untouched.
     */
    internal fun swapIn(dir: File, stage: File, aside: File): Boolean {
        aside.deleteRecursively()
        if (dir.exists() && !dir.renameTo(aside)) return false
        if (!stage.renameTo(dir)) {
            if (aside.exists()) aside.renameTo(dir)
            return false
        }
        return true
    }

    /** Puts the previous bundle back. False when it is no longer there. */
    internal fun restore(dir: File, aside: File): Boolean {
        if (!aside.exists()) return false
        dir.deleteRecursively()
        return aside.renameTo(dir)
    }
}
