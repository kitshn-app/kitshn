package de.kitshn.ui.view.recipe.details

import de.kitshn.api.tandoor.model.TandoorIngredient

/**
 * Merges ingredients with the same food, unit and note into one entry with the summed amount,
 * for the ingredient overview of a recipe. Headers, ingredients without an amount or food and
 * ingredients separated by a header are never merged.
 */
fun mergeIngredients(ingredients: List<TandoorIngredient>): List<TandoorIngredient> {
    val merged = mutableListOf<TandoorIngredient>()

    ingredients.forEach { ingredient ->
        // the last match is the nearest one, if a header follows it, all earlier matches are separated too
        val duplicateIndex = merged.indexOfLast { it.canBeMergedWith(ingredient) }
        val separatedByHeader = duplicateIndex != -1 &&
                merged.subList(duplicateIndex + 1, merged.size).any { it.is_header }

        if(duplicateIndex == -1 || separatedByHeader) {
            merged.add(ingredient)
            return@forEach
        }

        val duplicate = merged[duplicateIndex]
        merged[duplicateIndex] = TandoorIngredient(
            id = -1,
            food = ingredient.food,
            unit = ingredient.unit,
            amount = ingredient.amount + duplicate.amount,
            note = ingredient.note,
            order = -1,
            is_header = false,
            no_amount = false,
            original_text = "-1"
        )
    }

    return merged
}

private fun TandoorIngredient.canBeMergedWith(other: TandoorIngredient): Boolean {
    if(is_header || other.is_header) return false
    if(no_amount || other.no_amount) return false
    // ingredients without a food are labeled by their original text, which may differ
    if(food == null || food.id != other.food?.id) return false
    if(unit?.id != other.unit?.id) return false
    return note.orEmpty() == other.note.orEmpty()
}
