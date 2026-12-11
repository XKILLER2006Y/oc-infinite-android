package ai.ocinfinity.mobile

import android.os.Build

/**
 * A plain-text support bundle: what the app is, what the engine is, and which
 * phone it runs on. Kept free of provider keys and the local credential.
 */
object Diagnostics {
    fun build(
        appVersion: String,
        androidRelease: String,
        androidSdk: Int,
        device: String,
        engine: EngineState,
        tools: Map<String, Boolean>,
        bundleInstalled: Boolean,
        toolchainError: String?,
        logTail: String,
    ): String = buildString {
        appendLine("OC Infinite $appVersion")
        appendLine("Android $androidRelease (API $androidSdk) · $device")
        appendLine(
            "Engine: ${engine.status.name.lowercase()}" +
                (engine.pid?.let { " pid=$it" } ?: "") +
                (engine.version?.let { " version=$it" } ?: "") +
                (if (engine.runtimeInstalled) " runtime=embedded" else " runtime=missing"),
        )
        appendLine("Bundle: " + if (bundleInstalled) "installed" else "missing")
        if (tools.isNotEmpty()) {
            appendLine(
                "Tools: " + tools.entries.joinToString(" ") { (name, present) ->
                    "$name=" + if (present) "ok" else "missing"
                },
            )
        }
        toolchainError?.let { appendLine("Toolchain: $it") }
        if (logTail.isNotBlank()) {
            appendLine("--- engine log ---")
            appendLine(logTail.trim())
        }
    }

    fun deviceLabel(): String = listOf(Build.MANUFACTURER, Build.MODEL)
        .filter { it.isNotBlank() }
        .joinToString(" ")
        .replaceFirstChar { it.uppercase() }
}
