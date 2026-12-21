package de.kitshn.sync

import co.touchlab.kermit.Logger
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import de.kitshn.AppDatabase
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorRequestsError
import de.kitshn.db.entity.MutationEntity
import de.kitshn.db.entity.MutationOperation.CREATE
import de.kitshn.db.entity.MutationOperation.DELETE
import de.kitshn.db.entity.MutationOperation.UPDATE
import de.kitshn.db.entity.MutationState
import de.kitshn.repo.DeleteResult
import de.kitshn.repo.LocalEditException
import de.kitshn.repo.LocalEditIssue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.random.Random
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds

data class MutationScope internal constructor(
    internal val owner: String,
    internal val sessionGeneration: Long,
    internal val pullGeneration: Long,
)

class MutationQueue(
    private val db: AppDatabase,
    private val client: suspend () -> TandoorClient?,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    scope: CoroutineScope? = null,
    private val identity: () -> String? = { "test" },
) {
    private val dao = db.mutationDao()
    internal val food = FoodMutation(db)
    internal val unit = UnitMutation(db)
    internal val category = SupermarketCategoryMutation(db)
    internal val shopping = ShoppingMutation(db)
    private val models = listOf(food, unit, category, shopping).associateBy { it.type }

    private fun model(type: MutationType): MutationModel<*, *> = models.getValue(type)
    private val references = MutationReferences(db)

    // Locks & synchronization
    private val writer = Mutex()
    private val sessionLock = Mutex()
    private val worker = Mutex()
    private val wakeups = Channel<Unit>(Channel.CONFLATED)

    // A session transition invalidates all captured work, including replay.
    private var sessionGeneration = 0L
    // Replay can advance local state and invalidate older pulls while its session stays active.
    private var pullGeneration = 0L

    private val replayJob = scope?.launch {
        var paused = false
        var failures = 0
        var checkAgainAt: Long? = null
        while (true) {
            try {
                val due = checkAgainAt ?: if (paused) null else dao.nextRetry()
                val wait = due?.minus(now())
                when {
                    wait == null -> wakeups.receive()
                    wait > 0 -> withTimeoutOrNull(wait.milliseconds) { wakeups.receive() }
                    else -> wakeups.tryReceive()
                }
                paused = !runPass()
                failures = 0
                checkAgainAt = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Logger.w(tag = "MutationQueue") { "Replay pass failed (${error::class.simpleName})" }
                failures = (failures + 1).coerceAtMost(10)
                checkAgainAt = now() + retryDelay(failures)
            }
        }
    }

    init { wake() }

    /** Stops scheduled replay before the database is permanently closed. */
    suspend fun stop() {
        replayJob?.cancelAndJoin()
    }

    fun wake() {
        wakeups.trySend(Unit)
    }

    suspend fun hasPending(): Boolean = dao.hasPending()

    // Scope handling

    suspend fun captureScope(): MutationScope? = transaction {
        val gate = dao.gate() ?: return@transaction null
        val owner = identity() ?: return@transaction null
        if (gate.owner != null && owner != gate.owner) return@transaction null
        if (gate.owner == null) dao.putGate(gate.copy(owner = owner))
        MutationScope(owner = owner, sessionGeneration = sessionGeneration, pullGeneration = pullGeneration)
    }

    /** A pull begun before an acknowledgement must not overwrite or recreate an affected row. */
    suspend fun <T> reconcileScope(scope: MutationScope, block: suspend () -> T): T? =
        scopedWrite(scope) {
            if (scope.pullGeneration == pullGeneration) block() else null
        }

    private suspend fun <T> scopedWrite(scope: MutationScope, block: suspend () -> T): T? =
        try {
            transaction {
                if (!matches(scope)) return@transaction null
                val result = block()
                if (!matches(scope)) throw ScopeChanged()
                result
            }
        } catch (_: ScopeChanged) {
            null
        }

    suspend fun <T> localWrite(block: suspend MutationQueue.() -> T): T {
        if (access()?.inTransaction == true) return block()
        return transaction {
            val scope = captureScope() ?: throw LocalEditException(LocalEditIssue.INACTIVE_SCOPE)
            block().also {
                if (!matches(scope)) throw LocalEditException(LocalEditIssue.INACTIVE_SCOPE)
            }
        }.also { wake() }
    }

    suspend fun <T> transition(requireEmpty: Boolean = true, block: suspend () -> T): T? =
        sessionLock.withLock {
            exclusive {
                if (requireEmpty && hasPending()) return@exclusive null
                sessionGeneration++
                block()
            }
        }

    private suspend fun access(): QueueAccess? =
        currentCoroutineContext()[QueueAccess]?.takeIf { it.queue === this }

    private suspend fun <T> exclusive(block: suspend () -> T): T {
        if (access() != null) return block()
        return writer.withLock { withContext(QueueAccess(this)) { block() } }
    }

    private suspend fun <T> transaction(block: suspend () -> T): T = exclusive {
        if (access()?.inTransaction == true) return@exclusive block()
        db.useWriterConnection { connection ->
            connection.immediateTransaction {
                withContext(QueueAccess(this@MutationQueue, inTransaction = true)) { block() }
            }
        }
    }

    private suspend fun matches(scope: MutationScope): Boolean =
        scope.sessionGeneration == sessionGeneration && scope.owner == identity() && dao.gate()?.let {
            it.owner == scope.owner
        } == true

    private suspend fun isDeleted(type: MutationType, localId: Int): Boolean =
        dao.get(type, localId)?.operation == DELETE

    private suspend fun requireReference(type: MutationType, id: Int) {
        if (model(type).snapshot(id) == null || isDeleted(type, id)) throw LocalEditException(LocalEditIssue.MISSING_REFERENCE)
    }

    /** Resolves a reusable row or inserts one and records its create in the same transaction. */
    internal suspend fun <M : Any> create(
        adapter: MutationModel<M, *>,
        findExisting: suspend () -> Int? = { null },
        insert: suspend () -> Long,
    ): M = localWrite {
        val existing = findExisting()
        val localId = existing ?: insert().toInt()
        val record = adapter.read(localId) ?: throw LocalEditException(LocalEditIssue.MISSING_REFERENCE)
        if (existing == null) {
            check(record.remoteId == null)
            val fields = adapter.createFields(adapter.capture(record.model), emptySet())
            adapter.validateReferences(fields, ::requireReference)
            dao.put(MutationEntity(adapter.type, localId, null, CREATE, "{}", "{}"))
        } else if (isDeleted(adapter.type, localId)) {
            throw LocalEditException(LocalEditIssue.MISSING_REFERENCE)
        }
        record.model
    }

    internal suspend fun <M : Any> edit(
        adapter: MutationModel<M, *>, id: Int, change: suspend (M) -> M,
    ): M? = localWrite {
        val current = adapter.read(id) ?: return@localWrite null
        val prior = dao.get(adapter.type, id)
        if (prior?.operation == DELETE) throw LocalEditException(LocalEditIssue.MISSING_REFERENCE)
        val before = adapter.capture(current.model)
        val result = change(current.model)
        val after = adapter.capture(result)
        val edits = after.select(adapter.changedFields(before, after))
        if (edits.isNotEmpty()) {
            adapter.validateReferences(edits, ::requireReference)
            adapter.saveLocal(id, current.remoteId, result)
            recordEdit(adapter, id, current.remoteId, prior, before, edits)
        }
        result
    }

    private suspend fun recordEdit(
        adapter: MutationModel<*, *>, localId: Int, remoteId: Int?, prior: MutationEntity?,
        before: Assignments, edits: Assignments,
    ) {
        val type = adapter.type
        val baseline = prior?.let { adapter.stored(it.baseline) } ?: before.filterKeys { it != "id" }
        val changes = prior?.assignments(adapter).orEmpty() + edits
        val operation = if (remoteId == null) CREATE else UPDATE
        val desired = if (operation == CREATE || prior?.flight != null) changes else changes.filter { (field, value) ->
            !equivalent(value, baseline[field])
        }
        if (operation == UPDATE && desired.isEmpty()) {
            dao.remove(type, localId)
        } else {
            dao.put(MutationEntity(
                type, localId, remoteId, operation, baseline.encode().toString(),
                desired.encode().toString(),
                revision = (prior?.revision ?: 0) + 1,
                flight = prior?.flight,
                state = prior?.state?.takeIf { prior.flight != null } ?: MutationState.READY,
                error = prior?.error?.takeIf { prior.flight != null },
                remote = prior?.remote?.takeIf { prior.flight != null },
            ))
        }
    }

    suspend fun delete(type: MutationType, localId: Int): DeleteResult = localWrite {
        val item = model(type).snapshot(localId) ?: return@localWrite DeleteResult.NotFound
        val prior = dao.get(type, localId)
        if (prior?.operation == DELETE) return@localWrite DeleteResult.Deleted
        if (references.inUse(type, localId)) return@localWrite DeleteResult.InUse
        if (item.remoteId == null && prior?.flight == null) {
            remove(type, localId)
        } else {
            val baseline = prior?.baseline ?: item.model.filterKeys { it != "id" }.encode().toString()
            dao.put(MutationEntity(
                type, localId, item.remoteId, DELETE, baseline, "{}", flight = prior?.flight,
                state = prior?.state?.takeIf { prior.flight != null } ?: MutationState.READY,
                error = prior?.error?.takeIf { prior.flight != null },
                remote = prior?.remote?.takeIf { prior.flight != null },
                revision = (prior?.revision ?: 0) + 1,
            ))
        }
        DeleteResult.Deleted
    }

    internal suspend fun ingest(type: MutationType, observed: JsonObject, scope: MutationScope? = null): Int? {
        val active = scope ?: captureScope() ?: return null
        return reconcileScope(active) { ingestObservation(type, observed) }
    }

    suspend fun remoteGone(type: MutationType, remoteId: Int, scope: MutationScope) {
        reconcileScope(scope) {
            val localId = model(type).localId(remoteId) ?: return@reconcileScope
            val pending = dao.get(type, localId)
            if (pending?.flight != null) return@reconcileScope
            when {
                model(type).deleteWins || pending?.operation == DELETE || pending == null ->
                    if (!references.inUse(type, localId)) remove(type, localId)
                else -> dao.put(pending.copy(state = MutationState.CONFLICT, error = "remote_missing"))
            }
        }
    }

    private suspend fun ingestObservation(type: MutationType, observed: JsonObject): Int? {
        val remoteId = observed["id"].referenceId() ?: return null
        val localId = model(type).localId(remoteId)
        val pending = if (localId != null) dao.get(type, localId) else dao.byRemoteId(type, remoteId)
        if (pending?.operation == DELETE) return localId
        if (pending?.flight != null) return localId
        val adapter = model(type)
        val normalized = adapter.localize(observed, ::localReferenceId)
        if (pending == null) {
            val id = adapter.write(localId, remoteId, normalized) ?: return null
            return id
        }
        reconcile(pending, normalized)
        return localId
    }

    private suspend fun localReferenceId(type: MutationType, remoteId: Int, embedded: JsonObject?): Int? {
        val localId = if (embedded != null) ingestObservation(type, embedded) else model(type).localId(remoteId)
        return localId?.takeUnless { isDeleted(type, it) }
    }

    private suspend fun remoteReference(type: MutationType, localId: Int): RemoteReference? {
        val record = model(type).snapshot(localId) ?: return null
        if (isDeleted(type, localId)) return null
        val remoteId = record.remoteId ?: return null
        val name = dao.get(type, localId)?.let { fieldsFromJson(it.baseline)["name"].textValue() } ?: (record.model["name"]?.value as? String)
        return RemoteReference(remoteId, name)
    }

    private suspend fun remove(type: MutationType, id: Int) {
        model(type).remove(id)
        dao.remove(type, id)
    }

    /** Merge a fresh observation into the local row and return the fields still ready to send. */
    private suspend fun reconcile(row: MutationEntity, observed: Assignments): Pair<MutationEntity, Assignments>? {
        val adapter = model(row.type)
        val baseline = adapter.stored(row.baseline)
        val previous = row.remote?.let(adapter::stored).orEmpty()
        val result = adapter.merge(baseline, row.assignments(adapter), observed, previous)
        applyObservation(row, observed, result.held + result.desired)
        if (result.desired.isEmpty()) {
            dao.remove(row.type, row.localId)
            return null
        }

        val conflicted = result.conflicts.isNotEmpty()
        val next = row.copy(
            baseline = result.baseline.encode().toString(),
            desired = result.desired.encode().toString(),
            state = when {
                conflicted -> MutationState.CONFLICT
                row.state == MutationState.CONFLICT -> MutationState.READY
                else -> row.state
            },
            remote = if (conflicted) (previous + observed).encode().toString() else null,
            flight = null,
        )
        dao.put(next)
        return if (conflicted) null else next to result.patch
    }

    private suspend fun applyObservation(
        row: MutationEntity,
        observed: Assignments,
        local: Assignments = emptyAssignments,
    ) {
        val adapter = model(row.type)
        check(adapter.write(row.localId, requireNotNull(row.remoteId), observed + local) == row.localId)
    }

    private val errors = kotlinx.coroutines.flow.MutableSharedFlow<TandoorRequestsError>(extraBufferCapacity = 1)
    internal val requestErrors: kotlinx.coroutines.flow.SharedFlow<TandoorRequestsError> = errors
    internal val issues = dao.issues()

    internal suspend fun reviewValues(issue: MutationEntity): Pair<JsonObject, JsonObject> {
        val adapter = model(issue.type)
        val local = adapter.snapshot(issue.localId)?.model.orEmpty()
        val observation = issue.remote?.let(::fieldsFromJson).orEmpty()
        val canonical = if (issue.error == "create_identity_collision") observation["id"].referenceId()?.let { adapter.localId(it) } else null
        val remote = canonical?.let { adapter.snapshot(it)?.model?.encode() } ?: observation
        val keys = issue.assignments(adapter).keys + setOf("name", "food", "amount", "unit", "checked")
        return local.select(keys).encode() to JsonObject(remote.filterKeys { it in keys })
    }

    internal suspend fun resolve(issue: MutationEntity, keepLocal: Boolean) = localWrite {
        if (dao.get(issue.type, issue.localId) != issue) return@localWrite
        val adapter = model(issue.type)
        val evidence = issue.remote?.let(::fieldsFromJson) ?: JsonObject(emptyMap())
        val remote = adapter.fields(evidence)
        val baseline = adapter.stored(issue.baseline)
        val desired = issue.assignments(adapter)
        when {
            issue.state == MutationState.UNCERTAIN_CREATE || issue.state == MutationState.ERROR -> {
                if (keepLocal && issue.operation == DELETE && issue.remoteId == null) {
                    remove(issue.type, issue.localId)
                    return@localWrite
                }
                if (keepLocal) dao.put(issue.copy(state = MutationState.READY, retryAt = 0,
                    error = null, flight = null, revision = issue.revision + 1))
            }
            issue.error == "create_identity_collision" -> {
                val id = evidence["id"].referenceId() ?: return@localWrite
                val canonical = adapter.owners(id).singleOrNull() ?: return@localWrite
                val target = dao.get(issue.type, canonical)
                if (target?.revision?.toString() != evidence["_canonical_revision"].textValue()) {
                    recordAliasConflict(issue, evidence, target)
                    return@localWrite
                }
                val sent = issue.flight?.let { completeJson.decodeFromString<DispatchedMutation>(it) } ?: return@localWrite
                if (reconcileAlias(issue, canonical, id, sent, evidence, keepLocal)) pullGeneration++
            }
            issue.error == "multiple_identity_owners" -> return@localWrite
            issue.error == "remote_missing" -> {
                if (keepLocal || references.inUse(issue.type, issue.localId)) return@localWrite
                remove(issue.type, issue.localId)
            }
            issue.operation == DELETE -> {
                if (keepLocal) {
                    if (references.inUse(issue.type, issue.localId) ||
                        requireNotNull(issue.remoteId).let { adapter.owners(it) }.size > 1
                    ) return@localWrite
                    dao.put(issue.copy(baseline = (baseline + remote).encode().toString(),
                    state = MutationState.READY, error = null, remote = null, revision = issue.revision + 1))
                } else {
                    applyObservation(issue, remote)
                    dao.remove(issue.type, issue.localId)
                }
            }
            else -> {
                val conflicts = adapter.merge(baseline, desired, remote, remote).conflicts
                val remaining = if (keepLocal) desired else desired - conflicts
                val coupled = if (keepLocal && issue.type == MutationType.SHOPPING &&
                    conflicts.any { it == "amount" || it == "unit" }) baseline.select(setOf("amount","unit") - remaining.keys) else emptyAssignments
                val chosen = coupled + remaining
                applyObservation(issue, remote, chosen)
                if (chosen.isEmpty()) dao.remove(issue.type, issue.localId)
                else dao.put(issue.copy(baseline = (baseline + remote).encode().toString(),
                    desired = chosen.encode().toString(), state = MutationState.READY, error = null,
                    remote = null, flight = null, revision = issue.revision + 1))
            }
        }
    }

    internal suspend fun link(issue: MutationEntity, remoteId: Int): Boolean = sessionLock.withLock {
        val active = captureScope() ?: return@withLock false
        val connection = client() ?: return@withLock false
        val remote = issue.type.route(connection).fetch(remoteId) ?: return@withLock false
        if (remote["id"].referenceId() != remoteId) return@withLock false
        scopedWrite(active) {
            if (issue.state != MutationState.UNCERTAIN_CREATE || dao.get(issue.type, issue.localId) != issue) return@scopedWrite false
            val sent = issue.flight?.let { completeJson.decodeFromString<DispatchedMutation>(it) } ?: return@scopedWrite false
            if (sent.operation != CREATE) return@scopedWrite false
            acknowledge(issue, sent, remote)
        }.also { wake() } == true
    }

    suspend fun sync() {
        try {
            runPass()
        } finally {
            wake()
        }
    }

    private suspend fun runPass(): Boolean = worker.withLock {
        val active = captureScope() ?: return@withLock false
        var page = scopedWrite(active) { dao.ready(now()) } ?: return@withLock false
        if (page.isEmpty()) return@withLock true
        val connection = client() ?: return@withLock false
        var progress = false
        while (page.isNotEmpty()) {
            for (candidate in page) {
                if (sessionLock.withLock { process(active, connection, candidate) }) progress = true
            }
            val last = page.last()
            page = scopedWrite(active) { dao.ready(now(), last.type.name, last.localId) } ?: return@withLock false
            if (page.isEmpty() && progress) {
                progress = false
                page = scopedWrite(active) { dao.ready(now()) } ?: return@withLock false
            }
        }
        true
    }

    private suspend fun process(
        active: MutationScope,
        client: TandoorClient,
        row: MutationEntity,
    ): Boolean {
        if (scopedWrite(active) { true } != true) return false
        val (stored, previous) = try {
            val stored = row.flight?.let(::fieldsFromJson)
            stored to stored?.let { completeJson.decodeFromJsonElement<DispatchedMutation>(it) }
        } catch (_: IllegalArgumentException) {
            scopedWrite(active) { dao.get(row.type, row.localId)?.takeIf { it.flight == row.flight }?.let { dao.put(it.copy(state = MutationState.ERROR, error = "unreadable_flight")) } }
            return false
        }
        if (previous?.operation == CREATE) {
            scopedWrite(active) { dao.get(row.type, row.localId)?.takeIf { it.flight == row.flight }?.let { dao.put(it.copy(state = MutationState.UNCERTAIN_CREATE, error = "create_outcome_unknown")) } }
            return false
        }

        val route = row.type.route(client)
        var sending = false
        return try {
            val observation = row.remoteId?.let { route.fetch(it) }
            val attempt = scopedWrite(active) {
                if (dao.get(row.type, row.localId) != row) return@scopedWrite null
                prepare(row, observation, previous, stored, client.container.serverSettings?.version)
            } ?: return false
            sending = true
            val raw = when (attempt.dispatched.operation) {
                CREATE -> route.create(attempt.payload)
                UPDATE -> route.update(requireNotNull(row.remoteId), attempt.payload)
                DELETE -> {
                    route.remove(requireNotNull(row.remoteId))
                    null
                }
            }
            scopedWrite(active) {
                val claimed = dao.get(row.type, row.localId) ?: return@scopedWrite false
                if (claimed.flight != completeJson.encodeToString(attempt.dispatched)) return@scopedWrite false
                acknowledge(claimed, attempt.dispatched, raw)
            } == true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            scopedWrite(active) {
                dao.get(row.type, row.localId)?.takeIf { sending || it == row }?.let { recordFailure(it, error, sending) }
            }
            false
        }
    }

    private suspend fun prepare(
        row: MutationEntity,
        observation: JsonObject?,
        previous: DispatchedMutation?,
        stored: JsonObject?,
        serverVersion: String?,
    ): PendingRequest? {
        val adapter = model(row.type)
        if (row.remoteId != null && adapter.owners(row.remoteId).size > 1) {
            dao.put(row.copy(state = MutationState.CONFLICT, error = "multiple_identity_owners"))
            return null
        }
        if (row.remoteId != null && observation == null) {
            if (adapter.deleteWins || row.operation == DELETE && !references.inUse(row.type, row.localId)) {
                remove(row.type, row.localId)
                pullGeneration++
                return null
            }
            dao.put(row.copy(state = MutationState.CONFLICT, error = "remote_missing", flight = null))
            return null
        }
        require(observation?.get("id").referenceId()?.let { it == row.remoteId } != false)
        val observed = observation?.let { adapter.localize(it, ::localReferenceId) }.orEmpty()
        var pending = row
        if (previous?.operation == UPDATE) {
            if (!observed.keys.containsAll(previous.intended.keys)) {
                retryLater(row, "observation_incomplete")
                return null
            }
            val intended = adapter.fields(previous.intended)
            val original = adapter.fields(previous.observed)
            val expected = previous.expected?.let(adapter::fields) ?: adapter.recoverExpected(requireNotNull(stored), intended)
            val confirmed = intended.filter { (field, value) ->
                equivalent(value, observed[field]) ||
                    (!equivalent(original[field], observed[field]) &&
                        equivalent(expected[field], observed[field]))
            }
            if (confirmed.isNotEmpty()) pullGeneration++
            pending = advance(row, confirmed, observed, original) ?: return null
        }
        val fields = when (pending.operation) {
            CREATE -> {
                val model = requireNotNull(adapter.snapshot(pending.localId)).model
                adapter.createFields(model, pending.assignments(adapter).keys)
            }
            UPDATE -> {
                val (merged, patch) = reconcile(pending, observed) ?: return null
                pending = merged
                patch
            }
            DELETE -> {
                val baseline = adapter.stored(pending.baseline)
                val changed = observed.any { (field, value) ->
                    field in baseline && !equivalent(baseline[field], value)
                }
                if (references.inUse(pending.type, pending.localId) ||
                    changed && previous == null && !adapter.deleteWins
                ) {
                    dao.put(pending.copy(state = MutationState.CONFLICT, error = "delete_conflict",
                        remote = observed.encode().toString()))
                    return null
                }
                emptyAssignments
            }
        }
        val wire = if (pending.operation == UPDATE) adapter.updateFields(fields, observed) else fields
        if (wire == null || pending.operation == UPDATE && fields.isEmpty()) {
            retryLater(pending, "observation_incomplete")
            return null
        }
        val payload = adapter.payload(wire, pending.operation == CREATE, ::remoteReference)
        if (payload == null) {
            dao.put(pending.copy(state = MutationState.WAITING, error = "reference_pending", flight = null))
            return null
        }
        val expected = adapter.expectedResponse(serverVersion, fields).takeUnless { it == fields }
        val dispatched = DispatchedMutation(
            pending.operation, observed.select(fields.keys).encode(), fields.encode(),
            expected?.encode(), pending.revision,
        )
        dao.put(pending.copy(flight = completeJson.encodeToString(dispatched)))
        return PendingRequest(dispatched, payload)
    }

    private suspend fun acknowledge(
        row: MutationEntity,
        attempt: DispatchedMutation,
        observation: JsonObject?,
    ): Boolean {
        if (attempt.operation == DELETE) {
            remove(row.type, row.localId)
        } else {
            val adapter = model(row.type)
            val remoteId = row.remoteId ?: observation?.get("id").referenceId()
            val owners = remoteId?.let { adapter.owners(it) }.orEmpty()
            if (owners.size > 1) {
                dao.put(row.copy(state = MutationState.CONFLICT, error = "multiple_identity_owners",
                    remote = observation?.toString(), revision = row.revision + 1))
                return false
            }
            val existing = owners.singleOrNull()
            if (remoteId == null) {
                dao.put(row.copy(state = MutationState.UNCERTAIN_CREATE, error = "missing_create_identity"))
                return false
            }
            if (existing != null && existing != row.localId) {
                if (attempt.operation == CREATE && observation != null &&
                    reconcileAlias(row, existing, remoteId, attempt, observation)) {
                    pullGeneration++
                    return true
                }
                recordAliasConflict(row, requireNotNull(observation), dao.get(row.type, existing))
                return false
            }
            require(observation?.get("id").referenceId()?.let { it == remoteId } != false)
            val observed = observation?.let { adapter.localize(it, ::localReferenceId) }.orEmpty()
            val intended = adapter.fields(attempt.intended)
            if (attempt.operation == UPDATE && !observed.keys.containsAll(intended.keys)) {
                retryLater(row, "observation_incomplete")
                return false
            }
            advance(row.copy(remoteId = remoteId), intended, intended + observed)
        }
        pullGeneration++
        return true
    }

    private suspend fun recordAliasConflict(source: MutationEntity, response: JsonObject, target: MutationEntity?) {
        val evidence = response.toMutableMap()
        evidence.remove("_canonical_revision")
        if (target != null) evidence["_canonical_revision"] = kotlinx.serialization.json.JsonPrimitive(target.revision)
        dao.put(source.copy(state = MutationState.CONFLICT, error = "create_identity_collision",
            remote = JsonObject(evidence).toString(), revision = source.revision + 1))
    }

    /** The POST identified an existing remote owner. Called inside the acknowledgement transaction. */
    private suspend fun reconcileAlias(
        source: MutationEntity, canonical: Int, remoteId: Int, sent: DispatchedMutation, response: JsonObject, preferSource: Boolean? = null,
    ): Boolean {
        val adapter = model(source.type)
        if (source.operation == DELETE && preferSource == null) return false
        val target = dao.get(source.type, canonical)
        if (target != null && (target.operation != UPDATE || target.flight != null ||
                target.state == MutationState.CONFLICT)) return false
        val targetEdits = target?.assignments(adapter).orEmpty()
        val observed = adapter.localize(response, ::localReferenceId)
        val intended = adapter.fields(sent.intended)
        val newerEdits = source.assignments(adapter).filter { (key, value) ->
            !equivalent(value, intended[key]) ||
                (key in observed && !equivalent(value, observed[key]))
        }
        val competing = newerEdits.keys.filter { key ->
            key in targetEdits && !equivalent(newerEdits[key], targetEdits[key])
        }
        if (competing.isNotEmpty() && preferSource == null) return false
        val accepted = if (preferSource == false) newerEdits - competing.toSet() else newerEdits

        val dependents = dao.pendingRows().filter { it.type != source.type }
        val rewrites = mutableListOf<MutationEntity>()
        for (dependent in dependents) {
            val mapping = model(dependent.type)
            fun redirect(fields: Assignments) = mapping.redirect(fields, source.type, source.localId, canonical)
            val edits = dependent.assignments(mapping)
            val baseline = mapping.stored(dependent.baseline)
            val evidence = dependent.remote?.let(::fieldsFromJson)
            val remote = evidence?.let(mapping::fields)
            if (redirect(edits) == edits && redirect(baseline) == baseline &&
                (remote == null || redirect(remote) == remote)
            ) continue
            if (dependent.flight != null) return false
            rewrites += dependent.copy(desired = redirect(edits).encode().toString(), baseline = redirect(baseline).encode().toString(),
                remote = if (remote != null && evidence != null)
                    JsonObject(evidence + redirect(remote).encode()).toString() else dependent.remote,
                revision = dependent.revision + 1,
            )
        }
        rewrites.forEach { dao.put(it) }
        references.redirect(source.type, source.localId, canonical)
        if (target != null) reconcile(target, observed)
        else check(adapter.write(canonical, remoteId, observed) == canonical)
        if (accepted.isNotEmpty()) {
            val before = requireNotNull(adapter.snapshot(canonical)).model
            val edits = accepted.filter { (field, value) -> !equivalent(before[field], value) }
            if (edits.isNotEmpty()) {
                val pending = dao.get(source.type, canonical)
                check(adapter.write(canonical, remoteId, edits) == canonical)
                recordEdit(adapter, canonical, remoteId, pending, before, edits)
            }
        }
        if (source.operation == DELETE && preferSource == true) {
            val current = dao.get(source.type, canonical)
            val visible = requireNotNull(adapter.snapshot(canonical)).model
            dao.put(MutationEntity(
                source.type, canonical, remoteId, DELETE, (visible + observed).encode().toString(), "{}",
                revision = (current?.revision ?: 0) + 1,
            ))
        }
        remove(source.type, source.localId)
        return true
    }

    /** Clear only the assignments covered by a response, including older stored attempts. */
    private suspend fun advance(
        row: MutationEntity,
        completed: Assignments,
        observed: Assignments,
        beforeSend: Assignments = emptyAssignments,
    ): MutationEntity? {
        val adapter = model(row.type)
        val remaining = row.assignments(adapter).filter { (field, value) ->
            !equivalent(value, completed[field])
        }
        val baseline = adapter.stored(row.baseline) + beforeSend +
            if (row.operation == CREATE) observed else observed.select(completed.keys)
        val held = if (remaining.isEmpty()) emptyAssignments
            else adapter.merge(baseline, remaining, observed, emptyAssignments).held
        applyObservation(row, observed, held + remaining)
        if (remaining.isEmpty() && row.operation != DELETE) {
            dao.remove(row.type, row.localId)
            return null
        }
        val next = row.copy(
            operation = if (row.operation == DELETE) DELETE else UPDATE,
            baseline = baseline.encode().toString(),
            desired = remaining.encode().toString(),
            state = MutationState.READY,
            retryAt = 0,
            failures = 0,
            error = null,
            remote = null,
            flight = null,
        )
        dao.put(next)
        return next
    }

    private suspend fun recordFailure(row: MutationEntity, failure: Exception, sending: Boolean) {
        val response = (failure as? TandoorRequestsError)?.response
        val status = response?.status?.value
        if (failure is TandoorRequestsError && status != null && status >= 500) errors.tryEmit(failure)
        Logger.w(tag = "MutationQueue") {
            "Could not synchronize ${row.type} ${row.localId} (${status ?: failure::class.simpleName})"
        }
        val beforeSend = generateSequence(failure as Throwable) { it.cause }.any {
            it::class.simpleName in setOf("UnknownHostException", "UnresolvedAddressException", "ConnectException", "ConnectTimeoutException")
        }
        val definitive = status != null && status in 400..499 && status != 408 || beforeSend
        val next = if (sending && definitive) row.copy(flight = null) else row
        when {
            sending && row.remoteId == null && row.operation == DELETE && definitive ->
                remove(row.type, row.localId)
            sending && row.remoteId == null && !definitive ->
                dao.put(row.copy(state = MutationState.UNCERTAIN_CREATE, error = "create_outcome_unknown"))
            status == null || status == 401 || status == 408 || status == 429 || status >= 500 ->
                retryLater(next, "retry", response?.headers?.get("Retry-After")?.toLongOrNull()?.coerceIn(0, 86_400))
            else -> dao.put(next.copy(state = MutationState.ERROR, error = "http_$status"))
        }
    }

    private suspend fun retryLater(row: MutationEntity, reason: String, retryAfter: Long? = null) {
        val failures = (row.failures + 1).coerceAtMost(16)
        dao.put(row.copy(
            state = MutationState.RETRY,
            failures = failures,
            retryAt = now() + maxOf(retryDelay(failures), (retryAfter ?: 0) * 1000),
            error = reason,
        ))
    }

    private fun retryDelay(failures: Int): Long {
        val backoff = (500L shl failures).coerceAtMost(5 * 60_000L)
        return backoff + Random.nextLong(backoff / 4)
    }

    private class QueueAccess(val queue: MutationQueue, val inTransaction: Boolean = false) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<QueueAccess>
    }

    private class ScopeChanged : IllegalStateException("Mutation scope changed")
}
