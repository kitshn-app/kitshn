package de.kitshn.repo

import de.kitshn.sync.MutationQueue
import de.kitshn.sync.MutationType
import de.kitshn.AppDatabase
import de.kitshn.api.tandoor.model.shopping.TandoorShoppingList
import de.kitshn.api.tandoor.model.shopping.TandoorShoppingListEntry
import de.kitshn.api.tandoor.model.shopping.TandoorShoppingListEntryCreatedBy
import de.kitshn.db.entity.ShoppingItemEntity
import de.kitshn.db.entity.toModel
import de.kitshn.session.TandoorSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val OFFLINE_CREATED_BY = TandoorShoppingListEntryCreatedBy(
    id = 0, username = "", display_name = "",
)

data class TandoorShoppingListEntryCreationRequest(
    val foodName: String,
    val amount: Double,
    val unitName: String? = null,
    val shoppingLists: List<TandoorShoppingList> = listOf(),
    val mealPlanId: Int? = null,
    val listRecipeId: Long? = null,
    val order: Long? = null,
    val checked: Boolean = false,
)

class ShoppingRepo(
    db: AppDatabase,
    private val unitRepo: UnitRepo,
    private val foodRepo: FoodRepo,
    private val session: TandoorSession,
    private val mutations: MutationQueue,
    periodicInterval: Duration? = null,
) : SyncableRepo(
    repoMetaDao = db.repoMetaDao(),
    periodicInterval = periodicInterval,
    reconcileInterval = 10.seconds,
) {
    override val repoMetaName: String = "shopping"
    override val reconcileCapabilities = emptySet<ReconcileCapability>()

    init { datasetSize = DatasetSize.FEW }

    private val dao = db.shoppingDao()
    private val lists = db.shoppingListDao()

    fun observe(): Flow<List<TandoorShoppingListEntry>> =
        dao.getAllAsFlow().map { entries -> entries.mapNotNull { it.toModel() } }

    override suspend fun syncPendingBefore() = mutations.sync()

    override suspend fun performInteractiveReconcile(): ReconcileResult? {
        syncPendingBefore()
        return performFullReconcile()
    }

    override suspend fun performFullReconcile(): ReconcileResult? {
        return pullCollection(mutations, session, MutationType.SHOPPING, knownIds = dao::mappedRemoteIds, hideMissing = dao::hideFromCollection)
    }

    suspend fun create(
        data: TandoorShoppingListEntryCreationRequest
    ): TandoorShoppingListEntry? {
        return mutations.localWrite { insertItem(data) }
    }

    private suspend fun insertItem(data: TandoorShoppingListEntryCreationRequest): TandoorShoppingListEntry {
        val amount = validatedShoppingAmount(data.amount)
        if (data.shoppingLists.isNotEmpty()) {
            val selected = data.shoppingLists.map { it.id }.distinct()
            if (selected.chunked(400).any { lists.countKnown(it) != it.size }) throw LocalEditException(LocalEditIssue.MISSING_REFERENCE)
        }
        val foodId = foodRepo.findOrCreate(data.foodName).id
        val unitId = data.unitName?.takeIf { it.isNotBlank() }?.let { unitRepo.findOrCreate(it).id }
        return mutations.create(mutations.shopping) {
            dao.insertReturningId(
                ShoppingItemEntity(
                    list_recipe = data.listRecipeId,
                    shopping_lists = data.shoppingLists,
                    food_id = foodId,
                    unit_id = unitId,
                    amount = amount,
                    order = data.order ?: 0L,
                    checked = data.checked,
                    created_by = OFFLINE_CREATED_BY,
                    meal_plan_id = data.mealPlanId,
                )
            )
        }
    }

    suspend fun createBulk(entries: List<TandoorShoppingListEntryCreationRequest>) {
        mutations.localWrite { entries.forEach { insertItem(it) } }
    }

    /** Allows `null` to clear amount (sets it to 0) */
    suspend fun updateAmount(entryId: Int, amount: Double?): TandoorShoppingListEntry? {
        val value = validatedShoppingAmount(amount)
        return mutations.edit(mutations.shopping, entryId) { it.copy(amount = value) }
    }

    /** Allows `null` to clear the unit */
    suspend fun updateUnit(entryId: Int, unitName: String?): TandoorShoppingListEntry? {
        return mutations.edit(mutations.shopping, entryId) { entry ->
            val unit = unitName?.takeIf { it.isNotBlank() }?.let { unitRepo.findOrCreate(it) }
            entry.copy(unit = unit)
        }
    }

    suspend fun toggleCheck(entryId: Int, checked: Boolean) =
        toggleCheckBulk(listOf(entryId), checked)

    suspend fun toggleCheckBulk(entryIds: Collection<Int>, checked: Boolean) {
        if (entryIds.isEmpty()) return
        return mutations.localWrite {
            for (id in entryIds.distinct()) {
                mutations.edit(mutations.shopping, id) { it.copy(_checked = checked) }
            }
        }
    }

    suspend fun delete(entryId: Int) = deleteBulk(listOf(entryId))

    suspend fun deleteBulk(entryIds: List<Int>) {
        if (entryIds.isEmpty()) return
        return mutations.localWrite {
            entryIds.distinct().forEach { mutations.delete(MutationType.SHOPPING, it) }
        }
    }

    suspend fun deleteAll(onlyChecked: Boolean = false) {
        val ids = observe().first()
            .filter { if (onlyChecked) it.checked else true }
            .map { it.id }
        deleteBulk(ids)
    }

}
