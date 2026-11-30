package de.kitshn.repo

import co.touchlab.kermit.Logger
import de.kitshn.sync.MutationQueue
import de.kitshn.sync.MutationType
import de.kitshn.AppDatabase
import de.kitshn.api.tandoor.TandoorRequestsError
import de.kitshn.api.tandoor.model.TandoorFood
import de.kitshn.api.tandoor.model.shopping.TandoorSupermarketCategory
import de.kitshn.db.entity.FoodEntity
import de.kitshn.db.entity.FoodWithRelations
import de.kitshn.db.entity.toModel
import de.kitshn.db.toNormString
import de.kitshn.session.TandoorSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

private const val MEMORY_THRESHOLD = 2000
private const val MANY_THRESHOLD = 500
private const val SEARCH_DEBOUNCE_MS = 300L

@OptIn(kotlinx.coroutines.FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodRepo(
    db: AppDatabase,
    private val session: TandoorSession,
    private val mutations: MutationQueue,
    private val scope: CoroutineScope,
    periodicInterval: Duration? = null,
) : SyncableRepo(db.repoMetaDao(), periodicInterval) {
    override val repoMetaName: String = "food"
    override val reconcileCapabilities = setOf(ReconcileCapability.Bucketed)

    private val dao = db.foodDao()

    // there can be many foods in -> fallback to just db just in case
    private val cache = MutableStateFlow<List<FoodWithRelations>?>(null)

    private val searchQuery = MutableStateFlow("")

    init {
        scope.launch { observeLocalChanges() }
        scope.launch { hydrateFromSearchQueries() }
    }

    fun observe(): Flow<List<TandoorFood>> =
        if (cache.value != null)
            cache.map { it?.map(FoodWithRelations::toModel) ?: emptyList() }
        else
            dao.getAllWithRelations().map { it.map(FoodWithRelations::toModel) }

    fun search(query: String): Flow<List<TandoorFood>> {
        if (query.isBlank()) return flowOf(emptyList())
        searchQuery.value = query
        return if (cache.value != null)
            cache.map {
                it?.let { rankSearch(it, query).map(FoodWithRelations::toModel) } ?: emptyList()
            }
        else
            dao.searchWithRelations(query)
                .map { it.map(FoodWithRelations::toModel) }
    }

    private suspend fun hydrateFromSearchQueries() {
        searchQuery
            .debounce(SEARCH_DEBOUNCE_MS.milliseconds)
            .distinctUntilChanged()
            .filter { it.length >= 2 }
            .collectLatest { query ->
                try {
                    pullCollection(mutations, session, MutationType.FOOD, query = query, page = 1, size = 20)
                } catch (e: TandoorRequestsError) {
                    logSyncFailure(e, "search")
                }
            }
    }

    private fun rankSearch(
        foods: List<FoodWithRelations>,
        query: String,
    ): List<FoodWithRelations> {
        val q = query.toNormString()
        return foods
            .mapNotNull { row ->
                val name = row.food.norm_name
                val plural = row.food.plural_name?.toNormString() ?: ""
                val rank = when {
                    name == q || plural == q -> 0
                    name.startsWith(q) || plural.startsWith(q) -> 1
                    name.contains(q) || plural.contains(q) -> 2
                    else -> return@mapNotNull null
                }
                rank to row
            }
            .sortedWith(
                compareBy(
                    { it.first },
                    { it.second.food.name.length },
                    { it.second.food.name })
            )
            .map { it.second }
    }

    suspend fun findOrCreate(name: String): TandoorFood {
        val trimmed = validatedDefinitionName(name)
        return mutations.create(mutations.food, findExisting = { dao.findDefinition(trimmed)?.localId }) {
            dao.insert(FoodEntity(name = trimmed))
        }
    }

    suspend fun delete(localId: Int): DeleteResult {
        return mutations.delete(MutationType.FOOD, localId)
    }

    suspend fun updateSupermarketCategory(
        id: Int,
        category: TandoorSupermarketCategory?,
    ): TandoorFood? {
        return mutations.edit(mutations.food, id) { food ->
            if (category != null && category.id == null) throw LocalEditException(LocalEditIssue.MISSING_REFERENCE)
            food.copy(supermarket_category = category)
        }
    }

    suspend fun remoteIdByName(name: String): Int? = dao.remoteIdByName(name)

    override suspend fun performFullReconcile(): ReconcileResult? {
        return pullCollection(mutations, session, MutationType.FOOD, knownIds = dao::mappedRemoteIds)
    }

    override suspend fun performBucketReconcile(
        strategy: ReconcileStrategy.Bucketed,
        cursorPage: Int,
    ): ReconcileResult? {
        return pullCollection(mutations, session, MutationType.FOOD, page = cursorPage, size = strategy.pageSize)
    }

    suspend fun syncItem(remoteId: Int, force: Boolean = false) = pauseSync {
        if (!force && withinItemSyncInterval(remoteId)) return@pauseSync
        if (session.client == null) return@pauseSync
        try {
            pullOne(mutations, session, MutationType.FOOD, remoteId)
        } catch (e: TandoorRequestsError) {
            Logger.e(e, tag = repoTag) { "Failed to sync food remoteId=$remoteId" }
        }
    }

    private suspend fun observeLocalChanges() {
        dao.getAllWithRelations().collect { rows ->
            cache.value = rows.takeIf { it.size < MEMORY_THRESHOLD }
            if (rows.size > MANY_THRESHOLD) datasetSize = DatasetSize.MANY
        }
    }
}
