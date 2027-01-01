package de.kitshn.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import de.kitshn.db.entity.KeywordIdEntity

@Dao
interface KeywordIdDao {
    @Query("SELECT * FROM keyword_id WHERE name IN (:names)")
    suspend fun getByNames(names: List<String>): List<KeywordIdEntity>

    // names are unique per space, REPLACE only guards against two differing in case
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<KeywordIdEntity>)

    @Query("DELETE FROM keyword_id")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceAll(entities: List<KeywordIdEntity>) {
        deleteAll()
        insertAll(entities)
    }
}
