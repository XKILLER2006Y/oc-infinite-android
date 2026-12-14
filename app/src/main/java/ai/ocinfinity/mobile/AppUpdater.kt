package ai.ocinfinity.mobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * The app channel: releases tagged `app-v*`, and the APK inside them.
 *
 * Adapted from ZappCode's updater discipline, which got the hard parts right:
 * the app asks the release channel and never installs anything behind your back;
 * a download is discarded unless its SHA-256 matches what the release published;
 * and the installer replaces the APK in place so sessions and the engine stay
 * put. Ours reads the digest from GitHub's own `digest` field on the asset, and
 * refuses to offer an update it cannot verify rather than installing blind.
 *
 * The engine channel is separate ([EngineUpdater]); this one only ever moves the
 * APK.
 */
object AppUpdater {
    data class Release(
        val tag: String,
        val version: List<Int>,
        val asset: String,
        val url: String,
        val size: Long,
        val sha256: String,
        val notes: String,
        val published: String,
    ) {
        val versionName: String get() = version.joinToString(".")
    }

    private const val API =
        "https://api.github.com/repos/XKILLER2006Y/oc-infinite-android/releases?per_page=30"
    private const val ASSET_ARM64 = "app-release.apk"
    private const val ASSET_X86_64 = "app-release-x86_64.apk"
    private val ASSETS = listOf(ASSET_ARM64, ASSET_X86_64)
    private const val USER_AGENT = "OC-Infinite-Android"
    private const val APK_MIME = "application/vnd.android.package-archive"
    private val KNOWN_INSTALLERS = listOf(
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            // A 98 MB transfer that goes quiet is dead, not busy: the phone sat
            // at `0% - 0 B of 93.7 MB` for two minutes with nothing on screen
            // saying so, because the old read timeout was the same two minutes.
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.MINUTES)
            .followRedirects(true)
            .build()
    }

    /** Pure parsing so it can be tested without a network. */
    fun releases(json: String, abis: List<String> = Build.SUPPORTED_ABIS.toList()): List<Release> {
        val array = JSONArray(json)
        val found = ArrayList<Release>()
        for (index in 0 until array.length()) {
            val release = array.optJSONObject(index) ?: continue
            val tag = release.optString("tag_name")
            if (!tag.startsWith("app-v")) continue
            // EngineUpdater.version deliberately refuses `app-` tags; strip the
            // channel prefix here so both channels still share one comparator.
            val version = EngineUpdater.version(tag.removePrefix("app-")) ?: continue
            val assets = release.optJSONArray("assets") ?: continue
            val named = (0 until assets.length())
                .mapNotNull { assets.optJSONObject(it) }
                .associateBy { it.optString("name") }
            // The release publishes one APK per ABI. Handing an x86_64 device the
            // arm64 build is an install that fails at the package manager, so the
            // phone's own ABI decides which asset is offered - and a release that
            // only carries the other one is still usable, because a wrong-but-
            // present APK beats no update at all.
            val wanted = assetFor(abis)
            val name = ASSETS.filter { it == wanted } + ASSETS.filter { it != wanted }
            val pick = name.firstNotNullOfOrNull { named[it] } ?: continue
            val url = pick.optString("browser_download_url")
            if (url.isBlank()) continue
            found += Release(
                tag = tag,
                version = version,
                asset = pick.optString("name"),
                url = url,
                size = pick.optLong("size", 0L),
                sha256 = digest(pick.optString("digest")),
                notes = release.optString("body"),
                published = release.optString("published_at"),
            )
        }
        return found
    }

    /**
     * The asset a device with these ABIs can actually run. `SUPPORTED_ABIS` is
     * ordered best-first, so the leading entry is the one that matters.
     */
    fun assetFor(abis: List<String>): String =
        if (abis.firstOrNull()?.startsWith("x86_64") == true) ASSET_X86_64 else ASSET_ARM64

    /** `app-release-x86_64.apk` is "x86_64"; the plain asset is the phone build. */
    fun abiOf(asset: String): String = if (asset == ASSET_X86_64) "x86_64" else "arm64-v8a"

    /**
     * Which cached downloads are provably useless.
     *
     * Age alone was the first rule and it was wrong: two updates inside an hour
     * left 282 MB of APKs that could never be installed again, because every
     * update finished successfully and none was in flight. An APK whose version
     * is older than the installed one cannot be installed at all - Android
     * refuses a downgrade - so it is garbage the moment the update succeeds,
     * however new the file is. The age grace is kept for one case only: the APK
     * matching the version that is installed right now, because Android's
     * installer may still be reading it. Anything newer than the install is an
     * update in flight and is never touched.
     */
    fun prunable(
        cached: List<Pair<String, Long>>,
        installed: List<Int>,
        now: Long,
        graceMillis: Long = 60 * 60 * 1000L,
    ): List<String> = cached
        .mapNotNull { (name, modified) ->
            val version = versionOf(name) ?: return@mapNotNull null
            val stale = installed.isNotEmpty() && EngineUpdater.compare(version, installed) < 0
            val inFlight = installed.isNotEmpty() && EngineUpdater.compare(version, installed) > 0
            when {
                stale -> name
                inFlight -> null
                // The one the installer may be reading, or an unknown install.
                now - modified > graceMillis -> name
                else -> null
            }
        }

    /** `update-1.9.11.apk` to `[1, 9, 11]`; null when the name is not ours. */
    fun versionOf(name: String): List<Int>? {
        // A partial download carries the same version, so it ages out with it.
        val whole = name.removeSuffix(".part")
        if (!whole.startsWith("update-") || !whole.endsWith(".apk")) return null
        return EngineUpdater.version(whole.removeSuffix(".apk").removePrefix("update-"))
    }

    /** Deletes what [prunable] names. Returns the count, for the log. */
    fun prune(context: Context, installed: List<Int>, now: Long = System.currentTimeMillis()): Int {
        val cached = context.cacheDir.listFiles().orEmpty()
            .filter { it.isFile }
            .map { it.name to it.lastModified() }
        var removed = 0
        prunable(cached, installed, now).forEach { name ->
            if (File(context.cacheDir, name).delete()) removed++
        }
        return removed
    }

    /** `sha256:ab…` to the bare lowercase hex, or empty when GitHub did not publish one. */
    fun digest(raw: String): String {
        val text = raw.trim().lowercase()
        val hex = text.removePrefix("sha256:").trim()
        return if (hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' }) hex else ""
    }

    fun digestOf(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                md.update(buffer, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun newest(releases: List<Release>, installed: List<Int>?): Release? {
        val best = releases.maxWithOrNull { a, b -> EngineUpdater.compare(a.version, b.version) }
            ?: return null
        if (installed != null && EngineUpdater.compare(best.version, installed) <= 0) return null
        return best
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

    /** The newest app newer than [installedName], or null when up to date. */
    fun check(installedName: String?): Release? =
        newest(fetch(), installedName?.let(EngineUpdater::version))

    fun partOf(context: Context, versionName: String): File =
        File(context.cacheDir, "update-$versionName.apk.part")

    /** True when a stopped or cut-off transfer left bytes worth resuming. */
    fun hasPart(context: Context, versionName: String): Boolean =
        partOf(context, versionName).length() > 0

    /**
     * What the APK file itself claims to be, read from the file rather than from
     * the release JSON. The digest proves the bytes are the published ones; this
     * proves the published asset is the release that was announced. A release
     * with the wrong APK attached passes every hash check and still installs
     * something nobody asked for.
     *
     * Null when the file is not a readable APK.
     */
    fun apkIdentity(context: Context, file: File): Identity? {
        val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0) ?: return null
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        return Identity(info.versionName ?: "", code)
    }

    data class Identity(val versionName: String, val versionCode: Long)

    /** Android refuses a downgrade, so a file that is not newer cannot be an update. */
    fun newerThan(apkCode: Long, installedCode: Long): Boolean = apkCode > installedCode

    /**
     * The dismissed releases as one line, oldest first: `1.9.13, 1.9.15`. The
     * sheet names what was silenced, because a dismissal with no way back is a
     * one-way door and the person should see which doors are shut.
     */
    fun silencedLine(tags: Set<String>): String {
        val versions = tags
            .map { it.removePrefix("app-v").trim() }
            .filter { it.isNotEmpty() }
            // Zero-padded so string order is version order: 1.9.2 before 1.9.10,
            // which a plain sort gets backwards and a List<Int> comparator cannot
            // express through sortedBy.
            .sortedBy { version ->
                (EngineUpdater.version(version) ?: emptyList()).joinToString(".") { "%04d".format(it) }
            }
        return versions.joinToString(", ")
    }

    /**
     * Downloads the APK and checks it against the published SHA-256. Returns the
     * file in the app's cache, ready for [install]. A cut-off or swapped download
     * never leaves this function as a success.
     */
    fun download(
        context: Context,
        release: Release,
        onProgress: (Long, Long) -> Unit,
        isActive: () -> Boolean = { true },
    ): Result<File> {
        if (release.sha256.isEmpty()) {
            return Result.failure(IOException("The release published no SHA-256, so this download cannot be verified."))
        }
        val target = File(context.cacheDir, "update-${release.versionName}.apk")
        val part = partOf(context, release.versionName)
        target.delete()
        if (part.exists() && release.size > 0 && part.length() > release.size) part.delete()
        val start = resumeFrom(part.length(), release.size)
        if (start == 0L && part.exists()) part.delete()
        return try {
            val builder = Request.Builder()
                .url(release.url)
                .header("User-Agent", USER_AGENT)
            if (start > 0) builder.header("Range", "bytes=$start-")
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Download failed: HTTP ${response.code}")
                // 206 means the server honoured the range; anything else means it
                // sent the whole file, so the part has to start over.
                val appending = start > 0 && response.code == 206
                if (start > 0 && !appending) part.delete()
                val from = if (appending) start else 0L
                val body = response.body ?: throw IOException("The download had no body")
                val total = if (release.size > 0) {
                    release.size
                } else {
                    from + body.contentLength().coerceAtLeast(0L)
                }
                var written = from
                body.byteStream().use { input ->
                    FileOutputStream(part, appending).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            // Stopping is checked between chunks: closing the
                            // stream mid-write would leave a corrupt tail, and the
                            // bytes already written are worth resuming.
                            if (!isActive()) throw IOException("Download stopped.")
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            written += read
                            onProgress(written, total)
                        }
                    }
                }
            }
            if (release.size > 0 && part.length() != release.size) {
                // Kept on purpose: the next attempt resumes from here instead of
                // restarting a 98 MB transfer.
                throw IOException("Download was cut short: ${part.length()} of ${release.size} bytes")
            }
            val actual = digestOf(part)
            if (actual != release.sha256) {
                // Resuming on top of these bytes would only stay wrong.
                part.delete()
                throw IOException("The download did not match the published SHA-256, so it was discarded.")
            }
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            Result.success(target)
        } catch (e: Exception) {
            // The part survives a failure; only a digest mismatch deletes it.
            Result.failure(e)
        }
    }

    /**
     * The release tags the person tapped **Later** on, one per line.
     *
     * 1.9.8 kept a single tag, which is wrong the moment two releases are
     * dismissed: the second overwrote the first, so a republished or re-listed
     * first release would have been announced again. A set cannot forget.
     */
    fun dismissedOf(stored: String): Set<String> =
        stored.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    /**
     * Whether the channel is worth asking again. On start there is nothing to
     * throttle; after that the app asks when the person comes back, at most once
     * per interval, and a clock that jumped backwards counts as "ask".
     */
    fun shouldRecheck(last: Long, now: Long, intervalMillis: Long = 15 * 60 * 1000L): Boolean =
        last <= 0L || now - last >= intervalMillis || now < last

    /**
     * Where a resumed download starts. Zero means start over: nothing is there,
     * the part is already as long as the file, or the length makes no sense.
     */
    fun resumeFrom(partial: Long, total: Long): Long = when {
        partial <= 0 -> 0
        total > 0 && partial >= total -> 0
        else -> partial
    }

    /**
     * Bytes moved per second in this attempt. The resumed prefix was not
     * downloaded now, so counting it makes a resumed transfer look faster than
     * the connection is - which is the one thing this line exists to be honest
     * about.
     *
     * Nothing is reported from less than [minimumMillis] of transfer: the first
     * half second is a burst, and extrapolating it produced `2.6 MB/s - under a
     * minute left` on a link measured at 286 KB/s. No number is better than a
     * wrong one.
     */
    fun transferRate(
        written: Long,
        baseline: Long,
        elapsedMillis: Long,
        minimumMillis: Long = 3_000,
    ): Long {
        val moved = written - baseline
        if (moved <= 0 || elapsedMillis <= 0 || elapsedMillis < minimumMillis) return 0
        return moved * 1000 / elapsedMillis
    }

    /**
     * True when a transfer has produced nothing for [silentMillis]. The phone sat
     * at `0% - 0 B of 93.7 MB` for two minutes with no explanation, because the
     * only timeout was the socket's.
     */
    fun stalled(lastChunkAt: Long, now: Long, silentMillis: Long = 30_000L): Boolean =
        lastChunkAt > 0L && now - lastChunkAt >= silentMillis

    /** `34.2 MB`, `812 KB`, `1.4 GB` - a size the way a person reads it. */
    fun size(bytes: Long): String = when {
        bytes <= 0 -> "0 B"
        bytes >= 1_073_741_824 -> "%.1f GB".format(bytes / 1_073_741_824.0)
        bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
        bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }

    /**
     * How long is left, rounded the way a person plans with it. Empty when the
     * rate is unknown: a made-up estimate is worse than no estimate.
     */
    fun remaining(bytesLeft: Long, bytesPerSecond: Long): String {
        if (bytesPerSecond <= 0 || bytesLeft <= 0) return ""
        val seconds = bytesLeft / bytesPerSecond
        return when {
            seconds < 60 -> "under a minute left"
            seconds < 3600 -> "${seconds / 60} min left"
            else -> "over an hour left"
        }
    }

    /**
     * The line under the progress bar. The phone measured ten minutes for one
     * 98 MB transfer on a slow relay, and a bare percentage looks identical to a
     * stalled download, so the rate and the estimate are on screen.
     */
    fun progressLine(written: Long, total: Long, bytesPerSecond: Long): String {
        val have = size(written)
        val whole = if (total > 0) size(total) else ""
        val rate = if (bytesPerSecond > 0) " at ${size(bytesPerSecond)}/s" else ""
        val left = remaining(total - written, bytesPerSecond)
        return buildString {
            append(if (whole.isEmpty()) have else "$have of $whole")
            append(rate)
            if (left.isNotEmpty()) append(" - ").append(left)
        }
    }

    fun canInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    /**
     * Opens the system installer for [apk]. Android still asks before installing.
     *
     * The intent names the installer instead of letting Android show a chooser.
     * On a real phone several apps claim `ACTION_VIEW` for an APK - file
     * managers, Termux, App Manager - and a chooser in the middle of an update is
     * a prompt with no answer: the person has to know which of nine entries is
     * the one that installs. The installer is the only right answer, so it is
     * addressed directly.
     */
    fun install(context: Context, apk: File): Result<Unit> = try {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val resolved = runCatching {
            context.packageManager.queryIntentActivities(intent, 0)
        }.getOrDefault(emptyList())
        val packageName = installerPackage(resolved.map { it.activityInfo.packageName })
        val target = resolved.firstOrNull { it.activityInfo.packageName == packageName }
        if (target != null) {
            intent.setClassName(target.activityInfo.packageName, target.activityInfo.name)
        }
        context.startActivity(intent)
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    /**
     * Which of the [candidates] is the package installer. The AOSP and Google
     * packages are checked by exact name first; anything else that calls itself a
     * package installer is the fallback. Null means no installer answered and the
     * chooser is the honest result.
     */
    fun installerPackage(candidates: List<String>): String? {
        KNOWN_INSTALLERS.firstOrNull { it in candidates }?.let { return it }
        return candidates.firstOrNull { it.contains("packageinstaller", ignoreCase = true) }
    }

    /** The system page that lets this app install updates; the installer prompt cannot be skipped. */
    fun installPermissionIntent(context: Context): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
