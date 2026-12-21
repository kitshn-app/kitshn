package de.kitshn.repo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LocalEditValidationTest {
    @Test
    fun trimsDefinitionNameAndCountsUnicodeCodePoints() {
        val name = "🍋".repeat(128)
        assertEquals(name, validatedDefinitionName("  $name  "))
        assertFailsWith<IllegalArgumentException> { validatedDefinitionName(name + "x") }
        assertFailsWith<IllegalArgumentException> { validatedDefinitionName("  ") }
    }

    @Test
    fun clearingAnAmountSetsZeroAndValidSmallFractionsRemainEditable() {
        assertEquals(0.0, validatedShoppingAmount(null))
        assertEquals(0.0, validatedShoppingAmount(0.0))
        assertEquals(1e-16, validatedShoppingAmount(1e-16))
        assertEquals(-1.5, validatedShoppingAmount(-1.5))
    }

    @Test
    fun rejectsAmountsTheServerCannotPersist() {
        for (amount in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 1e16, 1e-17)) {
            assertFailsWith<IllegalArgumentException>("amount=$amount") {
                validatedShoppingAmount(amount)
            }
        }
    }
}
