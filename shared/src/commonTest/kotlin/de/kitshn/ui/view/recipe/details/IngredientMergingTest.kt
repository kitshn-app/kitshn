package de.kitshn.ui.view.recipe.details

import de.kitshn.api.tandoor.model.TandoorFood
import de.kitshn.api.tandoor.model.TandoorIngredient
import de.kitshn.api.tandoor.model.TandoorUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IngredientMergingTest {

    private val flour = TandoorFood(id = 1, name = "flour")
    private val sugar = TandoorFood(id = 2, name = "sugar")
    private val gram = TandoorUnit(id = 1, name = "g")

    private fun ingredient(
        food: TandoorFood?,
        amount: Double,
        note: String? = null,
        noAmount: Boolean = false,
        originalText: String? = null
    ) = TandoorIngredient(
        id = 0,
        food = food,
        unit = gram,
        amount = amount,
        note = note,
        order = 0,
        is_header = false,
        no_amount = noAmount,
        original_text = originalText
    )

    private fun header(title: String) = TandoorIngredient(
        id = 0,
        note = title,
        order = 0,
        is_header = true,
        no_amount = true
    )

    private fun List<TandoorIngredient>.labels() =
        map { if(it.is_header) "# ${it.note}" else "${it.amount} ${it.getLabel()}" }

    @Test
    fun mergesSameFoodUnitAndNote() {
        val merged = mergeIngredients(
            listOf(ingredient(flour, 200.0), ingredient(sugar, 50.0), ingredient(flour, 100.0))
        )

        assertEquals(listOf("300.0 flour", "50.0 sugar"), merged.labels())
    }

    @Test
    fun doesNotMergeAcrossAHeader() {
        val merged = mergeIngredients(
            listOf(ingredient(flour, 200.0), header("Dough"), ingredient(flour, 100.0))
        )

        assertEquals(listOf("200.0 flour", "# Dough", "100.0 flour"), merged.labels())
    }

    @Test
    fun mergesWithinTheSameSectionAfterAHeader() {
        val merged = mergeIngredients(
            listOf(
                ingredient(flour, 200.0),
                header("Dough"),
                ingredient(flour, 100.0),
                ingredient(sugar, 50.0),
                ingredient(flour, 20.0)
            )
        )

        assertEquals(
            listOf("200.0 flour", "# Dough", "120.0 flour", "50.0 sugar"),
            merged.labels()
        )
    }

    @Test
    fun mergesAcrossStepsWithoutAHeader() {
        val step1 = listOf(ingredient(flour, 200.0), ingredient(sugar, 50.0))
        val step2 = listOf(ingredient(sugar, 25.0))

        assertEquals(
            listOf("200.0 flour", "75.0 sugar"),
            mergeIngredients(step1 + step2).labels()
        )
    }

    @Test
    fun doesNotMergeDifferentNotes() {
        val merged = mergeIngredients(
            listOf(ingredient(flour, 200.0, note = "sifted"), ingredient(flour, 20.0, note = "for dusting"))
        )

        assertEquals(listOf("200.0 flour", "20.0 flour"), merged.labels())
    }

    @Test
    fun doesNotMergeIngredientsWithoutAmount() {
        val merged = mergeIngredients(
            listOf(ingredient(flour, 200.0), ingredient(flour, 0.0, noAmount = true))
        )

        assertEquals(2, merged.size)
        assertTrue(merged[1].no_amount)
    }

    @Test
    fun doesNotMergeIngredientsWithoutFood() {
        val merged = mergeIngredients(
            listOf(
                ingredient(null, 1.0, originalText = "lemon zest"),
                ingredient(null, 1.0, originalText = "nutmeg")
            )
        )

        assertEquals(listOf("1.0 lemon zest", "1.0 nutmeg"), merged.labels())
    }
}
