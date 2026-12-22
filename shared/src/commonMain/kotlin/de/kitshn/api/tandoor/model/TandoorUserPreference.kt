package de.kitshn.api.tandoor.model

import de.kitshn.api.tandoor.route.TandoorUser
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class TandoorUserPreference(
    val user: TandoorUser,
    val default_unit: String? = null,
    val default_meal_type: TandoorMealType? = null,
    // decimal field, kept raw so servers serializing decimals as strings don't break parsing
    val default_delay: JsonPrimitive? = null
) {
    /** hours a "shop later" postpones a shopping list entry */
    val defaultDelayHours: Double?
        get() = default_delay?.content?.toDoubleOrNull()
}
