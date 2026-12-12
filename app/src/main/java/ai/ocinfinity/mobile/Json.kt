package ai.ocinfinity.mobile

import org.json.JSONArray
import org.json.JSONObject

fun JSONObject.str(key: String): String? {
    if (!has(key) || isNull(key)) return null
    // A present-but-empty string is a value, not a missing field. Callers that
    // need a meaningful value check isBlank() themselves.
    return optString(key)
}

fun JSONObject.orEmpty(key: String): String = str(key) ?: ""

fun JSONObject.objOrNull(key: String): JSONObject? = optJSONObject(key)

fun JSONObject.arrOrNull(key: String): JSONArray? = optJSONArray(key)

fun JSONArray.objects(): List<JSONObject> {
    val out = ArrayList<JSONObject>(length())
    for (i in 0 until length()) {
        optJSONObject(i)?.let { out.add(it) }
    }
    return out
}

fun JSONArray.strings(): List<String> {
    val out = ArrayList<String>(length())
    for (i in 0 until length()) out.add(optString(i))
    return out
}

fun JSONObject.stringList(key: String): List<String> = arrOrNull(key)?.strings() ?: emptyList()
