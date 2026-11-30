package de.kitshn.sync

import de.kitshn.AppDatabase
import de.kitshn.api.tandoor.model.TandoorFood
import de.kitshn.db.entity.FoodWithRelations
import de.kitshn.db.entity.toEntity
import de.kitshn.db.entity.toModel
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal class FoodMutation(db: AppDatabase) : MutationModel<TandoorFood, FoodWithRelations>(
    type = MutationType.FOOD,
    properties = listOf(
        property(TandoorFood::id) { m, v -> m.copy(id = v) },
        property(TandoorFood::name) { m, v -> m.copy(name = v) },
        property(TandoorFood::plural_name) { m, v -> m.copy(plural_name = v) },
        property(TandoorFood::description) { m, v -> m.copy(description = v) },
        property(TandoorFood::url) { m, v -> m.copy(url = v) },
        property(TandoorFood::properties_food_amount) { m, v -> m.copy(properties_food_amount = v) },
        property(TandoorFood::fdc_id) { m, v -> m.copy(fdc_id = v) },
        property(TandoorFood::full_name) { m, v -> m.copy(full_name = v) },
        property(TandoorFood::ignore_shopping) { m, v -> m.copy(ignore_shopping = v) },
        property(TandoorFood::open_data_slug) { m, v -> m.copy(open_data_slug = v) },
        property(TandoorFood::recipe, compareBy = { it?.id }) { m, v -> m.copy(recipe = v) },
        property(TandoorFood::properties_food_unit, compareBy = { it?.id }) { m, v -> m.copy(properties_food_unit = v) },
        property(TandoorFood::supermarket_category, compareBy = { it?.id }) { m, v -> m.copy(supermarket_category = v) },
    ),
    serializer = TandoorFood.serializer(),
    references = mapOf(
        "properties_food_unit" to MutationType.UNIT,
        "supermarket_category" to MutationType.CATEGORY,
    ),
) {
    private val dao = db.foodDao()

    override suspend fun entity(id: Int) = dao.getWithRelationsByLocalId(id)
    override fun record(entity: FoodWithRelations) = MutationRecord(entity.food.remoteId, entity.toModel())

    override suspend fun saveLocal(id: Int, remoteId: Int?, model: TandoorFood) {
        dao.update(model.toEntity(localId = id, remoteId = remoteId))
    }

    override suspend fun localId(remoteId: Int): Int? = dao.localIdByRemoteId(remoteId)

    override suspend fun persist(id: Int?, model: TandoorFood): Int {
        val entity = model.toEntity(localId = id ?: 0, remoteId = model.id)
        if (id == null) return dao.insert(entity).toInt()
        dao.update(entity)
        return id
    }

    override fun createFields(model: Assignments, changes: Set<String>) = model.select(changes + "name")

    override suspend fun remove(id: Int) = dao.deleteByLocalId(id)

    override suspend fun owners(remoteId: Int) = dao.owners(remoteId)

    override fun normalize(fields: JsonObject): JsonObject = JsonObject(fields.mapValues { (field, value) ->
        when {
            value != JsonNull -> value
            field == "description" -> JsonPrimitive("")
            field == "properties_food_amount" -> JsonPrimitive(0.0)
            else -> JsonNull
        }
    })
}
