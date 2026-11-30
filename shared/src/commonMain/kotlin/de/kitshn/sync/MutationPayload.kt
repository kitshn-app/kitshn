package de.kitshn.sync

import de.kitshn.db.entity.MutationEntity
import de.kitshn.db.entity.MutationOperation
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

@Serializable
internal data class DispatchedMutation(
    val operation: MutationOperation,
    val observed: JsonObject,
    val intended: JsonObject,
    val expected: JsonObject? = null,
    val revision: Long = 0,
)

internal data class PendingRequest(val dispatched: DispatchedMutation, val payload: JsonObject)

@Serializable
private data class StoredDraft(val model: JsonObject, val changes: Set<String>)

internal fun MutationEntity.assignments(model: MutationModel<*, *>): Assignments {
    val stored = fieldsFromJson(desired)
    if ("model" !in stored || "changes" !in stored) return model.fields(stored)
    val draft = completeJson.decodeFromJsonElement<StoredDraft>(stored)
    return model.fields(draft.model).select(draft.changes)
}

internal fun fieldsFromJson(text: String): JsonObject = completeJson.parseToJsonElement(text).jsonObject
