package de.kitshn.sync

internal data class MergeResult(
    val baseline: Assignments,
    val desired: Assignments,
    val patch: Assignments,
    val conflicts: Set<String>,
    val unobserved: Set<String>,
    val held: Assignments = emptyAssignments,
)

/** A partial response can omit a property even when the full model has a default value. */
internal data class Projection<M>(val model: M, val present: Set<String>)

internal data class MergeDecision(
    val pending: Set<String>, val patch: Set<String>, val conflicts: Set<String>, val unknown: Set<String>,
)

internal fun <M> threeWayMerge(
    properties: Map<String, (M) -> Any?>,
    original: Projection<M>, local: Projection<M>, server: Projection<M>, previous: Projection<M>,
): MergeDecision {
    val pending = mutableSetOf<String>()
    val conflicts = mutableSetOf<String>()
    val unknown = mutableSetOf<String>()
    val patch = mutableSetOf<String>()
    for (field in local.present) {
        val read = properties.getValue(field)
        val wanted = read(local.model)
        val before = read(original.model)
        if (field !in server.present) {
            pending += field
            unknown += field
            if (field in previous.present && wanted != read(previous.model) &&
                (field !in original.present || before != read(previous.model))) conflicts += field
        } else if (wanted != read(server.model) && (field !in original.present || wanted != before)) {
            pending += field
            if (field in original.present && before == read(server.model)) patch += field else conflicts += field
        }
    }
    return MergeDecision(pending, patch, conflicts, unknown)
}
