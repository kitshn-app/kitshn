package de.kitshn.api.tandoor.model.shopping

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.model.TandoorFood
import de.kitshn.api.tandoor.model.TandoorMealPlan
import de.kitshn.api.tandoor.model.TandoorUnit
import de.kitshn.api.tandoor.model.recipe.TandoorRecipeOverview
import de.kitshn.api.tandoor.patchObject
import de.kitshn.util.json
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.time.Clock
import kotlin.time.Instant

@Serializable
data class TandoorParsedIngredient(
    val food: TandoorFood? = null,
    val unit: TandoorUnit? = null,
    val amount: Double?,
    val note: String? = null,
)

@Serializable
class TandoorShoppingListEntry(
    val id: Int,
    val list_recipe: Long? = null,
    val shopping_lists: List<TandoorShoppingList> = listOf(),
    val food: TandoorShoppingListEntryFood,
    val unit: TandoorUnit? = null,
    val amount: Double,
    val order: Long,
    @SerialName("checked")
    var _checked: Boolean,
    val created_by: TandoorShoppingListEntryCreatedBy,
    val created_at: String? = null,
    val list_recipe_data: TandoorShoppingListEntryListRecipeData? = null,
    val delay_until: String? = null
) {
    @Transient
    var client: TandoorClient? = null

    var checked by mutableStateOf(_checked)

    /** Entries are "shop later" while [delay_until] lies in the future (same rule as the Tandoor web app) */
    fun isDelayed(now: Instant = Clock.System.now()): Boolean =
        delayedUntil()?.let { it > now } ?: false

    fun delayedUntil(): Instant? =
        delay_until?.let { runCatching { Instant.parse(it) }.getOrNull() }

    var destroyed = false
    @Transient
    var _destroyed = destroyed

    suspend fun partialUpdate(
        amount: Double? = null
    ): TandoorShoppingListEntry {
        val data = buildJsonObject {
            if(amount != null) put("amount", JsonPrimitive(amount))
        }

        return parse(
            client!!,
            client!!.patchObject("/shopping-list-entry/${id}/", data).toString()
        )
    }

    companion object {
        fun parse(client: TandoorClient, data: String): TandoorShoppingListEntry {
            val obj = json.decodeFromString<TandoorShoppingListEntry>(data)
            obj.client = client
            return obj
        }
    }
}

@Serializable
data class TandoorShoppingListEntryFood(
    val id: Int,
    val name: String,
    val plural_name: String? = null,
    var supermarket_category: TandoorSupermarketCategory? = null
)

@Serializable
data class TandoorShoppingList(
    val id: Long,
    val name: String,
    val description: String,
    val color: String? = null
)

@Serializable
data class TandoorShoppingListEntryListRecipeData(
    val id: Long,
    val name: String,
    val recipe: Int? = null,
    val recipe_data: TandoorRecipeOverview? = null,
    val mealplan: Int? = null,
    val meal_plan_data: TandoorMealPlan? = null,
    val servings: Double
)

@Serializable
data class TandoorShoppingListEntryCreatedBy(
    val id: Int,
    val username: String,
    val display_name: String
)