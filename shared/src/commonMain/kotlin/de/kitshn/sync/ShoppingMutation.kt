package de.kitshn.sync

import de.kitshn.AppDatabase
import de.kitshn.api.tandoor.model.shopping.TandoorShoppingListEntry
import de.kitshn.db.entity.ShoppingItemWithRelations
import de.kitshn.db.entity.toEntity
import de.kitshn.db.entity.toModel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlin.math.round

internal class ShoppingMutation(db: AppDatabase) : MutationModel<TandoorShoppingListEntry, ShoppingItemWithRelations>(
    type = MutationType.SHOPPING,
    properties = listOf(
        property(TandoorShoppingListEntry::id) { m, v -> m.copy(id = v) },
        property(TandoorShoppingListEntry::list_recipe) { m, v -> m.copy(list_recipe = v) },
        amountProperty,
        property(TandoorShoppingListEntry::order) { m, v -> m.copy(order = v) },
        property(TandoorShoppingListEntry::created_by) { m, v -> m.copy(created_by = v) },
        property(TandoorShoppingListEntry::created_at) { m, v -> m.copy(created_at = v) },
        property(TandoorShoppingListEntry::list_recipe_data) { m, v -> m.copy(list_recipe_data = v) },
        property(TandoorShoppingListEntry::mealplan_id) { m, v -> m.copy(mealplan_id = v) },
        property(TandoorShoppingListEntry::food, compareBy = { it.id }) { m, v -> m.copy(food = v) },
        property(TandoorShoppingListEntry::unit, compareBy = { it?.id }) { m, v -> m.copy(unit = v) },
        property(TandoorShoppingListEntry::_checked, "checked", compareBy = { it }) { m, v -> m.copy(_checked = v) },
        property(TandoorShoppingListEntry::shopping_lists, compareBy = { it.map { list -> list.id }.toSet() }) { m, v -> m.copy(shopping_lists = v) },
    ),
    serializer = TandoorShoppingListEntry.serializer(),
    references = mapOf("food" to MutationType.FOOD, "unit" to MutationType.UNIT),
    deleteWins = true,
    defaults = shoppingDefaults,
) {
    private val dao = db.shoppingDao()

    override suspend fun entity(id: Int) = dao.getSyncModelById(id)
    override fun record(entity: ShoppingItemWithRelations) = entity.toModel()?.let { MutationRecord(entity.item.remoteId, it) }

    override suspend fun saveLocal(id: Int, remoteId: Int?, model: TandoorShoppingListEntry) {
        val current = requireNotNull(dao.findByLocalId(id))
        dao.update(model.toEntity(localId = id, remoteId = remoteId).copy(
            lastSyncError = current.lastSyncError, inCollection = current.inCollection,
        ))
    }

    override suspend fun localId(remoteId: Int): Int? = dao.localIdByRemoteId(remoteId)

    override suspend fun persist(id: Int?, model: TandoorShoppingListEntry): Int {
        val old = id?.let { dao.findByLocalId(it) }
        val entity = model.toEntity(localId = old?.id ?: 0, remoteId = model.id).copy(
            lastSyncError = old?.lastSyncError,
        )
        if (old == null) return dao.insertReturningId(entity).toInt()
        dao.update(entity)
        return old.id
    }

    override suspend fun remove(id: Int) = dao.delete(id)

    override suspend fun owners(remoteId: Int) = dao.owners(remoteId)

    override fun createFields(model: Assignments, changes: Set<String>): Assignments {
        val fields = model.select(creationFields)
        return fields.filter { (field, value) -> field !in optionalCreateFields || value.value != null }
    }

    override fun merge(
        baseline: Assignments,
        desired: Assignments,
        observed: Assignments,
        previousConflict: Assignments,
    ): MergeResult {
        val result = super.merge(baseline, desired, observed, previousConflict)
        // A unit change and an amount change can reinterpret each other even when their keys differ.
        val heldFields = mutableSetOf<String>()
        val coupledConflicts = mutableSetOf<String>()
        for ((local, other) in quantityFields) {
            if (local !in result.desired || other in desired) continue
            if (other !in baseline) continue
            val before = baseline[other]
            val remote = when (other) {
                in observed -> observed[other]
                in previousConflict -> previousConflict[other]
                else -> continue
            }
            if (!equivalent(before, remote)) {
                coupledConflicts += local
                heldFields += other
            }
        }
        if (coupledConflicts.isEmpty()) return result
        val held = baseline.select(heldFields)
        return result.copy(
            baseline = result.baseline + held,
            patch = result.patch.filterKeys { it !in coupledConflicts },
            conflicts = result.conflicts + coupledConflicts,
            held = held,
        )
    }

    override fun expectedResponse(version: String?, sent: Assignments): Assignments {
        val minor = version?.let(tandoorRelease::matchEntire)?.groupValues?.get(1)?.toIntOrNull() ?: return sent
        return roundedAmount(sent, if (minor < 6) 2 else 4)
    }

    override fun recoverExpected(attempt: JsonObject, sent: Assignments): Assignments =
        roundedAmount(sent, (attempt["amountPrecision"] as? JsonPrimitive)?.intOrNull)

    private fun roundedAmount(sent: Assignments, digits: Int?): Assignments {
        val amount = sent["amount"]?.value as? Double ?: return sent
        val scale = when (digits) {
            2 -> 100.0
            4 -> 10_000.0
            else -> return sent
        }
        return sent + ("amount" to amountProperty.assign(round(amount * scale) / scale))
    }

    override fun updateFields(patch: Assignments, observed: Assignments): Assignments? {
        if ("checked" in patch) return patch
        // Tandoor detail PATCH expects an existing checked value on other edits.
        val checked = observed["checked"] ?: return null
        return patch + ("checked" to checked)
    }
}

private val amountProperty = property(TandoorShoppingListEntry::amount) { m, v -> m.copy(amount = v) }
private val tandoorRelease = Regex("""2\.(\d+)\.\d+""")
private val optionalCreateFields = setOf("mealplan_id", "list_recipe")
private val creationFields = setOf("amount", "food", "unit", "checked", "order", "shopping_lists") + optionalCreateFields
private val shoppingDefaults = JsonObject(mapOf("order" to JsonPrimitive(0L), "checked" to JsonPrimitive(false)))
private val quantityFields = listOf("amount" to "unit", "unit" to "amount")
