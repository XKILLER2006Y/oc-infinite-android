package ai.ocinfinity.mobile

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class ServerConfig(
    val id: String,
    val label: String,
    val baseUrl: String,
    val token: String,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("label", label)
        put("baseUrl", baseUrl)
        put("token", token)
    }

    val host: String
        get() = baseUrl.removePrefix("http://").removePrefix("https://").trimEnd('/')

    companion object {
        fun fromJson(o: JSONObject) = ServerConfig(
            id = o.orEmpty("id").ifEmpty { System.currentTimeMillis().toString() },
            label = o.orEmpty("label").ifEmpty { o.orEmpty("baseUrl") },
            baseUrl = o.orEmpty("baseUrl").trimEnd('/'),
            token = o.orEmpty("token"),
        )
    }
}

object ProviderKeys {
    data class Spec(val label: String, val env: String)

    val ALL = listOf(
        Spec("Anthropic key", "ANTHROPIC_API_KEY"),
        Spec("OpenAI key", "OPENAI_API_KEY"),
        Spec("Google key", "GOOGLE_GENERATIVE_AI_API_KEY"),
        Spec("OpenRouter key", "OPENROUTER_API_KEY"),
    )
}

class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("oc_infinite", Context.MODE_PRIVATE)
    private val secrets: SecretStore by lazy { SecretStore(KeystoreCrypto()) }

    private companion object {
        const val PLAIN_KEYS = "providerKeys"
        const val SEALED_KEYS = "providerKeys.v2"
    }

    var servers: List<ServerConfig>
        get() {
            val raw = sp.getString("servers", null) ?: return emptyList()
            return try {
                JSONArray(raw).objects().map { o ->
                    val stored = o.orEmpty("token")
                    // Older builds wrote the token in the clear; that value is
                    // read once and re-sealed by the next save.
                    ServerConfig.fromJson(o).copy(
                        token = if (stored.isBlank()) "" else secrets.open(stored) ?: stored,
                    )
                }
            } catch (e: Exception) {
                emptyList()
            }
        }
        set(value) {
            val arr = JSONArray()
            value.forEach { config ->
                val o = config.toJson()
                // A sealed blob is text, so it fits the same field. If the
                // Keystore refuses, keep the value usable instead of crashing
                // the pairing flow; the read path accepts either form.
                o.put("token", if (config.token.isBlank()) "" else runCatching { secrets.seal(config.token) }.getOrDefault(config.token))
                arr.put(o)
            }
            sp.edit().putString("servers", arr.toString()).apply()
        }

    var activeId: String?
        get() = sp.getString("activeId", null)
        set(value) {
            sp.edit().putString("activeId", value).apply()
        }

    var themeMode: Int
        get() = sp.getInt("themeMode", 2)
        set(value) {
            sp.edit().putInt("themeMode", value).apply()
        }

    /**
     * The password the on-device engine is started with. Generated once, kept on
     * this phone: the app passes it to the embedded Node process as the
     * OPENCODE_PASSWORD environment variable and uses it as the HTTP Basic
     * credential, so no pairing step is needed for localhost.
     */
    var localToken: String
        get() {
            val existing = sp.getString("localToken", null)
            if (!existing.isNullOrBlank()) return existing
            val bytes = ByteArray(32)
            java.security.SecureRandom().nextBytes(bytes)
            val token = android.util.Base64.encodeToString(
                bytes,
                android.util.Base64.URL_SAFE or
                    android.util.Base64.NO_WRAP or
                    android.util.Base64.NO_PADDING,
            )
            sp.edit().putString("localToken", token).apply()
            return token
        }
        set(value) {
            sp.edit().putString("localToken", value).apply()
        }

    /**
     * The bearer token between the app and the on-device route engine. Its API
     * is loopback-only, and this keeps another app on the phone from driving
     * it. Generated once and kept like [localToken].
     */
    var infiniteToken: String
        get() {
            val existing = sp.getString("infiniteToken", null)
            if (!existing.isNullOrBlank()) return existing
            val bytes = ByteArray(32)
            java.security.SecureRandom().nextBytes(bytes)
            val token = android.util.Base64.encodeToString(
                bytes,
                android.util.Base64.URL_SAFE or
                    android.util.Base64.NO_WRAP or
                    android.util.Base64.NO_PADDING,
            )
            sp.edit().putString("infiniteToken", token).apply()
            return token
        }
        set(value) {
            sp.edit().putString("infiniteToken", value).apply()
        }

    var accent: Int
        get() = sp.getInt("accent", 0)
        set(value) {
            sp.edit().putInt("accent", value).apply()
        }

    var dynamicColor: Boolean
        get() = sp.getBoolean("dynamicColor", false)
        set(value) {
            sp.edit().putBoolean("dynamicColor", value).apply()
        }

    /**
     * Session+message keys already handed to the route engine for recovery, with
     * the time of the request. SharedPreferences, not memory: a chat that filled
     * an hour before the app was killed is still the chat on screen when it comes
     * back, and it must not trigger a fresh rotation on every reopen.
     */
    fun recoveries(): Map<String, Long> {
        val raw = sp.getString("recoveries", null) ?: return emptyMap()
        return try {
            val o = JSONObject(raw)
            o.keys().asSequence().mapNotNull { key ->
                o.optLong(key, 0L).takeIf { it > 0L }?.let { key to it }
            }.toMap()
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun rememberRecovery(key: String, at: Long) {
        val kept = (recoveries() + (key to at)).entries
            .sortedByDescending { it.value }
            .take(24)
        val o = JSONObject()
        kept.forEach { (k, v) -> o.put(k, v) }
        sp.edit().putString("recoveries", o.toString()).apply()
    }

    /** Terminal text size in sp; the screen clamps it to a readable range. */
    var terminalFont: Int
        get() = sp.getInt("terminalFont", 12)
        set(value) {
            sp.edit().putInt("terminalFont", value).apply()
        }

    /** Absolute path the engine should run new sessions in; blank uses the engine default. */
    var workdir: String
        get() = sp.getString("workdir", "") ?: ""
        set(value) {
            sp.edit().putString("workdir", value.trim()).apply()
        }

    /** The panel's status card shows every field instead of the one-word state. */
    var infiniteVerbose: Boolean
        get() = sp.getBoolean("infiniteVerbose", false)
        set(value) {
            sp.edit().putBoolean("infiniteVerbose", value).apply()
        }

    /** The panel opens with the tuning visible instead of behind "More options". */
    var infiniteAdvanced: Boolean
        get() = sp.getBoolean("infiniteAdvanced", false)
        set(value) {
            sp.edit().putBoolean("infiniteAdvanced", value).apply()
        }

    /** The first-run pass runs once; the desktop's ConnectionDialog does the same. */
    var infiniteSetupDone: Boolean
        get() = sp.getBoolean("infiniteSetupDone", false)
        set(value) {
            sp.edit().putBoolean("infiniteSetupDone", value).apply()
        }

    /**
     * The app releases the person tapped **Later** on. A dismissed version is
     * never announced again; the next release is. Same rule ZappCode documents,
     * and it is the right one: an update prompt that keeps coming back is a nag.
     *
     * A set, not one tag: dismissing two releases used to overwrite the first.
     * The 1.9.8 field is still read so an upgrade keeps what was dismissed.
     */
    var dismissedAppUpdates: Set<String>
        get() {
            val stored = sp.getString("dismissedAppUpdates", null)
            if (stored != null) return AppUpdater.dismissedOf(stored)
            val older = sp.getString("dismissedAppUpdate", "") ?: ""
            return if (older.isBlank()) emptySet() else setOf(older)
        }
        set(value) {
            sp.edit().putString("dismissedAppUpdates", value.joinToString("\n")).apply()
        }

    /**
     * Provider API keys handed to the embedded engine as environment variables.
     * Sealed with an Android Keystore key, so the plain text never sits in
     * SharedPreferences; the engine reads them at start, so a restart applies.
     */
    val providerKeys: Map<String, String>
        get() {
            sp.getString(SEALED_KEYS, null)?.let { sealed ->
                return parseKeys(secrets.open(sealed) ?: return emptyMap())
            }
            // Migrate the pre-1.3 plain-text JSON once, then delete it.
            val legacy = sp.getString(PLAIN_KEYS, null) ?: return emptyMap()
            val keys = parseKeys(legacy)
            if (keys.isEmpty() || writeKeys(keys)) {
                sp.edit().remove(PLAIN_KEYS).apply()
            }
            return keys
        }

    fun setProviderKey(name: String, value: String) {
        val next = providerKeys.toMutableMap()
        if (value.isBlank()) next.remove(name) else next[name] = value.trim()
        writeKeys(next)
    }

    private fun parseKeys(raw: String): Map<String, String> = try {
        val o = JSONObject(raw)
        o.keys().asSequence().mapNotNull { key ->
            o.optString(key).takeIf { it.isNotBlank() }?.let { key to it }
        }.toMap()
    } catch (e: Exception) {
        emptyMap()
    }

    private fun writeKeys(keys: Map<String, String>): Boolean {
        val o = JSONObject()
        keys.forEach { (key, secret) -> if (secret.isNotBlank()) o.put(key, secret) }
        // If the Keystore cannot seal, keep the previous value: never fall back
        // to writing a provider key in the clear.
        return runCatching { secrets.seal(o.toString()) }.onSuccess { sealed ->
            sp.edit().putString(SEALED_KEYS, sealed).remove(PLAIN_KEYS).apply()
        }.isSuccess
    }

    fun save(config: ServerConfig) {
        val base = Api.normalizeBaseUrl(config.baseUrl)
        val all = servers.filterNot {
            it.id == config.id || Api.normalizeBaseUrl(it.baseUrl) == base
        } + config
        servers = all
        activeId = config.id
    }

    fun remove(id: String) {
        servers = servers.filterNot { it.id == id }
        if (activeId == id) activeId = servers.firstOrNull()?.id
    }
}
