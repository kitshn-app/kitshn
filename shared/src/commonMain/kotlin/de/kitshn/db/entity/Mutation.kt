package de.kitshn.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import de.kitshn.sync.MutationType

enum class MutationOperation { CREATE, UPDATE, DELETE }

enum class MutationState { READY, RETRY, WAITING, CONFLICT, ERROR, UNCERTAIN_CREATE }

@Entity(tableName = "local_mutation", primaryKeys = ["type", "localId"])
data class MutationEntity(
    val type: MutationType,
    val localId: Int,
    val remoteId: Int?,
    val operation: MutationOperation,
    val baseline: String,
    val desired: String,
    val revision: Long = 1,
    val state: MutationState = MutationState.READY,
    val retryAt: Long = 0,
    val failures: Int = 0,
    val error: String? = null,
    val remote: String? = null,
    val flight: String? = null,
)

@Entity(tableName = "mutation_gate")
data class MutationGateEntity(
    @PrimaryKey val id: Int = 1,
    val enabled: Boolean,
    val owner: String? = null,
)
