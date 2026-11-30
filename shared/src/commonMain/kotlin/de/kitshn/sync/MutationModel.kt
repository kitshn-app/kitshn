package de.kitshn.sync

import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.json
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.decodeFromJsonElement

internal val completeJson = Json(json) { encodeDefaults = true }

internal data class MutationRecord<M>(val remoteId: Int?, val model: M)

internal fun <M> modelProperties(vararg properties: kotlin.reflect.KProperty1<M, *>): Map<String, (M) -> Any?> =
    properties.associate { it.name to it::get }

internal abstract class MutationModel<M : Any, E : Any>(
    val type: MutationType,
    properties: List<MutationProperty<M, *>>,
    private val serializer: KSerializer<M>,
    private val references: Map<String, MutationType> = emptyMap(),
    val deleteWins: Boolean = false,
    private val defaults: JsonObject = JsonObject(emptyMap()),
) {
    private val byName = properties.associateBy { it.name }

    fun capture(model: M): Assignments = byName.mapValues { it.value.capture(model) }

    protected abstract suspend fun entity(id: Int): E?
    protected abstract fun record(entity: E): MutationRecord<M>?
    suspend fun read(id: Int): MutationRecord<M>? = entity(id)?.let(::record)
    abstract suspend fun saveLocal(id: Int, remoteId: Int?, model: M)

    protected abstract suspend fun persist(id: Int?, model: M): Int
    abstract suspend fun localId(remoteId: Int): Int?
    abstract suspend fun remove(id: Int)
    abstract suspend fun owners(remoteId: Int): List<Int>

    suspend fun snapshot(id: Int): MutationRecord<Assignments>? = read(id)?.let {
        MutationRecord(it.remoteId, capture(it.model))
    }

    suspend fun write(id: Int?, remoteId: Int, fields: Assignments): Int? {
        val identity = byName.getValue("id").decode(JsonPrimitive(remoteId))
        val existing = id?.let { read(it)?.model }
        val model = if (existing != null) {
            (fields + ("id" to identity)).entries.fold(existing) { item, (key, value) ->
                byName.getValue(key).apply(item, value)
            }
        } else try {
            completeJson.decodeFromJsonElement(serializer, JsonObject(defaults + fields.encode() + ("id" to JsonPrimitive(remoteId))))
        } catch (_: SerializationException) {
            return null
        }
        return persist(id, model)
    }

    suspend fun localize(
        raw: JsonObject,
        resolve: suspend (MutationType, Int, JsonObject?) -> Int?,
    ): Assignments {
        val fields = raw.toMutableMap()
        for ((field, target) in references) {
            val value = fields[field] ?: continue
            if (value == JsonNull) continue
            val nested = (raw[field] as? JsonObject)?.takeIf { "name" in it }
            val id = value.referenceId()?.let { resolve(target, it, nested) }
            if (id == null) fields.remove(field)
            else fields[field] = referenceData(id, nested?.get("name").textValue())
        }
        return fields(normalize(JsonObject(fields)))
    }

    suspend fun payload(
        fields: Assignments,
        creating: Boolean,
        resolve: suspend (MutationType, Int) -> RemoteReference?,
    ): JsonObject? {
        val wire = fields.encode().toMutableMap()
        for ((field, target) in references) {
            val value = wire[field] ?: continue
            if (value == JsonNull) {
                if (creating) wire.remove(field)
                continue
            }
            val remote = value.referenceId()?.let { resolve(target, it) } ?: return null
            wire[field] = buildJsonObject {
                put("id", remote.id)
                if (creating) put("name", remote.name.orEmpty())
            }
        }
        return JsonObject(wire)
    }

    suspend fun validateReferences(fields: Assignments, validate: suspend (MutationType, Int) -> Unit) {
        for ((field, target) in references) {
            val value = fields[field] ?: continue
            if (value.value != null) validate(target, requireNotNull(value.comparable as? Int))
        }
    }

    fun fields(raw: JsonObject): Assignments = buildMap {
        for ((name, element) in raw) {
            val property = byName[name] ?: continue
            val id = if (name in references && element !is JsonObject) element.referenceId() else null
            put(name, property.decode(if (id == null) element else referenceData(id, null)))
        }
    }

    fun stored(text: String): Assignments = fields(fieldsFromJson(text))

    open fun normalize(fields: JsonObject): JsonObject = fields
    abstract fun createFields(model: Assignments, changes: Set<String>): Assignments
    open fun updateFields(patch: Assignments, observed: Assignments): Assignments? = patch
    /** Fields as the server is expected to represent them on a subsequent read. */
    open fun expectedResponse(version: String?, sent: Assignments): Assignments = sent

    open fun recoverExpected(attempt: JsonObject, sent: Assignments): Assignments = sent

    /** Field presence comes from the response. Comparisons use the corresponding Kotlin model values. */
    open fun merge(
        baseline: Assignments,
        desired: Assignments,
        observed: Assignments,
        previousConflict: Assignments,
    ): MergeResult {
        fun project(values: Assignments) = Projection(values, values.keys)
        val readers = desired.keys.associateWith { key -> { values: Assignments -> values[key]?.comparable } }
        val decision = threeWayMerge(readers, project(baseline), project(desired), project(observed), project(previousConflict))
        return MergeResult(
            baseline + observed.filterKeys { it !in decision.pending }, desired.select(decision.pending),
            desired.select(decision.patch), decision.conflicts, decision.unknown,
        )
    }

    fun redirect(fields: Assignments, type: MutationType, alias: Int, canonical: Int): Assignments =
        fields.mapValues { (field, value) ->
            if (references[field] == type && value.comparable == alias) {
                byName.getValue(field).decode(referenceData(canonical, (value.encode() as? JsonObject)?.get("name").textValue()))
            } else value
        }

    fun changedFields(before: Assignments, after: Assignments): Set<String> =
        after.keys.filterTo(mutableSetOf()) { field -> !equivalent(before[field], after[field]) }
}

internal data class RemoteReference(val id: Int, val name: String?)

private fun referenceData(id: Int, name: String?): JsonObject = buildJsonObject {
    put("id", id)
    put("name", name.orEmpty())
}

enum class MutationType {
    FOOD, UNIT, CATEGORY, SHOPPING;

    internal fun route(client: TandoorClient) = when (this) {
        FOOD -> client.food.mutationRoute
        UNIT -> client.unit.mutationRoute
        CATEGORY -> client.supermarket.mutationRoute
        SHOPPING -> client.shopping.mutationRoute
    }
}
