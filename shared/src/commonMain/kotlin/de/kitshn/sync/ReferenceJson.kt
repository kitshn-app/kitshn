package de.kitshn.sync

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

internal fun JsonElement?.referenceId(): Int? = when (this) {
    is JsonObject -> (this["id"] as? JsonPrimitive)?.intOrNull
    is JsonPrimitive -> intOrNull
    else -> null
}

internal fun JsonElement?.textValue(): String? = (this as? JsonPrimitive)?.contentOrNull
