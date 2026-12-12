package ai.ocinfinity.mobile

import org.json.JSONObject

data class ServerInfo(
    val version: String,
    val pid: Long,
    val hostname: String?,
    val urls: List<String>,
    val tmp: String?,
) {
    companion object {
        fun fromJson(o: JSONObject) = ServerInfo(
            version = o.orEmpty("version").ifEmpty { "unknown" },
            pid = o.optLong("pid", 0L),
            hostname = o.str("hostname"),
            urls = o.stringList("urls"),
            tmp = o.objOrNull("paths")?.str("tmp"),
        )
    }
}

data class SessionInfo(
    val id: String,
    val title: String,
    val directory: String?,
    val created: Long,
    val updated: Long,
    val busy: Boolean,
    val cost: Double,
    val tokensIn: Long,
    val tokensOut: Long,
    val agentID: String?,
    val providerID: String?,
    val modelID: String?,
    val parentID: String?,
    val archived: Boolean,
) {
    val projectName: String
        get() {
            val dir = directory ?: return ""
            return dir.trimEnd('/', '\\').split('/', '\\').lastOrNull().orEmpty()
        }

    companion object {
        fun fromJson(o: JSONObject): SessionInfo {
            val time = o.objOrNull("time")
            val busyAt = time?.optLong("busy", 0L) ?: 0L
            val idleAt = time?.optLong("idle", 0L) ?: 0L
            val tokens = o.objOrNull("tokens")
            val model = o.objOrNull("model")
            return SessionInfo(
                id = o.orEmpty("id"),
                title = o.orEmpty("title").ifEmpty { "Untitled session" },
                directory = o.objOrNull("location")?.str("directory"),
                created = time?.optLong("created", 0L) ?: 0L,
                updated = time?.optLong("updated", 0L) ?: 0L,
                busy = busyAt > idleAt,
                cost = o.optDouble("cost", 0.0),
                tokensIn = readTokens(tokens, true),
                tokensOut = readTokens(tokens, false),
                agentID = o.str("agent"),
                providerID = model?.str("providerID"),
                modelID = model?.str("id"),
                parentID = o.str("parentID"),
                archived = (time?.optLong("archived", 0L) ?: 0L) > 0L,
            )
        }

        private fun readTokens(o: JSONObject?, input: Boolean): Long {
            if (o == null) return 0L
            val cache = o.objOrNull("cache")
            return if (input) {
                o.optLong("input", 0L) +
                    (cache?.optLong("read", 0L) ?: 0L) +
                    (cache?.optLong("write", 0L) ?: 0L)
            } else {
                o.optLong("output", 0L) + o.optLong("reasoning", 0L)
            }
        }
    }
}

enum class Role { User, Assistant, System }

data class FileRef(val name: String, val mime: String?)

sealed class Part {
    data class Text(val text: String) : Part()
    data class Reasoning(val text: String) : Part()
    data class Tool(
        val id: String,
        val name: String,
        val status: String,
        val title: String?,
        val input: String,
        val output: String?,
        val error: String?,
    ) : Part()
}

data class ChatMessage(
    val id: String,
    val role: Role,
    val text: String,
    val files: List<FileRef>,
    val parts: List<Part>,
    val created: Long,
    val completed: Boolean,
    val error: String?,
    val errorType: String? = null,
    val cost: Double,
) {
    /**
     * What a reader means by "copy this message": the user's prompt, or the
     * assistant's prose - not the reasoning and not the tool transcripts.
     */
    val copyText: String
        get() = if (role == Role.User) {
            text
        } else {
            parts.filterIsInstance<Part.Text>().joinToString("\n\n") { it.text }
        }

    companion object {
        fun fromJson(o: JSONObject): ChatMessage? {
            // The protocol makes id mandatory. Inventing one makes Compose keys
            // change on every refetch and defeats mergeOlder's dedupe; a
            // malformed message is better dropped than given a fake identity.
            val id = o.str("id")?.takeIf { it.isNotBlank() } ?: return null
            val created = o.objOrNull("time")?.optLong("created", 0L) ?: 0L
            when (o.str("type")) {
                "user" -> return ChatMessage(
                    id = id,
                    role = Role.User,
                    text = o.orEmpty("text"),
                    files = o.arrOrNull("files")?.objects()?.map {
                        FileRef(it.orEmpty("name").ifEmpty { "attachment" }, it.str("mime"))
                    } ?: emptyList(),
                    parts = emptyList(),
                    created = created,
                    completed = true,
                    error = null,
                    cost = 0.0,
                )

                "assistant" -> {
                    val parts = ArrayList<Part>()
                    o.arrOrNull("content")?.objects()?.forEach { part ->
                        when (part.str("type")) {
                            "text" -> part.str("text")?.let { if (it.isNotBlank()) parts.add(Part.Text(it)) }
                            "reasoning" -> part.str("text")?.let { if (it.isNotBlank()) parts.add(Part.Reasoning(it)) }
                            "tool" -> parts.add(readTool(part))
                        }
                    }
                    val time = o.objOrNull("time")
                    val completed = time != null && time.has("completed") && !time.isNull("completed")
                    val errorObject = o.objOrNull("error")
                    val errorType = errorObject?.str("type")?.takeIf { s -> s.isNotBlank() }
                    val error = errorObject?.let {
                        it.str("message")?.takeIf { s -> s.isNotBlank() }
                            ?: it.str("type")?.takeIf { s -> s.isNotBlank() }
                    }
                    return ChatMessage(
                        id = id,
                        role = Role.Assistant,
                        text = "",
                        files = emptyList(),
                        parts = parts,
                        created = created,
                        completed = completed,
                        error = error,
                        errorType = errorType,
                        cost = o.optDouble("cost", 0.0),
                    )
                }

                "shell" -> {
                    val command = o.orEmpty("command")
                    val output = o.objOrNull("output")?.orEmpty("output") ?: ""
                    val status = o.orEmpty("status")
                    return ChatMessage(
                        id = id,
                        role = Role.System,
                        text = "$ $command" + if (output.isNotBlank()) "\n$output" else "",
                        files = emptyList(),
                        parts = emptyList(),
                        created = created,
                        completed = status != "running",
                        error = if (status == "killed" || status == "timeout") status else null,
                        cost = 0.0,
                    )
                }

                "system", "synthetic" -> {
                    val text = o.orEmpty("text")
                    if (text.isBlank()) return null
                    return ChatMessage(
                        id = id,
                        role = Role.System,
                        text = text,
                        files = emptyList(),
                        parts = emptyList(),
                        created = created,
                        completed = true,
                        error = null,
                        cost = 0.0,
                    )
                }

                else -> return null
            }
        }

        private fun readTool(o: JSONObject): Part.Tool {
            val name = o.orEmpty("name").ifEmpty { "tool" }
            val state = o.objOrNull("state")
            val status = state?.orEmpty("status") ?: "streaming"
            val rawInput = state?.opt("input")
            val inputObject = rawInput as? JSONObject
            val input = when (rawInput) {
                is JSONObject -> rawInput.toString()
                is String -> rawInput
                else -> ""
            }
            val title = toolTitle(name, inputObject)
            val output = state?.arrOrNull("content")?.objects()
                ?.mapNotNull { it.str("text") }
                ?.filter { it.isNotBlank() }
                ?.joinToString("\n")
            val error = state?.objOrNull("error")?.let {
                it.str("message")?.takeIf { s -> s.isNotBlank() }
                    ?: it.str("type")?.takeIf { s -> s.isNotBlank() }
            }
            return Part.Tool(
                id = o.orEmpty("id"),
                name = name,
                status = status,
                title = title,
                input = input,
                output = output,
                error = error,
            )
        }

        private fun toolTitle(name: String, input: JSONObject?): String? {
            if (input == null) return null
            val keys = listOf(
                "description", "command", "filePath", "path", "pattern", "query", "url", "prompt",
            )
            for (key in keys) {
                val value = input.str(key) ?: continue
                val flat = value.replace("\n", " ").trim()
                if (flat.isNotEmpty()) return flat.take(140)
            }
            return null
        }
    }
}

data class PermissionRequest(
    val id: String,
    val sessionID: String,
    val action: String,
    val resources: List<String>,
    val message: String?,
    val source: String?,
) {
    companion object {
        fun fromJson(o: JSONObject) = PermissionRequest(
            id = o.orEmpty("id"),
            sessionID = o.orEmpty("sessionID"),
            action = o.orEmpty("action").ifEmpty { "permission" },
            resources = o.stringList("resources"),
            message = o.str("message"),
            source = o.objOrNull("source")?.str("type")?.takeIf { s -> s.isNotBlank() }
                ?: o.objOrNull("source")?.str("name")?.takeIf { s -> s.isNotBlank() },
        )
    }
}

data class ModelInfo(
    val id: String,
    val providerID: String,
    val name: String,
    val family: String?,
) {
    val label: String get() = name.ifEmpty { id }

    companion object {
        fun fromJson(o: JSONObject) = ModelInfo(
            id = o.orEmpty("modelID").ifEmpty { o.orEmpty("id") },
            providerID = o.orEmpty("providerID"),
            name = o.orEmpty("name"),
            family = o.str("family"),
        )
    }
}

data class ModelGroup(val providerID: String, val models: List<ModelInfo>)

data class ProviderInfo(val id: String, val name: String) {
    companion object {
        fun fromJson(o: JSONObject) = ProviderInfo(
            id = o.orEmpty("id"),
            name = o.orEmpty("name").ifEmpty { o.orEmpty("id") },
        )
    }
}

data class AgentInfo(
    val id: String,
    val name: String,
    val description: String?,
    val mode: String,
    val hidden: Boolean,
) {
    companion object {
        fun fromJson(o: JSONObject) = AgentInfo(
            id = o.orEmpty("id"),
            name = o.orEmpty("name").ifEmpty { o.orEmpty("id") },
            description = o.str("description"),
            mode = o.orEmpty("mode").ifEmpty { "primary" },
            hidden = o.optBoolean("hidden", false),
        )
    }
}

data class ServerDiagnostics(
    val version: String,
    val pid: Long,
    val urls: List<String>,
    val latencyMs: Long?,
    val usageJson: String?,
)
