package de.kitshn.util

import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.internal.FormatLanguage

val json = Json { ignoreUnknownKeys = true }

fun JsonObjectBuilder.copy(
    jsonObject: JsonObject
) {
    jsonObject.forEach { put(it.key, it.value) }
}

@OptIn(InternalSerializationApi::class)
inline fun <reified T> Json.maybeDecodeFromString(
    @FormatLanguage(
        "json",
        "",
        ""
    ) string: String
): T? {
    return try {
        decodeFromString<T>(string)
    } catch(e: Exception) {
        null
    }
}
