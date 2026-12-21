package de.kitshn.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import de.kitshn.api.tandoor.model.shopping.TandoorSupermarketCategory
import de.kitshn.db.toNormString

// Two ids: see [UnitEntity] doc — same convention.
@Entity(
    tableName = "supermarket_category",
    indices = [
        Index(value = ["remoteId"]),
        Index(value = ["norm_name"]),
    ],
)
data class SupermarketCategoryEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val localId: Int = 0,
    val remoteId: Int? = null,
    val name: String,
    // necessary because room has no Unicode LOWER. use `toNormString`
    val norm_name: String = name.toNormString(),
    val description: String? = null,
)

fun SupermarketCategoryEntity.toModel() = TandoorSupermarketCategory(
    id = localId,
    name = name,
    description = description,
)

internal fun TandoorSupermarketCategory.toEntity(localId: Int, remoteId: Int?) = SupermarketCategoryEntity(
    localId = localId,
    remoteId = remoteId,
    name = name,
    description = description,
)

@Entity(tableName = "supermarket_category_pending_delete")
data class SupermarketCategoryPendingDeleteEntity(
    @PrimaryKey val remoteId: Int,
    val name: String,
)
