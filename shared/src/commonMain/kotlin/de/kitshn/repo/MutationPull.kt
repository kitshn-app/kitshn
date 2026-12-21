package de.kitshn.repo

import de.kitshn.session.TandoorSession
import de.kitshn.sync.MutationQueue
import de.kitshn.sync.MutationType
import de.kitshn.sync.referenceId

/** Keep field presence from the HTTP response, including nested shopping-lite food. */
internal suspend fun pullCollection(
    queue: MutationQueue,
    session: TandoorSession,
    type: MutationType,
    knownIds: (suspend () -> List<Int>)? = null,
    hideMissing: (suspend (List<Int>) -> Unit)? = null,
    page: Int? = null,
    size: Int = 200,
    query: String? = null,
): ReconcileResult? {
    val scope = queue.captureScope() ?: return null
    val client = session.verifiedClient() ?: return null
    val transport = type.route(client)
    // Only consider rows that already existed when this pull started.
    val missing = knownIds?.invoke()?.toMutableSet()
    var current = page ?: 1
    do {
        val response = transport.page(current, size, query)
        val applied = queue.reconcileScope(scope) {
            for (row in response.results) {
                queue.ingest(type, row, scope)
                row["id"].referenceId()?.let { missing?.remove(it) }
            }
        }
        if (applied == null) return null
        if (page != null) return ReconcileResult(if (response.next == null) 1 else current + 1)
        current++
    } while (response.next != null)

    if (hideMissing != null) {
        // Membership is a display concern. Replay verifies pending items by detail.
        queue.reconcileScope(scope) {
            missing.orEmpty().chunked(400).forEach { hideMissing(it) }
        }
    } else {
        for (remoteId in missing.orEmpty()) queue.remoteGone(type, remoteId, scope)
    }
    return ReconcileResult(nextPage = 1)
}

internal suspend fun pullOne(queue: MutationQueue, session: TandoorSession, type: MutationType, remoteId: Int) {
    val scope = queue.captureScope() ?: return
    val client = session.verifiedClient() ?: return
    val row = type.route(client).fetch(remoteId)
    if (row != null) queue.ingest(type, row, scope) else queue.remoteGone(type, remoteId, scope)
}
