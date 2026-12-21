package de.kitshn.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import de.kitshn.db.entity.MutationEntity
import de.kitshn.db.entity.MutationGateEntity
import de.kitshn.sync.MutationType

@Dao
interface MutationDao {
    @Query("SELECT * FROM mutation_gate WHERE id = 1")
    suspend fun gate(): MutationGateEntity?

    @Upsert
    suspend fun putGate(gate: MutationGateEntity)

    @Query("SELECT * FROM local_mutation WHERE type = :type AND localId = :localId")
    suspend fun get(type: MutationType, localId: Int): MutationEntity?

    @Query("SELECT * FROM local_mutation WHERE type = :type AND remoteId = :remoteId LIMIT 1")
    suspend fun byRemoteId(type: MutationType, remoteId: Int): MutationEntity?

    @Query("""
        SELECT * FROM local_mutation
        WHERE state IN ('READY', 'RETRY', 'WAITING') AND retryAt <= :now
          AND (type > :afterType OR (type = :afterType AND localId > :afterId))
        ORDER BY type, localId LIMIT 64
    """)
    suspend fun ready(now: Long, afterType: String = "", afterId: Int = 0): List<MutationEntity>

    @Query("SELECT MIN(retryAt) FROM local_mutation WHERE state = 'RETRY'")
    suspend fun nextRetry(): Long?

    @Query("SELECT EXISTS(SELECT 1 FROM local_mutation)")
    suspend fun hasPending(): Boolean

    @Query("SELECT * FROM local_mutation WHERE state IN ('CONFLICT','UNCERTAIN_CREATE','ERROR') ORDER BY type, localId")
    fun issues(): kotlinx.coroutines.flow.Flow<List<MutationEntity>>

    @Query("SELECT * FROM local_mutation")
    suspend fun pendingRows(): List<MutationEntity>

    @Upsert
    suspend fun put(mutation: MutationEntity)

    @Query("DELETE FROM local_mutation WHERE type = :type AND localId = :localId")
    suspend fun remove(type: MutationType, localId: Int)

    @Query("DELETE FROM local_mutation")
    suspend fun clearMutations()
}
