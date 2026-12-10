package net.primal.core.utils.serialization

import kotlinx.serialization.json.Json

/** Far deeper than anything real. */
private const val MAX_JSON_DEPTH = 64

/**
 * Whether [this] opens more arrays and objects inside one another than any real document does. The
 * decoder recurses once per level, so a short text nested far enough overflows the stack: an error
 * no `catch (Exception)` stops, and anyone running a relay can send it.
 */
@PublishedApi
internal fun String.isNestedTooDeep(): Boolean {
    var depth = 0
    var inString = false
    var escaped = false
    for (char in this) {
        when {
            escaped -> escaped = false
            inString -> {
                if (char == '\\') escaped = true
                if (char == '"') inString = false
            }
            char == '"' -> inString = true
            char == '[' || char == '{' -> if (++depth > MAX_JSON_DEPTH) return true
            char == ']' || char == '}' -> depth--
        }
    }
    return false
}

inline fun <reified T> Json.decodeFromStringOrNull(string: String?): T? {
    if (string.isNullOrEmpty() || string.isNestedTooDeep()) return null

    return try {
        decodeFromString(string)
    } catch (_: Exception) {
        null
    }
}

inline fun <reified T> String?.decodeFromJsonStringOrNull(): T? {
    return CommonJson.decodeFromStringOrNull(this)
}

/**
 * Encodes an object to a JSON string using CommonJson serializer.
 *
 * Note: When working with JsonObject, use `toString()` instead of this function
 * to keep canonical JSON for other Nostr clients.
 */
inline fun <reified T> T.encodeToJsonString(): String {
    return CommonJson.encodeToString(this)
}
