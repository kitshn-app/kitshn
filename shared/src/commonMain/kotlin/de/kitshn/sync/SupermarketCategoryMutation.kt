package de.kitshn.sync

import de.kitshn.AppDatabase
import de.kitshn.api.tandoor.model.shopping.TandoorSupermarketCategory
import de.kitshn.db.entity.SupermarketCategoryEntity
import de.kitshn.db.entity.toEntity
import de.kitshn.db.entity.toModel

internal class SupermarketCategoryMutation(db: AppDatabase) : MutationModel<TandoorSupermarketCategory, SupermarketCategoryEntity>(
    type = MutationType.CATEGORY,
    properties = listOf(
        property(TandoorSupermarketCategory::id) { m, v -> m.copy(id = v) },
        property(TandoorSupermarketCategory::name) { m, v -> m.copy(name = v) },
        property(TandoorSupermarketCategory::description) { m, v -> m.copy(description = v) },
    ),
    serializer = TandoorSupermarketCategory.serializer(),
) {
    private val dao = db.supermarketCategoryDao()

    override suspend fun entity(id: Int) = dao.findByLocalId(id)
    override fun record(entity: SupermarketCategoryEntity) = MutationRecord(entity.remoteId, entity.toModel())

    override suspend fun saveLocal(id: Int, remoteId: Int?, model: TandoorSupermarketCategory) {
        dao.update(model.toEntity(localId = id, remoteId = remoteId))
    }

    override suspend fun localId(remoteId: Int): Int? = dao.localIdByRemoteId(remoteId)

    override suspend fun persist(id: Int?, model: TandoorSupermarketCategory): Int {
        val entity = model.toEntity(localId = id ?: 0, remoteId = model.id)
        if (id == null) return dao.insert(entity).toInt()
        dao.update(entity)
        return id
    }

    override fun createFields(model: Assignments, changes: Set<String>) = model.select(changes + "name")

    override suspend fun remove(id: Int) = dao.deleteByLocalId(id)

    override suspend fun owners(remoteId: Int) = dao.owners(remoteId)
}
