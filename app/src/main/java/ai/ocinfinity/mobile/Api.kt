package ai.ocinfinity.mobile

import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class ApiException(message: String, val code: Int = 0) : Exception(message)

/** One page of the transcript plus the cursors the server handed back. */
data class MessagePage(
    val messages: List<ChatMessage>,
    val olderCursor: String?,
    val newerCursor: String?,
) {
    companion object {
        fun fromJson(root: JSONObject): MessagePage {
            val newestFirst = root.arrOrNull("data")?.objects()?.mapNotNull { ChatMessage.fromJson(it) }
                ?: emptyList()
            val cursors = root.objOrNull("cursor")
            return MessagePage(
                messages = newestFirst.asReversed(),
                // Server cursors name the direction to walk. With the page
                // issued newest-first, `next` continues toward older rows and
                // `previous` toward newer ones.
                olderCursor = cursors?.str("next"),
                newerCursor = cursors?.str("previous"),
            )
        }
    }
}

/** A PTY the engine is running for this workspace. */
data class PtySession(
    val id: String,
    val title: String,
    val status: String,
    val pid: Int,
)

class Api(val config: ServerConfig) {
    val baseUrl: String = config.baseUrl.trimEnd('/')

    private val auth: String = Credentials.basic("opencode", config.token)
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val streamClient: OkHttpClient = client.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    fun info(): ServerInfo = ServerInfo.fromJson(JSONObject(call("/api/info")))

    fun latency(): Long {
        val started = System.currentTimeMillis()
        call("/api/info")
        return System.currentTimeMillis() - started
    }

    fun sessions(search: String? = null, limit: Int = 60): List<SessionInfo> {
        val root = JSONObject(call("/api/session?${sessionsQuery(limit, search)}"))
        return root.arrOrNull("data")?.objects()?.map { SessionInfo.fromJson(it) } ?: emptyList()
    }

    fun session(sessionID: String): SessionInfo {
        val root = JSONObject(call("/api/session/$sessionID"))
        return SessionInfo.fromJson(root.getJSONObject("data"))
    }

    fun createSession(title: String? = null, directory: String? = null): SessionInfo {
        val body = JSONObject().apply {
            if (title != null) put("title", title)
            // Location.PublicRef.directory is an absolute path; a relative or
            // blank value is better omitted so the server picks its own default.
            if (!directory.isNullOrBlank() && directory.startsWith("/")) {
                put("location", JSONObject().put("directory", directory))
            }
        }
        val root = JSONObject(call("/api/session", "POST", body.toString()))
        return SessionInfo.fromJson(root.getJSONObject("data"))
    }

    fun deleteSession(sessionID: String) {
        call("/api/session/$sessionID", "DELETE")
    }

    fun renameSession(sessionID: String, title: String) {
        call("/api/session/$sessionID", "PATCH", JSONObject().put("title", title).toString())
    }

    /**
     * The server pages newest first and caps `limit` at 200, so ask for the
     * newest page and flip it into transcript order. A cursor carries the
     * order it was issued with, so it cannot be combined with `order`.
     */
    fun messagesPage(sessionID: String, limit: Int = 200, cursor: String? = null): MessagePage =
        MessagePage.fromJson(JSONObject(call("/api/session/$sessionID/message?${messagesQuery(limit, cursor)}")))

    fun messages(sessionID: String, limit: Int = 200): List<ChatMessage> =
        messagesPage(sessionID, limit).messages

    fun prompt(sessionID: String, text: String, files: List<JSONObject> = emptyList()) {
        val body = JSONObject().put("text", text)
        if (files.isNotEmpty()) body.put("files", JSONArray(files))
        call("/api/session/$sessionID/prompt", "POST", body.toString())
    }

    fun interrupt(sessionID: String) {
        call("/api/session/$sessionID/interrupt", "POST", "{}")
    }

    fun permissions(sessionID: String): List<PermissionRequest> {
        val root = JSONObject(call("/api/session/$sessionID/permission"))
        return root.arrOrNull("data")?.objects()?.map { PermissionRequest.fromJson(it) } ?: emptyList()
    }

    fun replyPermission(sessionID: String, requestID: String, decision: String) {
        call(
            "/api/session/$sessionID/permission/$requestID/reply",
            "POST",
            JSONObject().put("decision", decision).toString(),
        )
    }

    // ---- terminal (PTY) ----

    fun createPty(directory: String?, title: String = "Terminal"): PtySession {
        val root = JSONObject(call(withLocation("/api/pty", directory), "POST", JSONObject().put("title", title).toString()))
        val data = root.getJSONObject("data")
        return PtySession(
            id = data.str("id") ?: "",
            title = data.orEmpty("title"),
            status = data.orEmpty("status"),
            pid = data.optInt("pid", 0),
        )
    }

    fun ptyConnectTicket(ptyID: String, directory: String?): String {
        // The engine refuses to mint a ticket unless this header is present;
        // without it every terminal opens to a Forbidden error.
        val root = JSONObject(
            call(
                withLocation("/api/pty/$ptyID/connect-token", directory),
                "POST",
                "{}",
                mapOf("x-opencode-ticket" to "1"),
            ),
        )
        return root.getJSONObject("data").getString("ticket")
    }

    fun ptySocket(ptyID: String, directory: String?, ticket: String, listener: okhttp3.WebSocketListener): okhttp3.WebSocket {
        val url = buildString {
            append(baseUrl.replaceFirst("http", "ws"))
            append("/api/pty/").append(ptyID).append("/connect")
            append("?ticket=").append(URLEncoder.encode(ticket, "UTF-8"))
            if (!directory.isNullOrBlank()) {
                append("&location%5Bdirectory%5D=").append(URLEncoder.encode(directory, "UTF-8"))
            }
        }
        return streamClient.newWebSocket(Request.Builder().url(url).build(), listener)
    }

    fun resizePty(ptyID: String, directory: String?, cols: Int, rows: Int) {
        val body = JSONObject().put("size", JSONObject().put("cols", cols).put("rows", rows))
        runCatching { call(withLocation("/api/pty/$ptyID", directory), "PUT", body.toString()) }
    }

    fun deletePty(ptyID: String, directory: String?) {
        runCatching { call(withLocation("/api/pty/$ptyID", directory), "DELETE") }
    }

    /** `location[directory]` is the query the engine uses to pick a workspace. */
    private fun withLocation(path: String, directory: String?): String {
        if (directory.isNullOrBlank()) return path
        return "$path?location%5Bdirectory%5D=${URLEncoder.encode(directory, "UTF-8")}"
    }

    fun models(): List<ModelInfo> {
        val root = JSONObject(call("/api/model"))
        return root.arrOrNull("data")?.objects()?.map { ModelInfo.fromJson(it) } ?: emptyList()
    }

    fun providers(): List<ProviderInfo> {
        val root = JSONObject(call("/api/provider"))
        return root.arrOrNull("data")?.objects()?.map { ProviderInfo.fromJson(it) } ?: emptyList()
    }

    fun agents(): List<AgentInfo> {
        val root = JSONObject(call("/api/agent"))
        return root.arrOrNull("data")?.objects()?.map { AgentInfo.fromJson(it) } ?: emptyList()
    }

    fun selectModel(sessionID: String, providerID: String, modelID: String) {
        val model = JSONObject().put("id", modelID).put("providerID", providerID)
        call("/api/session/$sessionID/model", "POST", JSONObject().put("model", model).toString())
    }

    fun selectAgent(sessionID: String, agentID: String) {
        call("/api/session/$sessionID/agent", "POST", JSONObject().put("agent", agentID).toString())
    }

    fun usageLimits(): String? {
        return try {
            val root = JSONObject(call("/api/experimental/usage/limits"))
            root.opt("data")?.takeIf { it != JSONObject.NULL }?.toString()
        } catch (e: Exception) {
            null
        }
    }

    fun eventStream(
        onOpen: () -> Unit,
        onEvent: (JSONObject) -> Unit,
        onClosed: (Throwable?) -> Unit,
    ): Call {
        val request = Request.Builder()
            .url("$baseUrl/api/event")
            .header("Authorization", auth)
            .header("Accept", "text/event-stream")
            .get()
            .build()
        val call = streamClient.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(c: Call, e: IOException) {
                onClosed(e)
            }

            override fun onResponse(c: Call, response: Response) {
                if (!response.isSuccessful) {
                    response.close()
                    onClosed(ApiException("Event stream refused (${response.code})", response.code))
                    return
                }
                onOpen()
                try {
                    response.use { resp ->
                        val source = resp.body?.source()
                        if (source == null) {
                            onClosed(ApiException("Event stream had no body"))
                            return
                        }
                        val data = StringBuilder()
                        while (true) {
                            val line = source.readUtf8Line() ?: break
                            when {
                                line.isEmpty() -> {
                                    if (data.isNotEmpty()) {
                                        val raw = data.toString()
                                        data.setLength(0)
                                        runCatching { onEvent(JSONObject(raw)) }
                                    }
                                }

                                line.startsWith("data:") -> {
                                    if (data.isNotEmpty()) data.append('\n')
                                    data.append(line.removePrefix("data:").trimStart())
                                }
                            }
                        }
                    }
                    onClosed(null)
                } catch (e: Exception) {
                    onClosed(e)
                }
            }
        })
        return call
    }

    private fun buildRequest(
        path: String,
        method: String,
        body: String?,
        headers: Map<String, String> = emptyMap(),
    ): Request {
        val builder = Request.Builder()
            .url(baseUrl + path)
            .header("Authorization", auth)
            .header("Accept", "application/json")
        headers.forEach { (name, value) -> builder.header(name, value) }
        when (method) {
            "GET" -> builder.get()
            "DELETE" -> builder.delete()
            else -> builder.method(method, (body ?: "{}").toRequestBody(jsonMedia))
        }
        return builder.build()
    }

    private fun call(
        path: String,
        method: String = "GET",
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): String {
        return try {
            client.newCall(buildRequest(path, method, body, headers)).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw ApiException(readError(text, response.code), response.code)
                }
                text
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(e.message ?: "Cannot reach the server", 0)
        }
    }

    private fun readError(text: String, code: Int): String {
        if (text.isBlank()) return "Server returned $code"
        return try {
            val obj = JSONObject(text)
            obj.str("message")?.takeIf { it.isNotBlank() }
                ?: obj.str("_tag")?.takeIf { it.isNotBlank() }
                ?: obj.str("error")?.takeIf { it.isNotBlank() }
                ?: "Server returned $code"
        } catch (e: Exception) {
            text.take(300)
        }
    }

    companion object {
        /** `limit` above 200 is a 400 on the server; the transcript asks newest-first. */
        fun messagesQuery(limit: Int, cursor: String? = null): String {
            val pageLimit = limit.coerceIn(1, 200)
            // "Do not combine with order": the cursor already carries it.
            if (!cursor.isNullOrBlank()) {
                return "limit=$pageLimit&cursor=${URLEncoder.encode(cursor, "UTF-8")}"
            }
            return "limit=$pageLimit&order=desc"
        }

        /** Keeps the older prefix already on screen and swaps in the newest page. */
        fun mergeOlder(existing: List<ChatMessage>, newest: List<ChatMessage>): List<ChatMessage> {
            // A blank page is a hiccup, not an empty conversation: keep what
            // the user is already reading.
            if (newest.isEmpty()) return existing
            if (existing.isEmpty()) return newest
            val newestIds = HashSet<String>(newest.size)
            newest.forEach { newestIds.add(it.id) }
            val prefix = ArrayList<ChatMessage>()
            for (message in existing) {
                if (newestIds.contains(message.id)) break
                prefix.add(message)
            }
            return if (prefix.isEmpty()) newest else prefix + newest
        }

        fun sessionsQuery(limit: Int, search: String?): String {
            val query = StringBuilder("limit=${limit.coerceIn(1, 200)}&order=desc&archived=false")
            if (!search.isNullOrBlank()) {
                query.append("&search=").append(URLEncoder.encode(search, "UTF-8"))
            }
            return query.toString()
        }

        /** Redeems a pairing code from `opencode pair` / the desktop "pair" action. */
        fun redeemPairing(baseUrl: String, code: String): String {
            val client = OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/auth/connect/${code.trim()}")
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw ApiException("Pairing code rejected (${response.code})", response.code)
                }
                val root = JSONObject(text)
                return root.orEmpty("token")
            }
        }

        /** Accepts a full pairing link, an `http://host:port/auth/connect/<code>` URL, or `host:port code`. */
        fun parsePairingInput(input: String): Pair<String, String>? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            val marker = "/auth/connect/"
            val index = trimmed.indexOf(marker)
            if (index > 0) {
                val base = trimmed.substring(0, index)
                val code = trimmed.substring(index + marker.length)
                    .substringBefore('?')
                    .substringBefore('#')
                    .trim('/')
                if (base.isNotEmpty() && code.isNotEmpty()) return base to code
            }
            return null
        }

        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "http://$trimmed"
        }

        /** True for an address that can only reach this phone's own engine. */
        fun isLoopback(url: String): Boolean {
            val authority = url.trim().lowercase()
                .removePrefix("http://")
                .removePrefix("https://")
                .substringBefore('/')
            val host = if (authority.startsWith("[")) {
                authority.substringAfter('[').substringBefore(']')
            } else {
                authority.substringBefore(':')
            }
            if (host == "localhost") return true
            // Do not accept "*.localhost": the resolver may not honour RFC 6761,
            // and treating a DNS name as loopback would hand it the local token.
            if (host == "::1" || host == "0:0:0:0:0:0:0:1" || host == "0::1") return true
            // All of 127.0.0.0/8 is loopback, not only 127.0.0.1.
            val parts = host.split('.')
            if (parts.size != 4) return false
            val octets = parts.map { it.toIntOrNull() ?: return false }
            return octets.all { it in 0..255 } && octets[0] == 127
        }

        /** True when traffic would cross a network unencrypted. */
        fun cleartextRisk(baseUrl: String): Boolean {
            val normalized = normalizeBaseUrl(baseUrl)
            return normalized.startsWith("http://") && !isLoopback(normalized)
        }
    }
}
