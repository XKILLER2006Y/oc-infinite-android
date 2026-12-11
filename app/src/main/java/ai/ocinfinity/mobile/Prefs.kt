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

    var servers: List<ServerConfig>
        get() {
            val raw = sp.getString("servers", null) ?: return emptyList()
            return try {
                JSONArray(raw).objects().map { ServerConfig.fromJson(it) }
            } catch (e: Exception) {
                emptyList()
            }
        }
        set(value) {
            val arr = JSONArray()
            value.forEach { arr.put(it.toJson()) }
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

    /** Absolute path the engine should run new sessions in; blank uses the engine default. */
    var workdir: String
        get() = sp.getString("workdir", "") ?: ""
        set(value) {
            sp.edit().putString("workdir", value.trim()).apply()
        }

    /**
     * Provider API keys handed to the embedded engine as environment variables.
     * Stored app-private; the engine reads them at start, so a restart applies.
     */
    val providerKeys: Map<String, String>
        get() {
            val raw = sp.getString("providerKeys", null) ?: return emptyMap()
            return try {
                val o = JSONObject(raw)
                o.keys().asSequence().associateWith { o.optString(it) }
            } catch (e: Exception) {
                emptyMap()
            }
        }

    fun setProviderKey(name: String, value: String) {
        val next = providerKeys.toMutableMap()
        next[name] = value.trim()
        val o = JSONObject()
        next.forEach { (key, secret) -> if (secret.isNotBlank()) o.put(key, secret) }
        sp.edit().putString("providerKeys", o.toString()).apply()
    }

    fun save(config: ServerConfig) {
        val all = servers.filterNot { it.id == config.id } + config
        servers = all
        activeId = config.id
    }

    fun remove(id: String) {
        servers = servers.filterNot { it.id == id }
        if (activeId == id) activeId = servers.firstOrNull()?.id
    }
}
