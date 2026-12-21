package de.kitshn.repo

import de.kitshn.sync.MutationQueue
import de.kitshn.sync.MutationType
import de.kitshn.AppDatabase
import de.kitshn.api.tandoor.model.shopping.TandoorSupermarketCategory
import de.kitshn.db.entity.SupermarketCategoryEntity
import de.kitshn.db.entity.toModel
import de.kitshn.session.TandoorSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days

class SupermarketCategoryRepo(
    db: AppDatabase,
    private val session: TandoorSession,
    private val mutations: MutationQueue,
    private val scope: CoroutineScope,
    periodicInterval: Duration? = null,
) : SyncableRepo(db.repoMetaDao(), periodicInterval, reconcileInterval = 7.days) {
    override val repoMetaName: String = "supermarket_category"
    override val reconcileCapabilities = emptySet<ReconcileCapability>()

    private val _categories = MutableStateFlow<List<TandoorSupermarketCategory>>(emptyList())
    val categories = _categories.asStateFlow()

    private val dao = db.supermarketCategoryDao()

    init {
        datasetSize = DatasetSize.FEW

        scope.launch {
            dao.getAllAsFlow().collect { entity ->
                _categories.value = entity.map { it.toModel() }
            }
        }
    }

    suspend fun localIdByRemoteId(remoteId: Int): Int? = dao.localIdByRemoteId(remoteId)

    suspend fun create(name: String): TandoorSupermarketCategory {
        val trimmed = validatedDefinitionName(name)
        return mutations.create(mutations.category, findExisting = { dao.findDefinition(trimmed)?.localId }) {
            dao.insert(SupermarketCategoryEntity(name = trimmed))
        }
    }

    suspend fun delete(localId: Int) {
        mutations.delete(MutationType.CATEGORY, localId)
    }

    override suspend fun performFullReconcile(): ReconcileResult? {
        return pullCollection(mutations, session, MutationType.CATEGORY, knownIds = dao::mappedRemoteIds)
    }

    override suspend fun syncItem(localId: Int) {
        dao.remoteIdByLocalId(localId)?.let { pullOne(mutations, session, MutationType.CATEGORY, it) }
    }
}
