package de.kitshn.db.dao

import de.kitshn.repo.LocalEditException
import de.kitshn.repo.LocalEditIssue
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import de.kitshn.db.entity.FoodEntity
import de.kitshn.db.entity.FoodWithRelations
import de.kitshn.db.toNormString
import kotlinx.coroutines.flow.Flow

@Dao
abstract class FoodDao {
    @Query("SELECT id FROM food WHERE remoteId = :remoteId ORDER BY id")
    abstract suspend fun owners(remoteId: Int): List<Int>

    @Query("UPDATE food SET supermarket_category_id = :canonical WHERE supermarket_category_id = :alias")
    abstract suspend fun redirectCategory(alias: Int, canonical: Int)

    @Query("UPDATE food SET properties_food_unit_id = :canonical WHERE properties_food_unit_id = :alias")
    abstract suspend fun redirectUnit(alias: Int, canonical: Int)

    @Query("SELECT EXISTS(SELECT 1 FROM food WHERE supermarket_category_id = :id)")
    abstract suspend fun usesCategory(id: Int): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM food WHERE properties_food_unit_id = :id)")
    abstract suspend fun usesUnit(id: Int): Boolean

    @Insert
    abstract suspend fun insert(entity: FoodEntity): Long

    @Update
    abstract suspend fun update(entity: FoodEntity)

    @Query("SELECT * FROM food WHERE norm_name = :normName OR plural_name = :name COLLATE NOCASE")
    abstract suspend fun matchingNames(normName: String, name: String): List<FoodEntity>

    suspend fun findDefinition(name: String): FoodEntity? {
        val matches = matchingNames(name.toNormString(), name).filter {
            it.name.equals(name, ignoreCase = true) || it.plural_name.equals(name, ignoreCase = true)
        }
        if (matches.size > 1) throw LocalEditException(LocalEditIssue.AMBIGUOUS_NAME)
        return matches.singleOrNull()
    }

    @Query("SELECT * FROM food WHERE id = :localId LIMIT 1")
    abstract suspend fun findByLocalId(localId: Int): FoodEntity?

    @Query("SELECT remoteId FROM food WHERE remoteId IS NOT NULL")
    abstract suspend fun mappedRemoteIds(): List<Int>

    // Prefers a synced row over a stub when both exist.
    @Query("SELECT * FROM food WHERE norm_name = :normName AND NOT EXISTS (SELECT 1 FROM local_mutation WHERE type = 'FOOD' AND localId = food.id AND operation = 'DELETE') ORDER BY remoteId IS NULL ASC LIMIT 1")
    protected abstract suspend fun findByNormName(normName: String): FoodEntity?

    @Query("SELECT id FROM food WHERE remoteId = :remoteId LIMIT 1")
    abstract suspend fun localIdByRemoteId(remoteId: Int): Int?

    suspend fun remoteIdByName(name: String): Int? {
        return findByNormName(name.toNormString())?.remoteId
    }

    @Transaction
    @Query("SELECT * FROM food WHERE id = :localId")
    abstract suspend fun getWithRelationsByLocalId(localId: Int): FoodWithRelations?

    @Transaction
    @Query("SELECT * FROM food WHERE NOT EXISTS (SELECT 1 FROM local_mutation WHERE type = 'FOOD' AND localId = food.id AND operation = 'DELETE') ORDER BY name ASC")
    abstract fun getAllWithRelations(): Flow<List<FoodWithRelations>>

    @Query("DELETE FROM food WHERE id = :localId")
    abstract suspend fun deleteByLocalId(localId: Int)

    @Query("DELETE FROM food")
    abstract suspend fun deleteAll()

    @Query("DELETE FROM food_pending_delete")
    abstract suspend fun deleteAllPendingDeletes()

    @Transaction
    @Query("""
        SELECT * FROM food
        WHERE NOT EXISTS (SELECT 1 FROM local_mutation WHERE type = 'FOOD' AND localId = food.id AND operation = 'DELETE')
          AND (norm_name LIKE '%' || :normQuery || '%' OR name LIKE '%' || :query || '%' OR plural_name LIKE '%' || :query || '%')
        ORDER BY
            CASE
                WHEN norm_name = :normQuery THEN 0
                WHEN norm_name LIKE :normQuery || '%' THEN 1
                WHEN LOWER(name) = LOWER(:query) THEN 2
                WHEN LOWER(name) LIKE LOWER(:query) || '%' THEN 3
                ELSE 4
            END,
            LENGTH(name) ASC
        LIMIT 50
    """)
    protected abstract fun searchWithRelationsNorm(query: String, normQuery: String): Flow<List<FoodWithRelations>>

    fun searchWithRelations(query: String): Flow<List<FoodWithRelations>> {
        return searchWithRelationsNorm(query, query.toNormString())
    }
}
