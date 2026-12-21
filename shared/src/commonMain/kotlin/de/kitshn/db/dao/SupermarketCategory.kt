package de.kitshn.db.dao

import de.kitshn.repo.LocalEditException
import de.kitshn.repo.LocalEditIssue
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import de.kitshn.db.entity.SupermarketCategoryEntity
import de.kitshn.db.toNormString
import kotlinx.coroutines.flow.Flow

@Dao
interface SupermarketCategoryDao {
    @Insert
    suspend fun insert(entity: SupermarketCategoryEntity): Long

    @Update
    suspend fun update(entity: SupermarketCategoryEntity)

    @Query("SELECT id FROM supermarket_category WHERE remoteId = :remoteId ORDER BY id")
    suspend fun owners(remoteId: Int): List<Int>

    @Query("SELECT * FROM supermarket_category WHERE NOT EXISTS (SELECT 1 FROM local_mutation WHERE type = 'CATEGORY' AND localId = supermarket_category.id AND operation = 'DELETE') ORDER BY name ASC")
    fun getAllAsFlow(): Flow<List<SupermarketCategoryEntity>>

    @Query("SELECT * FROM supermarket_category WHERE norm_name = :normName")
    suspend fun matchingNames(normName: String): List<SupermarketCategoryEntity>

    suspend fun findDefinition(name: String): SupermarketCategoryEntity? {
        val matches = matchingNames(name.toNormString()).filter {
            it.name.equals(name, ignoreCase = true)
        }
        if (matches.size > 1) throw LocalEditException(LocalEditIssue.AMBIGUOUS_NAME)
        return matches.singleOrNull()
    }

    @Query("SELECT remoteId FROM supermarket_category WHERE remoteId IS NOT NULL")
    suspend fun mappedRemoteIds(): List<Int>

    @Query("SELECT * FROM supermarket_category WHERE id = :localId LIMIT 1")
    suspend fun findByLocalId(localId: Int): SupermarketCategoryEntity?

    @Query("SELECT id FROM supermarket_category WHERE remoteId = :remoteId LIMIT 1")
    suspend fun localIdByRemoteId(remoteId: Int): Int?

    @Query("SELECT remoteId FROM supermarket_category WHERE id = :localId LIMIT 1")
    suspend fun remoteIdByLocalId(localId: Int): Int?

    @Query("DELETE FROM supermarket_category WHERE id = :localId")
    suspend fun deleteByLocalId(localId: Int)

    @Query("DELETE FROM supermarket_category")
    suspend fun deleteAll()

    @Query("DELETE FROM supermarket_category_pending_delete")
    suspend fun deleteAllPendingDeletes()
}
