package de.kitshn.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import de.kitshn.db.entity.ShoppingItemEntity
import de.kitshn.db.entity.ShoppingItemWithRelations
import de.kitshn.db.entity.ShoppingTransactionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ShoppingDao {
    @Query("SELECT id FROM ShoppingItemEntity WHERE remoteId = :remoteId ORDER BY id")
    suspend fun owners(remoteId: Int): List<Int>

    @Query("UPDATE ShoppingItemEntity SET food_id = :canonical WHERE food_id = :alias")
    suspend fun redirectFood(alias: Int, canonical: Int)

    @Query("UPDATE ShoppingItemEntity SET unit_id = :canonical WHERE unit_id = :alias")
    suspend fun redirectUnit(alias: Int, canonical: Int)

    @Query("SELECT EXISTS(SELECT 1 FROM ShoppingItemEntity WHERE food_id = :id)")
    suspend fun usesFood(id: Int): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM ShoppingItemEntity WHERE unit_id = :id)")
    suspend fun usesUnit(id: Int): Boolean

    @Transaction
    @Query("""
        SELECT * FROM ShoppingItemEntity
        WHERE inCollection = 1 AND id NOT IN (SELECT entryId FROM ShoppingTransactionEntity WHERE action = 'DELETE')
          AND NOT EXISTS (SELECT 1 FROM local_mutation WHERE type = 'SHOPPING' AND localId = ShoppingItemEntity.id AND operation = 'DELETE')
        ORDER BY `order` ASC
    """)
    fun getAllAsFlow(): Flow<List<ShoppingItemWithRelations>>

    @Insert
    suspend fun insertReturningId(item: ShoppingItemEntity): Long

    @Update
    suspend fun update(item: ShoppingItemEntity)

    @Query("SELECT * FROM ShoppingItemEntity WHERE id = :localId LIMIT 1")
    suspend fun findByLocalId(localId: Int): ShoppingItemEntity?

    @Query("SELECT remoteId FROM ShoppingItemEntity WHERE remoteId IS NOT NULL AND inCollection = 1")
    suspend fun mappedRemoteIds(): List<Int>

    @Query("""
        UPDATE ShoppingItemEntity SET inCollection = 0 WHERE remoteId IN (:remoteIds)
        AND NOT EXISTS (SELECT 1 FROM local_mutation WHERE type = 'SHOPPING' AND localId = ShoppingItemEntity.id)
    """)
    suspend fun hideFromCollection(remoteIds: List<Int>)

    @Query("SELECT id FROM ShoppingItemEntity WHERE remoteId = :remoteId LIMIT 1")
    suspend fun localIdByRemoteId(remoteId: Int): Int?

    @Transaction
    @Query("SELECT * FROM ShoppingItemEntity WHERE id = :id")
    suspend fun getSyncModelById(id: Int): ShoppingItemWithRelations?

    @Query("DELETE FROM ShoppingItemEntity WHERE id = :localId")
    suspend fun delete(localId: Int)

    @Query("SELECT * FROM ShoppingTransactionEntity ORDER BY id ASC")
    suspend fun getPendingTransactions(): List<ShoppingTransactionEntity>

    @Query("DELETE FROM ShoppingTransactionEntity")
    suspend fun deleteAllTransactions()

    @Query("DELETE FROM ShoppingItemEntity")
    suspend fun deleteAll()
}
