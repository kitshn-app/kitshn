package de.kitshn.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MutationMergeTest {
    private data class Item(val amount: Double = 1.0, val unit: Int? = 6, val checked: Boolean = false)

    private fun project(item: Item, vararg fields: String) = Projection(item, fields.toSet())

    private fun merge(base: Projection<Item>, local: Projection<Item>, remote: Projection<Item>) =
        threeWayMerge(modelProperties(Item::amount, Item::unit, Item::checked), base, local, remote, project(Item()))

    @Test
    fun independentEditsSendOnlyTheLocalAmount() {
        val result = merge(project(Item(), "amount", "checked"), project(Item(amount = 2.0), "amount"),
            project(Item(checked = true), "amount", "checked"))
        assertEquals(setOf("amount"), result.patch)
        assertTrue(result.conflicts.isEmpty())
    }

    @Test
    fun competingUnitAndIndependentCheckRemainDistinguishable() {
        val result = merge(project(Item(checked = true), "unit", "checked"), project(Item(unit = null), "unit", "checked"),
            project(Item(unit = 7, checked = true), "unit", "checked"))
        assertEquals(setOf("unit"), result.conflicts)
        assertEquals(setOf("checked"), result.patch)
        assertEquals(setOf("unit", "checked"), result.pending)
    }

    @Test
    fun omittedUnitCannotAcknowledgeAnExplicitClear() {
        val result = merge(project(Item(), "unit"), project(Item(unit = null), "unit"), project(Item()))
        assertEquals(setOf("unit"), result.unknown)
        assertEquals(setOf("unit"), result.pending)
    }

    @Test
    fun unknownBaselineNeedsReviewUnlessValuesAlreadyAgree() {
        val desired = project(Item(amount = 2.0), "amount")
        assertEquals(setOf("amount"), merge(project(Item()), desired, project(Item(), "amount")).conflicts)
        assertTrue(merge(project(Item()), desired, desired).pending.isEmpty())
    }
}
