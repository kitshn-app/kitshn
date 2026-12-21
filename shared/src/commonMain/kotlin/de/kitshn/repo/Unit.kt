package de.kitshn.repo

import de.kitshn.sync.MutationQueue
import de.kitshn.sync.MutationType
import de.kitshn.AppDatabase
import de.kitshn.api.tandoor.model.TandoorUnit
import de.kitshn.db.entity.UnitEntity
import de.kitshn.db.entity.toModel
import de.kitshn.session.TandoorSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days

class UnitRepo(
    db: AppDatabase,
    private val session: TandoorSession,
    private val mutations: MutationQueue,
    private val scope: CoroutineScope,
    periodicInterval: Duration? = null,
) : SyncableRepo(db.repoMetaDao(), periodicInterval, reconcileInterval = 7.days) {
    override val repoMetaName: String = "unit"
    override val reconcileCapabilities = emptySet<ReconcileCapability>()

    private val _units = MutableStateFlow<List<TandoorUnit>>(emptyList())
    val units = _units.asStateFlow()

    private val dao = db.unitDao()

    init {
        datasetSize = DatasetSize.FEW

        scope.launch {
            dao.getAllAsFlow().collect { entities ->
                _units.value = entities.map { it.toModel() }
            }
        }
    }

    fun search(query: String): Flow<List<TandoorUnit>> {
        if (query.isBlank()) return flowOf(emptyList())
        return _units.map { rankSearch(it, query) }
    }

    suspend fun findOrCreate(name: String): TandoorUnit {
        val trimmed = validatedDefinitionName(name)
        return mutations.create(mutations.unit, findExisting = { dao.findDefinition(trimmed)?.localId }) {
            dao.insert(UnitEntity(name = trimmed))
        }
    }

    suspend fun delete(localId: Int): DeleteResult {
        return mutations.delete(MutationType.UNIT, localId)
    }


    override suspend fun performFullReconcile(): ReconcileResult? {
        return pullCollection(mutations, session, MutationType.UNIT, knownIds = dao::mappedRemoteIds)
    }

    override suspend fun syncItem(localId: Int) {
        dao.remoteIdByLocalId(localId)?.let { pullOne(mutations, session, MutationType.UNIT, it) }
    }

    private fun rankSearch(
        units: List<TandoorUnit>,
        query: String,
    ): List<TandoorUnit> {
        val q = query.lowercase()
        return units
            .mapNotNull { unit ->
                val name = unit.name.lowercase()
                val plural = unit.plural_name?.lowercase() ?: ""
                val rank = when {
                    name == q || plural == q -> 0
                    name.startsWith(q) || plural.startsWith(q) -> 1
                    name.contains(q) || plural.contains(q) -> 2
                    else -> return@mapNotNull null
                }
                rank to unit
            }
            .sortedWith(compareBy({ it.first }, { it.second.name.length }, { it.second.name }))
            .map { it.second }
    }
}
