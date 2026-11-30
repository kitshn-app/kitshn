package de.kitshn.db.dao

import de.kitshn.repo.LocalEditException
import de.kitshn.repo.LocalEditIssue
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import de.kitshn.db.entity.UnitEntity
import de.kitshn.db.toNormString
import kotlinx.coroutines.flow.Flow

@Dao
interface UnitDao {
    @Insert
    suspend fun insert(entity: UnitEntity): Long

    @Update
    suspend fun update(entity: UnitEntity)

    @Query("SELECT id FROM unit WHERE remoteId = :remoteId ORDER BY id")
    suspend fun owners(remoteId: Int): List<Int>

    @Query("SELECT * FROM unit WHERE NOT EXISTS (SELECT 1 FROM local_mutation WHERE type = 'UNIT' AND localId = unit.id AND operation = 'DELETE') ORDER BY name ASC")
    fun getAllAsFlow(): Flow<List<UnitEntity>>

    @Query("SELECT * FROM unit WHERE norm_name = :normName OR plural_name = :name COLLATE NOCASE")
    suspend fun matchingNames(normName: String, name: String): List<UnitEntity>

    suspend fun findDefinition(name: String): UnitEntity? {
        val matches = matchingNames(name.toNormString(), name).filter {
            it.name.equals(name, ignoreCase = true) || it.plural_name.equals(name, ignoreCase = true)
        }
        if (matches.size > 1) throw LocalEditException(LocalEditIssue.AMBIGUOUS_NAME)
        return matches.singleOrNull()
    }

    @Query("SELECT * FROM unit WHERE id = :localId LIMIT 1")
    suspend fun findByLocalId(localId: Int): UnitEntity?

    @Query("SELECT remoteId FROM unit WHERE remoteId IS NOT NULL")
    suspend fun mappedRemoteIds(): List<Int>

    @Query("SELECT id FROM unit WHERE remoteId = :remoteId LIMIT 1")
    suspend fun localIdByRemoteId(remoteId: Int): Int?

    @Query("SELECT remoteId FROM unit WHERE id = :localId LIMIT 1")
    suspend fun remoteIdByLocalId(localId: Int): Int?

    @Query("DELETE FROM unit WHERE id = :localId")
    suspend fun deleteByLocalId(localId: Int)

    @Query("DELETE FROM unit")
    suspend fun deleteAll()

    @Query("DELETE FROM unit_pending_delete")
    suspend fun deleteAllPendingDeletes()
}
