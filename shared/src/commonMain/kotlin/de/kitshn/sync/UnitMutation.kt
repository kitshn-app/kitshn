package de.kitshn.sync

import de.kitshn.AppDatabase
import de.kitshn.api.tandoor.model.TandoorUnit
import de.kitshn.db.entity.UnitEntity
import de.kitshn.db.entity.toEntity
import de.kitshn.db.entity.toModel

internal class UnitMutation(db: AppDatabase) : MutationModel<TandoorUnit, UnitEntity>(
    type = MutationType.UNIT,
    properties = listOf(
        property(TandoorUnit::id) { m, v -> m.copy(id = v) },
        property(TandoorUnit::name) { m, v -> m.copy(name = v) },
        property(TandoorUnit::plural_name) { m, v -> m.copy(plural_name = v) },
        property(TandoorUnit::description) { m, v -> m.copy(description = v) },
        property(TandoorUnit::base_unit) { m, v -> m.copy(base_unit = v) },
        property(TandoorUnit::open_data_slug) { m, v -> m.copy(open_data_slug = v) },
    ),
    serializer = TandoorUnit.serializer(),
) {
    private val dao = db.unitDao()

    override suspend fun entity(id: Int) = dao.findByLocalId(id)
    override fun record(entity: UnitEntity) = MutationRecord(entity.remoteId, entity.toModel())

    override suspend fun saveLocal(id: Int, remoteId: Int?, model: TandoorUnit) {
        dao.update(model.toEntity(localId = id, remoteId = remoteId))
    }

    override suspend fun localId(remoteId: Int): Int? = dao.localIdByRemoteId(remoteId)

    override suspend fun persist(id: Int?, model: TandoorUnit): Int {
        val entity = model.toEntity(localId = id ?: 0, remoteId = model.id)
        if (id == null) return dao.insert(entity).toInt()
        dao.update(entity)
        return id
    }

    override fun createFields(model: Assignments, changes: Set<String>) = model.select(changes + "name")

    override fun updateFields(patch: Assignments, observed: Assignments): Assignments? {
        // Tandoor requires name even when PATCH only changes another property.
        val name = patch["name"] ?: observed["name"] ?: return null
        return patch + ("name" to name)
    }

    override suspend fun remove(id: Int) = dao.deleteByLocalId(id)

    override suspend fun owners(remoteId: Int) = dao.owners(remoteId)
}
