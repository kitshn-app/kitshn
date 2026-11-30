package de.kitshn.db.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import de.kitshn.api.tandoor.model.TandoorFood
import de.kitshn.api.tandoor.model.TandoorFoodRecipe
import de.kitshn.api.tandoor.model.shopping.TandoorShoppingListEntryFood
import de.kitshn.db.toNormString

// Two ids: see [UnitEntity] doc — same convention. `properties_food_unit_id` and
// `supermarket_category_id` are FKs to the *localId* columns of unit / supermarket_category.
@Entity(
    foreignKeys = [
        // RESTRICT mirrors Tandoor's PROTECT on Food.properties_food_unit (cookbook/models.py:802).
        ForeignKey(
            entity = UnitEntity::class,
            parentColumns = ["id"],
            childColumns = ["properties_food_unit_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = SupermarketCategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["supermarket_category_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["remoteId"]),
        Index("norm_name"),
        Index("properties_food_unit_id"),
        Index("supermarket_category_id"),
    ],
    tableName = "food",
)
data class FoodEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val localId: Int = 0,
    val remoteId: Int? = null,
    val name: String,
    // necessary because room has no unicode LOWER. use `toNormString`
    val norm_name: String = name.toNormString(),
    val plural_name: String? = null,
    val description: String? = null,
    val url: String? = null,
    val recipe_id: Int? = null,
    val recipe_name: String? = null,
    val recipe_url: String? = null,
    val properties_food_amount: Double? = null,
    val properties_food_unit_id: Int? = null,
    val fdc_id: Int? = null,
    val full_name: String? = null,
    val supermarket_category_id: Int? = null,
    val ignore_shopping: Boolean = false,
    val open_data_slug: String? = null,
)

data class FoodWithRelations(
    @Embedded val food: FoodEntity,
    @Relation(parentColumn = "properties_food_unit_id", entityColumn = "id")
    val propertiesFoodUnit: UnitEntity?,
    @Relation(parentColumn = "supermarket_category_id", entityColumn = "id")
    val supermarketCategory: SupermarketCategoryEntity?,
)

fun FoodWithRelations.toModel() =
    TandoorFood(
        id = food.localId,
        name = food.name,
        plural_name = food.plural_name,
        description = food.description,
        url = food.url,
        recipe =
            food.recipe_id?.let {
                TandoorFoodRecipe(id = it, name = food.recipe_name ?: "", url = food.recipe_url)
            },
        properties_food_amount = food.properties_food_amount,
        properties_food_unit = propertiesFoodUnit?.toModel(),
        fdc_id = food.fdc_id,
        full_name = food.full_name,
        supermarket_category = supermarketCategory?.toModel(),
        ignore_shopping = food.ignore_shopping,
        open_data_slug = food.open_data_slug,
    )

// Projection for the shopping list entry's "lite" food view.
fun FoodWithRelations.toShoppingListEntryFood() =
    TandoorShoppingListEntryFood(
        id = food.localId,
        name = food.name,
        plural_name = food.plural_name,
        supermarket_category = supermarketCategory?.toModel(),
    )

/** Relationship IDs have already been translated to local IDs. */
internal fun TandoorFood.toEntity(localId: Int, remoteId: Int?) = FoodEntity(
    localId = localId,
    remoteId = remoteId,
    name = name,
    plural_name = plural_name,
    description = description,
    url = url,
    recipe_id = recipe?.id,
    recipe_name = recipe?.name,
    recipe_url = recipe?.url,
    properties_food_amount = properties_food_amount,
    properties_food_unit_id = properties_food_unit?.id,
    fdc_id = fdc_id,
    full_name = full_name,
    supermarket_category_id = supermarket_category?.id,
    ignore_shopping = ignore_shopping,
    open_data_slug = open_data_slug,
)

@Entity(tableName = "food_pending_delete")
data class FoodPendingDeleteEntity(
    @PrimaryKey val remoteId: Int,
    val name: String,
)
