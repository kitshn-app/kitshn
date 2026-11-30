package de.kitshn.sync

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.serializer
import kotlin.reflect.KProperty1

/** A present property can hold a null value. An absent property has no entry. */
internal class Assignment<V>(
    val value: V,
    val comparable: Any?,
    private val serializer: KSerializer<V>,
) {
    fun encode(): JsonElement = completeJson.encodeToJsonElement(serializer, value)
}

internal class MutationProperty<M, V>(
    val name: String,
    private val read: (M) -> V,
    private val serializer: KSerializer<V>,
    private val compareBy: (V) -> Any?,
    private val write: (M, V) -> M,
) {
    @Suppress("UNCHECKED_CAST")
    fun apply(model: M, assignment: Assignment<*>): M {
        // The adapter owns the property table used by both capture and decode.
        return write(model, assignment.value as V)
    }

    fun assign(value: V) = Assignment(value, compareBy(value), serializer)
    fun capture(model: M) = assign(read(model))
    fun decode(element: JsonElement) = assign(completeJson.decodeFromJsonElement(serializer, element))
}

internal inline fun <M, reified V> property(
    getter: KProperty1<M, V>, name: String = getter.name, noinline compareBy: (V) -> Any? = { it },
    noinline write: (M, V) -> M,
) = MutationProperty(name, getter::get, serializer<V>(), compareBy, write)

internal typealias Assignments = Map<String, Assignment<*>>
internal val emptyAssignments: Assignments = emptyMap()

internal fun Assignments.encode() = JsonObject(mapValues { it.value.encode() })
internal fun Assignments.select(keys: Set<String>): Assignments = filterKeys { it in keys }

internal fun equivalent(left: Assignment<*>?, right: Assignment<*>?): Boolean =
    if (left == null || right == null) left == right else left.comparable == right.comparable
