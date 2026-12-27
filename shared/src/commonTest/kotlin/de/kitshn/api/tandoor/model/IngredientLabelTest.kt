package de.kitshn.api.tandoor.model

import de.kitshn.util.json
import kotlin.test.Test
import kotlin.test.assertEquals

class IngredientLabelTest {

    private fun ingredient(fields: String) = json.decodeFromString<TandoorIngredient>(
        """{"id":1,"order":0,"amount":0.0,$fields}"""
    )

    @Test
    fun headerIsLabeledByItsNote() {
        val header = """"is_header":true,"no_amount":true"""

        assertEquals("Toppings", ingredient("""$header,"note":"Toppings"""").getLabel())
        assertEquals(
            "Toppings",
            ingredient("""$header,"note":"Toppings","original_text":"toppings:"""").getLabel()
        )
        assertEquals(
            "Toppings:",
            ingredient("""$header,"note":"","original_text":"Toppings:"""").getLabel()
        )
    }

    @Test
    fun noteIsNotTheLabelOfAnIngredient() {
        assertEquals(
            "2 cloves",
            ingredient(
                """"is_header":false,"no_amount":true,"note":"minced","original_text":"2 cloves""""
            ).getLabel()
        )
    }
}
